// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

internal sealed interface WakeEvent {
    data object Detected : WakeEvent
    data object Prompt : WakeEvent
    data class Question(val words: String, val localOnly: Boolean) : WakeEvent
    data object Expired : WakeEvent
}

/** Only called after the acoustic keyword gate. Never treat an arbitrary transcript as a wake event. */
internal object WakeWords {
    private const val BOUNDARY = """(?=$|[\s,.!?…:;-]|wh?ats?app)[\s,.!?…:;-]*"""
    private val clear = Regex("""^(?:(?:hey|he|a)[,\s]+meta|ameta|heymeta)""" + BOUNDARY, RegexOption.IGNORE_CASE)
    private val similar = Regex(
        """^(?:pay meta|(?:hey|he|a|they)[,\s]+(?:met a|matter|met her)|a(?:merita|merta|mena?|mer(?: to)?))""" + BOUNDARY,
        RegexOption.IGNORE_CASE,
    )
    private val request = Regex(
        """^(?:what|when|where|who|why|which|how|can|could|would|will|should|is|are|do|does|did|tell|explain|give|find|help|show|list|switch(?:ed)?|changed?|stop(?:ped)?|end|cancel|send|reply|replied|message|text|wh?ats?app)\b""",
        RegexOption.IGNORE_CASE,
    )
    // Require corroboration before accepting alternative spellings from microphone audio.
    private val ambiguous = Regex(
        """^(?:hay[,\s]+(?:meta|metta)|(?:hey|he)[,\s]+(?:metta|meda|meada|mata|merta)|pay matter)""" + BOUNDARY,
        RegexOption.IGNORE_CASE,
    )
    private val switchHint = Regex("""^[\p{L}, ]{2,16} (?:switch(?:ed)?|change)\b""", RegexOption.IGNORE_CASE)
    private val meter = Regex("""^(?:hey|he|a)[,\s]+meter\b""", RegexOption.IGNORE_CASE)
    private val unclearSolo = Regex("""^(?:amena|amerta|pay meta)[.,!?]*$""", RegexOption.IGNORE_CASE)
    private val appName = Regex(
        """^(?:(?:send|then|write|compose)\s+(?:(?:a|the|to)\s+)?)?wh?at(?:['’]?s)?\s*(?:up|s[a-z]{1,7})\s+""",
        RegexOption.IGNORE_CASE,
    )

    fun afterWake(text: String): String? {
        val words = text.trim()
        clear.find(words)?.let { return words.substring(it.range.last + 1).trim() }
        // A near match such as “they met a ...” is also common in ordinary speech. Never open a
        // free-form follow-up or forward a sentence fragment from one of these matches.
        val match = similar.find(words) ?: return null
        return words.substring(match.range.last + 1).trim().takeIf { request.containsMatchIn(it) }
    }

    fun verifyHomophone(text: String, repeat: () -> String): String? {
        if (unclearSolo.matches(text)) {
            val again = repeat().trim()
            return if (clear.matches(again)) "" else null
        }
        afterWake(text)?.let { return it }
        // No general retry for arbitrary speech. A second decode must hear a clear wake for a
        // general question. Never promote an uncertain follow-up or confirmation into a command.
        val meterSound = meter.containsMatchIn(text)
        val possible = ambiguous.containsMatchIn(text)
        val switchOnly = switchHint.containsMatchIn(text)
        if (!meterSound && !possible && !switchOnly) return null
        val other = repeat().trim()
        if (!clear.containsMatchIn(other)) {
            // Two near spellings can only lead to a recognised local query or a switch proposal.
            // Neither a general question nor a confirmation can pass through this branch.
            val a = ambiguous.find(text) ?: return null
            val b = ambiguous.find(other) ?: return null
            val first = text.substring(a.range.last + 1).trim()
            val second = other.substring(b.range.last + 1).trim()
            return first.takeIf { VoiceSwitch.sameLocalRequest(it, second) }
        }
        val words = afterWake(other) ?: return null
        return words.takeIf {
            when {
                meterSound -> true
                possible -> request.containsMatchIn(it)
                else -> it.startsWith("switch", true) || it.startsWith("change ", true)
            }
        }
    }

    /** Retry an uncertain app name, never a confirmation, a recipient or a message body. */
    fun recoverDraft(original: String, retry: () -> String?): String {
        if (!appName.containsMatchIn(original) || MessageIntent.parse(original) != MessageIntent.Help) return original
        val repaired = original.replaceFirst(appName, "WhatsApp ")
        val first = MessageIntent.parse(repaired) as? MessageIntent.Draft ?: return original
        if (first.who.isBlank() || first.text.isBlank()) return original
        val candidate = retry() ?: return original
        val draft = MessageIntent.parse(candidate) as? MessageIntent.Draft ?: return original
        fun spoken(text: String) = text.trimEnd('.', '?', '!').lowercase()
        return if (first.who.equals(draft.who, ignoreCase = true) && spoken(first.text) == spoken(draft.text))
            repaired else original
    }

    fun stop(words: String) = words.trim().lowercase().trimEnd('.', '!', '?') in
        setOf("stop listening", "stopped listening", "end session", "end the session", "stop hands free", "stop hands-free")
}

/**
 * The only idle decoder is the small English keyword spotter. After a hit we run speech detection on
 * a short RAM pre-roll to preserve single-breath commands. Raw audio and pre-wake words never leave
 * this object. The input, rearming and release all belong to one worker. No microphone or network APIs.
 */
internal class WakeEngine(
    private val assets: AssetManager?, private val root: String = "voice", keywords: String = root + "/keywords.txt",
    private val name: WakeName = WakeName.META, pieces: String = root + "/name-pieces.tsv",
) : AutoCloseable {
    private enum class Stage { OFF, ARMED, FIRST, ASK, LOCAL, TALK }
    private var stage = Stage.OFF
    private var elapsed = 0
    private var quiet = 0
    private var noiseSamples = 0
    private var quietest = Int.MAX_VALUE
    private var previousPeak = 0
    private var threshold = QUIET_PEAK
    private var used = 0
    private var head = 0
    private var windowSize = 0
    private val window = FloatArray(512)
    private val ring = FloatArray(RATE * 2)
    private val frame = FloatArray(320)
    // VAD can trim the breathy H from "Hey". Retain only the start of a detected
    // wake for the word check. The rest of a long utterance still streams normally.
    private val opening = FloatArray(if (name.meta) 0 else RATE * 3)
    private val extraKeywords = if (name.meta) "" else name.keywords(
        assets?.open(pieces) ?: java.io.File(pieces).inputStream())
    private val features = FeatureConfig(sampleRate = RATE, featureDim = 80)
    private var keywordStream: OnlineStream? = null
    private var shiftedStream: OnlineStream? = null
    private var keywordSamples = 0
    // Only used after wake detection or in a conversation started by the user. Keep one second
    // of recent VAD input so we can decode earlier blocks while the person is still speaking.
    private val recent = FloatArray(32 * window.size)
    private val piece = FloatArray(4 * window.size)
    private var received = 0
    private var speaking = false
    private var predictedStart = -1
    private var decoded = 0
    private var partial: OnlineStream? = null
    // Partial construction must release any models already created if a later one fails.
    @Suppress("UNNECESSARY_LATEINIT") private lateinit var spotter: KeywordSpotter
    @Suppress("UNNECESSARY_LATEINIT") private lateinit var recognizer: OnlineRecognizer
    @Suppress("UNNECESSARY_LATEINIT") private lateinit var vad: Vad
    private var closed = false

    private fun model(folder: String) = OnlineModelConfig(
        transducer = OnlineTransducerModelConfig(
            encoder = root + "/" + folder + "/encoder.onnx",
            decoder = root + "/" + folder + "/decoder.onnx",
            joiner = root + "/" + folder + "/joiner.onnx",
        ), tokens = root + "/" + folder + "/tokens.txt", numThreads = 1, provider = "cpu",
    )

    init {
        try {
            spotter = KeywordSpotter(assets, KeywordSpotterConfig(
                featConfig = features, modelConfig = model("wake"), keywordsFile = keywords,
                maxActivePaths = if (name === WakeName.JARVIS) 8 else 4,
                keywordsScore = if (name.meta) 2.3f else 3f,
                keywordsThreshold = if (name.meta) .08f else .065f, numTrailingBlanks = 1,
            ))
            vad = Vad(assets, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(
                model = root + "/silero_vad.onnx", threshold = .47f, minSilenceDuration = .384f,
                minSpeechDuration = MIN_SPEECH.toFloat() / RATE, windowSize = 512, maxSpeechDuration = 17f,
            ), sampleRate = RATE, numThreads = 1))
            recognizer = OnlineRecognizer(assets, OnlineRecognizerConfig(
                featConfig = features, modelConfig = model("english"), enableEndpoint = false,
                decodingMethod = "greedy_search",
            ))
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    fun pause() {
        stage = Stage.OFF
        releaseKeywords()
        if (this::vad.isInitialized) {
            vad.clear()
            vad.reset()
        }
        used = 0
        head = 0
        elapsed = 0
        quiet = 0
        noiseSamples = 0
        quietest = Int.MAX_VALUE
        previousPeak = 0
        threshold = QUIET_PEAK
        windowSize = 0
        partial?.release()
        partial = null
        speaking = false
        received = 0
        predictedStart = -1
        decoded = 0
        recent.fill(0f)
        piece.fill(0f)
        window.fill(0f)
        frame.fill(0f)
        ring.fill(0f)
        opening.fill(0f)
    }

    /** TALK is available only in a manual English conversation the user just started. */
    fun arm(localReply: Boolean = false, handsFree: Boolean = true) {
        check(!closed)
        pause()
        stage = when {
            localReply -> Stage.LOCAL
            handsFree -> Stage.ARMED
            else -> Stage.TALK
        }
    }

    /**
     * A microphone can have continuous hiss above the quiet threshold. Adapt only to a full
     * second of sustained sound. A single loud frame or a brief voice cannot raise the gate.
     * Retain the lead-in in the ring even when the keyword decoder is asleep.
     */
    private fun speechOnset(pcm: ShortArray): Int {
        var peak = 0
        for (sample in pcm) peak = maxOf(peak, kotlin.math.abs(sample.toInt()))
        val limit = threshold
        // A missing 20 ms recording block can arrive as zeros. Measure adjacent frames
        // together so one dropout cannot make a noisy room look completely silent.
        quietest = minOf(quietest, maxOf(previousPeak, peak))
        previousPeak = peak
        noiseSamples += pcm.size
        if (noiseSamples >= RATE) {
            threshold = (quietest * 3 / 2).coerceIn(QUIET_PEAK, 960)
            quietest = Int.MAX_VALUE
            noiseSamples = 0
        }
        return if (peak <= limit) -1 else pcm.indexOfFirst { it > limit || it < -limit }
    }

    private fun releaseKeywords() {
        keywordStream?.release()
        keywordStream = null
        shiftedStream?.release()
        shiftedStream = null
        keywordSamples = 0
    }

    private fun heardKeyword(stream: OnlineStream): Boolean {
        while (spotter.isReady(stream)) {
            spotter.decode(stream)
            if (name.selected(spotter.getResult(stream).keyword)) return true
        }
        return false
    }

    fun feed(pcm: ShortArray): WakeEvent? {
        if (stage == Stage.OFF) return null
        val block = if (pcm.size == frame.size) frame else FloatArray(pcm.size)
        for (i in pcm.indices) block[i] = pcm[i] / 32768f
        if (stage == Stage.ARMED) {
            for (sample in block) {
                ring[head] = sample
                if (++head == ring.size) head = 0
            }
            used = minOf(ring.size, used + block.size)
            val onset = speechOnset(pcm)
            if (onset < 0) {
                if (keywordStream == null) return null
                quiet += pcm.size
                if (quiet >= RATE) {
                    releaseKeywords()
                    return null
                }
            } else quiet = 0
            // When the background never goes quiet, renew the detector with the full rolling
            // two seconds. The overlap keeps a wake phrase spanning the boundary intact.
            val renew = keywordSamples >= RATE * 30
            if (renew) releaseKeywords()
            val stream = keywordStream
            if (stream == null) {
                // Keep the natural start of a fresh connection. After a quiet stretch, align
                // both decoders to the onset instead of the time the glasses connected.
                val idle = !renew && used >= RATE
                val noisy = idle && threshold > QUIET_PEAK
                val quietJarvis = idle && !noisy && name === WakeName.JARVIS
                val prefix = when {
                    noisy -> NOISY_LEAD
                    quietJarvis -> JARVIS_LEAD
                    else -> LEAD
                }
                val tail = pcm.size - onset
                // Rewind to a full 10 ms feature frame. A few noisy samples at the start of
                // a recording block should not shift every keyword feature that follows.
                val lead = FloatArray(if (idle) minOf(used, prefix + tail + onset % HOP) else used)
                if (idle) used = minOf(used, SPEECH_LEAD + tail)
                val start = (head + ring.size - lead.size) % ring.size
                val first = minOf(lead.size, ring.size - start)
                ring.copyInto(lead, 0, start, start + first)
                if (first < lead.size) ring.copyInto(lead, first, 0, lead.size - first)
                keywordStream = spotter.createStream(extraKeywords)
                checkNotNull(keywordStream).acceptWaveform(lead, RATE)
                keywordSamples = lead.size
                // The start of a word can split across feature blocks after a long pause.
                // Check two offsets for the opening seconds only, sharing a single model.
                // Both read existing audio. The transcript still needs a clear wake phrase.
                val shift = when {
                    noisy || renew -> NOISE_SHIFT
                    quietJarvis -> JARVIS_SHIFT
                    else -> 0
                }
                if (shift > 0 && lead.size > shift) {
                    shiftedStream = spotter.createStream(extraKeywords)
                    checkNotNull(shiftedStream).acceptWaveform(lead.copyOfRange(shift, lead.size), RATE)
                }
            } else {
                stream.acceptWaveform(block, RATE)
                shiftedStream?.acceptWaveform(block, RATE)
                keywordSamples += block.size
            }
            if (heardKeyword(checkNotNull(keywordStream)) || shiftedStream?.let(::heardKeyword) == true) {
                releaseKeywords()
                stage = Stage.FIRST
                var at = (head + ring.size - used) % ring.size
                repeat(used) {
                    accept(ring[at])
                    if (++at == ring.size) at = 0
                }
                ring.fill(0f)
                return WakeEvent.Detected
            }
            if (shiftedStream != null && keywordSamples >= RATE * 3) {
                shiftedStream?.release()
                shiftedStream = null
            }
            return null
        }
        elapsed += block.size
        for (sample in block) accept(sample)
        while (!vad.empty()) {
            val segment = vad.front()
            vad.pop()
            // Discard a previous, already completed utterance in the pre-roll.
            if (stage == Stage.FIRST && segment.start + segment.samples.size < used - RATE) continue
            val text = transcribe(segment.samples, start = segment.start)
            if (text.isBlank()) continue
            val words = if (stage == Stage.FIRST) {
                var repeated: String? = null
                val question = name.verify(text) {
                    // A short, clipped wake can merge with the first word ("Jarvis what").
                    // Try another feature boundary only after the spotter and prefix gate.
                    // Never pass an approximate reading to the camera or a provider.
                    val first = transcribe(segment.samples, RETRY_LEAD, segment.start)
                    repeated = first
                    if (name === WakeName.JARVIS && segment.samples.size < 4 * RATE &&
                        name.remove(first) == null && name.localJarvis(text, first) == null)
                        transcribe(segment.samples, LONG_LEAD, segment.start)
                    else first
                }
                if (question == null) {
                    val local = repeated?.let { name.localJarvis(text, it) }
                    pause()
                    return if (local == null) WakeEvent.Expired else WakeEvent.Question(local, localOnly = true)
                }
                question
            } else text
            if (words.isBlank()) {
                stage = Stage.ASK
                opening.fill(0f)
                elapsed = 0
                return WakeEvent.Prompt
            }
            val checked = if (stage == Stage.LOCAL) words else WakeWords.recoverDraft(words) {
                val retry = transcribe(segment.samples, RETRY_LEAD, segment.start)
                if (stage == Stage.FIRST) name.remove(retry) else retry
            }
            val result = WakeEvent.Question(checked, localOnly = stage == Stage.LOCAL)
            pause()
            return result
        }
        // Manual Talk has a separate inactivity timer. Do not cut off the first syllable when
        // the speaker starts talking near a periodic wake timeout.
        if (stage == Stage.TALK) return null
        val wait = if (stage == Stage.LOCAL) 12 else 7
        if (elapsed > RATE * 19 || (elapsed > RATE * wait && !vad.isSpeechDetected())) {
            pause()
            return WakeEvent.Expired
        }
        return null
    }

    private fun accept(sample: Float) {
        if (stage == Stage.FIRST && received + windowSize < opening.size) opening[received + windowSize] = sample
        window[windowSize++] = sample
        if (windowSize == window.size) {
            vad.acceptWaveform(window)
            windowSize = 0
            advanceSpeech()
        }
    }

    /**
     * The packaged Silero v4 detector includes the minimum speech duration and two windows
     * before the onset. Keep half a second back because VAD trims silence at the end. Predicting
     * the segment is just a latency optimisation. Only use it after the final boundaries agree.
     */
    private fun advanceSpeech() {
        window.copyInto(recent, received % recent.size)
        received += window.size
        if (!vad.isSpeechDetected()) {
            speaking = false
            return
        }
        if (!speaking) {
            speaking = true
            partial?.release()
            partial = null
            decoded = 0
            predictedStart = (received - 2 * window.size - MIN_SPEECH).coerceAtLeast(0)
        }
        val available = received - predictedStart - decoded
        if (available < RATE / 2 + piece.size) return
        val offset = (predictedStart + decoded) % recent.size
        val first = minOf(piece.size, recent.size - offset)
        recent.copyInto(piece, 0, offset, offset + first)
        if (first < piece.size) recent.copyInto(piece, first, 0, piece.size - first)
        val stream = partial ?: recognizer.createStream("").also {
            partial = it
            it.acceptWaveform(leadIn(predictedStart, ASR_LEAD), RATE)
        }
        stream.acceptWaveform(piece, RATE)
        decoded += piece.size
        while (recognizer.isReady(stream)) recognizer.decode(stream)
    }

    private fun leadIn(start: Int, lead: Int): FloatArray {
        if (stage != Stage.FIRST || name.meta || start !in 1..opening.size)
            return FloatArray(if (lead == ASR_LEAD) lead else 800)
        val first = lead == ASR_LEAD
        val real = minOf(start, 2048)
        // If the first pass clipped a soft "Hey", re-align to the sound itself. VAD can
        // put the first consonant either side of its boundary after long periods of silence.
        val pad = if (first) 240 else {
            val from = start - real
            val to = minOf(start + 2048, opening.size)
            val onset = (from until to).firstOrNull { kotlin.math.abs(opening[it]) > QUIET_PEAK / 32768f }
            if (onset == null) lead else (lead - (onset - from)).coerceAtLeast(0)
        }
        return FloatArray(pad + real).also { opening.copyInto(it, pad, start - real, start) }
    }

    private fun transcribe(samples: FloatArray, lead: Int = ASR_LEAD, start: Long = -1L): String {
        val prepared = partial?.takeIf {
            start >= 0 && start == predictedStart.toLong() && decoded <= samples.size && lead == ASR_LEAD
        }
        if (prepared != null) partial = null
        val stream = prepared ?: recognizer.createStream("")
        try {
            // Kroko needs a complete final decoding chunk. Pad in memory, never wait on the user.
            val skip = if (prepared == null) 0 else decoded
            val before = if (prepared == null) leadIn(start.toInt(), lead) else null
            val pad = before?.size ?: 0
            val audio = FloatArray(pad + samples.size - skip + 28800)
            before?.copyInto(audio)
            samples.copyInto(audio, pad, skip)
            stream.acceptWaveform(audio, RATE)
            stream.inputFinished()
            while (recognizer.isReady(stream)) recognizer.decode(stream)
            return recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        pause()
        if (this::recognizer.isInitialized) recognizer.release()
        if (this::vad.isInitialized) vad.release()
        if (this::spotter.isInitialized) spotter.release()
    }

    private companion object {
        const val RATE = 16000
        const val ASR_LEAD = 2500
        const val RETRY_LEAD = 4640 // 290 ms to the onset
        const val LONG_LEAD = 7360 // 460 ms, only for a short ambiguous Jarvis request
        const val MIN_SPEECH = 2080 // 130 ms at 16 kHz
        const val HOP = RATE / 100
        const val JARVIS_LEAD = 43 * HOP
        const val JARVIS_SHIFT = 9 * HOP
        const val NOISY_LEAD = 68 * HOP
        const val NOISE_SHIFT = 12 * HOP
        const val QUIET_PEAK = 160 // Under -46 dBFS. Samples still stay in the local ring.
        const val LEAD = 6400 // 400 ms of past audio. No delay is added to the user's speech.
        const val SPEECH_LEAD = 8320 // Give the speech detector another 120 ms of context.
    }
}
