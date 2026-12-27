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
    @Test fun commonSpokenRequestsKeepTheMessageIntact() {
        val expected = MessageIntent.Draft("Alex", "I’m here, thanks.")
        listOf(
            "Hey Meta, WhatsApp Alex saying I’m here, thanks.",
            "send a WhatsApp message to Alex saying I’m here, thanks.",
            "Message Alex on WhatsApp saying I’m here, thanks.",
            "Send a message via WhatsApp to Alex saying I’m here, thanks.",
            "Please text Alex using WhatsApp: I’m here, thanks.",
            "What's App Alex, I’m here, thanks.",
            "what sap Alex saying I’m here, thanks.",
            "Watsapp Alex saying I’m here, thanks.",
            "Send to WhatsApp message to Alex saying I’m here, thanks.",
            "WhatsApp, Alex saying I’m here, thanks.",
            "WhatsApp Alex, saying I’m here, thanks.",
            "Send Alex a WhatsApp message saying I’m here, thanks.",
        ).forEach { assertEquals(it, expected, MessageIntent.parse(it)) }
        assertEquals(MessageIntent.Draft("Alex Smith", ""), MessageIntent.parse("WhatsApp Alex Smith."))
        assertEquals(MessageIntent.AskRecipient, MessageIntent.parse("Hey Meta, send a WhatsApp message."))
        assertEquals(MessageIntent.AskRecipient, MessageIntent.parse("WhatsApp!"))
        assertEquals(MessageIntent.Draft("Alex", "send it"), MessageIntent.parse("WhatsApp Alex saying send it"))
        assertEquals(MessageIntent.Reply("Sounds good."), MessageIntent.parse("Reply on WhatsApp saying Sounds good."))
        assertEquals(MessageIntent.Reply("Thanks.", "Alex"), MessageIntent.parse("Reply to Alex on WhatsApp, saying Thanks."))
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

    @Test fun uncertainDictationAsksForHelpLocallyWithoutGuessingADestination() {
        listOf("What's up Alex?", "What's up Alex saying I am on my way", "what stuck Alex saying I am here",
            "Then the what stack message to Alex saying hello", "Text Jo saying lunch at 12").forEach {
            assertEquals(it, MessageIntent.Help, MessageIntent.parse(it))
        }
        assertNull(MessageIntent.parse("What's up with the moon?"))
        assertNull(MessageIntent.parse("What does saying hello mean?"))
        listOf("bend it", "sent it", "send it or cancel", "don't send it").forEach {
            assertNotEquals(MessageIntent.Confirm, MessageIntent.parse(it))
        }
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

    @Test fun accountsAndModelsAreSeparateRequirements() {
        assertFalse(AssistantConfig().readyForVoice)
        assertFalse(AssistantConfig(provider = Provider.CHATGPT, apiKey = "sample", model = "test").readyForVoice)
        assertTrue(AssistantConfig(provider = Provider.CHATGPT, chatGpt = "test", model = "test").readyForVoice)
        assertFalse(AssistantConfig(provider = Provider.OPENAI, chatGpt = "test", model = "test").readyForVoice)
        assertFalse(AssistantConfig(provider = Provider.OPENAI_COMPATIBLE, model = "local", baseUrl = "").readyForVoice)
    }
}
