// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.IBinder
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.macedonga.visor.MainActivity
import com.macedonga.visor.R
import com.macedonga.visor.core.assistant.AssistantConfig
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.BluetoothLive
import com.macedonga.visor.core.assistant.ChatGptPlan
import com.macedonga.visor.core.assistant.Exchange
import com.macedonga.visor.core.assistant.GlassesEars
import com.macedonga.visor.core.assistant.QuickVoice
import com.macedonga.visor.core.assistant.liveService
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.settings.Need
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class VoicePhase { IDLE, OPENING, ARMED, LISTENING, THINKING, SPEAKING, ENDED }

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
) {
    val handsFree get() = wake != null
    val testOnly get() = wake == WakeDuration.TEST
    val active get() = phase != VoicePhase.IDLE && phase != VoicePhase.ENDED
}

/** Only an explicit tap, either in the app or on its configured Quick Settings tile, can start capture. */
@Singleton
class TalkController @Inject constructor(@ApplicationContext private val context: Context) {
    internal val current = MutableStateFlow(VoiceState())
    val state = current.asStateFlow()
    internal var interrupt: (() -> Unit)? = null
    internal var muteChanged: (() -> Unit)? = null
    internal var requested: AudioChoice? = null
        private set
    private var stopping = false

    internal fun closed() { stopping = false }

    fun start(source: AudioChoice, live: Boolean, wake: WakeDuration? = null) {
        if (current.value.active || stopping) return
        if (wake != null && (!source.bluetooth || live || !wake.worksIn(savedRoute(context)) ||
                !canShowVoice(context))) {
            ended("Select Bluetooth audio and allow Prism voice notifications.")
            return
        }
        requested = source
        current.value = VoiceState(VoicePhase.OPENING, live, source.name, wake = wake)
        runCatching {
            context.startForegroundService(Intent(context, TalkService::class.java)
                .putExtra("audio", source.id).putExtra("live", live))
        }.onFailure { ended("Open Prism in front and allow the microphone to start talking.") }
    }

    fun toggleMute() {
        if (!current.value.active) return
        current.update { it.copy(muted = !it.muted, level = 0) }
        muteChanged?.invoke()
    }
    fun cut() = interrupt?.invoke()

    fun stop() {
        if (!current.value.active) return
        stopping = true
        ended("Conversation ended.")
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screen get() = controller.current
    private var route: VoiceAudio? = null
    private var ears: GlassesEars? = null
    private var listener: WakeListener? = null
    private var rearm: Job? = null
    private var signal: ToneGenerator? = null
    private var live: BluetoothLive? = null
    private var speaker: LiveSpeaker? = null
    private var tts: TextToSpeech? = null
    private var job: Job? = null
    private var turn = 0
    private val pending = mutableSetOf<String>()
    private val recent = ArrayDeque<Exchange>()
    private val switching by lazy { VoiceSwitch(config) }
    private var selectedAssistant: AssistantConfig? = null
    private var applyingSwitch = false
    private var first = false
    private var finished = false
    private var askedAt = 0L
    private var ready = false
    private var closing = false
    private var lastActivity = 0L
    private fun now() = SystemClock.elapsedRealtime()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == "end") {
            end("Conversation ended.")
            return START_NOT_STICKY
        }
        if (intent.action == "mute") {
            if (route != null) controller.toggleMute() else stopSelf()
            return START_NOT_STICKY
        }
        if (route != null) return START_NOT_STICKY
        // Audio port IDs can be reused after a disconnect between the tap and service startup.
        val source = requestedDevice(audioChoices(this), controller.requested, intent.getIntExtra("audio", -1))
        val useLive = intent.getBooleanExtra("live", false)
        try {
            startForeground(42, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: Exception) {
            end("Microphone access was blocked. Start from the open app.")
            return START_NOT_STICKY
        }
        if (source == null || screen.value.phase != VoicePhase.OPENING) {
            end("The selected audio device disconnected.")
            return START_NOT_STICKY
        }
        val wake = screen.value.wake
        if (wake != null && (!source.bluetooth || useLive || !wake.worksIn(savedRoute(this)) || !canShowVoice(this))) {
            end("Check your Bluetooth device and allow voice notifications.")
            return START_NOT_STICKY
        }
        val offlineTest = wake == WakeDuration.TEST
        val chosen = config.config.value
        val service = if (useLive) chosen.liveService else chosen.service
        if (!offlineTest && (!chosen.enabled || service == null || !config.allows(service) ||
                (if (useLive) !chosen.hasLiveModel else !chosen.readyForVoice))) {
            end("Check your assistant, model and sharing permission in settings.")
            return START_NOT_STICKY
        }

        selectedAssistant = chosen
        val device = VoiceAudio(this, source) { end("Audio interrupted. Start again when you’re ready.") }
        route = device
        val opened = now()
        lastActivity = opened
        controller.interrupt = {
            if (useLive) speaker?.cut() else resetListening()
        }
        if (wake != null) {
            listener = WakeListener(scope, assets, ::onWakeEvent) {
                end("Offline speech was interrupted. Restart hands-free mode.")
            }
            controller.muteChanged = {
                if (screen.value.muted) {
                    listener?.pause()
                    cancelLocal()
                }
                if (ready && screen.value.phase in setOf(VoicePhase.ARMED, VoicePhase.LISTENING)) armWake()
                updateNotification()
            }
        }
        if (!offlineTest) scope.launch {
            combine(config.config, config.consent) { _, _ -> Unit }.collect {
                val current = config.config.value
                val provider = if (useLive) current.liveService else current.service
                if (!applyingSwitch && (current != selectedAssistant || provider == null || !config.allows(provider)))
                    end("Assistant settings changed. Start a new conversation.")
            }
        }
        scope.launch {
            try {
                if (useLive) {
                    // Paid live connections only start after the chosen audio route is available.
                    device.acquire()
                    openLive()
                } else coroutineScope {
                    // Prepare local speech while Android negotiates the Bluetooth voice route.
                    val audio = async { device.acquire() }
                    openTurns()
                    listener?.awaitReady()
                    audio.await()
                }
                if (closing || !screen.value.active) return@launch
                if (wake == null) {
                    ready = true
                    screen.update { it.copy(phase = VoicePhase.LISTENING) }
                }
                var frame = 0
                device.capture { block, peak ->
                    if (wake != null && frame == 0) scope.launch {
                        // Announce readiness only after capture verifies the actual Bluetooth microphone.
                        ready = true
                        armWake()
                        if (!screen.value.muted) tone()
                    }
                    val s = screen.value
                    if (!s.active) return@capture
                    val send = !s.muted && (useLive || s.phase == VoicePhase.LISTENING)
                    if (frame++ % 4 == 0) screen.update { it.copy(level = if (send) (peak / 110).coerceAtMost(100) else 0) }
                    if (useLive) live?.input(if (send) block else ShortArray(block.size))
                    else if (wake != null) {
                        if (!s.muted && (s.phase == VoicePhase.ARMED || s.phase == VoicePhase.LISTENING))
                            listener?.feed(block)
                    } else ears?.hearPcm(if (send) block else ShortArray(block.size))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                end(if (useLive) "Live audio couldn’t start. Check the live model, key and Bluetooth route."
                    else (e as? IllegalStateException)?.message?.take(140) ?: "Couldn’t use this audio device.")
            }
        }
        scope.launch {
            while (isActive && !closing) {
                delay(if (wake == null) 250 else 1000)
                if (useLive && ready && speaker?.playing == false && screen.value.phase == VoicePhase.SPEAKING)
                    screen.update { it.copy(phase = VoicePhase.LISTENING) }
                if (wake == null) {
                    if (now() - lastActivity > 90_000 || now() - opened > 900_000) end("Voice session timed out.")
                } else {
                    if (wake.minutes > 0 && now() - opened >= wake.minutes * 60_000L) end("Hands-free session finished.")
                    if (!canShowVoice(this@TalkService)) end("Allow voice notifications to keep listening.")
                    if (!wake.worksIn(savedRoute(this@TalkService))) end("Glasses mode changed.")
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun openLive() {
        val output = LiveSpeaker(scope, started = {
            lastActivity = now()
            screen.update { it.copy(phase = VoicePhase.SPEAKING) }
        }, fail = { end("Live playback was interrupted.") })
        speaker = output
        val call = BluetoothLive(scope, config.config.value, config, output::play, { output.playing }, output::cut,
            words = { q, a ->
                if (q.isNotBlank() || a.isNotBlank()) lastActivity = now()
                screen.update { if (it.active) it.copy(heard = q, answer = a) else it }
            }, failed = { end("Live audio disconnected. Check the connection before restarting.") })
        live = call
        call.start()
    }

    private suspend fun openTurns() {
        val initialised = CompletableDeferred<Boolean>()
        val synth = TextToSpeech(this) { initialised.complete(it == TextToSpeech.SUCCESS) }
        tts = synth
        check(withTimeoutOrNull(7500) { initialised.await() } == true) { "Set a text-to-speech engine in Android settings." }
        synth.setAudioAttributes(requireNotNull(route).attributes)
        val locale = if (listener != null) Locale.getDefault().takeIf { it.language == "en" } ?: Locale.UK
        else config.config.value.speechLanguage.takeIf(String::isNotBlank)
            ?.let(Locale::forLanguageTag) ?: Locale.getDefault()
        synth.language = locale
        val voices = synth.voices.orEmpty().filter {
            !it.isNetworkConnectionRequired && it.locale.language == locale.language &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }
        val selected = voices.firstOrNull { it.locale == locale } ?: voices.firstOrNull()
        if (listener != null) check(selected != null && synth.setVoice(selected) == TextToSpeech.SUCCESS) {
            "Install an offline English text-to-speech voice in Android settings."
        } else if (selected != null) synth.voice = selected
        synth.setSpeechRate(1.06f)
        synth.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                scope.launch {
                    if (utteranceId !in pending || closing) return@launch
                    val ms = if (first) now() - askedAt else screen.value.firstSoundMs
                    first = false
                    screen.update { it.copy(phase = VoicePhase.SPEAKING, firstSoundMs = ms) }
                }
            }
            override fun onDone(utteranceId: String) {
                scope.launch { if (pending.remove(utteranceId) && pending.isEmpty() && finished) listenAgain() }
            }
            @Deprecated("Legacy TTS errors")
            override fun onError(utteranceId: String) {
                scope.launch { if (utteranceId in pending) end("Speech playback failed. Check your Android voice.") }
            }
        })
        // Hands-free must never open or feed Android's (potentially networked) recogniser.
        if (listener != null) return
        val input = GlassesEars(this, locale, pcmOnly = true, onUtterance = { text, _, _ ->
            scope.launch {
                if (screen.value.phase == VoicePhase.LISTENING && !screen.value.muted) respond(text)
            }
        }, onProblem = { problem ->
            if (!problem.contains("using its usual recogniser") && !problem.startsWith("speech model")) end(problem.take(150))
        }, onPartial = { partial ->
            if (screen.value.phase == VoicePhase.LISTENING && !screen.value.muted) {
                lastActivity = now()
                screen.update { it.copy(heard = partial, answer = "") }
            }
        })
        ears = input
        input.start()
    }

    private fun cancelLocal() {
        messages.cancelVoice(Origin.TALK)
        switching.clear()
    }

    private fun armWake() {
        if (!ready || closing || !screen.value.active) return
        if (screen.value.muted) cancelLocal()
        val local = !screen.value.testOnly && (messages.awaitingSpeech(Origin.TALK) || switching.waiting())
        screen.update { it.copy(phase = if (local) VoicePhase.LISTENING else VoicePhase.ARMED, level = 0) }
        if (!screen.value.muted) {
            listener?.listen(local)
            if (local) tone()
        }
        updateNotification()
    }

    private fun tone() {
        runCatching {
            if (signal == null) signal = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 30)
            signal?.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
        }
    }

    private fun onWakeEvent(event: WakeEvent) {
        if (closing || !screen.value.active || screen.value.muted) return
        when (event) {
            WakeEvent.Detected -> screen.update {
                it.copy(phase = VoicePhase.LISTENING, heard = "", answer = "", firstSoundMs = null)
            }
            WakeEvent.Prompt -> tone()
            WakeEvent.Expired -> {
                cancelLocal()
                armWake()
            }
            is WakeEvent.Question -> {
                listener?.pause()
                if (WakeWords.stop(event.words)) end("Hands-free session ended.")
                else respond(event.words, event.localOnly)
            }
        }
    }

    private fun respond(question: String, localOnly: Boolean = false) {
        if (question.isBlank() || closing || !screen.value.active) return
        askedAt = now()
        lastActivity = askedAt
        first = true
        finished = false
        val id = ++turn
        var seq = 0
        val buffer = VoiceBuffer()
        val response = StringBuilder()
        screen.update { it.copy(phase = VoicePhase.THINKING, heard = question, answer = "", firstSoundMs = null, level = 0) }
        fun chunk(delta: String, last: Boolean) {
            if (id != turn || closing || !screen.value.active) return
            response.append(delta)
            if (delta.isNotEmpty()) screen.update { it.copy(answer = response.toString()) }
            for (sentence in buffer.feed(delta, last)) {
                val piece = "$id-${seq++}"
                pending.add(piece)
                if (tts?.speak(sentence, TextToSpeech.QUEUE_ADD, null, piece) != TextToSpeech.SUCCESS) {
                    end("Android couldn’t speak this answer.")
                    return
                }
            }
            if (last) {
                finished = true
                if (pending.isEmpty()) listenAgain()
            }
        }
        if (screen.value.testOnly) {
            // End locally before any account, message, switching or network operation.
            chunk("I heard you. Your microphone and wake phrase are working.", true)
            return
        }
        job = scope.launch {
            try {
                val message = messages.voice(Origin.TALK, question)
                if (message != null) switching.clear()
                val local = message ?: switching.hear(question, directGlasses()) { target ->
                    applyingSwitch = true
                    try {
                        recent.clear()
                        config.useAssistant(target)
                        selectedAssistant = config.config.value
                    } finally {
                        applyingSwitch = false
                    }
                }
                if (local != null) {
                    chunk(local, true)
                } else if (localOnly) {
                    // Delayed, expired or unrecognised replies must never become AI questions.
                    cancelLocal()
                    chunk("Cancelled.", true)
                } else {
                    val result = QuickVoice(config, plan).answer(question, recent.toList()) { part ->
                        scope.launch { chunk(part, false) }
                    }
                    if (id != turn) return@launch
                    recent.addLast(Exchange(question, result))
                    while (recent.size > 5) recent.removeFirst()
                    chunk("", true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                end(when {
                    plan.limited.value -> "ChatGPT usage limit reached. Manage usage in your account."
                    plan.notShared.value -> "Allow Prism to use your ChatGPT plan in Usage settings."
                    else -> "No complete answer. Check your connection, model and assistant access."
                })
            }
        }
    }

    private fun listenAgain() {
        if (!ready || closing || !screen.value.active) return
        lastActivity = now()
        if (listener == null) screen.update { it.copy(phase = VoicePhase.LISTENING) }
        else {
            rearm?.cancel()
            rearm = scope.launch {
                delay(260) // flush the tail of the last spoken word on the Bluetooth link
                armWake()
            }
        }
    }

    private fun resetListening() {
        turn++
        job?.cancel()
        switching.clear()
        pending.clear()
        tts?.stop()
        messages.cancelVoice(Origin.TALK)
        listenAgain()
    }

    private fun end(why: String) {
        scope.launch {
            if (closing) return@launch
            closing = true
            controller.ended(why)
            stopSelf()
        }
    }

    override fun onDestroy() {
        closing = true
        listener?.close()
        signal?.release()
        scope.cancel()
        controller.interrupt = null
        controller.muteChanged = null
        ears?.stop()
        live?.close()
        speaker?.close()
        tts?.stop()
        tts?.shutdown()
        route?.release()
        recent.clear()
        messages.cancelVoice(Origin.TALK)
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
        manager.createNotificationChannel(NotificationChannel("prism_voice", "Voice sessions", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 82, Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, "prism_talk").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
        val stop = PendingIntent.getService(this, 83, Intent(this, TalkService::class.java).setAction("end"), flags)
        val mute = PendingIntent.getService(this, 84, Intent(this, TalkService::class.java).setAction("mute"), flags)
        val state = screen.value
        val title = when {
            !state.handsFree -> "Prism voice is active"
            state.muted -> "Prism · Microphone muted"
            state.testOnly -> "Prism · Offline microphone test"
            state.phase == VoicePhase.OPENING -> "Prism · Preparing offline speech"
            else -> "Prism · “Hey Meta” is active"
        }
        return Notification.Builder(this, "prism_voice")
            .setSmallIcon(R.drawable.ic_stat_visor).setOngoing(true).setOnlyAlertOnce(true).setContentTitle(title)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentText(if (state.handsFree) "Bluetooth hands-free · Tap to open" else "Tap to return to the conversation")
            .setContentIntent(open)
            .setDeleteIntent(stop)
            .apply { if (state.handsFree) addAction(Notification.Action.Builder(null,
                if (state.muted) "Unmute" else "Mute", mute).build()) }
            .addAction(Notification.Action.Builder(null, "End session", stop).build()).build()
    }
}
