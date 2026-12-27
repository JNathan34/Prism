// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.core.assistant

import com.macedonga.visor.core.protocol.Thrift
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class FrameTurnsTest {
    @Test fun trainingAcceptsSpokenNamesButNeverAReservedOrBrokenLabel() {
        for (phrase in listOf("Hey Jarvis", "Friday", "  Hey Amélie  ", "Hey R2-D2", "Captain's Log")) {
            assertTrue(FrameWake.trainable(phrase))
        }
        for (phrase in listOf("Hey", "hey meTa", "Hey-Muse", "META", "1234", "Hey _", "A".repeat(41), "Hey\nJarvis")) {
            assertFalse(FrameWake.trainable(phrase))
        }
    }

    private class Decoder : OpusDecoder {
        var closed = false
        override fun decode(packet: ByteArray, ptsUs: Long, onDropped: () -> Unit) =
            listOf(ShortArray(10_000) { if (it in 2000..7000) 5043 else 0 })
        override fun drain(ptsUs: Long, onPcm: (ShortArray) -> Unit) {}
        override fun format() = null
        override fun close() { closed = true }
    }

    @Test fun firmwareNameIsNotAHeuristicOnTheQuestion() {
        assertEquals(FrameWake("A", "Hey Jarvis", true), FrameWake.from("A", "hey_jarvis", false))
        assertEquals(FrameWake("B", "Hey Meta", false), FrameWake.from("B", "HEY_META", false))
        assertEquals(FrameWake("B", "Hey Meta", false), FrameWake.from("B", "Meda", true))
        for (name in listOf("", "HEY_MUSE", "muse", "Jarvis\nsay", "\u200bHey Jarvis", "a".repeat(50)))
            assertNull(FrameWake.from("A", name, false))
        assertNull(FrameWake.from(null, "hey_jarvis", false))
        assertTrue(sameWakePhrase("HEY_JARVIS", "Hey Jarvis"))
        assertFalse(sameWakePhrase("HEY_JARVIS", "Hey James"))
    }

    @Test fun cancelDuringTrainingStopsTheSameCaptureAndClosesDecoder() = runBlocking {
        val sent = mutableListOf<Map<Int, Any?>>()
        val codec = Decoder()
        val wake = CustomWakeWord({ type, bytes ->
            assertEquals(394, type)
            sent += Thrift.loads(bytes)
            true
        }, null) { codec }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { wake.record() }
        assertTrue(wake.recording)
        job.cancelAndJoin()
        assertFalse(wake.recording)
        assertTrue(codec.closed)
        assertEquals(listOf(true, false), sent.map { it[1] })
        assertTrue(sent[0][2].asText().isNotBlank())
        assertEquals(sent[0][2].asText(), sent[1][2].asText())
    }

    @Test fun threeSamplesTravelOnlyOverTheGlassesChannel() = runBlocking {
        val events = mutableListOf<Int>()
        lateinit var wake: CustomWakeWord
        wake = CustomWakeWord({ type, body ->
            events += type
            val fields = Thrift.loads(body)
            if (type == 394 && fields[1] == true) {
                wake.onStream(6100, byteArrayOf(3, 5, 22))
                wake.onStream(6101, byteArrayOf())
            }
            if (type == 386) {
                assertEquals(3, (fields[2] as List<*>).size)
                wake.onResult(mapOf(1 to true, 3 to "hey_jarvis", 5 to fields[3]))
            }
            true
        }, null) { Decoder() }
        val session = requireNotNull(wake.begin("Hey Jarvis"))
        val clips = List(3) { requireNotNull(wake.record(100)) }
        assertTrue(clips.all { it.size >= 16000 })
        assertTrue(wake.enroll("Hey Jarvis", clips)?.success == true)
        assertTrue(wake.end(session))
        assertEquals(listOf(390,394,394,394,394,394,394,386,391), events)
    }

    @Test fun silentGlassesNeverSubstituteThePhone() = runBlocking {
        val wake = CustomWakeWord({ _, _ -> true }, null) { Decoder() }
        repeat(2) {
            val job = async(start = CoroutineStart.UNDISPATCHED) { wake.record(25) }
            wake.onStream(6101, byteArrayOf())
            assertNull(job.await())
        }
    }

    @Test fun delayedSuccessCantSubstituteTheNextTrainingResult() = runBlocking {
        var key = ""
        val wake = CustomWakeWord({ _, body -> key = Thrift.loads(body)[3].asText(); true }, null) { Decoder() }
        val job = async(start = CoroutineStart.UNDISPATCHED) { wake.enroll("Hey Jarvis", List(3) { ByteArray(12) }) }
        assertTrue(key.isNotEmpty())
        wake.onResult(mapOf(1 to true, 5 to "old-session", 3 to "Hey Jarvis"))
        wake.onResult(mapOf(1 to true, 3 to "Old wake"))
        yield()
        assertTrue(job.isActive)
        wake.onResult(mapOf(1 to false, 5 to key, 2 to "Too quiet"))
        assertEquals("Too quiet", withTimeout(500) { job.await() }?.error)
    }

    @Test fun toolsCameraAndRealTimeStayOutOfTheQuickTextPath() {
        for (text in listOf("What's the weather?", "Read my WhatsApp", "Can you take a photo?",
            "What am I looking at?", "What do you see?", "Where is the nearest hospital?", "Schedule a meeting",
            "What is the time?", "Call Sam", "What's on my calendar?", "Switch to ChatGPT", "Tell me today's score"))
            assertFalse(text, FastQuestions.eligible(text))
        assertTrue(FastQuestions.eligible("Why do birds migrate?"))
    }

    @Test fun firstSentenceCanPlayWhileNextIsStillArriving() {
        val heard = mutableListOf<String>()
        val stream = SpokenPieces { heard += it }
        val text = "The red object is a post box. There is a small black plaque on the front."
        stream.append(text.substringBefore("black"))
        assertEquals("The red object is a post box.", heard.single().trim())
        stream.append("black" + text.substringAfter("black"))
        stream.finish()
        stream.finish()
        assertEquals(text, heard.joinToString(""))
    }

    @Test fun imageHasGraceOnlyAfterAckForThisTurn() = runBlocking {
        val image = CompletableDeferred<ByteArray?>()
        val bytes = byteArrayOf(11, 12, 13)
        var extended = false
        val result = awaitFramePhoto(image, false, {
            extended = true
            launch { delay(20); image.complete(bytes) }
            true
        }, { true }, 30, 600)
        assertTrue(extended)
        assertSame(bytes, result)
        assertNull(awaitFramePhoto(CompletableDeferred(), false, { false }, { true }, 10, 600))
        assertNull(awaitFramePhoto(CompletableDeferred(), true, { error("already captured") }, { true }, 10, 600))
    }

    @Test fun supersededFrameCannotGoToTheModel() = runBlocking {
        val bytes = byteArrayOf(87)
        val stream = CompletableDeferred<ByteArray?>(bytes)
        var first = true
        val result = awaitFramePhoto(stream, false, { false }, { first.also { first = false } })
        assertNull(result)
        assertEquals(0, bytes.single().toInt())
    }


    @Test fun failedVoiceTurnGivesSafeSpecificHelpWithoutEchoingProviderData() {
        val config = AssistantConfig(provider = Provider.GEMINI, apiKey = "secret", model = "test")
        for ((code, text) in listOf(401 to "API key", 404 to "another", 429 to "limit", 402 to "billing", 500 to "try again")) {
            val answer = voiceFailure(config, ModelRefused(code, "secret", null))
            assertTrue(answer, text in answer)
            assertFalse("secret" in answer)
        }
        assertTrue("internet" in voiceFailure(config, java.net.UnknownHostException("secret")))
        assertTrue("too long" in voiceFailure(config, java.net.SocketTimeoutException("secret")))
        assertTrue("setting up" in voiceFailure(config.copy(apiKey = ""), null))
        assertTrue("Sign in" in voiceFailure(config.copy(provider = Provider.CHATGPT, chatGpt = "user"),
            ModelRefused(401, "secret", Refusal.KEY)))
    }
}
