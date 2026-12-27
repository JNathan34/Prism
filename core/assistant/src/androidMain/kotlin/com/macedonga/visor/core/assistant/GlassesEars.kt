package com.macedonga.visor.core.assistant

import android.content.Intent
import android.icu.util.ULocale
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.SystemClock
import android.speech.RecognizerIntent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.launch

/** Only audio decoded on the authenticated assistant channel can enter this pipeline. */
class FrameAudio(val samples: ShortArray, val atMs: Long)

fun interface FrameRecognizer {
    /** Start loading weights while the glasses connect, or while the first packets arrive. */
    fun prepare() {}
    suspend fun transcribe(frames: Flow<FrameAudio>, words: (String, Long, Long) -> Unit)
}

/**
 * An utterance opened and closed by the glasses. Their own transcript has priority.
 * The offline recognizer covers follow-ups and turns where the frames supply only Opus.
 * A slow recognizer must never block the glasses' control channel or deliver a partial queue.
 */
internal class GlassesEars(
    private val recognizer: FrameRecognizer?,
    private val onUtterance: (String, Long, Long) -> Unit,
    private val onProblem: (String) -> Unit,
    private val onDone: () -> Unit,
    private val keepAudio: Boolean,
    private val openDecoder: () -> OpusDecoder = { MediaOpusDecoder() },
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
) : Ears {
    private class Piece(val atMs: Long, val samples: ShortArray)
    private val recorded = ArrayDeque<Piece>()
    private var recordedSamples = 0
    private var takenUntilMs = Long.MIN_VALUE
    private val queue = Channel<FrameAudio>(800)
    private var decoder: MicOpusDecoder? = null
    private var worker: Job? = null
    @Volatile private var active = false
    @Volatile private var ended = false
    @Volatile private var cancelled = false
    @Volatile private var loudAt = 0L

    override fun quietMs(): Long? = loudAt.takeIf { it > 0 }?.let { elapsedMs() - it }

    @Synchronized override fun start() {
        if (active || ended) return
        if (recognizer == null && !keepAudio) {
            ended = true
            onDone()
            return
        }
        decoder = try {
            MicOpusDecoder(openDecoder(), onProblem)
        } catch (_: Exception) {
            ended = true
            onProblem("Could not decode the glasses’ audio")
            onDone()
            return
        }
        active = true
        if (recognizer != null) {
            worker = CoroutineScope(Dispatchers.Default).launch {
                try {
                    recognizer.transcribe(queue.consumeAsFlow()) { words, from, to ->
                        if (!cancelled && words.isNotBlank()) onUtterance(words, from, to)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (!cancelled) onProblem("Offline recognition failed. Waiting for the glasses’ transcript.")
                } catch (_: LinkageError) {
                    if (!cancelled) onProblem("Offline recognition unavailable on this device")
                }
            }.also { it.invokeOnCompletion { onDone() } }
        }
    }

    @Synchronized override fun hear(chunk: ByteArray) {
        if (active) decoder?.decode(chunk, ::take)
    }

    // The multiplatform interface has a headset input. It is deliberately disconnected here.
    override fun hearPcm(samples: ShortArray) = Unit

    private fun take(samples: ShortArray, ms: Long) {
        if (cancelled || samples.isEmpty()) return
        if (keepAudio) keep(samples, ms)
        if (samples.any { kotlin.math.abs(it.toInt()) >= 600 }) loudAt = elapsedMs()
        if (!cancelled && recognizer != null && queue.trySend(FrameAudio(samples, ms)).isFailure) {
            cancelled = true
            worker?.cancel()
            queue.cancel()
            discardRecording()
        }
    }

    override fun finish() = close(drain = true)

    override fun stop() {
        cancelled = true
        worker?.cancel()
        queue.cancel()
        close(drain = false)
        discardRecording()
    }

    private fun discardRecording() = synchronized(recorded) {
        recorded.clear()
        recordedSamples = 0
        loudAt = 0L
    }

    @Synchronized private fun close(drain: Boolean) {
        if (ended) return
        ended = true
        active = false
        try {
            if (drain) {
                decoder?.drain(::take)
                decoder?.reportOdd()
            }
        } finally {
            runCatching { decoder?.close() }
            decoder = null
            queue.close()
            if (worker == null) onDone()
        }
    }

    /**
     * The recorded audio as 16 kHz 16-bit mono WAV: from [fromMs] to [toMs] when an utterance's span is given, else
     * everything heard since the last take. Null when shorter than [minMs] or silent.
     */
    override fun wav(fromMs: Long?, toMs: Long?, minMs: Long): ByteArray? {
        val samples = synchronized(recorded) {
            if (cancelled || recorded.isEmpty()) return null
            val last = recorded.last()
            val end = toMs ?: (last.atMs + last.samples.size * 1000L / RATE)
            val start = when {
                fromMs != null && fromMs < end -> maxOf(takenUntilMs, fromMs - PRE_ROLL_MS)
                fromMs != null -> maxOf(takenUntilMs, end - MAX_UTTERANCE_MS)
                else -> takenUntilMs
            }
            val pieces = recorded.filter { it.atMs + it.samples.size * 1000L / RATE > start && it.atMs <= end }
            val total = pieces.sumOf { it.samples.size }
            if (total < minMs * RATE / 1000) return null
            val all = ShortArray(total).also { out ->
                var at = 0
                for (p in pieces) {
                    p.samples.copyInto(out, at)
                    at += p.samples.size
                }
            }
            val firstLoud = all.indexOfFirst { kotlin.math.abs(it.toInt()) >= SILENCE_FLOOR }
            if (firstLoud < 0) return null
            val trimFrom = if (fromMs == null) (firstLoud - (PRE_ROLL_MS * RATE / 1000).toInt()).coerceAtLeast(0) else 0
            val trimmed = if (trimFrom > 0) all.copyOfRange(trimFrom, all.size) else all
            if (trimmed.size < minMs * RATE / 1000) return null
            takenUntilMs = maxOf(takenUntilMs, end)
            trimmed
        }
        return wav16k(samples)
    }

    private fun keep(samples: ShortArray, ms: Long) {
        if (samples.isEmpty()) return
        synchronized(recorded) {
            recorded.addLast(Piece(ms, samples))
            recordedSamples += samples.size
            while (recordedSamples > MAX_RECORDED_SAMPLES && recorded.size > 1) {
                recordedSamples -= recorded.removeFirst().samples.size
            }
        }
    }

    private companion object {
        const val RATE = 16_000
        const val PRE_ROLL_MS = 500L
        const val MAX_UTTERANCE_MS = 15_000L
        const val MAX_RECORDED_SAMPLES = 30 * RATE
        const val SILENCE_FLOOR = 150
    }
}

/** A recogniser language tag with a region, which the on-device models need. */
fun speechTag(locale: Locale): String = when {
    locale.country.isNotEmpty() -> locale.toLanguageTag()
    locale.language.isEmpty() -> "en-US"
    else -> ULocale.addLikelySubtags(ULocale.forLocale(locale)).country.let { if (it.isEmpty()) locale.language else "${locale.language}-$it" }
}

internal fun recognizeIntent(tag: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)

/** One Opus packet through [opusDecoder], out as 16 kHz mono. A packet with no free input buffer is dropped: [onDropped]. */
internal fun MediaCodec.decode16k(packet: ByteArray, ptsUs: Long, info: MediaCodec.BufferInfo, onDropped: () -> Unit = {}): List<ShortArray> {
    val i = dequeueInputBuffer(5_000)
    if (i >= 0) {
        getInputBuffer(i)!!.apply { clear(); put(packet) }
        queueInputBuffer(i, 0, packet.size, ptsUs, 0)
    } else {
        onDropped()
    }
    val decoded = ArrayList<ShortArray>()
    while (true) {
        val o = dequeueOutputBuffer(info, 0)
        // A format change comes before the first buffer in the new format: read on.
        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
        if (o < 0) break
        pcm16k(o, info)?.let { decoded += it }
        releaseOutputBuffer(o, false)
    }
    return decoded
}

/**
 * Output buffer [o] as 16 kHz mono 16-bit, from whatever rate, channel count and sample format the codec reports:
 * decoders differ, and one read as the wrong format is noise to the model (#177).
 */
internal fun MediaCodec.pcm16k(o: Int, info: MediaCodec.BufferInfo): ShortArray? {
    val out = getOutputBuffer(o) ?: return null
    if (info.size <= 0) return null
    val format = getOutputFormat(o)
    val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 48_000)
    val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)
    val float = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) == AudioFormat.ENCODING_PCM_FLOAT
    val b = out.duplicate().order(ByteOrder.nativeOrder())
    val width = if (float) 4 else 2
    val frames = info.size / width / channels
    fun sample(frame: Int, ch: Int): Float {
        val at = info.offset + (frame * channels + ch) * width
        return if (float) b.getFloat(at) * 32767f else b.getShort(at).toFloat()
    }
    // Each 16 kHz sample is the mean of the input frames it covers, all channels mixed.
    val step = rate / 16_000.0
    val n = (frames / step).toInt()
    return ShortArray(n) { k ->
        val from = (k * step).toInt()
        val to = ((k + 1) * step).toInt().coerceIn(from + 1, frames)
        var sum = 0f
        for (f in from until to) for (c in 0 until channels) sum += sample(f, c)
        (sum / ((to - from) * channels)).coerceIn(-32768f, 32767f).toInt().toShort()
    }
}

/** A decoder output format in words, for the log. */
internal fun pcmWords(f: MediaFormat): String {
    val encoding = when (f.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)) {
        AudioFormat.ENCODING_PCM_FLOAT -> "float"
        AudioFormat.ENCODING_PCM_16BIT -> "16-bit"
        else -> "encoding ${f.getInteger(MediaFormat.KEY_PCM_ENCODING)}"
    }
    return "${f.getInteger(MediaFormat.KEY_SAMPLE_RATE, 0)} Hz, ${f.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 0)} ch, $encoding"
}

/** SILK wideband in an Opus decoder: an OpusHead for one channel at 16 kHz, no pre-skip, the usual pre-roll. */
internal fun opusDecoder(): MediaCodec {
    val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
        .put("OpusHead".toByteArray()).put(1).put(1).putShort(0).putInt(16_000).putShort(0).put(0)
    head.flip()
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48_000, 1).apply {
        setByteBuffer("csd-0", head)
        setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0).apply { flip() })
        setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(80_000_000).apply { flip() })
        setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
    }
    return MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply {
        configure(format, null, null, 0)
        start()
    }
}

/** [opusDecoder] as the packet decoder the microphone's stream and the wake word's recordings go through. */
internal class MediaOpusDecoder : OpusDecoder {
    private val codec = opusDecoder()
    private val info = MediaCodec.BufferInfo()

    override fun decode(packet: ByteArray, ptsUs: Long, onDropped: () -> Unit): List<ShortArray> = codec.decode16k(packet, ptsUs, info, onDropped)

    override fun drain(ptsUs: Long, onPcm: (ShortArray) -> Unit) {
        val i = codec.dequeueInputBuffer(2_000)
        if (i >= 0) codec.queueInputBuffer(i, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        while (true) {
            val o = codec.dequeueOutputBuffer(info, 1_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (o < 0) break
            codec.pcm16k(o, info)?.let(onPcm)
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
    }

    override fun format(): String = pcmWords(codec.outputFormat)

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
    }
}
