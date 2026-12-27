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

    private data class Fixtures(val assets: String, val keywords: String, val clips: List<File>)

    private fun fixtures(): Fixtures {
        val folder = System.getProperty("prism.voice.fixtures")
        assumeTrue(!folder.isNullOrBlank())
        // Windows' system copy can be too old for this JNI build. Load the matching release first.
        val nativeLib = requireNotNull(System.getProperty("prism.voice.lib"))
        System.load(File(nativeLib, "onnxruntime.dll").absolutePath)
        val assets = System.getProperty("prism.voice.assets")
        val keywords = File("src/main/assets/voice/keywords.txt").absolutePath
        val clips = File(requireNotNull(folder)).listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }
        check(clips.size >= 30)
        return Fixtures(requireNotNull(assets), keywords, clips)
    }

    // Cross-check the bundled speech synthesiser, the keyword spotter and the command recogniser
    // together. This is a synthetic smoke test. The phone microphone is not simulated here.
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

    @Test fun jarvisAndCustomWake() {
        val (assets, keywords) = fixtures()
        val folder = File(File(requireNotNull(System.getProperty("prism.voice.fixtures"))).parentFile, "jarvis-v5")
        val clips = folder.listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }
        val pieces = File("src/main/assets/voice/name-pieces.tsv").absolutePath
        check(clips.size >= 40) { "Run scripts/Test-Wake.ps1 to refresh speech fixtures." }
        for ((name, range) in listOf("Jarvis" to 0..13, "Prism" to 16..17, "Cody" to 18..19)) {
            var woke = 0
            var accepted = 0
            var camera = 0
            var visualQuestions = 0
            var count = 0
            var negative = 0
            val errors = mutableListOf<String>()
            WakeEngine(null, assets, keywords, requireNotNull(WakeName.parse(name)), pieces).use { engine ->
                for (clip in clips) {
                    val id = clip.nameWithoutExtension.substringAfterLast('_').toInt()
                    if (name != "Jarvis" && id !in range && id !in setOf(0, 2, 14, 15, 31, 37)) continue
                    val expected = id in range
                    engine.arm()
                    val events = feed(engine, samples(clip))
                    val question = events.filterIsInstance<WakeEvent.Question>().singleOrNull()
                    val ok = WakeEvent.Prompt in events || question != null
                    if (expected) {
                        count++
                        if (WakeEvent.Detected in events) woke++
                        if (ok) accepted++ else println("$name missed " + clip.name + " " + events)
                        if (id in setOf(2, 3, 16, 18)) {
                            visualQuestions++
                            if (question?.words?.lowercase()?.trimEnd('?', '.') == "what am i looking at") camera++
                            else println("Synthetic camera mismatch " + clip.name + " " + events)
                        }
                    } else {
                        negative++
                        if (ok) errors.add(clip.name + " " + events)
                    }
                }
            }
            println("$name hits $woke/$count, accepted $accepted, exact camera $camera, false " + errors.size + "/" + negative)
            assertTrue(errors.toString(), errors.isEmpty())
            if (name == "Jarvis") {
                assertTrue(accepted >= count * .93)
                assertTrue(visualQuestions > 0 && camera >= visualQuestions * .90)
            } else assertTrue(accepted >= count * 0.75)
        }
    }

    @Test fun jarvisFirstRequestAndTwoPartWakeAfterStandby() {
        val (assets, keywords) = fixtures()
        val folder = File(File(requireNotNull(System.getProperty("prism.voice.fixtures"))).parentFile, "jarvis-v5")
        val pieces = File("src/main/assets/voice/name-pieces.tsv").absolutePath
        val prefixes = folder.listFiles().orEmpty().filter { it.name.endsWith("_0.wav") }
            .map { it.name.removeSuffix("_0.wav") }.sorted()
        check(prefixes.isNotEmpty())
        val quiet = ShortArray(320)
        val noise = java.util.SplittableRandom(1258)
        val intervals = listOf(4, 35, 180, 15 * 60)
        val total = intervals.size * prefixes.size
        var one = 0
        var two = 0
        fun heard(events: List<WakeEvent>) = events.filterIsInstance<WakeEvent.Question>().singleOrNull()
            ?.let { !it.localOnly && it.words.lowercase().trimEnd('?', '.') == "what am i looking at" } == true
        WakeEngine(null, assets, keywords, WakeName.JARVIS, pieces).use { engine ->
            fun wait(seconds: Int) {
                repeat(seconds * 50) {
                    for (i in quiet.indices) quiet[i] = noise.nextInt(-35, 36).toShort()
                    assertNull(engine.feed(quiet))
                }
            }
            for (prefix in prefixes) {
                fun clip(id: Int) = samples(File(folder, prefix + "_" + id + ".wav"))
                val name = clip(0)
                val question = clip(37)
                val request = clip(2)
                for (seconds in intervals) {
                    engine.arm()
                    wait(seconds)
                    val first = feed(engine, request)
                    if (heard(first)) one++ else println("Jarvis standby one " + prefix + " " + seconds + " " + first)
                    engine.arm()
                    wait(4)
                    val events = feed(engine, name)
                    val next = feed(engine, question)
                    if (WakeEvent.Prompt in events && heard(next)) two++
                    else println("Jarvis standby two " + prefix + " " + events + " " + next)
                    // Neither old audio nor a new question without the name can trigger a second answer.
                    engine.arm()
                    assertTrue(feed(engine, question).none { it is WakeEvent.Question || it == WakeEvent.Prompt })
                    engine.pause()
                    assertTrue(feed(engine, request).isEmpty())
                }
            }
        }
        println("Jarvis standby. Exact visual question in one breath " + one + "/" + total +
            ", with a pause " + two + "/" + total)
        assertTrue("One-breath request", one >= total * .90)
        assertTrue("Two-part request", two >= total * .90)
    }

    @Test fun jarvisQuestionsFromTheSixBundledVoices() {
        val (assets, keywords) = fixtures()
        val speech = requireNotNull(System.getProperty("prism.speech.assets"))
        val pieces = File("src/main/assets/voice/name-pieces.tsv").absolutePath
        val questions = listOf("Can you hear me?", "What time is it?", "What am I looking at?", "What can you see?")
        val negatives = listOf("Yes, I can hear you.", "The picture shows a table.", "What am I looking at?")
        var heard = 0
        var matched = 0
        var activations = 0
        var total = 0
        fun simple(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
        PrismSpeech(null, speech).use { synth ->
            WakeEngine(null, assets, keywords, WakeName.JARVIS, pieces).use { engine ->
                for (voice in PrismVoice.entries) {
                    fun run(text: String): List<WakeEvent> {
                        engine.arm()
                        // Reproduce a first request after silence in an established connection.
                        repeat(90) { assertNull(engine.feed(ShortArray(320))) }
                        return feed(engine, at16k(synth.render(text, VoiceStyle(voice))))
                    }
                    for (question in questions) {
                        total++
                        val events = run("Hey Jarvis, " + question.replaceFirstChar { it.lowercase() })
                        val q = events.filterIsInstance<WakeEvent.Question>().singleOrNull()
                        if (WakeEvent.Detected in events) heard++
                        if (q != null && !q.localOnly && simple(q.words) == simple(question)) matched++
                        else println("Jarvis synthesis " + voice.title + " " + question + " got " + events)
                    }
                    for (negative in negatives) {
                        val events = run(negative)
                        if (events.any { it is WakeEvent.Question || it == WakeEvent.Prompt }) activations++
                    }
                }
            }
        }
        println("Jarvis synthesis hits $heard/$total, exact $matched, false $activations/" +
            negatives.size * PrismVoice.entries.size)
        // Noise sampling varies across renders. The deterministic fixtures have stricter gates.
        assertTrue(heard >= total * .75)
        assertTrue(matched >= total * .65)
        assertEquals(0, activations)
    }

    @Test fun localVoiceRoundTrips() {
        val (assets, keywords) = fixtures()
        val speech = requireNotNull(System.getProperty("prism.speech.assets"))
        val questions = listOf("what time is it", "can you hear me", "which assistant am I using",
            "switch to Chat G P T", "switch to Meta A I", "switch to Gemini", "switch to Claude",
            "switch to Grok", "switch to Open A I")
        var heard = 0
        var matched = 0
        var negatives = 0
        var prompts = 0
        fun simple(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
        PrismSpeech(null, speech).use { synth ->
            WakeEngine(null, assets, keywords).use { engine ->
                for (voice in PrismVoice.entries) {
                    fun run(text: String): List<WakeEvent> {
                        engine.arm()
                        return feed(engine, at16k(synth.render(text, VoiceStyle(voice))))
                    }
                    for (question in questions) {
                        val events = run("Hey Meta, $question?")
                        val q = events.filterIsInstance<WakeEvent.Question>().singleOrNull()
                        if (WakeEvent.Detected in events) heard++
                        if (q != null) assertFalse(q.localOnly)
                        val proposed = VoiceSwitch.propose(question)
                        val understood = if (proposed != null) VoiceSwitch.propose(q?.words.orEmpty()) == proposed
                            else simple(q?.words.orEmpty()) == simple(question)
                        if (understood) matched++
                        else println("Voice check " + voice.title + " " + question + " got " + events)
                    }
                    for (negative in listOf("Switch to Gemini.", "Hey mate, how is your day?", "The meeting is at ten.")) {
                        val events = run(negative)
                        negatives++
                        if (WakeEvent.Prompt in events || events.any { it is WakeEvent.Question }) {
                            prompts++
                            println("Voice check negative " + voice.title + " " + negative + " got " + events)
                        }
                        if (negative == "Switch to Gemini.") assertTrue(events.none { it is WakeEvent.Question })
                    }
                }
            }
        }
        val total = questions.size * PrismVoice.entries.size
        println("Voice check hits $heard/$total, understood $matched, incorrect activations $prompts/$negatives")
        // Supertonic uses noise sampling during generation, so exact synthetic waveforms vary by run.
        assertTrue(heard >= total * 0.65)
        assertTrue(matched >= total * 0.5)
    }

    @Test fun cancellingDuringStreamingDiscardsThePreviousWords() {
        val (assets, keywords, clips) = fixtures()
        val long = samples(clips.first { it.name.endsWith("_3.wav") })
        val check = samples(clips.first { it.name.endsWith("_1.wav") })
        // Windows voices append variable amounts of silence. Cut three quarters through the
        // actual utterance, well after the first decoding block and before its trailing pause.
        val first = long.indexOfFirst { kotlin.math.abs(it.toInt()) > 220 }
        val last = long.indexOfLast { kotlin.math.abs(it.toInt()) > 220 }
        val interrupted = long.copyOf(first + (last - first) * 3 / 4)
        WakeEngine(null, assets, keywords).use { engine ->
            repeat(3) {
                engine.arm(handsFree = false)
                // Wake recogniser and ordinary English Talk share the same partial decoder.
                val partial = feed(engine, interrupted)
                assertTrue(partial.none { it is WakeEvent.Question })
                engine.pause()
                engine.arm()
                val next = feed(engine, check).filterIsInstance<WakeEvent.Question>().single()
                assertEquals("what time is it", next.words.trimEnd('?', '.').lowercase())
                assertFalse(next.localOnly)
            }
        }
    }

    @Test fun syntheticVoiceSuite() {
        val (assets, keywords, clips) = fixtures()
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
        val engine = WakeEngine(null, assets, keywords)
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

    @Test fun manualEnglishTalkDoesNotNeedAWakeAndNeverLeaksToStandby() {
        val (assets, keywords, clips) = fixtures()
        val reply = samples(clips.first { it.name.endsWith("_0_19.wav") })
        WakeEngine(null, assets, keywords).use { engine ->
            // The same recording must do nothing in standby or in hands-free.
            assertTrue(feed(engine, reply).isEmpty())
            engine.arm()
            assertTrue(feed(engine, reply).isEmpty())
            engine.arm(handsFree = false)
            assertTrue(feed(engine, ShortArray(16_000 * 26)).isEmpty())
            val question = feed(engine, reply).single() as WakeEvent.Question
            assertFalse(question.localOnly)
            assertEquals(MessageIntent.Confirm, MessageIntent.parse(question.words))
            engine.pause()
            assertTrue(feed(engine, reply).isEmpty())
            engine.arm(localReply = true, handsFree = false)
            assertTrue((feed(engine, reply).single() as WakeEvent.Question).localOnly)
            engine.arm()
            assertTrue(feed(engine, reply).isEmpty())
        }
    }

    @Test fun firstQuestionAfterLongStretchesOfContinuousHeadsetNoise() {
        val (assets, keywords, clips) = fixtures()
        val question = samples(clips.first { it.name.endsWith("_0_1.wav") })
        val random = java.util.SplittableRandom(49159)
        val noise = ShortArray(320)
        // Accelerate a full hour of low constant hiss. Include the same interference over
        // speech, with an ordinary question every fifteen minutes and no stream of real audio.
        fun hiss() = random.nextInt(-280, 281)
        var complete = 0
        WakeEngine(null, assets, keywords).use { engine ->
            repeat(4) {
                engine.arm()
                repeat(15 * 60 * 50) {
                    for (i in noise.indices) noise[i] = hiss().toShort()
                    assertNull(engine.feed(noise))
                }
                val noisy = ShortArray(question.size) { (question[it] + hiss()).toShort() }
                val result = feed(engine, noisy)
                if (result.any { it is WakeEvent.Question && !it.localOnly &&
                        it.words.lowercase().trimEnd('.', '!', '?') == "what time is it" }) complete++
            }
        }
        println("Kotlin synthetic test. First questions following continuous background noise $complete/4")
        assertTrue("Missed the first question after sustained noise", complete >= 3)
    }

    @Test fun oneSilentFramePerSecondDoesNotHideTheFirstRequest() {
        val (assets, keywords, clips) = fixtures()
        val question = samples(clips.first { it.name.endsWith("_0_1.wav") })
        val random = java.util.SplittableRandom(49159)
        val frame = ShortArray(320)
        var complete = 0
        WakeEngine(null, assets, keywords).use { engine ->
            repeat(12) { run ->
                engine.arm()
                // Vary the onset around the keyword stream renewal boundary. A missing
                // 20 ms frame in each second should not keep the detector awake indefinitely.
                repeat(1_440 + run * 4) { index ->
                    for (i in frame.indices) frame[i] = random.nextInt(-280, 281).toShort()
                    if (index % 50 == 0) frame.fill(0)
                    assertNull(engine.feed(frame))
                }
                val noisy = ShortArray(question.size) { (question[it] + random.nextInt(-280, 281)).toShort() }
                val result = feed(engine, noisy)
                if (result.any { it is WakeEvent.Question && !it.localOnly &&
                        it.words.lowercase().trimEnd('.', '!', '?') == "what time is it" }) complete++
            }
        }
        println("Kotlin synthetic test. First questions with isolated silent packets $complete/12")
        assertTrue("Missed the first question after brief audio dropouts", complete >= 10)
    }

    @Test fun firstWakeAfterQuietAndAfterReconnecting() {
        val (assets, keywords, clips) = fixtures()
        val question = samples(clips.first { it.name.endsWith("_0_2.wav") })
        val wake = samples(clips.first { it.name.endsWith("_0_0.wav") })
        val quiet = ShortArray(320)
        var seed = 83722
        fun idle(engine: WakeEngine, seconds: Int) {
            // Accelerated 20 ms frames of low background noise. Do not wait on a wall clock.
            repeat(seconds * 50) {
                for (i in quiet.indices) {
                    seed = seed * 1664525 + 1013904223
                    quiet[i] = ((seed ushr 26) - 32).toShort()
                }
                assertNull(engine.feed(quiet))
            }
        }
        for (seconds in listOf(4, 12, 60, 30 * 60)) {
            WakeEngine(null, assets, keywords).use { engine ->
                engine.arm()
                idle(engine, seconds)
                val result = feed(engine, question)
                assertTrue("After ${seconds}s got $result", result.any {
                    it is WakeEvent.Question && !it.localOnly && it.words.contains("france", ignoreCase = true)
                })
                engine.pause()
                assertTrue(feed(engine, question).isEmpty())
                engine.arm()
                idle(engine, 10)
                assertEquals(listOf(WakeEvent.Detected, WakeEvent.Prompt), feed(engine, wake))
                // Disconnect between a prompt and the user's follow-up. No pending capture
                // or confirmation must be inherited when the saved glasses reconnect.
                engine.pause()
                val reply = samples(clips.first { it.name.endsWith("_19.wav") })
                assertTrue(feed(engine, reply).isEmpty())
                engine.arm()
                assertTrue(feed(engine, reply).isEmpty())
            }
        }
    }
}
