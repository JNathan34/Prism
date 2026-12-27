// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.macedonga.visor.VisorApp
import com.macedonga.visor.ui.allows

/** Provenance for a redacted classic call port. The device name is only display text. */
internal data class CallEndpoint(val address: String, val name: String, val carryingAudio: Boolean)

internal fun Context.classicEndpoint(): CallEndpoint? =
    (applicationContext as? VisorApp)?.classicCalls?.read()

/**
 * Some Android audio servers omit Bluetooth addresses. Only use Android's active Hands-Free
 * Profile when it reports a single bonded device and Android has a single classic call port.
 * Verify the SCO link to that very device again before starting the microphone. Never infer
 * identity from a product name, the last broadcast, a list of paired devices or a port number.
 */
internal class ClassicCalls(private val app: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val adapter get() = app.getSystemService(BluetoothManager::class.java).adapter
    private var binding: Binding? = null
    private var lastUse = 0L
    private var onProfile: (() -> Unit)? = null

    /** Exactly one foreground watcher can own the microphone at a time. */
    @Synchronized fun observe(callback: () -> Unit): AutoCloseable {
        onProfile = callback
        return AutoCloseable {
            synchronized(this) { if (onProfile === callback) onProfile = null }
        }
    }

    private fun profileChanged() {
        val callback = onProfile ?: return
        handler.post { if (synchronized(this) { onProfile === callback }) callback() }
    }

    private inner class Binding : BluetoothProfile.ServiceListener {
        var pendingSince = SystemClock.elapsedRealtime()
        var proxy: BluetoothHeadset? = null
        override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
            if (profile != BluetoothProfile.HEADSET || service !is BluetoothHeadset) return
            synchronized(this@ClassicCalls) {
                if (binding === this) {
                    proxy = service
                    profileChanged()
                } else runCatching { adapter?.closeProfileProxy(profile, service) }
            }
        }
        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HEADSET) synchronized(this@ClassicCalls) {
                if (binding === this) {
                    proxy = null
                    pendingSince = SystemClock.elapsedRealtime()
                    profileChanged()
                }
            }
        }
    }

    private val retire = object : Runnable {
        override fun run() {
            val old = synchronized(this@ClassicCalls) {
                val left = 25_000L - (SystemClock.elapsedRealtime() - lastUse)
                if (left > 0) {
                    handler.postDelayed(this, left)
                    return
                }
                binding?.proxy.also { binding = null }
            }
            if (old != null) runCatching { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, old) }
        }
    }

    @SuppressLint("MissingPermission") // The public check is repeated for each read. Revocation also fails closed.
    fun read(): CallEndpoint? {
        if (!app.allows(Manifest.permission.BLUETOOTH_CONNECT)) return null
        return runCatching {
            val radio = adapter ?: return null
            if (!radio.isEnabled) return null
            val profile = synchronized(this) {
                lastUse = SystemClock.elapsedRealtime()
                if (binding?.let { it.proxy == null && lastUse - it.pendingSince >= 15_000 } == true) binding = null
                if (binding == null) {
                    val next = Binding()
                    binding = next
                    if (!runCatching { radio.getProfileProxy(app, next, BluetoothProfile.HEADSET) }.getOrDefault(false))
                        binding = null
                    handler.removeCallbacks(retire)
                    handler.postDelayed(retire, 25_000)
                }
                binding?.proxy
            } ?: return null
            val single = profile.connectedDevices.singleOrNull() ?: return null
            if (single.bondState != BluetoothDevice.BOND_BONDED ||
                profile.getConnectionState(single) != BluetoothProfile.STATE_CONNECTED) return null
            val id = headsetIdentity(single.address) ?: return null
            CallEndpoint(id, single.name.orEmpty().take(80), profile.isAudioConnected(single))
        }.getOrNull()
    }
}

internal fun AudioChoice.matchesProfile(endpoint: CallEndpoint?, requireAudio: Boolean): Boolean =
    viaProfile && bluetooth && identity != null && endpoint?.address == identity &&
        (!requireAudio || endpoint.carryingAudio)
