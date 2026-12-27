// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import com.macedonga.visor.settings.Need
import com.macedonga.visor.ui.allows
import java.util.UUID

/** An explicit grant is for one saved media headset. Changing it revokes existing actions. */
internal data class AutoGrant(val headset: SavedHeadset, val token: String, val paused: Boolean)

internal class AutoListen(private val context: Context) {
    private val prefs = context.getSharedPreferences("prism_headset", Context.MODE_PRIVATE)
    private fun saved() = headsetIdentity(prefs.getString("address", null))?.let {
        SavedHeadset(it, prefs.getString("name", null) ?: "Wayfarer")
    }

    fun read(): AutoGrant? {
        val target = saved() ?: return null
        // A 0.4 grant covered only the glasses microphone. Require a fresh tap before
        // opening the phone mic, including after an upgrade, process restart or reboot.
        if (!prefs.getBoolean("phone_mic_approved", false)) return null
        val token = prefs.getString("auto_token", null)?.takeIf { it.isNotBlank() } ?: return null
        if (prefs.getString("auto_address", null) != target.address) return null
        return AutoGrant(target, token, prefs.getBoolean("auto_paused", false))
    }

    fun allowed() = savedRoute(context) == Route.COMPANION && canShowVoice(context) &&
        Need.MIC.granted(context) && context.allows(Manifest.permission.BLUETOOTH_CONNECT)

    /** Only the explicit setup and hands-free actions can create a grant. */
    fun enable(target: SavedHeadset): AutoGrant? {
        if (target != saved() || !allowed()) return null
        val grant = AutoGrant(target, UUID.randomUUID().toString(), false)
        prefs.edit {
            putString("auto_token", grant.token)
            putBoolean("phone_mic_approved", true)
            putString("auto_address", target.address)
            remove("auto_paused")
        }
        reminders(true)
        dismissReminder()
        return grant
    }

    fun pause(token: String, paused: Boolean) {
        if (read()?.token == token) prefs.edit { putBoolean("auto_paused", paused) }
    }

    fun clear() {
        if (!prefs.contains("auto_token")) return
        prefs.edit {
            remove("auto_address")
            remove("auto_token")
            remove("phone_mic_approved")
            remove("auto_paused")
        }
        reminders(false)
        dismissReminder()
    }

    // Keep the manifest receiver dormant on a normal install. Audio callbacks still work
    // during a running session on devices that restrict Bluetooth broadcasts.
    private fun reminders(on: Boolean) {
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, GlassesConnectionReceiver::class.java),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    fun dismissReminder() = context.getSystemService(NotificationManager::class.java).cancel(REMINDER)

    companion object {
        const val REMINDER = 43
        const val ENABLE = "prism.enable_auto"
        const val RESTORE = "prism.restore_auto"
        const val RESUME = "prism.resume_auto"
        const val DISABLE = "prism.disable_auto"
        const val PAUSE = "prism.pause_auto"
        const val UNPAUSE = "prism.unpause_auto"
        const val TOKEN = "auto_token"
    }
}

enum class Standby(val explanation: String) {
    AWAY("Mic off. Listening starts when the glasses connect for media audio."),
    PAUSED("Mic off. Resume to listen when your glasses connect."),
    SYSTEM_MUTED("Mic off. Android has muted the microphone."),
    BUSY("Mic off. Waiting for the current call to end."),
    SETTLING("Mic off. Checking the glasses’ media connection."),
    RETRYING("Mic off. Reconnecting voice…"),
    BLOCKED("Mic off. Retrying automatically. Check Media audio and microphone access."),
    SETUP("Mic off. Finish connecting an assistant in Prism."),
}

internal sealed interface ConnectionStep {
    data object Keep : ConnectionStep
    data class Wait(val status: Standby, val checkInMs: Long? = null) : ConnectionStep
    data class Open(val device: AudioChoice) : ConnectionStep
}

/**
 * Pure, monotonic-time connection policy. A notification or Bluetooth broadcast is only a hint.
 * The current media route must still uniquely match the saved device on every reconciliation.
 */
internal class ConnectionPolicy(private val target: SavedHeadset) {
    private var candidate: AudioChoice? = null
    private var stableAt = 0L
    private var failures = 0
    private var retryAt = 0L
    private var healthySince: Long? = null

    fun retryNow() {
        failures = 0
        retryAt = 0L
        stableAt = 0L
    }

    fun interrupted(now: Long) {
        healthySince = null
        failures++
        retryAt = now + when (failures) {
            1 -> 1_500L
            2 -> 4_000L
            3 -> 12_000L
            4 -> 120_000L
            else -> 300_000L
        }
    }

    fun evaluate(
        now: Long, devices: List<AudioChoice>, running: AudioChoice?, paused: Boolean, busy: Boolean,
        systemMuted: Boolean = false,
    ): ConnectionStep {
        val match = target.audio(devices)
        if (match != candidate) {
            candidate = match
            healthySince = null
            retryNow()
            stableAt = now + SETTLE
        }
        if (paused) return ConnectionStep.Wait(Standby.PAUSED)
        if (match == null) return ConnectionStep.Wait(Standby.AWAY)
        if (systemMuted) return ConnectionStep.Wait(Standby.SYSTEM_MUTED)
        if (busy) {
            healthySince = null
            retryNow()
            stableAt = now + SETTLE
            return ConnectionStep.Wait(Standby.BUSY)
        }
        if (running == match) {
            val since = healthySince
            if (since == null) healthySince = now
            else if (now - since >= 15_000) retryNow()
            return ConnectionStep.Keep
        }
        if (retryAt > now) return ConnectionStep.Wait(
            if (failures >= 4) Standby.BLOCKED else Standby.RETRYING, retryAt - now)
        if (stableAt > now) return ConnectionStep.Wait(Standby.SETTLING, stableAt - now)
        // Release the old route before preparing a new port, even if it has the same address.
        if (running != null) return ConnectionStep.Wait(Standby.SETTLING, SETTLE)
        return ConnectionStep.Open(match)
    }

    private companion object { const val SETTLE = 450L }
}
