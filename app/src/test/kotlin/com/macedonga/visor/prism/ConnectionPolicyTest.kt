// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import org.junit.Assert.*
import org.junit.Test

class ConnectionPolicyTest {
    private val target = SavedHeadset("AA:BB:CC:11:22:33", "Wayfarer")
    private val glasses = AudioChoice(12, target.name, true, target.address)
    private val sameName = glasses.copy(id = 13, identity = "AA:BB:CC:11:22:34")
    private val phone = AudioChoice(0, "Phone", false)
    private val policy = ConnectionPolicy(target)
    private fun step(time: Long, vararg choices: AudioChoice, current: AudioChoice? = null,
                     mute: Boolean = false, busy: Boolean = false) =
        policy.evaluate(time, choices.toList(), current, mute, busy)
    private fun ConnectionStep.waitFor(status: Standby) =
        assertEquals(status, (this as ConnectionStep.Wait).status)

    @Test fun coldStartWrongDeviceAndHiddenIdentitiesStaySilent() {
        step(0, phone).waitFor(Standby.AWAY)
        step(1000, phone, sameName).waitFor(Standby.AWAY)
        step(2000, glasses.copy(identity = null)).waitFor(Standby.AWAY)
        step(3000, glasses.copy(bluetooth = false)).waitFor(Standby.AWAY)
        step(4000, glasses, glasses.copy(id = 22)).waitFor(Standby.AWAY)
        step(5000, phone, sameName, glasses).waitFor(Standby.SETTLING)
        assertEquals(ConnectionStep.Open(glasses), step(5500, phone, sameName, glasses))
    }

    @Test fun disconnectStopsImmediatelyAndReplugOpensExactlyTheReboundPort() {
        step(0, glasses).waitFor(Standby.SETTLING)
        assertEquals(ConnectionStep.Open(glasses), step(450, glasses))
        repeat(40) {
            assertSame(ConnectionStep.Keep, step(500L + it, glasses, sameName, current = glasses))
        }
        step(550, phone, sameName, current = glasses).waitFor(Standby.AWAY)
        val next = glasses.copy(id = 82)
        step(600, next).waitFor(Standby.SETTLING)
        step(1049, next).waitFor(Standby.SETTLING)
        assertEquals(ConnectionStep.Open(next), step(1050, next))
        step(1051, sameName.copy(id = 82), current = next).waitFor(Standby.AWAY)
    }

    @Test fun flappingConnectionsNeverStartAndSwappedPortsStopFirst() {
        repeat(50) {
            step(it * 500L, glasses).waitFor(Standby.SETTLING)
            step(it * 500L + 410).waitFor(Standby.AWAY)
        }
        step(26_000, glasses).waitFor(Standby.SETTLING)
        val otherPort = glasses.copy(id = 270)
        step(26_600, otherPort, current = glasses).waitFor(Standby.SETTLING)
        assertEquals(ConnectionStep.Open(otherPort), step(27_100, otherPort))
    }

    @Test fun pausePersistsAcrossRemovalAndReconnect() {
        step(0, glasses).waitFor(Standby.SETTLING)
        step(800, glasses, current = glasses, mute = true).waitFor(Standby.PAUSED)
        step(900, mute = true).waitFor(Standby.PAUSED)
        step(1500, glasses, mute = true).waitFor(Standby.PAUSED)
        step(20_000, glasses, mute = true).waitFor(Standby.PAUSED)
        assertEquals(ConnectionStep.Open(glasses), step(20_100, glasses))
    }

    @Test fun aPhoneCallDefersOpeningAndInterruptsAnActiveSession() {
        step(0, glasses, busy = true).waitFor(Standby.BUSY)
        step(3000, glasses, busy = true).waitFor(Standby.BUSY)
        step(3300, glasses).waitFor(Standby.SETTLING)
        assertEquals(ConnectionStep.Open(glasses), step(3500, glasses))
        step(3900, glasses, current = glasses, busy = true).waitFor(Standby.BUSY)
        step(4600, glasses, busy = true).waitFor(Standby.BUSY)
        assertEquals(ConnectionStep.Open(glasses), step(5300, glasses))
    }

    @Test fun systemMicrophoneMuteStopsCaptureWithoutClearingUserPause() {
        step(0, glasses)
        policy.evaluate(1000, listOf(glasses), glasses, paused = false, busy = false, systemMuted = true)
            .waitFor(Standby.SYSTEM_MUTED)
        policy.evaluate(2000, listOf(glasses), null, paused = true, busy = false, systemMuted = true)
            .waitFor(Standby.PAUSED)
        step(3000, glasses, mute = true).waitFor(Standby.PAUSED)
        assertEquals(ConnectionStep.Open(glasses), step(4000, glasses))
    }

    @Test fun failedRouteWaitsThenRetriesAndRecoversEarlierOnNewConnection() {
        step(0, glasses)
        var time = 800L
        for (delay in listOf(1500, 4000, 12_000)) {
            assertEquals(ConnectionStep.Open(glasses), step(time, glasses))
            policy.interrupted(time)
            assertEquals(ConnectionStep.Wait(Standby.RETRYING, delay.toLong()), step(time, glasses))
            time += delay
        }
        policy.interrupted(time)
        step(time + 100_000, glasses).waitFor(Standby.BLOCKED)
        assertEquals(ConnectionStep.Open(glasses), step(time + 120_000, glasses))
        policy.interrupted(time + 120_000)
        assertEquals(ConnectionStep.Wait(Standby.BLOCKED, 300_000L), step(time + 120_000, glasses))
        policy.retryNow()
        assertEquals(ConnectionStep.Open(glasses), step(time + 200_000, glasses))
        repeat(4) { policy.interrupted(time + 201_000) }
        step(time + 202_000, glasses).waitFor(Standby.BLOCKED)
        step(time + 203_000).waitFor(Standby.AWAY)
        step(time + 204_000, glasses).waitFor(Standby.SETTLING)
        assertEquals(ConnectionStep.Open(glasses), step(time + 205_000, glasses))
    }

    @Test fun successfulSessionResetsTheRetryBudget() {
        step(0, glasses)
        repeat(3) { policy.interrupted(1200) }
        assertEquals(ConnectionStep.Open(glasses), step(14_000, glasses))
        step(14_500, glasses, current = glasses)
        step(32_000, glasses, current = glasses)
        policy.interrupted(34_000)
        assertEquals(ConnectionStep.Wait(Standby.RETRYING, 1500), step(34_000, glasses))
    }
}
