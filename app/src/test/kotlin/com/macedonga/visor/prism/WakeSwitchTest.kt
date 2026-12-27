// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.settings.SettingsState
import com.macedonga.visor.settings.CWW_KEY
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WakeSwitchTest {
    private val hey = "wakeword_enabled"
    private val settings = SettingsState(readAt = 1, pair = "A", stored = mapOf(CWW_KEY to "true", hey to "false"))
    private val queued = settings.copy(pending = mapOf(hey to "true"))
    private val confirmed = settings.copy(readAt = 2, stored = settings.stored + (hey to "true"))

    @Test fun onlyDropsCustomAfterTheBuiltInPhraseHasBeenConfirmed() = runBlocking {
        val writes = mutableListOf<Pair<String, Boolean>>()
        val states = MutableStateFlow(settings)
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            restoreHeyMeta("A", states, { states.value.stored[hey] == "true" }, { key, on ->
                writes += key to on
                if (key == hey) states.value = queued
                true
            })
        }
        assertEquals(listOf(hey to true), writes)
        assertFalse(result.isCompleted)
        states.value = confirmed
        assertTrue(result.await())
        assertEquals(listOf(hey to true, CWW_KEY to false), writes)
    }

    @Test fun timeoutRefusalLinkLossAndReplacementNeverDisableTheWorkingPhrase() = runBlocking {
        for (after in listOf(queued, settings, settings.copy(kept = setOf(hey)),
            confirmed.copy(pair = "B"), confirmed.copy(readAt = null), confirmed.copy(unserved = true))) {
            val states = MutableStateFlow(settings)
            var count = 0
            val switched = restoreHeyMeta("A", states, { states.value.stored[hey] == "true" }, { key, on ->
                assertEquals(hey, key)
                assertTrue(on)
                count++
                states.value = after
                true
            }, timeoutMs = 50)
            assertFalse(switched)
            assertEquals(1, count)
        }
    }

    @Test fun aWorkingBuiltInPhraseNeedsOneWriteAndAnUnverifiedPairGetsNone() = runBlocking {
        val writes = mutableListOf<Pair<String, Boolean>>()
        val change: (String, Boolean) -> Boolean = { key, on -> writes += key to on; true }
        for (invalid in listOf(queued, confirmed.copy(unserved = true), confirmed.copy(pair = "B"))) {
            assertFalse(restoreHeyMeta("A", MutableStateFlow(invalid), { true }, change))
        }
        assertTrue(writes.isEmpty())
        assertTrue(restoreHeyMeta("A", MutableStateFlow(confirmed), { true }, change))
        assertEquals(listOf(CWW_KEY to false), writes)
    }
}
