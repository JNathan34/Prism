// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal typealias SpeechRenderer = suspend (String, VoiceStyle) -> VoiceClip
internal typealias SpeechProducer = suspend (suspend (SpeechRenderer) -> Unit) -> Unit

/** Synthesise the next sentence while playing this one. No pre-rendered recordings or cloud TTS. */
internal class NeuralSpeaker(
    scope: CoroutineScope,
    context: Context,
    attributes: AudioAttributes,
    outputValid: () -> Boolean,
    private val started: (String) -> Unit,
    private val done: (String) -> Unit,
    private val failed: (String) -> Unit,
    playback: MediaPlayback? = null,
    private val output: ClipOutput = ClipPlayer(attributes, outputValid, playback),
    private val producer: SpeechProducer = { work ->
        SpeechPool.open(context.assets) { engine -> work { text, style -> SpeechPool.render(engine, text, style) } }
    },
) : AutoCloseable {
    private data class Request(val epoch: Long, val id: String, val text: String, val style: VoiceStyle)
    private data class Part(val request: Request, val clip: VoiceClip?, val last: Boolean)
    private val epoch = AtomicLong()
    private val requests = Channel<Request>(512)
    private val audio = Channel<Part>(1)

    private val worker = scope.launch(Dispatchers.IO) {
        try {
            coroutineScope {
                launch {
                    producer { render ->
                        for (request in requests) {
                            if (request.epoch != epoch.get()) continue
                            val pieces = spokenParts(request.text)
                            if (pieces.isEmpty()) audio.send(Part(request, null, true))
                            for ((position, phrase) in pieces.withIndex()) {
                                if (request.epoch != epoch.get()) break
                                val clip = render(phrase, request.style)
                                if (request.epoch == epoch.get()) audio.send(Part(request, clip, position == pieces.lastIndex))
                            }
                        }
                    }
                    audio.close()
                }
                var carry: Part? = null
                while (isActive) {
                    val head = carry ?: audio.receiveCatching().getOrNull() ?: break
                    carry = null
                    val generation = head.request.epoch
                    fun current() = isActive && generation == epoch.get()
                    if (!current()) continue
                    val first = head.clip
                    if (first == null) {
                        if (head.last) done(head.request.id)
                        continue
                    }
                    fun segment(part: Part) = SpeechSegment(requireNotNull(part.clip),
                        start = { if (current()) started(part.request.id) },
                        finish = { if (part.last && current()) done(part.request.id) })
                    try {
                        // Only pull audio already rendered for this turn. Never hold focus
                        // waiting for the network, or consume a new turn after Interrupt.
                        output.playSeries(segment(head), ::current) {
                            if (carry != null || !current()) return@playSeries null
                            val following = audio.tryReceive().getOrNull()
                            if (following == null) null
                            else if (following.request.epoch != generation || following.clip?.rate != first.rate) {
                                carry = following
                                null
                            } else segment(following)
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (issue: Exception) {
                        if (current()) throw (issue as? PlaybackIssue ?: PlaybackIssue(MEDIA_RETRY))
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (problem: PlaybackIssue) {
            if (isActive) failed(problem.explanation)
        } catch (_: Exception) {
            if (isActive) failed("The selected offline voice couldn’t speak. Try a preview in Voice and speed.")
        } catch (_: LinkageError) {
            if (isActive) failed("The offline voices didn’t load. Check the installed Prism update.")
        } finally {
            requests.cancel()
            audio.cancel()
            output.silence()
        }
    }

    fun speak(id: String, text: String, style: VoiceStyle): Boolean =
        worker.isActive && requests.trySend(Request(epoch.get(), id, text, style)).isSuccess

    fun stop() {
        epoch.incrementAndGet()
        output.silence()
    }

    override fun close() {
        stop()
        worker.cancel()
        requests.cancel()
        audio.cancel()
    }
}

internal class SpeechSegment(val clip: VoiceClip, val start: () -> Unit, val finish: () -> Unit)

internal interface ClipOutput {
    suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit)
    fun silence()
    suspend fun playSeries(first: SpeechSegment, current: () -> Boolean, next: () -> SpeechSegment?) {
        var segment = first
        while (current()) {
            play(segment.clip, current, segment.start)
            if (current()) segment.finish()
            if (!current()) break
            segment = next() ?: break
        }
    }
}

/**
 * Keep one track and one transient focus grant across adjacent speech. Write the next
 * sentence while the end of the previous one is buffered. Complete segments in audible
 * order, and release as soon as the buffer drains if there is no next sentence yet.
 */
internal suspend fun streamSpeech(
    first: SpeechSegment, lead: Int, current: () -> Boolean, next: () -> SpeechSegment?,
    position: () -> Int, write: (ShortArray, Int, Int) -> Int,
) {
    val rate = first.clip.rate
    var piece: SpeechSegment? = first
    var sent = lead
    var offset = 0
    var played = 0
    var firstWrite = true
    val boundaries = ArrayDeque<Pair<Int, () -> Unit>>()
    var lastProgress = System.nanoTime()
    while (current()) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val head = position()
        if (head > played) {
            played = head
            lastProgress = System.nanoTime()
        }
        while (boundaries.isNotEmpty() && played >= boundaries.first().first && current())
            boundaries.removeFirst().second()
        if (!current()) return
        if (piece == null) {
            piece = next()
            if (piece == null && played >= sent) return
        }
        if (piece != null) {
            val samples = piece.clip.samples
            check(piece.clip.rate == rate && samples.isNotEmpty())
            val count = write(samples, offset, minOf(samples.size - offset, rate / 10))
            check(count >= 0 && count <= samples.size - offset)
            if (count > 0) {
                lastProgress = System.nanoTime()
                if (offset == 0) {
                    if (firstWrite || played >= sent) piece.start() else boundaries.addLast(sent to piece.start)
                    firstWrite = false
                }
                offset += count
                sent += count
                if (offset == samples.size) {
                    boundaries.addLast(sent to piece.finish)
                    piece = null
                    offset = 0
                }
                continue
            }
        }
        check(System.nanoTime() - lastProgress < 4_000_000_000L) { "Playback stalled" }
        delay(12)
    }
}

/** A cancelled reply must be silent before the service gives the Bluetooth route back to Android. */
internal class ClipPlayer(
    private val attributes: AudioAttributes,
    private val outputValid: () -> Boolean,
    private val playback: MediaPlayback? = null,
) : ClipOutput {
    private val lock = Any()
    private var active: AudioTrack? = null

    override fun silence() = synchronized(lock) {
        active?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
        }
        active = null
    }

    override suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit) =
        playSeries(SpeechSegment(clip, start) {}, current) { null }

    override suspend fun playSeries(first: SpeechSegment, current: () -> Boolean, next: () -> SpeechSegment?) {
        if (!current()) return
        val rate = first.clip.rate
        val buffer = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(buffer > 0)
        val track = AudioTrack.Builder().setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(buffer, rate / 4)).build()
        val lease = playback?.Lease(track)
        try {
            if (!current()) return
            if (!outputValid()) throw PlaybackIssue(MEDIA_RETRY)
            val lead = lease?.start() ?: 0
            streamSpeech(first, lead, current, next, position = {
                check(outputValid() && lease?.valid() != false)
                track.playbackHeadPosition
            }) { samples, offset, amount ->
                synchronized(lock) {
                    if (!current()) return@synchronized 0
                    check(outputValid() && lease?.valid() != false)
                    val count = track.write(samples, offset, amount, AudioTrack.WRITE_NON_BLOCKING)
                    if (count > 0 && active !== track) {
                        active = track
                        if (lease == null) track.play()
                    }
                    count
                }
            }
        } finally {
            synchronized(lock) {
                if (active === track) active = null
            }
            lease?.close()
            runCatching { track.pause() }
            runCatching { track.flush() }
            track.release()
        }
    }
}
