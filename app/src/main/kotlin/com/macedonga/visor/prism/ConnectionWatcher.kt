// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class ConnectionSignal { REFRESH, PROFILE_CONNECTED, PROFILE_LOST }

/**
 * Owned by the microphone foreground service that the user started. No Bluetooth scans, alarms,
 * polling wake locks or background activity launches. Only a verified call route can open audio.
 */
internal class ConnectionWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val grant: AutoGrant,
    private val running: () -> AudioChoice?,
    private val authorised: () -> Boolean,
    private val open: (AudioChoice) -> Unit,
    private val waitFor: (Standby) -> Unit,
    private val stop: (String) -> Unit,
) : AutoCloseable {
    private val policy = ConnectionPolicy(grant.headset)
    private val auto = AutoListen(context)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)
    private var closed = false
    private var withdrawnPort: Int? = null
    private var profileUpdates: AutoCloseable? = null
    private var timer: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable { reconcile() }
    private val mode = AudioManager.OnModeChangedListener { changed() }
    private val privacy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = changed()
    }
    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (addedDevices.any { it.id == withdrawnPort && it.isSink }) withdrawnPort = null
            changed()
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val port = running()?.id
            if (port != null && removedDevices.any { it.id == port }) disconnected()
            else changed()
        }
    }

    fun start() {
        // Audio callbacks arrive when Samsung exposes or withdraws the call device, often later
        // than the classic Bluetooth connection event. Periodic reconciliation also covers missed events.
        profileUpdates = (context.applicationContext as? com.macedonga.visor.VisorApp)?.classicCalls?.observe(::changed)
        audio.registerAudioDeviceCallback(callback, handler)
        audio.addOnModeChangedListener(context.mainExecutor, mode)
        ContextCompat.registerReceiver(context, privacy, IntentFilter(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        reconcile()
    }

    fun changed() {
        if (closed) return
        // Release/acquire may themselves emit route/mode change callbacks. Never re-enter them.
        handler.removeCallbacks(check)
        handler.post(check)
    }

    fun disconnected() {
        if (closed) return
        // Samsung can leave the old port in availableCommunicationDevices briefly after a
        // disconnect. Keep it blocked until it disappears, is replaced, or reconnects for calls.
        withdrawnPort = running()?.id ?: grant.headset.audio(audioChoices(context))?.id ?: withdrawnPort
        policy.evaluate(now(), emptyList(), running(), paused = false, busy = false)
        waitFor(if (auto.read()?.paused == true) Standby.PAUSED else Standby.AWAY)
        changed()
    }

    fun signal(event: ConnectionSignal) {
        when (event) {
            ConnectionSignal.PROFILE_LOST -> disconnected()
            ConnectionSignal.PROFILE_CONNECTED -> {
                withdrawnPort = null
                changed()
            }
            ConnectionSignal.REFRESH -> changed()
        }
    }

    fun interrupted() {
        if (closed) return
        policy.interrupted(now())
        waitFor(Standby.RETRYING)
        changed()
    }

    fun retry() {
        policy.retryNow()
        reconcile()
    }

    fun pause(paused: Boolean) {
        auto.pause(grant.token, paused)
        if (!paused) policy.retryNow()
        reconcile()
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun reconcile() {
        if (closed || !scope.isActive) return
        timer?.cancel()
        val current = auto.read()
        if (current == null || grant.token != current.token || current.headset.address != grant.headset.address ||
            !auto.allowed()) {
            stop("Auto-listening ended. Check your saved glasses, assistant and permissions.")
            return
        }
        // Switching accounts may involve a browser round trip. Release the microphone and keep
        // the opt-in and its pause state. Recheck consent before every attempt to reopen audio.
        if (!authorised()) {
            waitFor(if (current.paused) Standby.PAUSED else Standby.SETUP)
            timer = scope.launch { delay(8_000); changed() }
            return
        }
        val available = if (runCatching { bluetooth.adapter?.isEnabled }.getOrNull() == true)
            audioChoices(context) else emptyList()
        if (available.none { it.id == withdrawnPort && it.identity == grant.headset.address }) withdrawnPort = null
        val devices = if (withdrawnPort == null) available else available.filterNot { it.id == withdrawnPort }
        val session = running()
        val audioMode = audio.mode
        val busy = audioMode != AudioManager.MODE_NORMAL &&
            !(session != null && audioMode == AudioManager.MODE_IN_COMMUNICATION)
        val step = policy.evaluate(now(), devices, session, current.paused, busy, audio.isMicrophoneMute)
        var next = if (session != null) 2_000L else 8_000L
        when (step) {
            ConnectionStep.Keep -> Unit
            is ConnectionStep.Wait -> {
                waitFor(step.status)
                if (step.checkInMs != null) next = minOf(step.checkInMs, 8_000L)
                else if (step.status == Standby.BUSY) next = 2_000L
            }
            is ConnectionStep.Open -> {
                next = 2_000L
                open(step.device)
            }
        }
        if (!closed) timer = scope.launch {
            delay(next)
            changed()
        }
    }

    override fun close() {
        closed = true
        profileUpdates?.close()
        profileUpdates = null
        timer?.cancel()
        handler.removeCallbacks(check)
        runCatching { context.unregisterReceiver(privacy) }
        runCatching { audio.unregisterAudioDeviceCallback(callback) }
        runCatching { audio.removeOnModeChangedListener(mode) }
    }
}
