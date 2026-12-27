// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import androidx.core.content.edit
import com.macedonga.visor.setup.NearbyPair
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A user-selected Bluetooth device. A bond alone says nothing about whether media is connected. */
data class SavedHeadset(val address: String, val name: String) {
    fun audio(devices: List<AudioChoice>): AudioChoice? =
        devices.singleOrNull { it.bluetooth && it.identity == address }
}

@Singleton
class HeadsetPreference @Inject constructor(@ApplicationContext private val app: Context) {
    private val prefs = app.getSharedPreferences("prism_headset", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(headsetIdentity(prefs.getString("address", null))?.let {
        SavedHeadset(it, prefs.getString("name", null) ?: "Wayfarer")
    })
    val target = current.asStateFlow()

    fun save(address: String?, name: String): Boolean {
        val mac = headsetIdentity(address) ?: return false
        val next = SavedHeadset(mac, name.take(80).ifBlank { "Wayfarer" })
        if (current.value?.address != mac) clearShortcut()
        prefs.edit {
            putString("address", mac)
            putString("name", next.name)
        }
        current.value = next
        return true
    }

    fun forget() {
        clearShortcut()
        prefs.edit { clear() }
        current.value = null
    }

    private fun clearShortcut() {
        AutoListen(app).clear()
        GlassesVision.clear(app)
        app.getSharedPreferences("quick_talk", Context.MODE_PRIVATE).edit {
            remove("headset")
            remove("phone_mic_approved")
            remove("wake")
        }
    }
}

internal fun pairingCandidates(
    seen: List<NearbyPair>, bonded: List<NearbyPair>, audio: List<AudioChoice>, saved: SavedHeadset?,
): List<NearbyPair> {
    val active = audio.filter { it.bluetooth }.mapNotNull { it.identity }.toSet()
    val known = bonded.map { it.address }.toSet()
    return (seen + bonded).distinctBy { it.address }.filter {
        it.address !in active && it.address != saved?.address
    }.map { if (it.address in known) it.copy(bonded = true) else it }
        .sortedWith(compareByDescending<NearbyPair> { it.pairing }.thenByDescending { it.rssi ?: -200 })
}
