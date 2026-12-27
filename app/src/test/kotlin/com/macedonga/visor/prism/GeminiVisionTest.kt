// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.ModelRefused
import com.macedonga.visor.core.assistant.NotAllowed
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.QuickVoice
import com.macedonga.visor.core.assistant.Refusal
import com.macedonga.visor.core.assistant.VoiceTransport
import com.macedonga.visor.core.assistant.service
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercise the actual QuickVoice encoder, streaming parser and consent gates without a Google account. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GeminiVisionTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val store = AssistantConfigStore(app.getSharedPreferences("gemini-voice-test", Context.MODE_PRIVATE))
    private val question = "What am I looking at?"
    private val jpeg = byteArrayOf(-1, -40, 10, 20, 30, -1, -39)
    private val delta = """data: {"choices":[{"delta":{"content":"A blue "}}]}"""
    private val done = """data: {"choices":[{"delta":{"content":"bicycle."},"finish_reason":"stop"}]}"""

    private fun connect() {
        store.update {
            it.copy(provider = Provider.GEMINI, model = "", apiKey = "unit-test-only",
                enabled = true, instructions = "Not for the photo turn", vision = true)
        }
        store.answer(store.config.value.service, true)
    }

    @Test fun googleReceivesOneApprovedPhotoAndNoHistoryOrTools() = runBlocking {
        connect()
        var sent: ByteArray? = null
        var calls = 0
        val fragments = mutableListOf<String>()
        val voice = QuickVoice(store, null, VoiceTransport { url, headers, body, read ->
            calls++
            assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", url)
            assertEquals("Bearer unit-test-only", headers["Authorization"])
            assertEquals("text/event-stream", headers["Accept"])
            assertTrue("unit-test-only" !in body.decodeToString())
            assertTrue("Not for the photo turn" !in body.decodeToString())
            sent = body
            val request = JSONObject(body.decodeToString())
            assertEquals("gemini-3.5-flash-lite", request.getString("model"))
            assertTrue(request.getBoolean("stream"))
            assertFalse(request.has("tools"))
            assertFalse(request.has("input"))
            val messages = request.getJSONArray("messages")
            assertEquals(2, messages.length())
            assertEquals("system", messages.getJSONObject(0).getString("role"))
            val user = messages.getJSONObject(1)
            assertEquals("user", user.getString("role"))
            val content = user.getJSONArray("content")
            assertEquals(2, content.length())
            assertEquals("text", content.getJSONObject(0).getString("type"))
            assertEquals(question, content.getJSONObject(0).getString("text"))
            val photo = content.getJSONObject(1)
            assertEquals("image_url", photo.getString("type"))
            assertEquals("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg),
                photo.getJSONObject("image_url").getString("url"))
            val lines = ArrayDeque(listOf(": ping", "", delta, done, "data: [DONE]"))
            read(200) { lines.removeFirstOrNull() }
        })
        val words = voice.describe(question, jpeg, { true }) { fragments.add(it) }
        assertEquals("A blue bicycle.", words)
        assertEquals(listOf("A blue ", "bicycle."), fragments)
        assertEquals(1, calls)
        assertTrue(requireNotNull(sent).all { it == 0.toByte() })
    }

    @Test fun aNormalTurnHasNoPhotoOrCameraPermissionsAndCanUseAPreviouslySavedModel() = runBlocking {
        connect()
        store.update { it.copy(model = "models/another-flash", vision = false) }
        val voice = QuickVoice(store, null, VoiceTransport { _, _, body, read ->
            val request = JSONObject(body.decodeToString())
            assertEquals("another-flash", request.getString("model"))
            assertFalse("image_url" in body.decodeToString())
            assertEquals("What colour is the sky?", request.getJSONArray("messages").getJSONObject(1).getString("content"))
            val lines = ArrayDeque(listOf("""data: {"choices":[{"message":{"content":"Blue."}}]}""", "data: [DONE]"))
            read(200) { lines.removeFirstOrNull() }
        })
        assertEquals("Blue.", voice.answer("What colour is the sky?", emptyList()) {})
    }

    @Test fun deniedChangedMalformedAndUnrequestedPhotosNeverReachTheNetwork() = runBlocking {
        connect()
        var called = false
        val voice = QuickVoice(store, null, VoiceTransport { _, _, _, _ -> called = true })
        suspend fun fail(q: String = question, bytes: ByteArray = jpeg, permit: () -> Boolean = { true }) =
            runCatching { voice.describe(q, bytes, permit) {} }.exceptionOrNull()
        assertTrue(fail("What is two plus two?") is IllegalArgumentException)
        assertTrue(fail(bytes = jpeg.copyOf(4)) is IllegalArgumentException)
        assertTrue(fail { false } is IllegalStateException)
        var n = 0
        assertTrue(fail { ++n == 1 } is IllegalStateException)
        store.update { it.copy(vision = false) }
        assertTrue(fail() is IllegalStateException)
        store.update { it.copy(vision = true, provider = Provider.GROK) }
        store.answer(store.config.value.service, true)
        assertTrue(fail() is IllegalStateException)
        connect()
        store.answer(store.config.value.service, false)
        assertTrue(fail() is NotAllowed)
        assertFalse(called)
    }

    @Test fun aCameraOrConsentChangeStopsAnInFlightStreamAndClearsTheUpload() = runBlocking {
        for (source in listOf("camera", "account", "consent")) {
            connect()
            var sent: ByteArray? = null
            var permit = true
            val voice = QuickVoice(store, null, VoiceTransport { _, _, body, read ->
                sent = body
                val lines = ArrayDeque(listOf(delta, done))
                read(200) { lines.removeFirstOrNull() }
            })
            val spoken = mutableListOf<String>()
            val failure = runCatching {
                voice.describe(question, jpeg, { permit }) {
                    spoken.add(it)
                    when (source) {
                        "camera" -> permit = false
                        "account" -> store.update { c -> c.copy(apiKey = "changed") }
                        "consent" -> store.answer(store.config.value.service, false)
                    }
                }
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(listOf("A blue "), spoken)
            assertTrue(requireNotNull(sent).all { it == 0.toByte() })
        }
    }

    @Test fun rejectedKeysCannotEchoServiceTextOrSecretsInTheError() = runBlocking {
        connect()
        val voice = QuickVoice(store, null, VoiceTransport { _, _, _, read ->
            val lines = ArrayDeque(listOf("{", """  "message": "API key not valid. Secret fixture." """, "}"))
            read(400) { lines.removeFirstOrNull() }
        })
        val failure = runCatching { voice.describe(question, jpeg, { true }) { fail() } }.exceptionOrNull()
        assertEquals(Refusal.KEY, (failure as ModelRefused).why)
        assertFalse("Secret fixture" in failure.toString())
        assertEquals("Check your Gemini key in Prism.", spokenFailure(failure, Provider.GEMINI, true))
        assertTrue("Gemini" in spokenFailure(Exception(), Provider.GEMINI, true))
    }
}
