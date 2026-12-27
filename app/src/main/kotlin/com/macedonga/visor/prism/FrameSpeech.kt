// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.FrameAudio
import com.macedonga.visor.core.assistant.FrameRecognizer
import com.macedonga.visor.core.assistant.OpusPacket
import com.macedonga.visor.core.assistant.SpeechOut
import com.macedonga.visor.core.assistant.SpeechPcm
import com.macedonga.visor.core.assistant.Voice
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The wake model lives on the frames. These English weights only transcribe a question the frames
 * have already opened, if they stream Opus instead of a finished transcript. No Android audio input.
 */
internal class FrameEnglish(
    private val assets: AssetManager?, private val root: String = "voice",
) : FrameRecognizer {
    private val serial = Mutex()
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: OnlineRecognizer? = null
    private var revision = 0L

    private fun load(): OnlineRecognizer =
        engine ?: OnlineRecognizer(assets, OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "$root/english/encoder.onnx",
                    decoder = "$root/english/decoder.onnx",
                    joiner = "$root/english/joiner.onnx",
                ),
                tokens = "$root/english/tokens.txt", numThreads = 2, provider = "cpu",
            ), enableEndpoint = false, decodingMethod = "greedy_search",
        )).also { engine = it }

    // Only memory is held while idle. There is no recorder or inference loop between turns.
    private fun scheduleRelease() {
        val token = ++revision
        cleanup.launch {
            delay(180_000)
            serial.withLock { if (token == revision) { engine?.release(); engine = null } }
        }
    }

    override fun prepare() {
        cleanup.launch {
            try {
                serial.withLock { load(); scheduleRelease() }
            } catch (_: LinkageError) {
                // A real attempt reports unavailability to GlassesEars. The glasses can also send words.
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Retry at the first voiced phrase.
            }
        }
    }

    private suspend fun decode(samples: FloatArray): String = serial.withLock {
        val model = load()
        val stream = model.createStream("")
        try {
            // Supply the final inference chunk in memory, instead of waiting for another 1.8 s of silence.
            val padded = FloatArray(2500 + samples.size + 28800)
            samples.copyInto(padded, 2500)
            stream.acceptWaveform(padded, RATE)
            stream.inputFinished()
            while (model.isReady(stream)) {
                currentCoroutineContext().ensureActive()
                model.decode(stream)
            }
            model.getResult(stream).text.trim()
        } finally {
            stream.release()
            scheduleRelease()
        }
    }

    override suspend fun transcribe(frames: Flow<FrameAudio>, words: (String, Long, Long) -> Unit) {
        var vad: Vad? = null
        val window = FloatArray(512)
        var filled = 0
        var base = 0L
        suspend fun accept(v: Vad) {
            v.acceptWaveform(window)
            filled = 0
            while (!v.empty()) {
                val speech = v.front()
                v.pop()
                val text = decode(speech.samples)
                currentCoroutineContext().ensureActive()
                val start = base + speech.start * 1000L / RATE
                if (text.isNotBlank()) words(text, start, start + speech.samples.size * 1000L / RATE)
            }
        }
        try {
            frames.collect { chunk ->
                val v = vad ?: Vad(assets, VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = "$root/silero_vad.onnx", threshold = .47f, minSilenceDuration = .384f,
                        minSpeechDuration = .13f, windowSize = 512, maxSpeechDuration = 17f,
                    ), sampleRate = RATE, numThreads = 1,
                )).also { vad = it; base = chunk.atMs }
                for (sample in chunk.samples) {
                    window[filled++] = sample / 32768f
                    if (filled == window.size) accept(v)
                }
            }
            vad?.let { v ->
                // Seal the last word when a button or a short utterance closes the stream immediately.
                window.fill(0f, filled)
                accept(v)
                window.fill(0f)
                repeat(18) { accept(v) }
            }
        } finally {
            vad?.release()
        }
    }

    private companion object { const val RATE = 16_000 }
}

/**
 * Synthesis produces packets, never an Android playback stream. The caller can send them only
 * through that particular interaction's authenticated s0 link. Language packs still use file TTS.
 */
internal class FrameVoice(
    private val context: Context,
    private val store: AssistantConfigStore,
    private val opus: SpeechOut = Voice(context),
) : SpeechOut by opus {
    private val warming = CoroutineScope(Dispatchers.Default + SupervisorJob())

    override fun prepareTurn(locale: Locale) {
        if (locale.language !in listOf("en", "")) return
        warming.launch {
            try {
                SpeechPool.open(context.assets) {}
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // speak() reports the outcome of the actual request.
            } catch (_: LinkageError) {
                // No Android playback is started as a fallback.
            }
        }
    }

    override suspend fun speak(text: String, locale: Locale): List<OpusPacket> {
        if (locale.language !in listOf("en", "")) return opus.speak(text, locale)
        val style = VoiceStyle.read(context, store.config.value.provider)
        val packets = ArrayList<OpusPacket>()
        try {
            SpeechPool.open(context.assets) { engine ->
                for (line in spokenParts(text)) {
                    currentCoroutineContext().ensureActive()
                    val clip = SpeechPool.render(engine, line, style)
                    packets += opus.encode(SpeechPcm(clip.samples, clip.rate))
                }
            }
            check(packets.isNotEmpty()) { "No voice audio" }
            return packets
        } catch (e: CancellationException) {
            throw e
        } catch (_: LinkageError) {
            // The system engine writes a temporary WAV only. Never call Android's speak/play APIs.
            return opus.speak(text, locale)
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            return opus.speak(text, locale)
        }
    }
}
