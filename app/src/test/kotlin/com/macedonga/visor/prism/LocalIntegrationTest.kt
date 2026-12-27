// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import com.macedonga.visor.core.assistant.Refusal
import com.macedonga.visor.core.assistant.ModelsError
import com.macedonga.visor.core.assistant.ModelInfo
import com.macedonga.visor.settings.Need

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.ChatGptPlan
import com.macedonga.visor.core.assistant.Conversation
import com.macedonga.visor.core.assistant.Exchange
import com.macedonga.visor.core.assistant.Messaging
import com.macedonga.visor.core.assistant.NotAllowed
import com.macedonga.visor.core.assistant.OpenAiIdentity
import com.macedonga.visor.core.assistant.PhoneChat
import com.macedonga.visor.core.assistant.ProtectedPreferences
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.QuickVoice
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.assistant.toBackup
import com.macedonga.visor.phone.ContactFinder
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Only local fixtures. Never uses a handset, a real provider, a paired account or an outside network. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LocalIntegrationTest {
    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private fun prefs(s: String) = app.getSharedPreferences(s, Context.MODE_PRIVATE)
    private fun outbox() = WhatsAppOutbox(app, ContactFinder(app), PersonalLink(app))

    @Test fun oneFollowUpIsScopedToThePendingVoiceAction() = runBlocking {
        val box = outbox()
        val phone = FakeNotifications()
        box.messaging = phone
        assertFalse(box.awaitingSpeech(Origin.TALK))
        box.voice(Origin.TALK, "Reply to Alex on WhatsApp")
        assertTrue(box.awaitingSpeech(Origin.TALK))
        assertFalse(box.awaitingSpeech(Origin.GLASSES))
        box.voice(Origin.TALK, "On my way")
        assertTrue(box.awaitingSpeech(Origin.TALK))
        assertEquals("On my way", box.draft.value?.body)
        box.cancelVoice(Origin.TALK)
        assertFalse(box.awaitingSpeech(Origin.TALK))
        box.voice(Origin.TALK, "Send it")
        assertTrue(phone.deliveries.isEmpty())
    }

    @Test fun oneAssistantForEveryWakeSurvivesRestartWithoutDeletingTheAlternateConnection() {
        val book = prefs("phrase-route")
        val store = AssistantConfigStore(book)
        store.update { it.copy(provider = Provider.GEMINI, phraseBaseUrl = "https://example.invalid/v1",
            phraseApiKey = "example", phraseModel = "other") }
        assertEquals("other", store.config.value.phraseConfig?.answerModel)
        store.update { it.copy(usePhraseServer = false) }
        val reloaded = AssistantConfigStore(book)
        assertEquals(Provider.GEMINI, reloaded.config.value.provider)
        assertNull(reloaded.config.value.phraseConfig)
        reloaded.update { it.copy(usePhraseServer = true) }
        assertEquals("other", reloaded.config.value.phraseConfig?.answerModel)
    }

    @Test fun spokenChangesRequireAConfiguredApprovedAssistantAndAnUnexpiredConfirmation() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val store = AssistantConfigStore(ProtectedPreferences(prefs("switch-test"), "assistant") { key })
        var time = 0L
        val talk = VoiceSwitch(store) { time }
        val glasses = VoiceSwitch(store) { time }
        fun ask(text: String) = talk.hear(text, false, store::useAssistant)
        assertFalse(talk.handles("Switch to French"))
        assertFalse(talk.handles("Switch to one"))
        assertFalse(talk.handles("Switch to assistant five"))
        assertFalse(talk.handles("Why did you switch to Gemini?"))
        assertTrue(ask("List my shortcuts")!!.contains("3, Gemini"))
        assertTrue(talk.handles("Hey Meta, switch to assistant three"))
        assertTrue(ask("Switch to shortcut number 3")!!.startsWith("Finish setting up Gemini"))
        assertTrue(ask("Switched to Metai.")!!.startsWith("Finish setting up Meta AI"))
        assertTrue(ask("Switch to open eye")!!.startsWith("Finish setting up OpenAI API"))
        assertFalse(talk.handles("WhatsApp Sam saying switch to Gemini"))
        assertTrue(talk.handles("Hey Meta, switch to Gemini."))
        assertTrue(ask("Switch to Gemini")!!.startsWith("Finish setting up"))
        store.useAssistant(Provider.GEMINI)
        store.update { it.copy(apiKey = "test-only", model = "flash") }
        store.useAssistant(Provider.CLAUDE)
        store.update { it.copy(apiKey = "another-test", model = "haiku") }
        assertTrue(ask("Switch my assistant to Gemini")!!.startsWith("Finish setting up"))
        store.answer(store.previewProvider(Provider.GEMINI).service, true)
        assertTrue(ask("Switch to assistant three")!!.contains("confirm switch"))
        assertFalse(ask("Confirm switched.")!!.startsWith("Switched to"))
        assertEquals(Provider.CLAUDE, store.config.value.provider)
        assertTrue(ask("Switch to Gemini")!!.contains("confirm switch"))
        assertEquals(Provider.CLAUDE, store.config.value.provider)
        assertTrue(glasses.hear("confirm switch", true, store::useAssistant)!!.startsWith("No assistant"))
        time += 26_000
        assertTrue(ask("Confirm switch.")!!.startsWith("No assistant"))
        ask("Switch to Gemini")
        ask("Cancel")
        ask("Confirm switch")
        assertEquals(Provider.CLAUDE, store.config.value.provider)
        ask("Switch to Gemini")
        assertEquals("Switched to Gemini.", ask("Confirm switch"))
        store.answer(store.previewProvider(Provider.CLAUDE).service, true)
        assertTrue(ask("changed my assistant to cloud")!!.contains("confirm switch"))
        assertEquals(Provider.GEMINI, store.config.value.provider)
        ask("cancel")
        assertFalse(talk.handles("switch to Germany"))
        assertTrue(ask("Switch to chat GPU")!!.contains("ChatGPT"))
        assertTrue(ask("Which a system am I using?")!!.contains("Gemini"))
        assertEquals("test-only", store.config.value.apiKey)
        assertEquals("flash", store.config.value.model)
        assertTrue(ask("Which assistant am I using?")!!.contains("Gemini"))
        assertTrue(ask("Switch to Meta AI")!!.startsWith("Finish setting up Meta AI"))
        assertEquals(Provider.GEMINI, store.config.value.provider)
        store.useAssistant(Provider.META)
        store.update { it.copy(apiKey = "meta-test-only") }
        store.answer(store.config.value.service, true)
        store.useAssistant(Provider.GEMINI)
        assertTrue(ask("Hey Meta, switch to Meta AI")!!.contains("confirm switch"))
        assertEquals("Switched to Meta AI.", ask("Confirm switch"))
        assertEquals(Provider.META, store.config.value.provider)
        assertEquals("https://api.meta.ai/v1", store.config.value.api)
        assertEquals("muse-ember-1.1", store.config.value.answerModel)
        assertEquals("meta-test-only", store.config.value.apiKey)
        assertEquals("test-only", store.previewProvider(Provider.GEMINI).apiKey)
        assertTrue(store.providerSince > 0)
    }

    @Test fun voicePermissionsAreMinimalAndAppearanceSurvivesReopen() {
        val voice = app.voiceRequests(listOf(Need.NEARBY, Need.NOTIFY)).toSet()
        assertEquals(setOf(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.POST_NOTIFICATIONS), voice)
        assertFalse(android.Manifest.permission.READ_CONTACTS in voice)
        assertFalse(android.Manifest.permission.CAMERA in voice)
        assertFalse(android.Manifest.permission.READ_SMS in voice)
        val preferences = Personalisation(Finish.SAGE, "My sunglasses", ThemeMode.DARK,
            listOf(Provider.META, Provider.GROK, Provider.OPENAI, Provider.CLAUDE))
        preferences.update(app)
        assertEquals(preferences, Personalisation.read(app))
        assertEquals(listOf(Provider.META, Provider.GROK, Provider.OPENAI, Provider.GEMINI),
            Personalisation.read(app).shortcuts(Provider.GEMINI))
        VoiceStyle(PrismVoice.MAX, 115).save(app)
        assertEquals(VoiceStyle(PrismVoice.MAX, 115), VoiceStyle.read(app))
        app.getSharedPreferences("prism_sound", Context.MODE_PRIVATE).edit().putInt("voice", 97).putInt("pace", 990).commit()
        assertEquals(VoiceStyle(PrismVoice.IRIS, 125), VoiceStyle.read(app))
    }

    @Test fun planBrowserReturnsToPrismWithNoSecretsInThePage() = runBlocking {
        val store = AssistantConfigStore(prefs("login-test"))
        val plan = ChatGptPlan(prefs("login-test-plan"), store)
        try {
            plan.start()
            val pending = withTimeout(10_000) { plan.signIn.first { it is ChatGptPlan.SignIn.Waiting } }
                as ChatGptPlan.SignIn.Waiting
            val uri = android.net.Uri.parse(pending.url)
            assertEquals("auth.openai.com", uri.host)
            assertEquals("Prism", uri.getQueryParameter("agent_name_hint"))
            assertEquals("S256", uri.getQueryParameter("code_challenge_method"))
            val callback = requireNotNull(uri.getQueryParameter("redirect_uri"))
            val state = requireNotNull(uri.getQueryParameter("state"))
            assertEquals("127.0.0.1", android.net.Uri.parse(callback).host)
            assertEquals("/auth/callback", android.net.Uri.parse(callback).path)
            val reply = java.net.URI.create(callback + "?state=" + state + "&error=access_denied").toURL()
                .openConnection() as java.net.HttpURLConnection
            reply.readTimeout = 4000
            val html = reply.inputStream.bufferedReader().use { it.readText() }
            assertEquals("no-store", reply.getHeaderField("Cache-Control"))
            assertTrue(html.contains("Return to Prism"))
            assertTrue(html.contains("uk.plexpoint.prism:/oauth"))
            assertFalse(html.contains(state))
            assertFalse(html.contains("access_denied"))
            assertFalse(html.contains("Visor"))
            val result = withTimeout(5000) { plan.signIn.first { it is ChatGptPlan.SignIn.Failed } }
            assertEquals(ChatGptPlan.Why.DECLINED, (result as ChatGptPlan.SignIn.Failed).why)
            assertFalse(store.config.value.hasModel)
        } finally {
            plan.cancel()
        }
    }

    @Test fun signInRequiresTheExpectedProviderSignature() {
        val generated = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val key = generated.public as RSAPublicKey
        val url = Base64.getUrlEncoder().withoutPadding()
        fun encoded(s: String) = url.encodeToString(s.toByteArray())
        val fixture = JSONObject().put("kty", "RSA").put("kid", "local").put("alg", "RS256")
            .put("n", url.encodeToString(key.modulus.toByteArray()))
            .put("e", url.encodeToString(key.publicExponent.toByteArray()))
        val jwks = JSONObject().put("keys", org.json.JSONArray().put(fixture)).toString()
        val head = encoded("""{"alg":"RS256","kid":"local"}""")
        val payload = head + "." + encoded("""{"sub":"fixture"}""")
        val signature = url.encodeToString(Signature.getInstance("SHA256withRSA").run {
            initSign(generated.private)
            update(payload.toByteArray())
            sign()
        })
        OpenAiIdentity.verifySignature(payload + "." + signature, jwks)
        assertThrows(IllegalStateException::class.java) {
            OpenAiIdentity.verifySignature(head + "." + encoded("{}") + "." + signature, jwks)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OpenAiIdentity.verifySignature(encoded("""{"alg":"none","kid":"local"}""") + ".e30.abc", jwks)
        }
    }

    @Test fun noControllerByDefaultOrInvalidPreference() {
        assertEquals(Route.IDLE, savedRoute(app))
        assertFalse(app.directGlasses())
        for (route in Route.entries) {
            prefs("prism_routing").edit().putString("route", route.name).commit()
            assertEquals(route, savedRoute(app))
            assertEquals(route == Route.DIRECT, app.directGlasses())
        }
        prefs("prism_routing").edit().putString("route", "unknown").commit()
        assertFalse(app.directGlasses())
    }

    @Test fun credentialsSurviveProviderChangesAndRemainOutsidePlainPreferences() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val raw = prefs("test-config")
        val protected = ProtectedPreferences(raw, "assistant") { key }
        val store = AssistantConfigStore(protected)
        store.switchProvider(Provider.GEMINI)
        store.update { it.copy(apiKey = "gemini-fixture", model = "flash-fixture") }
        store.switchLiveProvider(Provider.GEMINI)
        store.switchLiveProvider(null)
        store.switchProvider(Provider.CLAUDE)
        assertEquals("", store.config.value.apiKey)
        store.update { it.copy(apiKey = "claude-fixture", chatGpt = "name@example.test") }
        val saved = raw.all.toString()
        listOf("gemini-fixture", "claude-fixture", "name@example.test").forEach {
            assertFalse(saved.contains(it))
            assertFalse(store.toBackup(false).toString().contains(it))
        }
        assertFalse(store.toBackup(true).has("chatGpt"))
        val restored = AssistantConfigStore(ProtectedPreferences(raw, "assistant") { key })
        assertEquals("claude-fixture", restored.config.value.apiKey)
        restored.switchProvider(Provider.GEMINI)
        assertEquals("gemini-fixture", restored.config.value.apiKey)
        assertEquals("flash-fixture", restored.config.value.model)
        assertEquals("name@example.test", restored.config.value.chatGpt)
    }

    @Test fun signOutClearsTokensEvenAfterChainedEdits() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val raw = prefs("plan-fixture")
        val vault = ProtectedPreferences(raw, "chatgpt_plan") { key }
        vault.edit().putLong("timestamp", 1L).putString("access", "test-token").putBoolean("note", false)
            .putString("refresh", "test-refresh").putString("id_token", "test-id").commit()
        assertFalse(raw.all.toString().contains("test-"))
        assertEquals("test-refresh", vault.getString("refresh", null))
        ChatGptPlan(vault, AssistantConfigStore(prefs("assistant-config"))).signOut()
        for (field in listOf("access", "refresh", "id_token")) assertFalse(raw.contains(field))
    }

    @Test fun noSecretFallsBackToPlainTextIfDeviceKeyIsUnavailable() {
        val raw = prefs("locked-fixture")
        val vault = ProtectedPreferences(raw, "assistant") { error("Keystore unavailable") }
        vault.edit().putBoolean("enabled", true).putString("api_key", "fake").apply()
        assertFalse(raw.contains("api_key"))
        assertEquals("fake", vault.getString("api_key", null))
        vault.edit().remove("api_key").commit()
        assertNull(vault.getString("api_key", null))
    }

    @Test fun ordinaryWhatsAppDraftSurvivesEndOfVoiceButNeverSendsOnVoiceConfirmation() = runBlocking {
        val box = outbox()
        val first = box.voice(Origin.TALK, "WhatsApp +44 7700 900001 saying Testing")
        assertTrue(first, first!!.contains("Review"))
        val draft = requireNotNull(box.draft.value)
        assertEquals("447700900001", draft.number)
        assertEquals(Destination.APP, draft.destination)
        assertTrue(box.voice(Origin.TALK, "send it")!!.contains("Nothing was sent"))
        box.cancelVoice(Origin.TALK)
        assertEquals(draft, box.draft.value)
        assertNull(box.voice(Origin.TALK, "What is the capital of Japan?"))
        assertEquals(draft, box.draft.value)
        box.discard(draft.ticket)
        assertNull(box.draft.value)
    }

    @Test fun handsFreeCanCollectRecipientThenBodyWithNoImplicitDelivery() = runBlocking {
        val box = outbox()
        val source = Origin.TALK
        assertTrue(box.voice(source, "Send a WhatsApp message.")!!.contains("Who"))
        assertTrue(box.awaitingSpeech(source))
        assertNull(box.draft.value)
        assertTrue(box.voice(source, "+44 7700 900001.")!!.contains("like to say"))
        assertTrue(box.awaitingSpeech(source))
        assertNull(box.draft.value)
        assertTrue(box.voice(source, "See you soon.")!!.contains("Review"))
        val preview = requireNotNull(box.draft.value)
        assertEquals("447700900001", preview.number)
        assertEquals("See you soon.", preview.body)
        assertEquals(Destination.APP, preview.destination)
        assertFalse(box.awaitingSpeech(source))
        box.discard(preview.ticket)
        box.voice(source, "WhatsApp")
        box.voice(source, "Cancel")
        assertFalse(box.awaitingSpeech(source))
        assertNull(box.draft.value)
    }

    private class FakeNotifications : Messaging {
        var beforeLookup: () -> Unit = {}
        var conversation = Conversation("0|com.whatsapp|4|group|1001", "Alex", "WhatsApp")
        var notices = listOf(PhoneChat(conversation, false, emptyList(), true))
        val deliveries = mutableListOf<String>()
        override fun lastAnnounced(): Conversation = conversation
        override fun chats(): List<PhoneChat> {
            beforeLookup()
            return notices
        }
        override fun reply(conversation: Conversation, text: String): String? {
            assertEquals(this.conversation, conversation)
            deliveries.add(text)
            return null
        }
    }

    @Test fun disconnectDuringLookupCannotLeakAConfirmationIntoTheNextSession() = runBlocking {
        val box = outbox()
        val phone = FakeNotifications()
        box.messaging = phone
        for (phrase in listOf("Reply to Alex on WhatsApp", "Reply to Alex on WhatsApp saying See you", "send it")) {
            if (phrase == "send it") {
                box.voice(Origin.TALK, "Reply to Alex on WhatsApp saying Thanks")
                assertTrue(box.awaitingSpeech(Origin.TALK))
            }
            val entered = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            phone.beforeLookup = {
                entered.countDown()
                check(release.await(8, java.util.concurrent.TimeUnit.SECONDS))
            }
            val turn = launch(Dispatchers.IO) { box.voice(Origin.TALK, phrase) }
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                turn.cancel()
                box.cancelVoice(Origin.TALK)
            } finally { release.countDown() }
            turn.join()
            phone.beforeLookup = {}
            assertFalse(box.awaitingSpeech(Origin.TALK))
            assertNull(box.draft.value)
            box.voice(Origin.TALK, "send it")
            assertTrue(phone.deliveries.isEmpty())
        }
    }

    @Test fun oneConfirmedNotificationReplyUsesOnlyTheIntendedConversation() = runBlocking {
        val box = outbox()
        val phone = FakeNotifications()
        box.messaging = phone
        val preview = box.voice(Origin.TALK, "Reply to Alex on WhatsApp saying Thanks!")
        assertTrue(preview, preview!!.contains("Thanks!"))
        box.voice(Origin.GLASSES, "send it")
        assertTrue(phone.deliveries.isEmpty())
        box.voice(Origin.TALK, "send it")
        box.voice(Origin.TALK, "send it")
        assertEquals(listOf("Thanks!"), phone.deliveries)
    }

    @Test fun changedAmbiguousAndCancelledNotificationsNeverSend() = runBlocking {
        val box = outbox()
        val phone = FakeNotifications()
        box.messaging = phone
        box.voice(Origin.GLASSES, "Reply on WhatsApp saying See you.")
        val first = requireNotNull(box.draft.value)
        phone.notices = listOf(PhoneChat(phone.conversation.copy(sender = "Sam"), false, emptyList(), true))
        box.confirmOnScreen(first.ticket)
        assertTrue(phone.deliveries.isEmpty())
        phone.notices = List(2) { PhoneChat(phone.conversation, false, emptyList(), true) }
        box.voice(Origin.TALK, "Reply to Alex on WhatsApp saying Thanks")
        assertNull(box.draft.value)
        box.voice(Origin.TALK, "Reply on WhatsApp saying Goodbye")
        box.voice(Origin.TALK, "cancel")
        box.voice(Origin.TALK, "send it")
        assertTrue(phone.deliveries.isEmpty())
        assertNull(box.draft.value)
    }

    @Test fun assistantRefusesWithoutPerHostConsentAndRejectsInsecureApiKeys() = runBlocking {
        val store = AssistantConfigStore(prefs("local"))
        store.update { it.copy(provider = Provider.OPENAI_COMPATIBLE, baseUrl = "http://127.0.0.1:1/v1", model = "demo", apiKey = "private") }
        val quick = QuickVoice(store, ChatGptPlan(prefs("plan"), store))
        assertTrue(runCatching { quick.answer("Hi", emptyList()) {} }.exceptionOrNull() is NotAllowed)
        store.answer(store.config.value.service, true)
        val denied = runCatching { quick.answer("Hi", emptyList()) {} }.exceptionOrNull()
        assertTrue(denied is IllegalArgumentException)
        store.update { it.copy(baseUrl = "https://example.invalid/v1") }
        assertFalse(store.allows(store.config.value.service))
    }

    @Test fun actualLoopbackStreamBeginsBeforeTheNextChunkAndKeepsFiveTurns() = runBlocking {
        val address = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 1, address).use { server ->
            server.soTimeout = 5000
            val store = AssistantConfigStore(prefs("local"))
            val url = "http://127.0.0.1:${server.localPort}/v1"
            store.update { it.copy(provider = Provider.OPENAI_COMPATIBLE, model = "local-chat", baseUrl = url) }
            store.answer(store.config.value.service, true)
            val received = CountDownLatch(1)
            val endpoint = async(Dispatchers.IO) {
                server.accept().use { peer ->
                    peer.soTimeout = 6000
                    val reader = peer.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    assertTrue(reader.readLine().startsWith("POST /v1/chat/completions "))
                    var size = 0
                    while (true) {
                        val header = reader.readLine()
                        if (header.isEmpty()) break
                        if (header.startsWith("Content-Length:", true)) size = header.substringAfter(':').trim().toInt()
                    }
                    val body = ByteArray(size) { reader.read().toByte() }
                    val obj = JSONObject(String(body, Charsets.UTF_8))
                    assertEquals(12, obj.getJSONArray("messages").length())
                    assertTrue(obj.getBoolean("stream"))
                    assertFalse(obj.has("tools"))
                    val writer = peer.getOutputStream().bufferedWriter()
                    writer.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n")
                    fun delta(value: String) {
                        writer.write("""data: {"choices":[{"delta":{"content":"$value"}}]}""" + "\n\n")
                        writer.flush()
                    }
                    delta("Already speaking. ")
                    check(received.await(4, TimeUnit.SECONDS)) { "First chunk was buffered" }
                    delta("Done.")
                    writer.write("data: [DONE]\n\n")
                    writer.flush()
                }
            }
            val deltas = mutableListOf<String>()
            val result = withTimeout(10000) {
                QuickVoice(store, ChatGptPlan(prefs("plan"), store)).answer("Quick?", List(9) { Exchange("Q$it", "A$it") }) {
                    deltas += it
                    if (it.trim() == "Already speaking.") received.countDown()
                }
            }
            endpoint.await()
            assertEquals("Already speaking. Done.", result)
            assertEquals(listOf("Already speaking. ", "Done."), deltas)
        }
    }


    @Test fun connectionCheckNeedsConsentAndCannotLeakProviderDetails() = runBlocking {
        val store = AssistantConfigStore(prefs("check"))
        store.useAssistant(Provider.GEMINI)
        store.update { it.copy(apiKey = "fixture", model = "gemini-model") }
        val config = store.config.value
        assertNull(checkAccount(store, config) { error("No consent") })
        store.answer(config.service, true)
        val accepted = checkAccount(store, config) {
            assertEquals(Provider.GEMINI, it.provider)
            listOf(ModelInfo("models/gemini-model", "Test", 0))
        }
        assertEquals(true, accepted?.ok)
        val refused = checkAccount(store, config) { throw ModelsError(false, "secret fixture", Refusal.KEY) }
        assertEquals(false, refused?.ok)
        assertTrue("key" in requireNotNull(refused).message)
        assertFalse("secret" in refused.message)
        val stale = checkAccount(store, config) {
            store.answer(config.service, false)
            listOf(ModelInfo("gemini-model", "Test", 0))
        }
        assertNull(stale)
    }

    @Test fun defaultHandoffDoesNotOpenKeystoreForAnEmptyProvider() {
        var reads = 0
        val vault = ProtectedPreferences(prefs("fresh"), "assistant") { reads++; error("not unlocked") }
        val store = AssistantConfigStore(vault)
        store.useAssistant(Provider.GEMINI)
        assertEquals(Provider.GEMINI, store.config.value.provider)
        assertEquals(0, reads)
    }
}
