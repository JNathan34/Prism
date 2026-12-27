// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.assistant.VisualQuestion
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class AssistantPolicyTest {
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
}
