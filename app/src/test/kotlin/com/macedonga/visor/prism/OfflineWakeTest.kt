// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in test of the actual Kotlin pipeline with the matching desktop JNI library. No live microphone. */
class OfflineWakeTest {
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

    private fun feed(engine: WakeEngine, pcm: ShortArray): List<WakeEvent> = buildList {
        for (offset in pcm.indices step 320) {
            val event = engine.feed(pcm.copyOfRange(offset, minOf(offset + 320, pcm.size))) ?: continue
            add(event)
        }
    }

    @Test fun syntheticVoiceSuite() {
        val folder = System.getProperty("prism.voice.fixtures")
        assumeTrue(!folder.isNullOrBlank())
        // Windows' system copy can be too old for this JNI build. Load the matching release first.
        val nativeLib = requireNotNull(System.getProperty("prism.voice.lib"))
        System.load(File(nativeLib, "onnxruntime.dll").absolutePath)
        val assets = System.getProperty("prism.voice.assets")
        val keywords = File("src/main/assets/voice/keywords.txt").absolutePath
        val clips = File(requireNotNull(folder)).listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }
        check(clips.size >= 30)
        val failures = mutableListOf<String>()
        var positives = 0
        var negatives = 0
        var detected = 0
        var complete = 0
        var commands = 0
        var understood = 0
        var rejected = 0
        var candidates = 0
        var followUps = 0
        val engine = WakeEngine(null, requireNotNull(assets), keywords)
        engine.use {
            for (clip in clips) {
                val id = clip.nameWithoutExtension.substringAfterLast('_').toInt()
                engine.arm(localReply = id in 37..45)
                val events = feed(engine, samples(clip))
                val hit = events.contains(WakeEvent.Detected)
                val q = events.filterIsInstance<WakeEvent.Question>().singleOrNull()
                if (id >= 30) {
                    val words = q?.words.orEmpty().lowercase().trimEnd('.', '?', '!')
                    val intent = MessageIntent.parse(words)
                    when (id) {
                        in 30..36 -> {
                            commands++
                            val correct = when (id) {
                                30 -> WakeWords.stop(words)
                                31 -> intent == MessageIntent.AskRecipient
                                32 -> words == "which assistant am i using"
                                33 -> intent == MessageIntent.Draft("alex", "")
                                34 -> intent == MessageIntent.Reply("i will be there soon", "alex")
                                35 -> intent == MessageIntent.Draft("alex", "i am late")
                                else -> words == "can you hear me"
                            }
                            if (hit && correct && q?.localOnly == false) understood++
                            else println(clip.name + " command incomplete " + events)
                        }
                        in 37..45 -> {
                            followUps++
                            if (q != null) assertTrue(q.localOnly)
                            if (id == 38) assertEquals(MessageIntent.Confirm, intent)
                            else assertNotEquals(clip.name, MessageIntent.Confirm, intent)
                        }
                        else -> {
                            rejected++
                            if (hit) candidates++
                            if (q != null || WakeEvent.Prompt in events)
                                failures.add(clip.name + " false activation " + events)
                        }
                    }
                    continue
                }
                if (id > 6) {
                    negatives++
                    if (events.isNotEmpty()) failures.add(clip.name + " false wake " + events)
                    continue
                }
                positives++
                if (hit) detected++
                val words = q?.words.orEmpty().lowercase().trimEnd('.', '?', '!')
                val expected = when (id) {
                    0 -> events.contains(WakeEvent.Prompt) && q == null
                    1 -> words == "what time is it"
                    2 -> words == "what is the capital of france"
                    3, 4 -> {
                        val draft = MessageIntent.parse(words) as? MessageIntent.Draft
                        draft?.who == "alex" && draft.text == (if (id == 3) "i am on my way" else "hello")
                    }
                    5 -> words == "what do i need to remember"
                    else -> words == "switch to gemini"
                }
                if (hit && expected && q?.localOnly != true) complete++
                else println(clip.name + " incomplete " + events)
            }
            val send = clips.first { it.name.endsWith("_19.wav") }
            engine.arm(localReply = true)
            val confirmation = feed(engine, samples(send)).filterIsInstance<WakeEvent.Question>().single()
            assertTrue(confirmation.localOnly)
            assertEquals(MessageIntent.Confirm, MessageIntent.parse(confirmation.words))
            engine.arm(localReply = true)
            assertEquals(listOf(WakeEvent.Expired), feed(engine, ShortArray(16_000 * 13)))
            assertTrue(feed(engine, samples(send)).isEmpty())
        }
        println("Kotlin synthetic test. Hits " + detected + "/" + positives + ", complete " + complete +
            ", false wakes " + failures.size + "/" + negatives)
        println("Kotlin synthetic test. Extra commands " + understood + "/" + commands + ", local replies " +
            followUps + ", difficult negatives " + rejected + ", acoustic candidates " + candidates)
        assertTrue(failures.toString(), failures.isEmpty())
        assertTrue(complete >= positives * .80)
        assertTrue(understood >= commands * .80)
    }
}
