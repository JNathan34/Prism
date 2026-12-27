// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.assistant.AssistantConfig
import com.macedonga.visor.core.assistant.ModelRefused
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.Refusal
import com.macedonga.visor.core.assistant.VisualQuestion
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class AssistantPolicyTest {
    @Test fun wakeNameHasOneLiteralPrefixAndOneSafeAcousticEntry() {
        val jarvis = requireNotNull(WakeName.parse("  HEY jaRvIS  "))
        assertSame(WakeName.JARVIS, jarvis)
        assertSame(WakeName.META, WakeName.parse("meta"))
        assertEquals("Hey Jarvis", jarvis.phrase)
        assertEquals("what am I looking at?", jarvis.remove("Hey, Jarvis, what am I looking at?"))
        assertEquals("", jarvis.remove("Hey Jarvis."))
        assertEquals("what time is it", jarvis.remove("Hayjarvis what time is it"))
        assertNull(jarvis.remove("Heyjarvison"))
        assertNull(WakeName.parse("Day")?.remove("Heyday"))
        assertEquals("go", jarvis.verify("Page Arvis, go") { "Hey, Jarvis, go" })
        assertNull(jarvis.verify("Page Arvis, go") { "Page Arvis, go" })
        for (unclear in listOf("Hey Jervice", "Hayjavas", "Hey, Jarm")) {
            assertNull(jarvis.verify(unclear + ", go") { unclear + ", go" })
            assertEquals("go", jarvis.verify(unclear + ", go") { "Hey Jarvis, go" })
        }
        assertNull(jarvis.verify("Hage, what am I looking at?") { "What am I looking at?" })
        assertEquals("What am I looking at?", jarvis.verify("Hage, what am I looking at?") {
            "Hey Jarvis, What am I looking at?"
        })
        for (text in listOf("I said Hey Jarvis, go", "Jarvis", "Hey Jarvison go", "hey meta", "Jarvis Avenue",
            "a jar of this", "Hey, Charlie", "tell Sam, Hey Jarvis, go", "Hey Travis")) {
            assertNull(text, jarvis.verify(text) { error("An unrelated phrase must not get a retry") })
        }
        for (wrong in listOf("", "   ", "123", "Hi", "hey a", "test/name", "another name", "Cod@y", "Jarvis\n@HEY",
            "hey Alex1", "A".repeat(17), "A\bA", "L+test")) assertNull(wrong, WakeName.parse(wrong))
        assertEquals("switch to ChatGPT", jarvis.localJarvis("Harvis switch to ChatGPT", "Harvis switched to chat GPT"))
        assertNull(jarvis.localJarvis("Harvis switch to ChatGPT", "Harvis switch to Gemini"))
        for (turn in listOf("confirm switch", "send it", "What am I looking at?", "turn on the light",
            "WhatsApp Dan saying hello", "switch to ChatGPT and send a message", "cancel")) {
            assertNull(jarvis.localJarvis("Harvis " + turn, "Harvis " + turn))
        }
        assertNull(WakeName.META.localJarvis("Harvis switch to Gemini", "Harvis switch to Gemini"))
        val vocab = File("src/main/assets/voice/name-pieces.tsv")
        for (name in listOf("Jarvis", "Prism", "Cody", "Alexa", "Computer", "Xylophone", "Jamie", "JacOb")) {
            val keyword = requireNotNull(WakeName.parse(name)).keywords(vocab.inputStream())
            assertEquals("▁HEY▁" + name.uppercase() + "@PRISM-NAME", keyword.replace(" ", ""))
            assertTrue(keyword.none { it == '\n' || it == '/' })
        }
        assertFalse(jarvis.selected("HEY-META"))
        assertFalse(WakeName.META.selected("PRISM-NAME"))
    }

    @Test fun quickAnswersMatchOnlyStandaloneQuestionsAndUseThePhoneTimezone() {
        val midnight = ZonedDateTime.parse("2026-12-01T00:00:00Z[Europe/London]")
        assertEquals("It’s midnight.", instantReply("What time is it?", midnight))
        assertEquals("It’s twelve oh three P M.", instantReply("What’s the time?", midnight.plusHours(12).plusMinutes(3)))
        assertEquals("It’s one fourteen P M.", instantReply("Tell me the time", midnight.plusHours(13).plusMinutes(14)))
        assertEquals("It’s Tuesday, the first of December.", instantReply("What day is it?", midnight))
        assertEquals("It’s noon.", instantReply("What time is it?", midnight.plusHours(12)))
        assertEquals("It’s eleven fifty-nine P M.", instantReply("Time please", midnight.minusMinutes(1)))
        assertEquals("It’s eight forty A M.", instantReply("What is the time?", midnight.plusMinutes(520)))
        assertEquals("It’s Monday, the thirtieth of November.", instantReply("What's the date?", midnight.minusDays(1)))
        assertEquals("It’s Thursday, the thirty-first of December.", instantReply("What is the date?", midnight.plusDays(30)))
        assertEquals("Yes, I can hear you.", instantReply("Can you hear me?"))
        for (words in listOf("what time is it in Hong Kong", "Who can you hear me talking to?",
            "Tell Kate what day is it", "What time is it and when does the shop close?", "send it"))
            assertNull(words, instantReply(words))
    }

    @Test fun incompleteAccountsGiveASpecificPrivateNotification() {
        val chat = AssistantConfig(provider = Provider.CHATGPT, chatGpt = "")
        assertTrue(chat.voiceSetupHelp(false).contains("Sign in"))
        val custom = AssistantConfig(provider = Provider.OPENAI_COMPATIBLE, baseUrl = "")
        assertTrue(custom.voiceSetupHelp(true).contains("server address"))
        val ready = custom.copy(model = "any", baseUrl = "https://secret.invalid", apiKey = "private")
        val blocked = ready.voiceSetupHelp(false)
        assertTrue(blocked.contains("Review sharing"))
        assertFalse(blocked.contains("secret"))
        assertFalse(blocked.contains("private"))
        assertTrue(ready.copy(model = "").voiceSetupHelp(true).contains("model"))
        assertTrue(AssistantConfig(provider = Provider.GEMINI, apiKey = "").voiceSetupHelp(true).contains("key"))
    }

    @Test fun cameraOnlyMatchesExplicitVisualQuestions() {
        for (words in listOf("What am I looking at?", "What am I looking at right now?", "Describe what’s in front of me.",
            "What can you see?", "Please read this sign", "What is this?", "Identify this.", "What does this label say?",
            "What’s in front of me?", "Can you tell me what is this?",
            "Describe the scene", "What I'm looking at?", "Read this sign please", "What do you see through my glasses?"))
            assertTrue(words, VisualQuestion.matches(words))
        for (words in listOf("What am I doing tomorrow?", "Does this seem normal?", "What am I looking at spending?",
            "Look up a recipe", "Read the news", "Show my photos", "I heard you ask what am I looking at",
            "WhatsApp Jake saying what can you see?", "what can you see on my phone", "What did you see yesterday?",
            "Tell Tom what is this", "I see a cat", "Translate this sentence for me.", "The sign says what am I looking at.",
            "What is this word in French?", "Hey Jarvis what am I looking at", "What can you see and send it",
            "Describe the scene " + "a".repeat(5000), "", "What's the time?"))
            assertFalse(words, VisualQuestion.matches(words))
    }

    @Test fun errorFeedbackIsSpecificWithoutReadingServerDetailsAloud() {
        val chat = Provider.CHATGPT
        val sample = "an untrusted server response"
        assertTrue(spokenFailure(ModelRefused(401, sample, null), chat).contains("Sign in"))
        assertTrue(spokenFailure(ModelRefused(401, sample, Refusal.KEY), Provider.GEMINI).contains("key"))
        assertTrue(spokenFailure(ModelRefused(400, sample, null), chat, true).contains("image support"))
        assertTrue(spokenFailure(ModelRefused(429, sample, Refusal.LIMIT), chat).contains("usage"))
        assertTrue(spokenFailure(UnknownHostException(sample), chat).contains("internet"))
        assertTrue(spokenFailure(SocketTimeoutException(sample), chat).contains("too long"))
        for (e in listOf(IllegalStateException(sample), ModelRefused(400, sample, null), UnknownHostException(sample),
            SocketTimeoutException(sample))) assertFalse(spokenFailure(e, chat).contains(sample))
    }
}
