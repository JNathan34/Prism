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
    private val clear = Regex("""^(?:(?:hey|he|a)[,\s]+meta|ameta)""" + BOUNDARY, RegexOption.IGNORE_CASE)
    private val similar = Regex(
        """^(?:pay meta|(?:hey|he|a|they)[,\s]+(?:met a|metal|matter|met her)|a(?:merita|merta|mena?|mer(?: to)?))""" + BOUNDARY,
        RegexOption.IGNORE_CASE,
    )
    private val request = Regex(
        """^(?:what|when|where|who|why|which|how|can|could|would|will|should|is|are|do|does|did|tell|explain|give|find|help|show|switch|change|stop|end|cancel|send|reply|replied|message|text|wh?ats?app)\b""",
        RegexOption.IGNORE_CASE,
    )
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
        if (!meter.containsMatchIn(text)) return afterWake(text)
        // Change the leading silence for a second decode. Only a clear “Meta” can override “meter”.
        val other = repeat().trim()
        return if (clear.containsMatchIn(other)) afterWake(other) else null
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
        setOf("stop listening", "end session", "end the session", "stop hands free", "stop hands-free")
}

/**
 * The only idle decoder is the small English keyword spotter. After a hit we run speech detection on
 * a short RAM pre-roll to preserve single-breath commands. Raw audio and pre-wake words never leave
 * this object. The input, rearming and release all belong to one worker. No microphone or network APIs.
 */
internal class WakeEngine(
    private val assets: AssetManager?, private val root: String = "voice", keywords: String = root + "/keywords.txt",
) : AutoCloseable {
    private enum class Stage { OFF, ARMED, FIRST, ASK, LOCAL }
    private var stage = Stage.OFF
    private var elapsed = 0
    private var quiet = 0
    private var used = 0
    private var head = 0
    private var windowSize = 0
    private val window = FloatArray(512)
    private val ring = FloatArray(RATE * 2)
    private val frame = FloatArray(320)
    private val features = FeatureConfig(sampleRate = RATE, featureDim = 80)
    private var keywordStream: OnlineStream? = null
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
                maxActivePaths = 4, keywordsScore = 2.3f, keywordsThreshold = .08f, numTrailingBlanks = 1,
            ))
            vad = Vad(assets, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(
                model = root + "/silero_vad.onnx", threshold = .47f, minSilenceDuration = .46f,
                minSpeechDuration = .13f, windowSize = 512, maxSpeechDuration = 17f,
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
        keywordStream?.release()
        keywordStream = null
        if (this::vad.isInitialized) {
            vad.clear()
            vad.reset()
        }
        used = 0
        head = 0
        elapsed = 0
        quiet = 0
        windowSize = 0
        window.fill(0f)
        frame.fill(0f)
        ring.fill(0f)
    }

    fun arm(localReply: Boolean = false) {
        check(!closed)
        pause()
        stage = if (localReply) Stage.LOCAL else Stage.ARMED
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
            val onset = pcm.indexOfFirst { it > QUIET_PEAK || it < -QUIET_PEAK }
            if (onset < 0) {
                if (keywordStream == null) return null
                quiet += pcm.size
                if (quiet >= RATE) {
                    keywordStream?.release()
                    keywordStream = null
                    return null
                }
            } else quiet = 0
            val stream = keywordStream
            if (stream == null) {
                // Keep the natural start of a fresh connection. After a quiet stretch, align
                // both decoders to the onset instead of the time the glasses connected.
                val idle = used >= RATE
                val tail = pcm.size - onset
                // Rewind to a full 10 ms feature frame. A few noisy samples at the start of
                // a Bluetooth packet should not shift every keyword feature that follows.
                val lead = FloatArray(if (idle) minOf(used, LEAD + tail + onset % HOP) else used)
                if (idle) used = minOf(used, SPEECH_LEAD + tail)
                val start = (head + ring.size - lead.size) % ring.size
                val first = minOf(lead.size, ring.size - start)
                ring.copyInto(lead, 0, start, start + first)
                if (first < lead.size) ring.copyInto(lead, first, 0, lead.size - first)
                keywordStream = spotter.createStream("")
                checkNotNull(keywordStream).acceptWaveform(lead, RATE)
            } else stream.acceptWaveform(block, RATE)
            val active = checkNotNull(keywordStream)
            while (spotter.isReady(active)) {
                spotter.decode(active)
                if (spotter.getResult(active).keyword.isBlank()) continue
                active.release()
                keywordStream = null
                stage = Stage.FIRST
                var at = (head + ring.size - used) % ring.size
                repeat(used) {
                    accept(ring[at])
                    if (++at == ring.size) at = 0
                }
                ring.fill(0f)
                return WakeEvent.Detected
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
            val text = transcribe(segment.samples)
            if (text.isBlank()) continue
            val words = if (stage == Stage.FIRST) {
                val question = WakeWords.verifyHomophone(text) { transcribe(segment.samples, 800) }
                if (question == null) {
                    pause()
                    return WakeEvent.Expired
                }
                question
            } else text
            if (words.isBlank()) {
                stage = Stage.ASK
                elapsed = 0
                return WakeEvent.Prompt
            }
            val checked = if (stage == Stage.LOCAL) words else WakeWords.recoverDraft(words) {
                val retry = transcribe(segment.samples, 800)
                if (stage == Stage.FIRST) WakeWords.afterWake(retry) else retry
            }
            val result = WakeEvent.Question(checked, localOnly = stage == Stage.LOCAL)
            pause()
            return result
        }
        val wait = if (stage == Stage.LOCAL) 12 else 7
        if (elapsed > RATE * 19 || (elapsed > RATE * wait && !vad.isSpeechDetected())) {
            pause()
            return WakeEvent.Expired
        }
        return null
    }

    private fun accept(sample: Float) {
        window[windowSize++] = sample
        if (windowSize == window.size) {
            vad.acceptWaveform(window)
            windowSize = 0
        }
    }

    private fun transcribe(samples: FloatArray, lead: Int = 2500): String {
        val stream = recognizer.createStream("")
        try {
            // Kroko needs a complete final decoding chunk. Pad in memory, never wait on the user.
            val audio = FloatArray(lead + samples.size + 28800)
            samples.copyInto(audio, lead)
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
        const val HOP = RATE / 100
        const val QUIET_PEAK = 160 // Under -46 dBFS. Samples still stay in the local ring.
        const val LEAD = 6400 // 400 ms of past audio. No delay is added to the user's speech.
        const val SPEECH_LEAD = 8320 // Give the speech detector another 120 ms of context.
    }
}
