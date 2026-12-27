// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.assistant.AssistantConfig
import com.macedonga.visor.core.assistant.Provider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class VoicePolicyTest {
    @Test fun reusedAudioPortDoesNotRedirectAConversation() {
        val glasses = AudioChoice(42, "Wayfarer", true, "00:11:22:33:44:55")
        val other = glasses.copy(identity = "00:11:22:33:44:66")
        val both = listOf(glasses, AudioChoice(0, "Phone", false))
        assertEquals(glasses, requestedDevice(both, glasses, 42))
        assertNull(requestedDevice(listOf(other), glasses, 42))
        assertNull(requestedDevice(both, glasses, 0))
        assertNull(requestedDevice(both, null, 42))
        assertNull(requestedDevice(emptyList(), glasses, 42))
    }

    @Test fun commonSpokenRequestsKeepTheMessageIntact() {
        val expected = MessageIntent.Draft("Alex", "I’m here, thanks.")
        listOf(
            "Hey Meta, WhatsApp Alex saying I’m here, thanks.",
            "send a WhatsApp message to Alex saying I’m here, thanks.",
            "Message Alex on WhatsApp saying I’m here, thanks.",
            "Send a message via WhatsApp to Alex saying I’m here, thanks.",
            "Please text Alex using WhatsApp: I’m here, thanks.",
            "What's App Alex, I’m here, thanks.",
        ).forEach { assertEquals(it, expected, MessageIntent.parse(it)) }
        assertEquals(MessageIntent.Draft("Alex Smith", ""), MessageIntent.parse("WhatsApp Alex Smith."))
        assertEquals(MessageIntent.Draft("Alex", "send it"), MessageIntent.parse("WhatsApp Alex saying send it"))
        assertEquals(MessageIntent.Reply("Sounds good."), MessageIntent.parse("Reply on WhatsApp saying Sounds good."))
    }

    @Test fun ordinarySpeechAndQuestionsAreNotSendCommands() {
        listOf("Tell me a story", "call Alex", "read my WhatsApp messages", "How late is it?",
            "WhatsApp call Alex", "What is WhatsApp?").forEach { assertNull(it, MessageIntent.parse(it)) }
        listOf("Tell Alex on WhatsApp I’m here", "Forward this using WhatsApp").forEach {
            assertEquals(it, MessageIntent.Help, MessageIntent.parse(it))
        }
        listOf("yes", "confirm", "send", "don’t send it", "Can you send it now?", "he said send it").forEach {
            assertNotEquals(it, MessageIntent.Confirm, MessageIntent.parse(it))
        }
        assertEquals(MessageIntent.Confirm, MessageIntent.parse("Hey Meta, send it!"))
        assertEquals(MessageIntent.Cancel, MessageIntent.parse("Cancel."))
    }

    private val item = Draft("a", Origin.TALK, "Alex", "447700900001", "Hi", 100, Destination.LINK)

    @Test fun mismatchedExpiredAndSupersededDraftsAreRejected() {
        var now = 0L
        val gate = DraftGate { now }
        gate.stage(item)
        assertNull(gate.consume(Origin.GLASSES, "a"))
        assertNull(gate.consume(Origin.TALK, "b"))
        gate.discard(Origin.GLASSES)
        assertEquals(item, gate.peek())
        gate.stage(item.copy(ticket = "b"))
        assertNull(gate.consume(Origin.TALK, "a"))
        now = 100
        assertNull(gate.consume(Origin.TALK, "b"))
        assertNull(gate.peek())
        gate.stage(item.copy(expires = 101))
        gate.discard()
        assertNull(gate.peek())
    }

    @Test fun onlyOneOfManySimultaneousConfirmationsCanConsumeATicket() {
        val gate = DraftGate { 0L }
        gate.stage(item)
        val pool = Executors.newFixedThreadPool(8)
        val ready = CountDownLatch(1)
        try {
            val results = (1..24).map { pool.submit<Boolean> { ready.await(); gate.consume(Origin.TALK, "a") != null } }
            ready.countDown()
            assertEquals(1, results.count { it.get(5, TimeUnit.SECONDS) })
            assertNull(gate.peek())
        } finally { pool.shutdownNow() }
    }

    @Test fun speakBeforeCompletionWithoutCuttingNumbersOrDomains() {
        val buffer = VoiceBuffer()
        assertTrue(buffer.feed("It’s 12.").isEmpty())
        assertTrue(buffer.feed("45 at example.").isEmpty())
        assertEquals(listOf("It’s 12.45 at example.org."), buffer.feed("org. Good"))
        assertEquals(listOf("Good to know!"), buffer.feed(" to know!", end = true))
        assertTrue(buffer.feed("", end = true).isEmpty())
    }

    @Test fun streamsLongPhrasesAndDrainsOnlyOnce() {
        val buffer = VoiceBuffer()
        val parts = buffer.feed("One moment while I check that, here is a short response. And another")
        assertEquals(listOf("One moment while I check that,", "here is a short response."), parts)
        assertEquals(listOf("And another one."), buffer.feed(" one.", end = true))
        assertTrue(buffer.feed("", end = true).isEmpty())
    }

    @Test fun audioDeviceChoiceNeverSilentlyFallsBackToLoudspeaker() {
        val phone = AudioChoice(0, "Phone", false)
        val glasses = AudioChoice(42, "Wayfarer", true)
        val buds = AudioChoice(8, "Buds", true)
        assertNull(chooseDevice(listOf(phone), null))
        assertNull(chooseDevice(listOf(phone), glasses.id))
        assertEquals(glasses, chooseDevice(listOf(phone, glasses), null))
        assertNull(chooseDevice(listOf(phone, glasses, buds), null))
        assertEquals(glasses, chooseDevice(listOf(phone, glasses, buds), glasses.id))
        assertEquals(phone, chooseDevice(listOf(phone, glasses), 0))
    }

    @Test fun accountsAndModelsAreSeparateRequirements() {
        assertFalse(AssistantConfig().readyForVoice)
        assertFalse(AssistantConfig(provider = Provider.CHATGPT, apiKey = "sample", model = "test").readyForVoice)
        assertTrue(AssistantConfig(provider = Provider.CHATGPT, chatGpt = "test", model = "test").readyForVoice)
        assertFalse(AssistantConfig(provider = Provider.OPENAI, chatGpt = "test", model = "test").readyForVoice)
        assertFalse(AssistantConfig(provider = Provider.OPENAI_COMPATIBLE, model = "local", baseUrl = "").readyForVoice)
    }
}
