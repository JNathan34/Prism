// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.content.res.AssetManager
import androidx.core.content.edit
import com.macedonga.visor.core.assistant.Provider
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Names for the included voice styles. The number is stable across app upgrades. */
internal enum class PrismVoice(val sid: Int, val title: String, val description: String) {
    IRIS(4, "Iris", "British · Warm"),
    JASPER(9, "Jasper", "British · Calm"),
    JUNE(0, "June", "American · Bright"),
    HAZEL(1, "Hazel", "American · Relaxed"),
    ELLIS(5, "Ellis", "American · Deep"),
    MAX(7, "Max", "American · Upbeat");

    val preview get() = "Hi, I’m " + title + ". I’m ready when you are. What shall we do today?"
}

internal data class VoiceStyle(val voice: PrismVoice = PrismVoice.IRIS, val pace: Int = 100) {
    val speed get() = 1.06f * pace.coerceIn(80, 125) / 100f

    fun save(context: Context, provider: Provider? = null) {
        val tag = suffix(provider)
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit {
            putInt("voice" + tag, voice.sid)
            putInt("pace" + tag, pace.coerceIn(80, 125))
        }
    }

    companion object {
        private const val PREFERENCES = "prism_sound"
        private fun suffix(provider: Provider?) = provider?.let { "_" + it.name } ?: ""

        fun separate(context: Context, provider: Provider) =
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).contains("voice" + suffix(provider))

        fun useDefault(context: Context, provider: Provider) {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit {
                remove("voice" + suffix(provider))
                remove("pace" + suffix(provider))
            }
        }

        fun read(context: Context, provider: Provider? = null): VoiceStyle {
            val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            val tag = suffix(provider?.takeIf { separate(context, it) })
            val sid = prefs.getInt("voice" + tag, PrismVoice.IRIS.sid)
            return VoiceStyle(PrismVoice.entries.firstOrNull { it.sid == sid } ?: PrismVoice.IRIS,
                prefs.getInt("pace" + tag, 100).coerceIn(80, 125))
        }
    }
}

internal data class VoiceClip(val samples: ShortArray, val rate: Int) {
    val durationMs get() = samples.size * 1000L / rate
}

private val money = Regex("""(?<![\p{L}\p{N}])([£€$])(\d{1,3}(?:,\d{3})+|\d{1,9})(?:\.(\d{1,2}))?(?![\p{L}\p{N}]|[,.]\d)""")
private val brands = Regex("""\b(?:ChatGPT|OpenAI|API|AI|GPT|USB|URL|SMS|UK|USA)\b""")

/** Normalise only the spoken version. Keep the assistant's original spelling in chat and drafts. */
private fun spokenEnglish(text: String): String = text
    .replace(money) { match ->
        val (symbol, units, fraction) = match.destructured
        val amount = units.replace(",", "").toLongOrNull() ?: return@replace match.value
        val minor = fraction.padEnd(2, '0').toIntOrNull() ?: return@replace match.value
        val currency = when (symbol) {
            "£" -> "pound"
            "€" -> "euro"
            else -> "dollar"
        }
        val subunit = if (symbol == "£") (if (minor == 1) "penny" else "pence")
            else if (minor == 1) "cent" else "cents"
        buildList {
            if (amount > 0 || minor == 0) add("$amount $currency" + if (amount == 1L) "" else "s")
            if (minor > 0) add("$minor $subunit")
        }.joinToString(" and ")
    }
    .replace(brands) { match ->
        when (match.value) {
            "ChatGPT" -> "Chat G P T"
            "OpenAI" -> "Open A I"
            else -> match.value.toList().joinToString(" ")
        }
    }
    .replace("°C", " degrees Celsius")
    .replace("°F", " degrees Fahrenheit")

/** Keep the neural model's input bounded, even for long links or unpunctuated responses. */
internal fun spokenParts(text: String): List<String> {
    var left = text
        .replace(Regex("""\[([^\]]{1,150})]\(https?://\S+?\)"""), "$1")
        .replace(Regex("""https?://\S+"""), "a link")
        .let(::spokenEnglish)
        .replace(Regex("""[^\p{L}\p{N}\p{P}\p{Sc}+%=°\s]"""), " ")
        .replace('’', '\'').replace('“', '"').replace('”', '"')
        .replace(Regex("""\s+"""), " ").trim()
    val pieces = mutableListOf<String>()
    while (left.isNotBlank()) {
        val end = if (left.length <= 156) left.length
        else left.lastIndexOf(' ', 156).takeIf { it > 40 } ?: if (left[155].isHighSurrogate()) 155 else 156
        val piece = left.take(end).trim()
        if (piece.any { it.isLetterOrDigit() }) pieces += piece
        left = left.drop(end).trimStart()
    }
    return pieces
}

/** One engine is shared between speech and previews. All calls, including release, are serialized. */
internal class PrismSpeech(assets: AssetManager?, root: String = "speech") : AutoCloseable {
    private val tts = OfflineTts(assets, OfflineTtsConfig(
        model = OfflineTtsModelConfig(supertonic = OfflineTtsSupertonicModelConfig(
            durationPredictor = "$root/duration_predictor.int8.onnx",
            textEncoder = "$root/text_encoder.int8.onnx",
            vectorEstimator = "$root/vector_estimator.int8.onnx",
            vocoder = "$root/vocoder.int8.onnx",
            ttsJson = "$root/tts.json",
            unicodeIndexer = "$root/unicode_indexer.bin",
            voiceStyle = "$root/voice.bin",
        ), numThreads = 3, provider = "cpu"),
        maxNumSentences = 1, silenceScale = 0.25f,
    ))

    fun render(phrase: String, style: VoiceStyle): VoiceClip {
        require(phrase.length in 1..156)
        val out = tts.generateWithConfig(phrase, GenerationConfig(sid = style.voice.sid,
            speed = style.speed, numSteps = 4, extra = mapOf("lang" to "en")))
        val samples = out.samples
        val rate = out.sampleRate
        check(rate in 16000..48000 && samples.size in 1..(rate * 30))
        // Remove excessive leading silence. Leave a short natural breath at each sentence boundary.
        val first = samples.indexOfFirst { abs(it) > 0.009f }
        val last = samples.indexOfLast { abs(it) > 0.009f }
        check(first >= 0 && last >= first)
        val start = (first - rate * 45 / 1000).coerceAtLeast(0)
        val end = (last + rate * 110 / 1000).coerceAtMost(samples.size)
        // Different voices and sentences produce different levels. Keep each clip below full
        // scale and limit gain on quiet speech without touching the user's Android volume.
        var peak = 0f
        for (i in start until end) peak = maxOf(peak, abs(samples[i]))
        val gain = (.74f / peak).coerceIn(.5f, 1.85f)
        return VoiceClip(ShortArray(end - start) {
            ((samples[start + it] * gain).coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
        }, rate)
    }

    override fun close() = tts.release()
}

/** Never wait for inference on the main thread. Unload after the last session or preview. */
internal object SpeechPool {
    private val gate = Mutex()
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var model: PrismSpeech? = null
    private var clients = 0
    private var revision = 0L

    suspend fun open(assets: AssetManager, block: suspend (PrismSpeech) -> Unit) {
        var held = false
        try {
            val engine = withContext(Dispatchers.Default) {
                gate.withLock {
                    val ready = model ?: PrismSpeech(assets).also { model = it }
                    revision++
                    clients++
                    held = true
                    ready
                }
            }
            block(engine)
        } finally {
            if (held) cleanup.launch {
                val stamp = gate.withLock { clients--; revision }
                delay(25_000)
                gate.withLock {
                    if (clients == 0 && revision == stamp) {
                        model?.close()
                        model = null
                    }
                }
            }
        }
    }

    suspend fun render(model: PrismSpeech, text: String, style: VoiceStyle) = withContext(Dispatchers.Default) {
        gate.withLock { model.render(text, style) }
    }
}
