// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import com.macedonga.visor.core.assistant.FrameAudio
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.flow

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in test of the actual Kotlin pipeline with the matching desktop JNI library. No live microphone. */
class FrameEnglishTest {
    private fun samples(file: File): ShortArray {
        val bytes = file.readBytes()
        val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        check(input.getInt(24) == 16000 && input.getShort(22).toInt() == 1 && input.getShort(34).toInt() == 16)
        var start = 12
        while (input.getInt(start) != 0x61746164) start += 8 + input.getInt(start + 4)
        val size = input.getInt(start + 4) / 2
        val signal = ShortArray(6400 + size + 17600)
        input.position(start + 8)
        input.asShortBuffer().get(signal, 6400, size)
        return signal
    }

    private fun at16k(clip: VoiceClip): ShortArray {
        val frames = (clip.samples.size * 16000L / clip.rate).toInt()
        val pcm = ShortArray(6400 + frames + 17600)
        for (index in 0 until frames) {
            val start = index * clip.rate / 16000
            val end = (index + 1) * clip.rate / 16000
            var sum = 0
            for (i in start until end) sum += clip.samples[i]
            pcm[index + 6400] = (sum / (end - start)).toShort()
        }
        return pcm
    }

    private fun engine(): FrameEnglish {
        val root = System.getProperty("prism.voice.assets")
        assumeTrue(!root.isNullOrBlank())
        System.load(File(System.getProperty("prism.voice.lib"), "onnxruntime.dll").absolutePath)
        return FrameEnglish(null, requireNotNull(root))
    }

    private suspend fun hear(model: FrameEnglish, pcm: ShortArray, step: Int = 320): List<String> {
        val words = mutableListOf<String>()
        var end = 0L
        model.transcribe(flow {
            for (offset in pcm.indices step step) {
                emit(FrameAudio(pcm.copyOfRange(offset, minOf(offset + step, pcm.size)), 9123L + offset / 16))
            }
        }) { text, from, to ->
            assertTrue("Frame timestamp: $from..$to", from >= 9123L && to >= from && to > end)
            words += text.lowercase()
            end = to
        }
        return words
    }

    @Test fun questionsFromBundledVoicesSurviveArbitraryFramesAndEndOfStream() = runBlocking {
        val recognizer = engine()
        PrismSpeech(null, requireNotNull(System.getProperty("prism.speech.assets"))).use { synthesizer ->
            for ((index, voice) in PrismVoice.entries.withIndex()) {
                val clip = at16k(synthesizer.render("What am I looking at?", VoiceStyle(voice)))
                val start = System.nanoTime()
                // No trailing zeros. Force the end-of-stream instead of waiting for extra silence.
                val result = hear(recognizer, clip.copyOf(clip.size - 17600), 197 + index * 73)
                println("Frame ${voice.title} ${result.joinToString()} in ${(System.nanoTime() - start) / 1000000} ms")
                assertTrue(voice.title + " " + result, result.joinToString(" ").contains("looking at"))
            }
        }
    }

    @Test fun postWakeCommandsNeedNoSecondWakeAndNeverCarryIntoAnotherTurn() = runBlocking {
        val recognizer = engine()
        val dir = File(requireNotNull(System.getProperty("prism.voice.fixtures")))
        val files = dir.listFiles().orEmpty().filter { it.name.endsWith("_time.wav") }
        assertTrue(files.isNotEmpty())
        var heard = 0
        for (f in files) {
            val result = hear(recognizer, samples(f))
            if (result.singleOrNull()?.contains("time") == true) heard++
            assertTrue(hear(recognizer, ShortArray(32_000)).isEmpty())
        }
        println("Frame English time questions $heard of ${files.size}")
        assertTrue(heard >= files.size * .8)
    }

    @Test fun consecutiveWordsStayInTimeOrderAndCancellationDropsThePreviousTurn() = runBlocking {
        val recognizer = engine()
        val files = File(requireNotNull(System.getProperty("prism.voice.fixtures")))
        val question = samples(File(files, "0_-1_time.wav"))
        val twice = hear(recognizer, question + question)
        assertEquals(listOf(true, true), twice.map { "time" in it })
        val result = runCatching {
            recognizer.transcribe(flow {
                // The TTS input itself has trailing silence. Disconnect in the middle of its voiced region.
                val end = question.indexOfLast { kotlin.math.abs(it.toInt()) > 900 }
                val start = question.indexOfFirst { kotlin.math.abs(it.toInt()) > 900 }
                emit(FrameAudio(question.copyOf((start + end) / 2), 0))
                throw kotlinx.coroutines.CancellationException("disconnect")
            }) { _, _, _ -> error("unsealed stream") }
        }
        assertTrue(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertTrue(hear(recognizer, ShortArray(16000)).isEmpty())
    }
}
