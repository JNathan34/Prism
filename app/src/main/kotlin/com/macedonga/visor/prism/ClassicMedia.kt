// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.macedonga.visor.VisorApp
import com.macedonga.visor.ui.allows

/** Provenance for a redacted classic media port. The device name is only display text. */
internal data class MediaEndpoint(val address: String, val name: String)

internal fun Context.classicEndpoint(): MediaEndpoint? =
    (applicationContext as? VisorApp)?.classicMedia?.read()

/**
 * Android can hide the address on media ports. Use a single connected, bonded A2DP device
 * to identify a single A2DP output. A name, pairing or broadcast alone never suffices.
 */
internal class ClassicMedia(private val app: Context) {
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
        var proxy: BluetoothA2dp? = null
        override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
            if (profile != BluetoothProfile.A2DP || service !is BluetoothA2dp) return
            synchronized(this@ClassicMedia) {
                if (binding === this) {
                    proxy = service
                    profileChanged()
                } else runCatching { adapter?.closeProfileProxy(profile, service) }
            }
        }
        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) synchronized(this@ClassicMedia) {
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
            val old = synchronized(this@ClassicMedia) {
                val left = 25_000L - (SystemClock.elapsedRealtime() - lastUse)
                if (left > 0) {
                    handler.postDelayed(this, left)
                    return
                }
                binding?.proxy.also { binding = null }
            }
            if (old != null) runCatching { adapter?.closeProfileProxy(BluetoothProfile.A2DP, old) }
        }
    }

    @SuppressLint("MissingPermission") // The public check is repeated for each read. Revocation also fails closed.
    fun read(): MediaEndpoint? {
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
                    if (!runCatching { radio.getProfileProxy(app, next, BluetoothProfile.A2DP) }.getOrDefault(false))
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
            MediaEndpoint(id, single.name.orEmpty().take(80))
        }.getOrNull()
    }
}
