// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.macedonga.visor.MainActivity
import com.macedonga.visor.connection.AfterUpdate
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.connection.matchesController
import com.macedonga.visor.phone.associateCompanion
import com.macedonga.visor.settings.Need
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The Android boundary, without a real identity, a headset, a provider key or network access. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ControllerLifecycleTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val book get() = app.getSharedPreferences("prism_routing", Context.MODE_PRIVATE)
    private val address = "5A:50:C0:AA:DB:EE"
    private val shade get() = app.getSystemService(NotificationManager::class.java)

    @Test fun noAndroidMicOrCameraCanBeRequestedByAnyPermissionGroup() {
        @Suppress("DEPRECATION")
        val manifest = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = manifest.requestedPermissions.orEmpty().toSet()
        assertTrue(Manifest.permission.BLUETOOTH_CONNECT in permissions)
        assertTrue(Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE in permissions)
        assertTrue(Manifest.permission.RECEIVE_BOOT_COMPLETED in permissions)
        val requests = app.voiceRequests(Need.entries).toSet()
        for (access in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.FOREGROUND_SERVICE_MICROPHONE, Manifest.permission.MODIFY_AUDIO_SETTINGS)) {
            assertFalse(access, access in permissions)
            assertFalse(access, access in requests)
        }
        val service = app.packageManager.getServiceInfo(ComponentName(app, GlassesService::class.java), 0)
        assertFalse(service.exported)
        assertFalse(app.packageManager.getReceiverInfo(ComponentName(app, AfterUpdate::class.java), 0).exported)
    }

    @Test fun onlyExactSavedFrameAddressCanTriggerAConnection() {
        assertTrue(matchesController(address, address.lowercase()))
        for (id in listOf(null, "", "Ray-Ban Meta", "Oculus Nova Pro", "02:00:00:00:00:00", "00:00:00:00:00:00")) {
            assertFalse(matchesController(id, id))
            assertFalse(matchesController(address, id))
        }
        assertFalse(matchesController(address, "5A:50:C0:AA:DB:EF"))
    }

    @Test fun companionRequestWithoutItsGlassesAddressDoesNotOpenADevicePicker() {
        for (bad in listOf(null, "", "Nova Pro", "aa:bb", "FF:FF:FF:FF:FF:FF", "02:00:00:00:00:00", "00:00:00:00:00:00", "AA:BB:CC:DD:EE:FF:00")) {
            var rejected = false
            associateCompanion(app, bad, { fail("unfiltered picker") }) { rejected = true }
            assertTrue(rejected)
        }
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun reauthorizingTheSamePairObservesItsNewAndroidAssociationOnly() {
        val cdm = app.getSystemService(android.companion.CompanionDeviceManager::class.java)
        val devices = shadowOf(cdm)
        val prefs = app.getSharedPreferences("companion", Context.MODE_PRIVATE)
        fun association(id: Int, mac: String) = org.robolectric.shadows.AssociationInfoBuilder.newBuilder()
            .setPackageName(app.packageName).setId(id).setDeviceMacAddress(mac).build()
        val log = com.macedonga.visor.log.EventLog(app)
        devices.addAssociation(association(7, "A0:55:EF:55:AA:BB"))
        prefs.edit().putStringSet("observed", setOf("id:10", "mac:$address")).commit()
        com.macedonga.visor.phone.observeCompanions(app, log, address)
        assertNull(devices.lastObservingDevicePresenceDeviceAddress)
        assertTrue(prefs.getStringSet("observed", emptySet()).orEmpty().isEmpty())
        devices.addAssociation(association(11, address))
        com.macedonga.visor.phone.observeCompanions(app, log, address)
        assertEquals(address, devices.lastObservingDevicePresenceDeviceAddress?.uppercase())
        assertEquals(setOf("id:11"), prefs.getStringSet("observed", emptySet()))
        cdm.disassociate(11)
        devices.addAssociation(association(12, address))
        com.macedonga.visor.phone.observeCompanions(app, log, address)
        assertEquals(setOf("id:12"), prefs.getStringSet("observed", emptySet()))
    }

    @Test fun upgradeRemovesLegacyAudioSelectionAndDoesNotAssumeIdentity() {
        val media = app.getSharedPreferences("prism_headset", Context.MODE_PRIVATE)
        media.edit().putString("name", "Oculus Nova Pro Wireless").putString("address", address).commit()
        book.edit().putString("route", "PHONE_GEMINI").commit()
        app.retirePhoneListener()
        assertTrue(media.all.isEmpty())
        assertTrue(book.getBoolean("prefer_gemini", false))
        assertEquals(Route.IDLE, savedRoute(app))
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun existingDirectIdentitySurvivesMigrationAndManualDisconnectPersists() {
        book.edit().putString("route", "DIRECT").commit()
        app.retirePhoneListener()
        app.retirePhoneListener()
        assertEquals(Route.DIRECT, savedRoute(app))
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        GlassesService.disconnect(app)
        GlassesService.restorePause(app)
        GlassesService.resumeIfAllowed(app)
        assertTrue(GlassesService.stoppedByUser)
        assertTrue(book.getBoolean("paused", false))
        assertNull(shadowOf(app).nextStartedService)
        GlassesService.reconnect(app)
        assertFalse(GlassesService.stoppedByUser)
        assertFalse(book.getBoolean("paused", true))
        assertEquals(GlassesService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
    }

    @Test fun automaticResumeIsBackgroundOnlyAndRespectsRevocation() {
        GlassesService.restorePause(app)
        GlassesService.resumeIfAllowed(app)
        assertNull(shadowOf(app).nextStartedService)
        book.edit().putString("route", "DIRECT").commit()
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        GlassesService.resumeIfAllowed(app)
        assertNull(shadowOf(app).nextStartedService)
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        GlassesService.resumeIfAllowed(app)
        val intent = shadowOf(app).nextStartedService
        assertEquals(GlassesService::class.java.name, intent?.component?.className)
        assertNull(shadowOf(app).nextStartedActivity)
        assertFalse(intent?.action in setOf(Intent.ACTION_CALL, Intent.ACTION_VOICE_COMMAND, Intent.ACTION_ASSIST))
    }

    @Test fun androidNotificationIsOngoingSilentPrivateAndHasNoFullScreenIntent() {
        GlassesService.createNotificationChannel(app)
        val channel = shade.getNotificationChannel(GlassesService.CHANNEL_ID)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        val n = app.batteryNotification("Connected", "Glasses 79%  ·  Case 35%", true)
        assertNull(n.fullScreenIntent)
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals(Notification.CATEGORY_STATUS, n.category)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals("Glasses 79%  ·  Case 35%", n.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(listOf("Gallery", "Glasses"), n.actions.map { it.title })
        assertNull(shadowOf(app).nextStartedActivity)
        val activity = ComponentName(app, MainActivity::class.java)
        val codes = listOf(MainActivity.OPEN_HOME, MainActivity.OPEN_GALLERY, MainActivity.OPEN_GLASSES)
        for ((i, tap) in (listOf(n.contentIntent) + n.actions.map { it.actionIntent }).withIndex()) {
            assertTrue(tap.isImmutable)
            val action = shadowOf(tap).savedIntent
            assertEquals(activity, action.component)
            assertEquals(codes[i], action.getStringExtra(MainActivity.EXTRA_OPEN))
        }
        val minimal = app.batteryNotification("Connected", null, false)
        assertTrue(minimal.actions.isNullOrEmpty())
        assertNull(minimal.extras.getCharSequence(Notification.EXTRA_TEXT))
    }

    @Test fun readingsNeverInventACaseOrShowOfflineChargingAsLive() {
        val notice = BatteryNotice()
        assertEquals("Glasses 79% charging  ·  Case 43%", notice.reading(79, true, 43, true))
        assertEquals("Glasses 0%", notice.reading(0, false, null, true))
        assertEquals("Last seen  ·  Glasses 85%", notice.reading(85, true, -1, false))
        assertEquals("Case 100%", notice.reading(null, true, 100, true))
        assertNull(notice.reading(-1, true, 101, true))
        assertEquals("Glasses 9%", notice.copy(display = BatteryDisplay.FRAMES).reading(9, false, 0, true))
        assertNull(notice.copy(display = BatteryDisplay.CASE).reading(91, false, null, true))
        assertNull(notice.copy(enabled = false).reading(85, true, 43, true))
    }

    @Test fun settingsSurviveProcessRestartAndInvalidChoicesRecover() {
        val prefs = BatteryNotices(app)
        val selected = BatteryNotice(false, BatteryDisplay.CASE, false)
        prefs.save(selected)
        assertEquals(selected, BatteryNotices(app).choice.value)
        app.getSharedPreferences("prism_notice", 0).edit().putString("display", "stale-value").commit()
        assertEquals(BatteryDisplay.BOTH, BatteryNotices(app).choice.value.display)
    }
}
