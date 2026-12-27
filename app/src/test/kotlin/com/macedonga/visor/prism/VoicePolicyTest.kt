// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.assistant.AssistantConfig
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.setup.NearbyPair
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class VoicePolicyTest {
    @Test fun headsetChoiceMatchesAddressEvenIfPortsChangeAndNamesCollide() {
        val target = SavedHeadset("AA:BB:CC:00:11:22", "Wayfarer")
        val selected = AudioChoice(7, target.name, true, target.address)
        val other = selected.copy(id = 5, identity = "AA:BB:CC:00:11:33")
        assertEquals(selected, target.audio(listOf(other, selected)))
        assertNull(target.audio(listOf(other)))
        assertNull(target.audio(listOf(selected.copy(identity = null))))
        assertNull(target.audio(listOf(selected.copy(bluetooth = false))))
        assertNull(target.audio(listOf(selected, selected.copy(id = 9))))
        assertEquals(selected.copy(id = 19), target.audio(listOf(selected.copy(id = 19))))
    }

    @Test fun pairingListCombinesBondAndAdvertisementWithoutReofferingActiveOrSavedDevices() {
        val first = NearbyPair("A", "Wayfarer", -60, pairing = false, bonded = false)
        val next = first.copy(address = "B", pairing = true, rssi = -80)
        val list = pairingCandidates(listOf(first, next, first.copy(address = "C"), first.copy(address = "D")),
            listOf(first.copy(rssi = null, bonded = true)), listOf(AudioChoice(3, "Ray-Ban", true, "C")),
            SavedHeadset("D", "Wayfarer"))
        assertEquals(listOf(next, first.copy(bonded = true)), list)
    }

    @Test fun acousticResultStillRequiresARecognisedPrefix() {
        assertEquals("What is this?", WakeWords.afterWake("Hey, Meta! What is this?"))
        assertEquals("", WakeWords.afterWake("Hey Meta."))
        assertEquals("Watsapp Alex saying hi", WakeWords.afterWake("Hey MetaWatsapp Alex saying hi"))
        assertNull(WakeWords.afterWake("Before Hey Meta, tell me something"))
        assertNull(WakeWords.afterWake("Hey Matthew"))
        assertNull(WakeWords.verifyHomophone("Hey, meda send it") { "Hey Meta confirm send" })
        assertNull(WakeWords.verifyHomophone("Hay Meta") { "Hey Meta" })
        assertNull(WakeWords.verifyHomophone("The switch was red") { "Hey Meta what is red" })
        assertEquals("which assistant am I using", WakeWords.verifyHomophone("hay meta, which assists into my using") {
            "Hey Meta, which assistant am I using"
        })
        assertEquals("switched to Claude", WakeWords.verifyHomophone("pay matter switch to Claud") {
            "A meta switched to Claude"
        })
        assertNull(WakeWords.afterWake("Hey Metaphor"))
        assertNull(WakeWords.afterWake("They met a man in Paris."))
        assertNull(WakeWords.afterWake("He met a friend on the bus."))
        assertNull(WakeWords.afterWake("Hey meter, how far?"))
        assertNull(WakeWords.afterWake("Hey Metallica, what is your name?"))
        assertNull(WakeWords.afterWake("Amen."))
        assertNull(WakeWords.verifyHomophone("Hey meter, how far?") { "A meter, how far?" })
        assertEquals("what time is it?", WakeWords.verifyHomophone("He meter what time is it?") {
            "A meta what time is it?"
        })
        assertEquals("what time is it?", WakeWords.afterWake("Ameta, what time is it?"))
        assertTrue(WakeWords.stop("Stop listening."))
        assertFalse(WakeWords.stop("WhatsApp Alex saying stop listening"))
    }

    @Test fun twoUncertainWakeSpellingsCanOnlySuggestTheSameLocalAction() {
        assertEquals("switch to Claude", WakeWords.verifyHomophone("Hey Mata switch to Claude") {
            "Hay Meta switched to Cloud"
        })
        assertTrue(VoiceSwitch.sameLocalRequest("switch to assistant too", "switch to shortcut 2"))
        assertFalse(VoiceSwitch.sameLocalRequest("switch to assistant three", "switch to Gemini"))
        assertTrue(VoiceSwitch.sameLocalRequest("which a system am I using", "what assistant am I using"))
        assertNull(WakeWords.verifyHomophone("Hey Mata switch to Grok") { "Hay Meta switch to Groq" })
        for (text in listOf("what time is it", "confirm switch", "send it", "send a WhatsApp message",
            "switch to Claude and then open the camera", "change the subject")) {
            assertNull(text, WakeWords.verifyHomophone("Hey Mata $text") { "Hay Meta $text" })
        }
        assertNull(WakeWords.afterWake("Hey metal, how are you?"))
        assertEquals("can you hear me", WakeWords.afterWake("HeyMeta, can you hear me"))
        assertTrue(WakeWords.stop("Stopped listening."))
    }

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
        val uncertain = "What's up Alex saying I am on my way."
        val draft = "WhatsApp Alex saying I am on my way."
        assertEquals(draft, WakeWords.recoverDraft(uncertain) { draft })
        val other = "What's up Jo Alex saying I am on my way."
        assertEquals(other, WakeWords.recoverDraft(other) { draft })
        assertEquals(uncertain, WakeWords.recoverDraft(uncertain) { "WhatsApp Sam saying I am on my way." })
        assertEquals(uncertain, WakeWords.recoverDraft(uncertain) { "WhatsApp Alex saying I am staying." })
        assertEquals(uncertain, WakeWords.recoverDraft(uncertain) { "Send it." })
        assertEquals("bend it", WakeWords.recoverDraft("bend it") { "Send it." })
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
