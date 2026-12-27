// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.macedonga.visor.MainActivity
import com.macedonga.visor.R
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.ChatGptPlan
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.settings.Need
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

enum class VoicePhase { IDLE, WAITING, OPENING, ARMED, LISTENING, LOOKING, THINKING, SPEAKING, ENDED }

enum class WakeDuration(val label: String, val minutes: Int) {
    HALF_HOUR("30 min", 30), HOUR("1 hour", 60), MANUAL("Until stopped", 0), TEST("Offline test · 1 min", 1);

    fun worksIn(route: Route) = route == Route.COMPANION || (this == TEST && route == Route.META)
}

internal fun canShowVoice(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java)
    return Need.NOTIFY.granted(context) && manager.areNotificationsEnabled() &&
        manager.getNotificationChannel("prism_voice")?.importance != NotificationManager.IMPORTANCE_NONE
}

data class VoiceState(
    val phase: VoicePhase = VoicePhase.IDLE, val live: Boolean = false,
    val device: String = "", val muted: Boolean = false,
    val heard: String = "", val answer: String = "", val message: String = "",
    val firstSoundMs: Long? = null, val level: Int = 0,
    val wake: WakeDuration? = null,
    val automatic: Boolean = false, val standby: Standby? = null,
) {
    val waiting get() = phase == VoicePhase.WAITING
    val handsFree get() = wake != null
    val testOnly get() = wake == WakeDuration.TEST
    val active get() = phase != VoicePhase.IDLE && phase != VoicePhase.ENDED
}

/** Manual sessions and the separately authorised Listen on connect service share one audio owner. */
@Singleton
class TalkController @Inject constructor(@ApplicationContext private val context: Context) {
    internal val current = MutableStateFlow(VoiceState())
    val state = current.asStateFlow()
    internal var reconfigure: (() -> Unit)? = null
    internal var interrupt: (() -> Unit)? = null
    internal var muteChanged: (() -> Unit)? = null
    internal var stopNow: ((String) -> Unit)? = null
    internal var connectionChanged: ((ConnectionSignal) -> Unit)? = null
    internal var reminderCheck: Job? = null
    internal var requested: AudioChoice? = null
        private set
    private var stopping = false

    internal fun closed() { stopping = false }

    fun start(source: AudioChoice, live: Boolean, wake: WakeDuration? = null) {
        if (current.value.active || stopping) return
        if (savedRoute(context) == Route.PHONE_GEMINI) {
            ended("Gemini on your phone handles voice. Prism’s mic is off.")
            return
        }
        if (wake != null && (!source.bluetooth || live || !wake.worksIn(savedRoute(context)) ||
                !canShowVoice(context))) {
            ended("Select Bluetooth audio and allow Prism voice notifications.")
            return
        }
        // Starting another mode replaces any interrupted auto session and its recovery prompt.
        AutoListen(context).clear()
        requested = source
        current.value = VoiceState(VoicePhase.OPENING, live, source.name, wake = wake)
        runCatching {
            context.startForegroundService(Intent(context, TalkService::class.java)
                .putExtra("audio", source.id).putExtra("live", live))
        }.onFailure { ended("Open Prism in front and allow the microphone to start talking.") }
    }

    internal fun waiting(target: SavedHeadset, reason: Standby) {
        requested = null
        current.value = VoiceState(VoicePhase.WAITING, device = target.name, wake = WakeDuration.MANUAL,
            automatic = true, muted = reason == Standby.PAUSED, standby = reason)
    }

    fun listenOnConnect(target: SavedHeadset) {
        if (current.value.active || stopping) return
        val auto = AutoListen(context)
        val grant = auto.enable(target)
        if (grant == null) {
            ended("Choose saved glasses and allow Nearby devices, microphone and notifications.")
            return
        }
        waiting(target, Standby.AWAY)
        runCatching {
            checkNotNull(context.startForegroundService(Intent(context, TalkService::class.java)
                .setAction(AutoListen.ENABLE).putExtra(AutoListen.TOKEN, grant.token)))
        }.onFailure {
            auto.clear()
            ended("Keep Prism open and allow the microphone to enable auto-listening.")
        }
    }

    /** Called only on resume of the visible Prism activity. Never grants new access or undoes Pause. */
    internal fun restoreWhenVisible() {
        if (current.value.active || stopping) return
        val auto = AutoListen(context)
        val grant = auto.read() ?: return
        if (!auto.allowed() || grant.paused) return
        waiting(grant.headset, Standby.AWAY)
        runCatching {
            checkNotNull(context.startForegroundService(Intent(context, TalkService::class.java)
                .setAction(AutoListen.RESTORE).putExtra(AutoListen.TOKEN, grant.token)))
        }.onFailure {
            ended("Android could not resume Bluetooth monitoring.")
            offerResume(context, grant)
        }
    }

    fun toggleMute() {
        if (!current.value.active) return
        if (current.value.automatic && muteChanged == null) {
            val auto = AutoListen(context)
            val grant = auto.read() ?: return
            val paused = !current.value.muted
            auto.pause(grant.token, paused)
            waiting(grant.headset, if (paused) Standby.PAUSED else Standby.AWAY)
            return
        }
        current.update { it.copy(muted = !it.muted, level = 0) }
        muteChanged?.invoke()
    }
    fun cut() = interrupt?.invoke()

    fun stop() {
        if (!current.value.active) return
        stopping = true
        val enabled = current.value.automatic
        val reason = if (enabled) "Listen on connect turned off." else "Conversation ended."
        stopNow?.let { it(reason); return }
        if (enabled) AutoListen(context).clear()
        ended(reason)
        if (!context.stopService(Intent(context, TalkService::class.java))) stopping = false
    }

    internal fun ended(why: String) {
        requested = null
        current.value = VoiceState(VoicePhase.ENDED, message = why, firstSoundMs = current.value.firstSoundMs)
    }
}

@AndroidEntryPoint
class TalkService : Service() {
    @Inject lateinit var controller: TalkController
    @Inject lateinit var config: AssistantConfigStore
    @Inject lateinit var plan: ChatGptPlan
    @Inject lateinit var messages: WhatsAppOutbox
    @Inject lateinit var vision: GlassesVision
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screen get() = controller.current
    private val auto by lazy { AutoListen(this) }
    private var watcher: ConnectionWatcher? = null
    private var session: AudioSession? = null
    internal var newSession: (AudioChoice, Boolean) -> AudioSession = { device, live ->
        TalkSession(this, controller, config, plan, messages, device, live, ::updateNotification,
            ::end, { reason -> lastProblem = reason; watcher?.interrupted() ?: end(reason) },
            lens = vision.lens, refreshSettings = {
                standby(Standby.SETTLING)
                watcher?.changed()
            })
    }
    private var lastProblem = ""
    private var closing = false
    private val restart get() = if (watcher != null && !closing) START_STICKY else START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (closing) return START_NOT_STICKY
        when (intent?.action) {
            "end" -> {
                if (screen.value.automatic) return restart
                end("Conversation ended.")
                return START_NOT_STICKY
            }
            "mute" -> {
                if (screen.value.automatic) return restart
                if (session != null) controller.toggleMute() else stopSelf()
                return restart
            }
        }
        val unpause = intent?.action == AutoListen.UNPAUSE
        if (watcher != null || session != null) {
            if (unpause && watcher != null && screen.value.muted &&
                auto.read()?.token == intent.getStringExtra(AutoListen.TOKEN)) controller.toggleMute()
            return restart
        }
        if (intent == null || unpause || intent.action == AutoListen.ENABLE ||
            intent.action == AutoListen.RESTORE || intent.action == AutoListen.RESUME) {
            // A null intent is Android restoring a previously started sticky service. Bluetooth
            // broadcasts never call startForegroundService. Cold starts require a notification tap.
            val grant = auto.read()
            if (grant == null || (intent != null && grant.token != intent.getStringExtra(AutoListen.TOKEN))) {
                if (!screen.value.active) stopSelf()
                return START_NOT_STICKY
            }
            if (!auto.allowed() || (intent?.action == AutoListen.ENABLE && !authorised())) {
                auto.clear()
                end("Check your saved glasses, assistant, microphone and notification permissions.")
                return START_NOT_STICKY
            }
            if (intent?.action == AutoListen.RESUME && (grant.paused ||
                    grant.headset.audio(audioChoices(this)) == null)) {
                auto.dismissReminder()
                stopSelf()
                return START_NOT_STICKY
            }
            if (unpause) auto.pause(grant.token, false)
            controller.waiting(grant.headset, if (grant.paused && !unpause) Standby.PAUSED else Standby.AWAY)
            if (!promote(recover = grant.takeUnless { intent?.action == AutoListen.ENABLE })) return START_NOT_STICKY
            auto.dismissReminder()
            val monitor = ConnectionWatcher(this, scope, grant, { session?.source }, ::authorised,
                { begin(it, false) }, ::standby, ::end)
            watcher = monitor
            controller.stopNow = ::end
            controller.muteChanged = { monitor.pause(screen.value.muted) }
            controller.connectionChanged = monitor::signal
            controller.reconfigure = {
                if (session != null) standby(Standby.SETTLING)
                monitor.retry()
                updateNotification()
            }
            controller.interrupt = { if (screen.value.waiting) monitor.retry() else session?.cut() }
            try {
                monitor.start()
                scope.launch {
                    combine(config.config, config.consent) { _, _ -> Unit }.collect { monitor.changed() }
                }
            } catch (_: Exception) {
                end("Couldn’t monitor Bluetooth. Check Nearby devices and try again.")
            }
            return restart
        }
        val source = requestedDevice(audioChoices(this), controller.requested, intent.getIntExtra("audio", -1))
        if (source == null || screen.value.automatic || screen.value.phase != VoicePhase.OPENING) {
            end("The selected audio device disconnected.")
            return START_NOT_STICKY
        }
        if (!promote()) return START_NOT_STICKY
        controller.stopNow = ::end
        controller.interrupt = { session?.cut() }
        controller.muteChanged = { session?.muteChanged() }
        begin(source, intent.getBooleanExtra("live", false))
        return START_NOT_STICKY
    }

    internal var foreground: (Notification) -> Unit = { notice ->
        val connected = if (screen.value.handsFree || controller.requested?.bluetooth == true)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        startForeground(42, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or connected)
    }

    private fun promote(recover: AutoGrant? = null): Boolean = try {
        foreground(notification())
        true
    } catch (_: Exception) {
        if (recover == null) end("Microphone access was blocked. Start from the open app.")
        else {
            // A rejected OS restoration must never open a microphone or spin up a retry loop.
            // Preserve the user's choice so the next connection can offer a single tap.
            closing = true
            release()
            controller.ended("Android stopped auto-listening. Tap to start it again.")
            offerResume(this, recover)
            stopSelf()
        }
        false
    }

    private fun authorised(): Boolean {
        val chosen = config.config.value
        return chosen.enabled && chosen.readyForVoice && config.allows(chosen.service)
    }

    private fun begin(source: AudioChoice, live: Boolean) {
        if (closing || !screen.value.active || session != null) return
        if (watcher != null) {
            screen.value = VoiceState(VoicePhase.OPENING, device = source.name, wake = WakeDuration.MANUAL,
                automatic = true)
            updateNotification()
        }
        val next = newSession(source, live)
        session = next
        next.start()
    }

    private fun closeSession() {
        val previous = session
        session = null
        previous?.close()
    }

    private fun standby(reason: Standby) {
        if (closing || !screen.value.active) return
        val target = auto.read()?.headset ?: return end("Saved device changed.")
        closeSession()
        if (reason != Standby.RETRYING && reason != Standby.BLOCKED) lastProblem = ""
        val message = if (reason == Standby.SETUP) config.config.value.let {
            it.voiceSetupHelp(config.allows(it.service))
        } else lastProblem
        if (screen.value.standby == reason && screen.value.waiting && screen.value.message == message) return
        controller.waiting(target, reason)
        if (message.isNotEmpty()) screen.update { it.copy(message = message) }
        updateNotification()
    }

    // Swiping the task away ends a manual conversation. Listen on connect has its own persistent
    // notification and an explicit off action, independent of the app's task.
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (watcher == null) end("Conversation ended.")
        super.onTaskRemoved(rootIntent)
    }

    private fun end(why: String) {
        if (closing) return
        closing = true
        if (watcher != null || screen.value.automatic) auto.clear()
        release()
        controller.ended(why)
        stopSelf()
    }

    private fun release() {
        controller.reconfigure = null
        controller.interrupt = null
        controller.muteChanged = null
        controller.stopNow = null
        controller.connectionChanged = null
        watcher?.close()
        watcher = null
        scope.cancel()
        closeSession()
    }

    override fun onDestroy() {
        closing = true
        release()
        if (screen.value.active) controller.ended("Conversation ended.")
        controller.closed()
        super.onDestroy()
    }

    private fun updateNotification() {
        if (!closing && screen.value.active) runCatching {
            getSystemService(NotificationManager::class.java).notify(42, notification())
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(voiceChannel())
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 82, Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, "prism_talk").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
        val state = screen.value
        // A stop tap must also revoke the saved choice if the service dies while the tap is in flight.
        val grant = if (state.automatic) auto.read() else null
        val end = grant?.let { controlAction(this, it, AutoListen.DISABLE) }
            ?: PendingIntent.getService(this, 83, Intent(this, TalkService::class.java).setAction("end"), flags)
        val mute = grant?.let { controlAction(this, it, if (state.muted) AutoListen.UNPAUSE else AutoListen.PAUSE) }
            ?: PendingIntent.getService(this, 84, Intent(this, TalkService::class.java).setAction("mute"), flags)
        val phrase = Personalisation.read(this).phrase
        val title = when {
            state.phase == VoicePhase.LOOKING -> "Prism · Using the glasses camera"
            !state.handsFree -> "Prism · Phone microphone active"
            state.automatic && state.muted -> "Prism · Auto-listening paused"
            state.standby == Standby.SYSTEM_MUTED -> "Prism · Phone microphone muted"
            state.standby == Standby.BUSY -> "Prism · Waiting for call to end"
            state.standby == Standby.SETUP -> "Prism · Connect your assistant"
            state.standby == Standby.BLOCKED -> "Prism · Check Bluetooth audio"
            state.waiting -> "Prism · Waiting for glasses"
            state.muted -> "Prism · Microphone muted"
            state.testOnly -> "Prism · Offline microphone test"
            state.phase == VoicePhase.OPENING -> "Prism · Preparing offline speech"
            state.phase == VoicePhase.ARMED -> "Prism · Say “$phrase”"
            state.phase == VoicePhase.SPEAKING -> "Prism · Speaking"
            state.phase == VoicePhase.THINKING -> "Prism · Thinking"
            else -> "Prism · Listening"
        }
        return Notification.Builder(this, "prism_voice")
            .setSmallIcon(R.drawable.ic_stat_visor).setOngoing(true).setOnlyAlertOnce(true).setContentTitle(title)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentText(when {
                state.waiting -> state.message.ifBlank { state.standby?.explanation ?: "Mic off" }
                state.automatic && state.phase == VoicePhase.OPENING -> "Connecting to your saved glasses"
                state.automatic -> "Phone mic · " + config.config.value.provider.label + " on your glasses"
                state.handsFree -> "Phone mic · Replies in your glasses"
                else -> "Tap to return to the conversation"
            })
            .setContentIntent(open)
            .setDeleteIntent(end)
            .apply { if (state.handsFree) addAction(Notification.Action.Builder(null,
                if (state.automatic) (if (state.muted) "Resume" else "Pause")
                else if (state.muted) "Unmute" else "Mute", mute).build()) }
            .addAction(Notification.Action.Builder(null, when {
                state.automatic -> "Turn off"
                state.testOnly -> "Finish test"
                state.handsFree -> "Stop listening"
                else -> "End session"
            }, end).build()).build()
    }
}
