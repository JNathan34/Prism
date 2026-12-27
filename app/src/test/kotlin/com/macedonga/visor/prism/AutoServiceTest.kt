// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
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
        val device = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()
        val port = ReflectionHelpers.getField<Any>(device, "mPort")
        ReflectionHelpers.setField(port, "mAddress", address)
        ReflectionHelpers.setField(port, "mName", target.name)
        return device
    }

    private fun connect(address: String = target.address, connected: Boolean = true) =
        Intent(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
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
                sound.setAvailableCommunicationDevices(listOf(route()))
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
            shadowOf(audio).setAvailableCommunicationDevices(listOf(route("AA:BB:CC:11:22:34")))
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
                shadowOf(service.getSystemService(AudioManager::class.java)).setAvailableCommunicationDevices(route)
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
            audio.setAvailableCommunicationDevices(listOf(other))
            receiver.onReceive(app, connect("AA:BB:CC:11:22:34"))
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(0, captures)
            audio.setAvailableCommunicationDevices(listOf(device))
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

    @Test fun coldBluetoothBroadcastOffersATapAndNeverStartsAMicrophone() {
        val grant = requireNotNull(auto.enable(target))
        val receiver = GlassesConnectionReceiver()
        val notices = shadowOf(manager)
        shadowOf(audio).setAvailableCommunicationDevices(listOf(route()))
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
        shadowOf(audio).setAvailableCommunicationDevices(listOf(route()))
        main.idleFor(Duration.ofSeconds(7))
        assertNull(shadowOf(manager).getNotification(AutoListen.REMINDER))
        assertFalse(receiver.controller.state.value.active)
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
                openAudio = {
                    object : SessionAudio {
                        override val attributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build()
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
                        override fun listen(local: Boolean) { listen.add(local) }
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
            shadowOf(service.getSystemService(AudioManager::class.java)).setAvailableCommunicationDevices(listOf(route()))
            val grant = requireNotNull(auto.enable(target))
            service.onStartCommand(enableIntent(grant), 0, 1)
            ready()
            val first = events.single()
            first(WakeEvent.Question("What time is it?", false))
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
            shadowOf(audio).addAvailableCommunicationDevice(device, true)
            monitor.changed()
            main.idle()
            assertEquals(Standby.SETTLING, last)
            main.idleFor(Duration.ofMillis(550))
            assertEquals(1, starts)
            assertEquals(target.address, running?.identity)
            monitor.changed()
            main.idleFor(Duration.ofMillis(550))
            assertEquals(1, starts)
            shadowOf(audio).removeAvailableCommunicationDevice(device, true)
            monitor.changed()
            main.idle()
            assertNull(running)
            assertEquals(Standby.AWAY, last)
            monitor.pause(true)
            shadowOf(audio).addAvailableCommunicationDevice(device, true)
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
