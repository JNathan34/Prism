package com.macedonga.visor.connection

import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import androidx.annotation.RequiresApi
import com.macedonga.visor.core.identity.IdentityStore
import com.macedonga.visor.prism.directGlasses
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private val addressPattern = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")
private val placeholders = setOf("02:00:00:00:00:00", "00:00:00:00:00:00", "FF:FF:FF:FF:FF:FF")

/** No aliases, redacted addresses or broadcasts, including when validating a backup off device. */
internal fun controllerAddress(address: String?): Boolean =
    address?.uppercase()?.let { addressPattern.matches(it) && it !in placeholders } == true

internal fun matchesController(glasses: String?, event: String?): Boolean =
    controllerAddress(glasses) && glasses.equals(event, true)

/**
 * Bound by the system when the associated glasses appear, so the connection starts even with Prism in the background.
 * Nothing is done when they disappear: the reconnect ladder handles that.
 */
@AndroidEntryPoint
class GlassesPresence : CompanionDeviceService() {

    @Inject lateinit var store: IdentityStore
    private val checks = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        checks.cancel()
        super.onDestroy()
    }

    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (event.event != DevicePresenceEvent.EVENT_BLE_APPEARED && event.event != DevicePresenceEvent.EVENT_BT_CONNECTED) return
        val address = runCatching {
            getSystemService(CompanionDeviceManager::class.java).myAssociations
                .firstOrNull { it.id == event.associationId }?.deviceMacAddress?.toString()
        }.getOrNull()
        appeared(address)
    }

    @RequiresApi(33)
    @Deprecated("Android 13–15 reports associations here")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) = appeared(associationInfo.deviceMacAddress?.toString())

    // Before Android 13, the association is known by its address.
    @Deprecated("Android 12 reports addresses here")
    override fun onDeviceAppeared(address: String) = appeared(address)

    private fun appeared(address: String?) {
        if (!controllerAddress(address) || GlassesService.stoppedByUser || !directGlasses()) return
        checks.launch {
            val current = runCatching { store.chosen() }.getOrNull() ?: return@launch
            if (matchesController(current.glassesAddress, address)) {
                // Re-check pause, permissions and route after the asynchronous Keystore read.
                GlassesService.resumeIfAllowed(this@GlassesPresence)
            }
        }
    }
}
