// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class PrismSpeechTest {
    @Test fun boundedReadableInputAndSafePace() {
        assertEquals(listOf("Read this page today."), spokenParts("Read [this page](https://example.org) today."))
        assertEquals(listOf("I'm here!"), spokenParts("I’m here!  👋"))
        assertTrue(spokenParts("!!  —  ").isEmpty())
        val parts = spokenParts("Try this sentence. ".repeat(100) + "a".repeat(970))
        assertTrue(parts.all { it.isNotEmpty() && it.length <= 156 })
        assertEquals(VoiceStyle(pace = 80).speed, VoiceStyle(pace = -3).speed, 0f)
        assertEquals(VoiceStyle(pace = 125).speed, VoiceStyle(pace = 900).speed, 0f)
    }

    @Test fun speaksTheCurrencyAndProviderNamesWithoutChangingDecimalsAndLinks() {
        assertEquals(listOf("You're using Chat G P T."), spokenParts("You’re using ChatGPT."))
        assertEquals(listOf("Meta A I or Open A I A P I?"), spokenParts("Meta AI or OpenAI API?"))
        assertEquals(listOf("It costs 51 pounds and 70 pence today."), spokenParts("It costs £51.70 today."))
        assertEquals(listOf("1 penny, 1 pound, 9 euros and 50 cents, or 1000 dollars and 1 cent."),
            spokenParts("£0.01, £1, €9.5, or $1,000.01."))
        assertEquals(listOf("€1.001 £50m"), spokenParts("€1.001 £50m"))
        assertEquals(listOf("14 degrees Celsius in the U K"), spokenParts("14°C in the UK"))
    }

    /** Exercise the packaged assets and the same Kotlin processing as the app on the matching desktop JNI. */
    @Test fun speakEveryIncludedVoice() {
        val root = System.getProperty("prism.speech.assets")
        assumeTrue(!root.isNullOrBlank())
        System.load(File(System.getProperty("prism.voice.lib"), "onnxruntime.dll").absolutePath)
        val before = System.nanoTime()
        val dir = File("build/voice-samples").apply { mkdirs() }
        PrismSpeech(null, requireNotNull(root)).use { model ->
            println("Prism voice initialisation " + (System.nanoTime() - before) / 1_000_000 + " ms")
            for (voice in PrismVoice.entries) {
                val start = System.nanoTime()
                val result = model.render(voice.preview, VoiceStyle(voice))
                println("Prism voice " + voice.title + " rendered " + result.durationMs + " ms in " +
                    (System.nanoTime() - start) / 1_000_000 + " ms")
                assertEquals(44100, result.rate)
                assertTrue(result.durationMs in 1400L..9500L)
                assertTrue(result.samples.count { abs(it.toInt()) > 1500 } > 2000)
                assertTrue(result.samples.maxOf { abs(it.toInt()) } <= 25_500)
                val bytes = result.samples.size * 2
                val wav = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
                    put("RIFF".toByteArray()); putInt(36 + bytes); put("WAVEfmt ".toByteArray())
                    putInt(16); putShort(1); putShort(1); putInt(result.rate); putInt(result.rate * 2)
                    putShort(2); putShort(16); put("data".toByteArray()); putInt(bytes)
                    asShortBuffer().put(result.samples)
                }
                File(dir, "Prism-" + voice.title + ".wav").writeBytes(wav.array())
            }
        }
    }
}
