// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.test.core.app.ApplicationProvider
import com.macedonga.visor.VisorApp
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.QuickVoice
import com.macedonga.visor.core.assistant.VoicePlan
import com.macedonga.visor.core.assistant.VoiceTransport
import com.macedonga.visor.core.assistant.service
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowTextToSpeech
import org.robolectric.util.ReflectionHelpers

/** Simulate framework events. No real radio, microphone, model login or network call. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35, 36], application = VisorApp::class)
@LooperMode(LooperMode.Mode.PAUSED)
class AutoServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val target = SavedHeadset("AA:BB:CC:11:22:33", "Wayfarer")
    private val saved by lazy { HeadsetPreference(app) }
    private val auto by lazy { AutoListen(app) }
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val audio = app.getSystemService(AudioManager::class.java)
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val main = shadowOf(Looper.getMainLooper())

    @Before fun prepare() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.BLUETOOTH_SCAN)
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        saved.save(target.address, target.name)
        app.getSharedPreferences("prism_routing", Context.MODE_PRIVATE).edit().putString("route", "COMPANION").commit()
    }

    private fun route(address: String = target.address): AudioDeviceInfo {
        val device = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
        val port = ReflectionHelpers.getField<Any>(device, "mPort")
        ReflectionHelpers.setField(port, "mAddress", address)
        ReflectionHelpers.setField(port, "mName", target.name)
        return device
    }

    private fun connect(address: String = target.address, connected: Boolean = true) =
        Intent(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            .putExtra(BluetoothDevice.EXTRA_DEVICE, adapter.getRemoteDevice(address))
            .putExtra(BluetoothProfile.EXTRA_STATE,
                if (connected) BluetoothProfile.STATE_CONNECTED else BluetoothProfile.STATE_DISCONNECTED)

    private fun TalkService.prepareAssistant() {
        config.useAssistant(Provider.GEMINI)
        config.update { it.copy(apiKey = "test-only", model = "test") }
        config.answer(config.config.value.service, true)
    }

    private fun enableIntent(grant: AutoGrant) = Intent(app, TalkService::class.java)
        .setAction(AutoListen.ENABLE).putExtra(AutoListen.TOKEN, grant.token)

    @Test fun previousCallMicApprovalDoesNotOpenThePhoneMicAfterAnUpgrade() {
        val previous = requireNotNull(auto.enable(target))
        app.getSharedPreferences("prism_headset", Context.MODE_PRIVATE).edit().remove("phone_mic_approved").commit()
        assertNull(auto.read())
        shadowOf(audio).setOutputDevices(listOf(route()))
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        try {
            service.prepareAssistant()
            service.newSession = { _, _ -> error("old consent cannot arm the new microphone") }
            service.onStartCommand(enableIntent(previous), 0, 1)
            main.idleFor(Duration.ofSeconds(1))
            assertFalse(service.controller.state.value.active)
            val renewed = requireNotNull(auto.enable(target))
            assertNotEquals(previous.token, renewed.token)
            assertEquals(renewed, auto.read())
        } finally { host.destroy() }
    }

    @Test fun armingOnMediaDoesNotChangeCommunicationRouteModeOrAudioFocus() = kotlinx.coroutines.runBlocking {
        val sco = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()
        val manager = shadowOf(audio)
        manager.setAvailableCommunicationDevices(listOf(sco))
        manager.setOutputDevices(listOf(sco))
        assertTrue(audioChoices(app).none { it.bluetooth })
        val a2dp = route()
        manager.setOutputDevices(listOf(sco, a2dp))
        val selected = requireNotNull(target.audio(audioChoices(app)))
        val oldRoute = audio.communicationDevice
        val focus = manager.lastAudioFocusRequest
        var losses = 0
        val voice = VoiceAudio(app, selected) { losses++ }
        try {
            voice.acquire()
            main.idle()
            assertEquals(AudioManager.MODE_NORMAL, audio.mode)
            assertEquals(oldRoute, audio.communicationDevice)
            assertEquals(focus, manager.lastAudioFocusRequest)
            assertEquals(AudioAttributes.USAGE_ASSISTANT, voice.attributes.usage)
            assertTrue(voice.outputValid())
            assertEquals(a2dp.id, voice.playback.output()?.id)
            manager.setOutputDevices(listOf(route("AA:BB:CC:11:22:44")))
            assertNull(voice.playback.output())
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            main.idle()
            assertFalse(voice.outputValid())
            assertEquals(1, losses)
            voice.release()
            // Prism must leave another app’s call mode alone on teardown.
            assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)
        } finally {
            voice.release()
            audio.mode = AudioManager.MODE_NORMAL
        }
    }

    @Test fun redactedMediaRouteNeedsAnUnambiguousBond() {
        val redacted = route("02:00:00:00:00:00")
        val other = "AA:BB:CC:00:00:11"
        val existing = route(other)
        val endpoint = MediaEndpoint(target.address, target.name)
        val recovered = mediaChoices(listOf(redacted)) { endpoint }.single()
        assertEquals(target.address, recovered.identity)
        assertTrue(recovered.viaProfile)
        assertNull(target.audio(mediaChoices(listOf(redacted)) { endpoint.copy(address = other) }))
        val sco = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()
        assertTrue(mediaChoices(listOf(sco)) { error("call device") }.isEmpty())
        assertNull(mediaChoices(listOf(redacted)) { null }.single().identity)
        assertEquals(other, mediaChoices(listOf(existing)) { error("must not override a known address") }.single().identity)
        assertNull(target.audio(mediaChoices(listOf(redacted, existing)) { error("ambiguous") }))
        val le = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLE_HEADSET).build()
        assertNull(mediaChoices(listOf(le)) { error("classic profile cannot prove a BLE route") }.single().identity)
    }

    @Test fun monitoringReconcilesAsSoonAsTheMediaProfileArrives() {
        val headset = org.robolectric.util.ReflectionHelpers.callConstructor(BluetoothA2dp::class.java)
        val current = adapter.getRemoteDevice(target.address)
        shadowOf(current).setBondState(BluetoothDevice.BOND_BONDED)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, headset)
        shadowOf(headset).addDevice(current, BluetoothProfile.STATE_CONNECTED)
        shadowOf(audio).setOutputDevices(listOf(route("02:00:00:00:00:00")))
        var opened: AudioChoice? = null
        var state: Standby? = null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val watcher = ConnectionWatcher(app, scope, requireNotNull(auto.enable(target)), { opened }, { true },
            { opened = it }, { state = it; opened = null }, { fail(it) })
        try {
            watcher.start()
            main.idleFor(Duration.ofMillis(800))
            assertTrue("The headset profile did not trigger a route update. Status " + state, opened?.viaProfile == true)
            assertEquals(target.address, opened?.identity)
            shadowOf(headset).addDevice(adapter.getRemoteDevice("AA:BB:CC:00:11:23"), BluetoothProfile.STATE_CONNECTED)
            watcher.signal(ConnectionSignal.REFRESH)
            main.idle()
            assertNull(opened)
            assertEquals(Standby.AWAY, state)
        } finally { watcher.close(); scope.cancel() }
    }

    @Test fun singleBondedHeadsetCanSupplyAnAddressUntilAnotherDeviceAppears() {
        val headset = org.robolectric.util.ReflectionHelpers.callConstructor(BluetoothA2dp::class.java)
        val current = adapter.getRemoteDevice(target.address)
        val other = adapter.getRemoteDevice("AA:BB:CC:00:11:23")
        shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, headset)
        shadowOf(headset).addDevice(current, BluetoothProfile.STATE_CONNECTED)
        val profile = ClassicMedia(app)
        assertNull(profile.read())
        main.idle()
        assertNull("Unpaired routes cannot be saved", profile.read())
        shadowOf(current).setBondState(BluetoothDevice.BOND_BONDED)
        val active = requireNotNull(profile.read())
        assertEquals(target.address, active.address)
        shadowOf(headset).addDevice(other, BluetoothProfile.STATE_CONNECTED)
        assertNull(profile.read())
        shadowOf(headset).removeDevice(other)
        assertEquals(target.address, profile.read()?.address)
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertNull(profile.read())
        main.idleFor(Duration.ofSeconds(30))
        assertFalse(shadowOf(adapter).hasActiveProfileProxy(BluetoothProfile.A2DP))
    }

    @Test fun automaticStartIsOffUntilExplicitlyEnabledAndScopedToDevice() {
        val receiver = ComponentName(app, GlassesConnectionReceiver::class.java)
        assertNull(auto.read())
        assertNull(auto.enable(target.copy(address = "AA:BB:CC:00:00:00")))
        assertNull(auto.enable(target.copy(address = "02:00:00:00:00:00")))
        val grant = requireNotNull(auto.enable(target))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, app.packageManager.getComponentEnabledSetting(receiver))
        assertEquals(grant, AutoListen(app).read())
        auto.pause("wrong", true)
        assertFalse(auto.read()!!.paused)
        auto.pause(grant.token, true)
        assertTrue(AutoListen(app).read()!!.paused)
        val next = requireNotNull(auto.enable(target))
        assertNotEquals(next.token, grant.token)
        assertFalse(next.paused)
        saved.save("AA:BB:CC:11:22:34", target.name)
        assertNull(auto.read())
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, app.packageManager.getComponentEnabledSetting(receiver))
        saved.save(target.address, target.name)
        auto.enable(target)
        saved.forget()
        assertNull(auto.read())
    }

    @Test fun missingPermissionsOrMetaModeBlockAutomaticStart() {
        val talk = TalkController(app)
        for (permission in listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.BLUETOOTH_CONNECT)) {
            shadowOf(app).denyPermissions(permission)
            talk.listenOnConnect(target)
            assertFalse(talk.state.value.active)
            assertNull(auto.read())
            shadowOf(app).grantPermissions(permission)
        }
        for (route in listOf(Route.META, Route.DIRECT)) {
            app.getSharedPreferences("prism_routing", Context.MODE_PRIVATE).edit().putString("route", route.name).commit()
            assertNull(auto.enable(target))
        }
    }

    @Test fun waitingServiceHasNoAudioSurvivesTaskSwipeAndHonoursPauseAndStop() {
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        try {
            service.prepareAssistant()
            val grant = requireNotNull(auto.enable(target))
            val talk = service.controller
            assertEquals(Service.START_STICKY, service.onStartCommand(enableIntent(grant), 0, 1))
            main.idle()
            assertEquals(Standby.AWAY, talk.state.value.standby)
            assertNull(talk.requested)
            assertEquals(42, shadowOf(service).lastForegroundNotificationId)
            assertTrue(shadowOf(service).lastForegroundNotification.extras.getString(Notification.EXTRA_TEXT)!!.contains("Mic off"))
            assertEquals(AudioManager.MODE_NORMAL, audio.mode)
            service.onTaskRemoved(null)
            assertFalse(shadowOf(service).isStoppedBySelf)
            fun action(notice: Notification, title: String) =
                shadowOf(notice.actions.single { it.title == title }.actionIntent).savedIntent
            val first = shadowOf(service).lastForegroundNotification
            val controls = AutoControlReceiver()
            val pause = action(first, "Pause")
            controls.onReceive(app, pause)
            controls.onReceive(app, pause)
            assertTrue(talk.state.value.muted)
            assertTrue(auto.read()!!.paused)
            assertEquals(Standby.PAUSED, talk.state.value.standby)
            val resume = action(shadowOf(manager).getNotification(42), "Resume")
            service.onStartCommand(resume, 0, 2)
            service.onStartCommand(resume, 0, 3)
            assertFalse(talk.state.value.muted)
            assertEquals(Standby.AWAY, talk.state.value.standby)
            controls.onReceive(app, action(first, "Turn off"))
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertFalse(talk.state.value.active)
            assertNull(auto.read())
        } finally { host.destroy() }
    }

    @Test fun revokedPermissionsStopStandbyAndCancelFutureStarts() {
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        try {
            service.prepareAssistant()
            service.onStartCommand(enableIntent(requireNotNull(auto.enable(target))), 0, 1)
            shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
            service.controller.connectionChanged!!.invoke(ConnectionSignal.REFRESH)
            main.idle()
            assertFalse(service.controller.state.value.active)
            assertNull(auto.read())
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally { host.destroy() }
    }

    @Test fun stickyRecreationRespectsPauseAndExplicitDisable() {
        val grant = requireNotNull(auto.enable(target))
        auto.pause(grant.token, true)
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        service.prepareAssistant()
        try {
            assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
            assertEquals(Standby.PAUSED, service.controller.state.value.standby)
            service.controller.stop()
            assertNull(auto.read())
        } finally { host.destroy() }
        val cold = Robolectric.buildService(TalkService::class.java).create()
        try {
            assertEquals(Service.START_NOT_STICKY, cold.get().onStartCommand(null, 0, 2))
            assertFalse(cold.get().controller.state.value.active)
        } finally { cold.destroy() }
    }

    @Test fun manualSessionsStillEndOnTaskRemovalAndCannotRearm() {
        for (duration in listOf(null, WakeDuration.TEST, WakeDuration.HALF_HOUR)) {
            val host = Robolectric.buildService(TalkService::class.java).create()
            val service = host.get()
            try {
                service.prepareAssistant()
                val sound = shadowOf(service.getSystemService(AudioManager::class.java))
                sound.setOutputDevices(listOf(route()))
                val device = requireNotNull(target.audio(audioChoices(service)))
                val talk = service.controller
                var opens = 0
                var releases = 0
                service.newSession = { choice, _ ->
                    object : AudioSession {
                        override val source = choice
                        override fun start() { opens++ }
                        override fun close() { releases++ }
                        override fun cut() = Unit
                        override fun muteChanged() = Unit
                    }
                }
                // Manual start also cancels any old cold-start recovery request.
                requireNotNull(auto.enable(target))
                talk.start(device, live = false, wake = duration)
                val start = Intent(app, TalkService::class.java).putExtra("audio", device.id)
                assertEquals(Service.START_NOT_STICKY, service.onStartCommand(start, 0, 1))
                assertEquals(1, opens)
                assertEquals(duration, talk.state.value.wake)
                assertFalse(talk.state.value.automatic)
                assertNull(auto.read())
                service.onTaskRemoved(null)
                assertTrue(shadowOf(service).isStoppedBySelf)
                assertEquals(1, releases)
                GlassesConnectionReceiver().onReceive(app, connect())
                main.idleFor(Duration.ofSeconds(10))
                assertFalse(talk.state.value.active)
                assertEquals(1, opens)
                assertNull(shadowOf(manager).getNotification(AutoListen.REMINDER))
            } finally { host.destroy() }
        }
    }

    @Test fun staleResumeCannotOpenAudioForAnyOtherHeadset() {
        val grant = requireNotNull(auto.enable(target))
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        try {
            service.prepareAssistant()
            shadowOf(audio).setOutputDevices(listOf(route("AA:BB:CC:11:22:34")))
            service.onStartCommand(enableIntent(grant).setAction(AutoListen.RESUME), 0, 1)
            assertFalse(service.controller.state.value.active)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertNull(shadowOf(service).lastForegroundNotification)
        } finally { host.destroy() }
    }

    @Test fun deniedSystemRestoreOffersOneTapOnlyWhileTheSavedGlassesArePresent() {
        val grant = requireNotNull(auto.enable(target))
        val notices = shadowOf(manager)
        for (connected in listOf(false, true)) {
            val host = Robolectric.buildService(TalkService::class.java).create()
            val service = host.get()
            try {
                service.prepareAssistant()
                val route = if (connected) listOf(route()) else emptyList()
                shadowOf(service.getSystemService(AudioManager::class.java)).setOutputDevices(route)
                service.foreground = { throw SecurityException("No background microphone") }
                service.newSession = { _, _ -> error("Cannot capture on failed restoration") }
                assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
                assertFalse(service.controller.state.value.active)
                assertTrue(shadowOf(service).isStoppedBySelf)
                assertEquals(grant, auto.read())
                val prompt = notices.getNotification(AutoListen.REMINDER)
                assertEquals(connected, prompt != null)
                if (connected) {
                    val tap = shadowOf(requireNotNull(prompt).contentIntent).savedIntent
                    assertEquals(AutoListen.RESUME, tap.action)
                    assertEquals(grant.token, tap.getStringExtra(AutoListen.TOKEN))
                }
            } finally { host.destroy() }
        }
    }

    @Test fun turnOffStillWorksAfterProcessLossAndCannotStopANewGrant() {
        val grant = requireNotNull(auto.enable(target))
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        val off = try {
            service.prepareAssistant()
            service.onStartCommand(enableIntent(grant), 0, 1)
            val notice = shadowOf(service).lastForegroundNotification
            val action = notice.actions.single { it.title == "Turn off" }.actionIntent
            assertEquals(action, notice.deleteIntent)
            shadowOf(action).savedIntent
        } finally { host.destroy() }
        assertEquals(grant, auto.read())
        val receiver = AutoControlReceiver()
        receiver.onReceive(app, off)
        assertNull(auto.read())
        val replacement = requireNotNull(auto.enable(target))
        receiver.onReceive(app, off)
        receiver.onReceive(app, off.setAction(AutoListen.PAUSE))
        assertEquals(replacement, auto.read())
    }

    @Test fun foregroundServiceReleasesBetweenReconnectsAndIgnoresStaleSignals() {
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        val talk = service.controller
        val audio = shadowOf(service.getSystemService(AudioManager::class.java))
        var captures = 0
        var releases = 0
        service.newSession = { choice, live ->
            assertFalse(live)
            assertEquals(target.address, choice.identity)
            object : AudioSession {
                override val source = choice
                override fun start() {
                    assertEquals(releases, captures)
                    assertEquals("", talk.state.value.heard)
                    assertEquals("", talk.state.value.answer)
                    captures++
                    talk.current.value = talk.current.value.copy(phase = VoicePhase.ARMED, heard = "test turn", answer = "reply")
                }
                override fun close() { releases++ }
                override fun cut() = Unit
                override fun muteChanged() = Unit
            }
        }
        try {
            service.prepareAssistant()
            val receiver = GlassesConnectionReceiver()
            val grant = requireNotNull(auto.enable(target))
            service.onStartCommand(enableIntent(grant), 0, 1)
            assertTrue(talk.state.value.waiting)
            val device = route()
            val other = route("AA:BB:CC:11:22:34")
            audio.setOutputDevices(listOf(other))
            receiver.onReceive(app, connect("AA:BB:CC:11:22:34"))
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(0, captures)
            audio.setOutputDevices(listOf(device))
            receiver.onReceive(app, connect())
            main.idleFor(Duration.ofMillis(750))
            assertEquals(1, captures)
            service.onTaskRemoved(null)
            receiver.onReceive(app, connect())
            main.idleFor(Duration.ofSeconds(2))
            assertEquals(1, captures)
            assertEquals(0, releases)
            receiver.onReceive(app, connect(connected = false))
            assertEquals(1, releases)
            assertEquals("", talk.state.value.heard)
            assertTrue(talk.state.value.waiting)
            main.idleFor(Duration.ofSeconds(10))
            assertEquals(1, captures)
            receiver.onReceive(app, connect())
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(2, captures)
            talk.toggleMute()
            assertEquals(2, releases)
            assertTrue(talk.state.value.muted)
            receiver.onReceive(app, connect(connected = false))
            receiver.onReceive(app, connect())
            main.idleFor(Duration.ofSeconds(2))
            assertEquals(2, captures)
            talk.toggleMute()
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(3, captures)
            talk.stop()
            assertEquals(3, releases)
            assertFalse(talk.state.value.active)
            receiver.onReceive(app, connect())
            main.idleFor(Duration.ofSeconds(12))
            assertEquals(3, captures)
            assertNull(auto.read())
            assertNull(shadowOf(manager).getNotification(AutoListen.REMINDER))
        } finally { host.destroy() }
    }

    @Test fun switchingToAnUnconfiguredProviderWaitsWithNoMicAndResumesAfterConsent() {
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        val talk = service.controller
        var opened = 0
        var closed = 0
        service.newSession = { choice, _ ->
            object : AudioSession {
                override val source = choice
                override fun start() { opened++ }
                override fun close() { closed++ }
                override fun cut() = Unit
                override fun muteChanged() = Unit
            }
        }
        try {
            service.prepareAssistant()
            shadowOf(audio).setOutputDevices(listOf(route()))
            val grant = requireNotNull(auto.enable(target))
            service.onStartCommand(enableIntent(grant), 0, 1)
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(1, opened)
            service.config.useAssistant(Provider.META)
            main.idle()
            assertEquals(1, closed)
            assertEquals(grant, auto.read())
            assertEquals(Standby.SETUP, talk.state.value.standby)
            assertTrue(talk.state.value.message.contains("key"))
            service.config.update { it.copy(apiKey = "fixture-only") }
            main.idleFor(Duration.ofSeconds(9))
            assertTrue(talk.state.value.message.contains("Review sharing"))
            assertFalse(talk.state.value.message.contains("fixture-only"))
            assertEquals(1, opened)
            service.config.answer(service.config.config.value.service, true)
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(2, opened)
            assertEquals(grant, auto.read())
            talk.toggleMute()
            service.config.useAssistant(Provider.GEMINI)
            main.idleFor(Duration.ofSeconds(10))
            assertEquals(2, opened)
            assertEquals(2, closed)
            assertEquals(Standby.PAUSED, talk.state.value.standby)
            talk.stop()
        } finally { host.destroy() }
    }

    @Test fun interruptedMonitoringReturnsFromVisiblePrismButNeverUndoesPauseOrStop() {
        val grant = requireNotNull(auto.enable(target))
        val host = Robolectric.buildService(TalkService::class.java).create()
        val talk = host.get().controller
        try {
            host.get().prepareAssistant()
            auto.pause(grant.token, true)
            talk.restoreWhenVisible()
            assertFalse(talk.state.value.active)
            auto.pause(grant.token, false)
            talk.restoreWhenVisible()
            assertTrue(talk.state.value.waiting)
            assertEquals(grant, auto.read())
            val intent = shadowOf(app).nextStartedService
            assertEquals(AutoListen.RESTORE, intent.action)
            assertEquals(grant.token, intent.getStringExtra(AutoListen.TOKEN))
            assertEquals(Service.START_STICKY, host.get().onStartCommand(intent, 0, 1))
            talk.restoreWhenVisible()
            assertNull(shadowOf(app).nextStartedService)
            talk.stop()
            assertNull(auto.read())
            talk.restoreWhenVisible()
            assertFalse(talk.state.value.active)
        } finally { host.destroy() }
    }

    @Test fun verifiedBootAndPackageReplacementOfferOnlyAnActionForSavedConnectedGlasses() {
        val grant = requireNotNull(auto.enable(target))
        val receiver = GlassesConnectionReceiver()
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            shadowOf(audio).setOutputDevices(listOf(route("AA:BB:CC:11:22:34")))
            receiver.onReceive(app, Intent(action))
            assertNull(shadowOf(manager).getNotification(AutoListen.REMINDER))
            shadowOf(audio).setOutputDevices(listOf(route()))
            receiver.onReceive(app, Intent(action))
            assertNotNull(shadowOf(manager).getNotification(AutoListen.REMINDER))
            assertFalse(receiver.controller.state.value.active)
            auto.dismissReminder()
            auto.pause(grant.token, true)
            receiver.onReceive(app, Intent(action))
            assertNull(shadowOf(manager).getNotification(AutoListen.REMINDER))
            auto.pause(grant.token, false)
        }
    }

    @Test fun coldBluetoothBroadcastOffersATapAndNeverStartsAMicrophone() {
        val grant = requireNotNull(auto.enable(target))
        val receiver = GlassesConnectionReceiver()
        val notices = shadowOf(manager)
        shadowOf(audio).setOutputDevices(listOf(route()))
        receiver.onReceive(app, connect("AA:BB:CC:11:22:34"))
        assertNull(notices.getNotification(AutoListen.REMINDER))
        receiver.onReceive(app, connect())
        main.idle()
        val prompt = requireNotNull(notices.getNotification(AutoListen.REMINDER))
        val intent = shadowOf(prompt.contentIntent).savedIntent
        assertEquals(AutoListen.RESUME, intent.action)
        assertEquals(grant.token, intent.getStringExtra(AutoListen.TOKEN))
        assertEquals(ComponentName(app, TalkService::class.java), intent.component)
        assertFalse(receiver.controller.state.value.active)
        assertNull(notices.getNotification(42))
        assertEquals(AudioManager.MODE_NORMAL, audio.mode)
        receiver.onReceive(app, connect(connected = false))
        assertNull(notices.getNotification(AutoListen.REMINDER))
        auto.pause(grant.token, true)
        receiver.onReceive(app, connect())
        assertNull(notices.getNotification(AutoListen.REMINDER))
    }

    @Test fun disconnectDuringColdStartSuppressesThePendingReminder() {
        requireNotNull(auto.enable(target))
        val receiver = GlassesConnectionReceiver()
        receiver.onReceive(app, connect())
        main.idleFor(Duration.ofMillis(100))
        receiver.onReceive(app, connect(connected = false))
        shadowOf(audio).setOutputDevices(listOf(route()))
        main.idleFor(Duration.ofSeconds(7))
        assertNull(shadowOf(manager).getNotification(AutoListen.REMINDER))
        assertFalse(receiver.controller.state.value.active)
    }

    @Test fun neuralRepliesAndAssistantChangesStayInsideTheAutomaticConnection() {
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        val talk = service.controller
        val hearings = mutableListOf<(WakeEvent) -> Unit>()
        val armed = mutableListOf<Boolean>()
        val failures = mutableListOf<String>()
        val captured = java.util.concurrent.CopyOnWriteArrayList<Pair<String, VoiceStyle>>()
        val played = java.util.concurrent.atomic.AtomicInteger()
        val silent = java.util.concurrent.atomic.AtomicBoolean()
        val hold = java.util.concurrent.atomic.AtomicBoolean()
        var opened = 0
        var released = 0
        // Exercise the production speaker queue and turn callbacks, substituting only audio hardware,
        // model inference and the wake input. The actual weights have separate desktop JNI coverage.
        service.newSession = { choice, live ->
            TalkSession(service, talk, service.config, service.plan, service.messages, choice, live,
                {}, { failures.add(it) }, { failures.add(it) },
                openAudio = {
                    object : SessionAudio {
                        override val attributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT).build()
                        override suspend fun acquire() { opened++ }
                        override suspend fun capture(samples: (ShortArray, Int) -> Unit) {
                            samples(ShortArray(320), 0)
                            awaitCancellation()
                        }
                        override fun release() {
                            assertTrue("Stop speech before releasing audio", silent.get())
                            released++
                        }
                    }
                },
                openWake = { _, heard, _ ->
                    hearings.add(heard)
                    object : WakeInput {
                        override suspend fun awaitReady() = Unit
                        override fun listen(local: Boolean, handsFree: Boolean) { assertTrue(handsFree); armed.add(local) }
                        override fun pause() = Unit
                        override fun feed(pcm: ShortArray) = Unit
                        override fun close() = Unit
                    }
                },
                openSpeaker = { owner, route, start, done, failed ->
                    NeuralSpeaker(owner, service, route.attributes, route::outputValid, start, done, failed,
                        output = object : ClipOutput {
                            override fun silence() { silent.set(true) }
                            override suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit) {
                                silent.set(false)
                                played.incrementAndGet()
                                start()
                                if (hold.get()) awaitCancellation()
                            }
                        },
                        producer = { block -> block { words, style ->
                            captured.add(words to style)
                            VoiceClip(ShortArray(320), 16000)
                        } })
                })
        }
        fun waitFor(condition: () -> Boolean) {
            val until = System.nanoTime() + 5_000_000_000L
            while (!condition() && failures.isEmpty() && System.nanoTime() < until) {
                main.idleFor(Duration.ofMillis(100))
                if (!condition()) Thread.sleep(10)
            }
            assertTrue(failures.toString(), failures.isEmpty())
            assertTrue("Speech did not reach the expected state. $armed, $captured", condition())
        }
        try {
            service.config.useAssistant(Provider.META)
            service.config.update { it.copy(apiKey = "fixture", model = "muse-ember-1.1") }
            service.config.answer(service.config.config.value.service, true)
            service.prepareAssistant()
            Personalisation(favourites = listOf(Provider.META, Provider.GEMINI, Provider.CLAUDE, Provider.CHATGPT),
                chimes = false).update(service)
            val style = VoiceStyle(PrismVoice.JASPER, 110)
            style.save(service)
            shadowOf(service.getSystemService(AudioManager::class.java)).setOutputDevices(listOf(route()))
            val grant = requireNotNull(auto.enable(target))
            service.onStartCommand(enableIntent(grant), 0, 1)
            waitFor { armed.size == 1 }
            val heard = hearings.single()
            heard(WakeEvent.Question("Switch to assistant one", false))
            waitFor { armed.size == 2 }
            assertTrue(armed.last())
            assertEquals(Provider.GEMINI, service.config.config.value.provider)
            assertTrue(captured.any { it.first.contains("Meta A I") && it.second == style })
            VoiceStyle(PrismVoice.HAZEL, 90).save(service, Provider.META)
            assertEquals(style, VoiceStyle.read(service, Provider.GEMINI))
            heard(WakeEvent.Question("confirm switch", true))
            waitFor { armed.size == 3 }
            assertFalse(armed.last())
            assertEquals(Provider.META, service.config.config.value.provider)
            assertEquals(1, opened)
            assertEquals(grant, auto.read())
            assertEquals("Switched to Meta A I.", captured.last().first)
            assertEquals(PrismVoice.HAZEL, captured.last().second.voice)
            assertEquals(played.get(), captured.size)
            assertTrue(talk.state.value.automatic)
            assertNotNull(talk.state.value.firstSoundMs)
            heard(WakeEvent.Question("Can you hear me?", false))
            waitFor { armed.size == 4 }
            assertEquals("Yes, I can hear you.", captured.last().first)
            assertEquals(PrismVoice.HAZEL, captured.last().second.voice)
            assertEquals(VoicePhase.ARMED, talk.state.value.phase)
            assertEquals(AudioManager.MODE_NORMAL, audio.mode)
            hold.set(true)
            heard(WakeEvent.Question("Which assistant am I using?", false))
            waitFor { talk.state.value.phase == VoicePhase.SPEAKING }
            GlassesConnectionReceiver().onReceive(app, connect(connected = false))
            assertEquals(1, released)
            assertTrue(silent.get())
            assertTrue(talk.state.value.waiting)
            assertEquals(grant, auto.read())
            val count = captured.size
            heard(WakeEvent.Question("switch to Gemini", false))
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(count, captured.size)
            assertEquals(Provider.META, service.config.config.value.provider)
            talk.stop()
        } finally { host.destroy() }
    }

    @Test fun oneFreshPhotoIsIsolatedFromVoiceHistoryAndCancelledWhenGlassesLeave() =
        visualTurn(Provider.CHATGPT)

    @Test fun geminiHandsFreeUsesTheSameFreshPhotoIsolationAndCancellationAsChatGpt() =
        visualTurn(Provider.GEMINI)

    private fun visualTurn(provider: Provider) {
        val google = provider == Provider.GEMINI
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        val talk = service.controller
        val requests = java.util.concurrent.CopyOnWriteArrayList<org.json.JSONObject>()
        val announced = mutableListOf<VoicePhase>()
        val failures = mutableListOf<String>()
        val clips = java.util.concurrent.CopyOnWriteArrayList<String>()
        val frames = mutableListOf<ByteArray>()
        val source = byteArrayOf(-1, -40, 4, 5, 6, -1, -39)
        val visual = "What am I looking at?"
        val stall = java.util.concurrent.atomic.AtomicBoolean()
        val cancelledRequest = java.util.concurrent.atomic.AtomicBoolean()
        var access = true
        var disconnected = false
        var hold = false
        var ended = false
        var listens = 0
        var captures = 0
        lateinit var heard: (WakeEvent) -> Unit
        suspend fun record(body: org.json.JSONObject) {
            requests.add(body)
            if (stall.getAndSet(false)) {
                try { awaitCancellation() }
                finally { cancelledRequest.set(true) }
            }
        }
        val plan = VoicePlan { body, checkTurn, emit ->
            assertFalse(google)
            checkTurn()
            record(body)
            if (body.getJSONArray("input").getJSONObject(0).optJSONArray("content") != null) {
                emit("There is a blue ")
                emit("bicycle.")
            } else emit("A spoken reply.")
            org.json.JSONObject()
        }
        val transport = VoiceTransport { url, _, body, read ->
            assertTrue(google)
            assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", url)
            val packet = org.json.JSONObject(body.decodeToString())
            record(packet)
            val content = packet.getJSONArray("messages")
            val photo = content.getJSONObject(content.length() - 1).optJSONArray("content") != null
            val parts = if (photo) listOf("There is a blue ", "bicycle.") else listOf("A spoken reply.")
            val response = ArrayDeque(parts.map { part ->
                """data: {"choices":[{"delta":{"content":"$part"}}]}"""
            } + "data: [DONE]")
            read(200) { response.removeFirstOrNull() }
        }
        val lens = GlassesLens { choice, recipient, allowed ->
            assertEquals(if (google) PhotoRecipient.GEMINI else PhotoRecipient.CHATGPT, recipient)
            captures++
            assertEquals(target.address, choice.identity)
            assertTrue(allowed())
            assertEquals(VoicePhase.LOOKING, talk.state.value.phase)
            if (disconnected) throw CameraProblem(CAMERA_OFFLINE)
            if (hold) try { awaitCancellation() } finally { ended = true }
            val jpeg = source.copyOf()
            frames.add(jpeg)
            CameraFrame(jpeg) { access && allowed() }
        }
        fun until(condition: () -> Boolean) {
            val limit = System.nanoTime() + 5_000_000_000L
            while (!condition() && failures.isEmpty() && System.nanoTime() < limit) {
                main.idleFor(Duration.ofMillis(100))
                if (!condition()) Thread.sleep(10)
            }
            assertTrue(failures.toString(), failures.isEmpty())
            assertTrue("Stuck in " + talk.state.value.phase + " after " + listens + " prompts, " + clips, condition())
        }
        fun ask(words: String) {
            val next = listens + 1
            heard(WakeEvent.Question(words, false))
            until { listens == next && talk.state.value.phase == VoicePhase.ARMED }
        }
        service.newSession = { choice, live ->
            TalkSession(service, talk, service.config, plan, service.messages, choice, live,
                { announced.add(talk.state.value.phase) }, { failures.add(it) }, { failures.add(it) }, lens = lens,
                answers = QuickVoice(service.config, plan, transport),
                openAudio = {
                    object : SessionAudio {
                        override val attributes = speechAudio
                        override suspend fun acquire() = Unit
                        override suspend fun capture(samples: (ShortArray, Int) -> Unit) {
                            samples(ShortArray(320), 0)
                            awaitCancellation()
                        }
                        override fun release() = Unit
                    }
                },
                openWake = { _, onEvent, _ ->
                    heard = onEvent
                    object : WakeInput {
                        override suspend fun awaitReady() = Unit
                        override fun listen(local: Boolean, handsFree: Boolean) { listens++ }
                        override fun pause() = Unit
                        override fun feed(pcm: ShortArray) = Unit
                        override fun close() = Unit
                    }
                },
                openSpeaker = { owner, route, start, done, failed ->
                    NeuralSpeaker(owner, service, route.attributes, route::outputValid, start, done, failed,
                        output = object : ClipOutput {
                            override fun silence() = Unit
                            override suspend fun play(clip: VoiceClip, current: () -> Boolean, start: () -> Unit) = start()
                        }, producer = { block -> block { words, _ ->
                            clips.add(words)
                            VoiceClip(ShortArray(320), 16000)
                        } })
                })
        }
        try {
            service.config.useAssistant(provider)
            service.config.update {
                if (google) it.copy(apiKey = "local-fixture", model = "", vision = true)
                else it.copy(chatGpt = "fixture@example.invalid", model = "test", vision = true)
            }
            service.config.answer(service.config.config.value.service, true)
            shadowOf(service.getSystemService(AudioManager::class.java)).setOutputDevices(listOf(route()))
            val grant = requireNotNull(auto.enable(target))
            service.onStartCommand(enableIntent(grant), 0, 1)
            until { listens == 1 }
            heard(WakeEvent.Detected)
            assertEquals(VoicePhase.LISTENING, announced.last())
            ask("Can you hear me?")
            assertEquals(listOf(VoicePhase.LISTENING, VoicePhase.THINKING, VoicePhase.SPEAKING, VoicePhase.ARMED),
                announced.takeLast(4))
            assertTrue(requests.isEmpty())
            ask("Tell me about Saturn")
            assertEquals(0, captures)
            assertEquals(1, requests.size)
            ask(visual)
            assertEquals(1, captures)
            assertEquals(2, requests.size)
            assertTrue(VoicePhase.LOOKING in announced)
            assertTrue(frames.single().all { it == 0.toByte() })
            val request = requests[1]
            assertTrue(request.getBoolean("stream"))
            if (!google) assertFalse(request.getBoolean("store"))
            assertFalse(request.has("tools"))
            assertFalse("No conversation history in the photo request", request.toString().contains("Saturn"))
            val input = request.getJSONArray(if (google) "messages" else "input")
            assertEquals(if (google) 2 else 1, input.length())
            val line = input.getJSONObject(input.length() - 1)
            assertEquals("user", line.getString("role"))
            val parts = line.getJSONArray("content")
            assertEquals(2, parts.length())
            assertEquals(if (google) "text" else "input_text", parts.getJSONObject(0).getString("type"))
            assertEquals(visual, parts.getJSONObject(0).getString("text"))
            val image = parts.getJSONObject(1)
            assertEquals(if (google) "image_url" else "input_image", image.getString("type"))
            assertEquals("data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(source),
                if (google) image.getJSONObject("image_url").getString("url") else image.getString("image_url"))
            assertEquals("There is a blue bicycle.", clips.last())
            ask("And its rings?")
            val next = requests.last().toString()
            assertTrue(next.contains("Saturn"))
            assertFalse(next.contains("bicycle") || next.contains("input_image") || next.contains("image_url") || next.contains(visual))
            access = false
            ask(visual)
            assertEquals(CAMERA_INTERRUPTED, talk.state.value.answer)
            assertEquals(3, requests.size)
            assertTrue(frames.all { frame -> frame.all { it == 0.toByte() } })
            access = true
            disconnected = true
            ask(visual)
            assertEquals(CAMERA_OFFLINE, talk.state.value.answer)
            assertEquals(3, requests.size)
            disconnected = false
            // The provider never emits a word. Cancel it exactly once and allow a fresh question.
            val before = listens
            val photosBefore = captures
            stall.set(true)
            heard(WakeEvent.Question(visual, false))
            until { requests.size == 4 }
            main.idleFor(Duration.ofSeconds(16))
            until { cancelledRequest.get() && listens == before + 1 && frames.last().all { it == 0.toByte() } }
            assertEquals(VoicePhase.ARMED, talk.state.value.phase)
            assertTrue(talk.state.value.answer.contains("took too long"))
            assertEquals(photosBefore + 1, captures)
            assertEquals(4, requests.size)
            ask("Can you hear me?")
            assertEquals("Yes, I can hear you.", clips.last())
            assertEquals(4, requests.size)
            hold = true
            heard(WakeEvent.Question(visual, false))
            until { captures == photosBefore + 2 && talk.state.value.phase == VoicePhase.LOOKING }
            GlassesConnectionReceiver().onReceive(app, connect(connected = false))
            until { ended && talk.state.value.waiting }
            assertEquals(4, requests.size)
            assertEquals(grant, auto.read())
            assertEquals(AudioManager.MODE_NORMAL, audio.mode)
            talk.stop()
        } finally { host.destroy() }
    }

    @Test fun failedQuestionRearmsAndDisconnectDropsThePendingWhatsAppPrompt() {
        val host = Robolectric.buildService(TalkService::class.java).create()
        val service = host.get()
        val talk = service.controller
        val events = mutableListOf<(WakeEvent) -> Unit>()
        val listen = mutableListOf<Boolean>()
        val failures = mutableListOf<String>()
        var opened = 0
        var closed = 0
        ShadowTextToSpeech.addLanguageAvailability(Locale.UK)
        ShadowTextToSpeech.addVoice(Voice("Test", Locale.UK, Voice.QUALITY_NORMAL,
            Voice.LATENCY_NORMAL, false, emptySet()))
        // Only replace the physical audio route and neural input. Exercise the real turn
        // processing, recogniser gates, Android TTS callbacks, outbox and service cancellation.
        service.newSession = { choice, live ->
            TalkSession(service, talk, service.config, service.plan, service.messages, choice, live,
                {}, { failures.add(it) }, { failures.add(it) },
                useNeural = false,
                openAudio = {
                    object : SessionAudio {
                        override val attributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT).build()
                        override suspend fun acquire() { opened++ }
                        override suspend fun capture(samples: (ShortArray, Int) -> Unit) {
                            samples(ShortArray(320), 0)
                            awaitCancellation()
                        }
                        override fun release() { closed++ }
                    }
                },
                openWake = { _, heard, _ ->
                    events.add(heard)
                    object : WakeInput {
                        override suspend fun awaitReady() = Unit
                        override fun listen(local: Boolean, handsFree: Boolean) { assertTrue(handsFree); listen.add(local) }
                        override fun pause() = Unit
                        override fun feed(pcm: ShortArray) = Unit
                        override fun close() = Unit
                    }
                })
        }
        fun ready() {
            main.idleFor(Duration.ofMillis(600))
            val speaker = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
            speaker.onInitListener.onInit(TextToSpeech.SUCCESS)
            main.idle()
            assertTrue(failures.toString(), failures.isEmpty())
            assertEquals(VoicePhase.ARMED, talk.state.value.phase)
        }
        fun awaitSpeech() {
            val count = listen.size
            // The local outbox and QuickVoice both visit Dispatchers.IO.
            val until = System.nanoTime() + 5_000_000_000L
            while (count == listen.size && failures.isEmpty() && System.nanoTime() < until) {
                main.idleFor(Duration.ofMillis(350))
                if (count == listen.size) Thread.sleep(10)
            }
            assertTrue(failures.toString(), failures.isEmpty())
            assertEquals(count + 1, listen.size)
        }
        try {
            // A fixture key on HTTP reliably rejects the question before any network I/O.
            service.config.update { it.copy(enabled = true, provider = Provider.OPENAI_COMPATIBLE,
                apiKey = "test-only", model = "local", baseUrl = "http://127.0.0.1:1/v1") }
            service.config.answer(service.config.config.value.service, true)
            shadowOf(service.getSystemService(AudioManager::class.java)).setOutputDevices(listOf(route()))
            val grant = requireNotNull(auto.enable(target))
            service.onStartCommand(enableIntent(grant), 0, 1)
            ready()
            val first = events.single()
            first(WakeEvent.Question("What is the capital of France?", false))
            awaitSpeech()
            assertTrue(talk.state.value.answer.contains("connection"))
            assertEquals(VoicePhase.ARMED, talk.state.value.phase)
            assertEquals(grant, auto.read())
            first(WakeEvent.Question("Send a WhatsApp message", false))
            awaitSpeech()
            assertTrue(service.messages.awaitingSpeech(Origin.TALK))
            assertEquals(listOf(false, false, true), listen)
            val receiver = GlassesConnectionReceiver()
            receiver.onReceive(app, connect(connected = false))
            assertEquals(1, closed)
            assertTrue(talk.state.value.waiting)
            assertFalse(service.messages.awaitingSpeech(Origin.TALK))
            receiver.onReceive(app, connect())
            ready()
            assertEquals(2, opened)
            assertFalse(listen.last())
            first(WakeEvent.Question("send it", true))
            main.idleFor(Duration.ofSeconds(1))
            assertEquals("", talk.state.value.heard)
            assertNull(service.messages.draft.value)
            events.last()(WakeEvent.Question("stop listening", false))
            assertEquals(listOf("Hands-free session ended."), failures)
            talk.stop()
            assertEquals(2, closed)
            assertNull(auto.read())
        } finally { host.destroy() }
    }

    @Test fun frameworkPortChangesOpenOnceStopImmediatelyAndRearm() {
        val grant = requireNotNull(auto.enable(target))
        var running: AudioChoice? = null
        var last: Standby? = null
        var starts = 0
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val monitor = ConnectionWatcher(app, scope, grant, { running }, { true },
            { starts++; running = it }, { running = null; last = it }, { fail(it) })
        val device = route()
        try {
            monitor.start()
            main.idle()
            assertEquals(Standby.AWAY, last)
            shadowOf(audio).addOutputDevice(device, true)
            monitor.changed()
            main.idle()
            assertEquals(Standby.SETTLING, last)
            main.idleFor(Duration.ofMillis(550))
            assertEquals(1, starts)
            assertEquals(target.address, running?.identity)
            monitor.changed()
            main.idleFor(Duration.ofMillis(550))
            assertEquals(1, starts)
            shadowOf(audio).removeOutputDevice(device, true)
            monitor.changed()
            main.idle()
            assertNull(running)
            assertEquals(Standby.AWAY, last)
            monitor.pause(true)
            shadowOf(audio).addOutputDevice(device, true)
            monitor.changed()
            main.idleFor(Duration.ofMillis(700))
            assertEquals(1, starts)
            assertEquals(Standby.PAUSED, last)
            monitor.pause(false)
            main.idleFor(Duration.ofMillis(700))
            assertEquals(2, starts)
            monitor.disconnected()
            assertNull(running)
            // Android still lists the stale port. It cannot restart a closed mic.
            main.idleFor(Duration.ofSeconds(12))
            assertEquals(2, starts)
            monitor.signal(ConnectionSignal.PROFILE_CONNECTED)
            main.idleFor(Duration.ofMillis(600))
            assertEquals(3, starts)
            monitor.close()
            main.idleFor(Duration.ofSeconds(10))
            assertEquals(3, starts)
        } finally { monitor.close(); scope.cancel() }
    }
}
