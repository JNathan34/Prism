// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.macedonga.visor.core.assistant.AssistantConfig
import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.BluetoothLive
import com.macedonga.visor.core.assistant.ChatGptPlan
import com.macedonga.visor.core.assistant.Exchange
import com.macedonga.visor.core.assistant.GlassesEars
import com.macedonga.visor.core.assistant.QuickVoice
import com.macedonga.visor.core.assistant.liveService
import com.macedonga.visor.core.assistant.service
import java.util.Locale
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The service may own a standby watcher for hours without constructing a session. */
internal interface AudioSession : AutoCloseable {
    val source: AudioChoice
    fun start()
    fun cut()
    fun muteChanged()
}

internal fun AssistantConfig.talkLocale(): Locale =
    speechLanguage.takeIf(String::isNotBlank)?.let(Locale::forLanguageTag) ?: Locale.getDefault()

/** One Bluetooth connection owns its recogniser, audio, replies and conversation history. */
internal class TalkSession(
    private val context: Context,
    private val controller: TalkController,
    private val config: AssistantConfigStore,
    private val plan: ChatGptPlan,
    private val messages: WhatsAppOutbox,
    override val source: AudioChoice,
    private val useLive: Boolean,
    private val updateNotification: () -> Unit,
    private val finish: (String) -> Unit,
    private val lost: (String) -> Unit,
    private val refreshSettings: (() -> Unit)? = null,
    private val useNeural: Boolean = true,
    private val openAudio: (() -> Unit) -> SessionAudio = { VoiceAudio(context, source, it) },
    private val openWake: (CoroutineScope, (WakeEvent) -> Unit, () -> Unit) -> WakeInput = { owner, event, failed ->
        WakeListener(owner, context.assets, event, failed)
    },
    private val openSpeaker: (CoroutineScope, SessionAudio, (String) -> Unit, (String) -> Unit, () -> Unit) -> NeuralSpeaker =
        { owner, device, started, done, failed ->
            NeuralSpeaker(owner, context, device.attributes, device::outputValid, started, done, failed)
        },
) : AudioSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screen get() = controller.current
    private var route: SessionAudio? = null
    private var ears: GlassesEars? = null
    private var listener: WakeInput? = null
    private var rearm: Job? = null
    private var signal: ToneGenerator? = null
    private var live: BluetoothLive? = null
    private var speaker: LiveSpeaker? = null
    private var tts: TextToSpeech? = null
    private var voice: NeuralSpeaker? = null
    private var job: Job? = null
    private var turn = 0
    private val pending = mutableSetOf<String>()
    private val recent = ArrayDeque<Exchange>()
    private val switching by lazy { VoiceSwitch(config, shortcuts = { Personalisation.read(context).shortcuts(it) }) }
    private var selectedAssistant: AssistantConfig? = null
    private var applyingSwitch = false
    private var first = false
    private var finished = false
    private var askedAt = 0L
    private var ready = false
    @Volatile private var closing = false
    private var lastActivity = 0L
    private fun now() = SystemClock.elapsedRealtime()

    override fun cut() {
        if (useLive) speaker?.cut() else resetListening()
    }

    override fun muteChanged() {
        if (listener == null) return
        if (screen.value.muted) {
            listener?.pause()
            cancelLocal()
        }
        if (ready && screen.value.phase in setOf(VoicePhase.ARMED, VoicePhase.LISTENING)) armInput()
        updateNotification()
    }

    override fun start() {
        val wake = screen.value.wake
        if (wake != null && (!source.bluetooth || useLive || !wake.worksIn(savedRoute(context)) || !canShowVoice(context))) {
            end("Check your Bluetooth device and allow voice notifications.")
            return
        }
        val offlineTest = wake == WakeDuration.TEST
        val chosen = config.config.value
        val service = if (useLive) chosen.liveService else chosen.service
        if (!offlineTest && (!chosen.enabled || service == null || !config.allows(service) ||
                (if (useLive) !chosen.hasLiveModel else !chosen.readyForVoice))) {
            end("Check your assistant, model and sharing permission in settings.")
            return
        }

        selectedAssistant = chosen
        val device = openAudio { interrupted("Audio interrupted. Start again when you’re ready.") }
        route = device
        val opened = now()
        lastActivity = opened
        val offline = !useLive && (wake != null || chosen.talkLocale().language == "en")
        if (offline) {
            listener = openWake(scope, ::onWakeEvent) {
                interrupted("Offline speech was interrupted. Check the glasses connection.")
            }
        }
        if (!offlineTest) scope.launch {
            combine(config.config, config.consent) { _, _ -> Unit }.collect {
                val current = config.config.value
                val provider = if (useLive) current.liveService else current.service
                if (!applyingSwitch && (current != selectedAssistant || provider == null || !config.allows(provider))) {
                    if (screen.value.automatic && refreshSettings != null) refreshSettings.invoke()
                    else end("Assistant settings changed. Start a new conversation.")
                }
            }
        }
        scope.launch {
            try {
                if (useLive) {
                    // Paid live connections only start after the chosen audio route is available.
                    audioOperation { device.acquire() }
                    openLive()
                } else coroutineScope {
                    // Prepare local speech while Android negotiates the Bluetooth voice route.
                    val audio = async { audioOperation { device.acquire() } }
                    openTurns()
                    listener?.awaitReady()
                    audio.await()
                }
                if (closing || !screen.value.active) return@launch
                if (!offline) {
                    ready = true
                    screen.update { it.copy(phase = VoicePhase.LISTENING) }
                }
                var frame = 0
                audioOperation {
                    device.capture { block, peak ->
                        if (offline && frame == 0) scope.launch {
                            // Announce readiness only after capture verifies the actual Bluetooth microphone.
                            ready = true
                            armInput()
                            if (wake != null && !screen.value.muted) tone()
                        }
                        val s = screen.value
                        if (closing || !s.active || s.waiting) return@capture
                        val send = !s.muted && (useLive || s.phase == VoicePhase.LISTENING)
                        if (frame++ % 4 == 0) screen.update {
                            if (closing || it.waiting || !it.active) it
                            else it.copy(level = if (send) (peak / 110).coerceAtMost(100) else 0)
                        }
                        if (useLive) live?.input(if (send) block else ShortArray(block.size))
                        else if (offline) {
                            if (!s.muted && (s.phase == VoicePhase.ARMED || s.phase == VoicePhase.LISTENING))
                                listener?.feed(block)
                        } else ears?.hearPcm(if (send) block else ShortArray(block.size))
                    }
                }
            } catch (e: AudioFailure) {
                interrupted(e.message ?: "The audio connection was interrupted.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (screen.value.automatic) interrupted("Offline voice couldn’t start. Retrying.")
                else end(if (useLive) "Live audio couldn’t start. Check the live model, key and Bluetooth route."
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
                    if (!canShowVoice(context)) end("Allow voice notifications to keep listening.")
                    if (!wake.worksIn(savedRoute(context))) end("Glasses mode changed.")
                }
            }
        }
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

    private fun speechStarted(id: String) {
        scope.launch {
            if (id !in pending || closing) return@launch
            val ms = if (first) now() - askedAt else screen.value.firstSoundMs
            first = false
            screen.update { it.copy(phase = VoicePhase.SPEAKING, firstSoundMs = ms) }
        }
    }

    private fun speechFinished(id: String) {
        scope.launch { if (pending.remove(id) && pending.isEmpty() && finished) listenAgain() }
    }

    private fun speak(text: String, id: String, flush: Boolean = false): Boolean {
        val output = voice
        if (output != null) {
            if (flush) output.stop()
            return output.speak(id, text, VoiceStyle.read(context, config.config.value.provider))
        }
        val queue = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        return tts?.speak(text, queue, null, id) == TextToSpeech.SUCCESS
    }

    /** Keep the phone's installed voices available for other Talk languages. */
    private suspend fun openAndroidVoice(locale: Locale) {
        val initialised = CompletableDeferred<Boolean>()
        val synth = TextToSpeech(context) { initialised.complete(it == TextToSpeech.SUCCESS) }
        tts = synth
        check(withTimeoutOrNull(7500) { initialised.await() } == true) { "Set a text-to-speech engine in Android settings." }
        synth.setAudioAttributes(requireNotNull(route).attributes)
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
            override fun onStart(utteranceId: String) = speechStarted(utteranceId)
            override fun onDone(utteranceId: String) = speechFinished(utteranceId)
            @Deprecated("Legacy TTS errors")
            override fun onError(utteranceId: String) {
                scope.launch { if (utteranceId in pending) end("Speech playback failed. Check your Android voice.") }
            }
        })
    }

    private suspend fun openTurns() {
        val locale = if (screen.value.handsFree) Locale.getDefault().takeIf { it.language == "en" } ?: Locale.UK
        else config.config.value.talkLocale()
        if (useNeural && locale.language == "en") {
            val device = requireNotNull(route)
            voice = openSpeaker(scope, device, ::speechStarted, ::speechFinished) {
                interrupted("Voice playback stopped. Check your audio connection.")
            }
        } else openAndroidVoice(locale)
        // English speech stays on the phone. Never start a second recogniser alongside the local one.
        if (listener != null) return
        val input = GlassesEars(context, locale, pcmOnly = true, onUtterance = { text, _, _ ->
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

    private fun armInput() {
        if (!ready || closing || !screen.value.active) return
        if (screen.value.muted) cancelLocal()
        val local = !screen.value.testOnly && (messages.awaitingSpeech(Origin.TALK) || switching.waiting())
        val wake = screen.value.handsFree
        screen.update { it.copy(phase = if (wake && !local) VoicePhase.ARMED else VoicePhase.LISTENING, level = 0) }
        if (!screen.value.muted) {
            listener?.listen(local, handsFree = wake)
            if (local) tone()
        }
        updateNotification()
    }

    private fun tone() {
        if (!Personalisation.read(context).chimes) return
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
                armInput()
            }
            is WakeEvent.Question -> {
                listener?.pause()
                if (WakeWords.stop(event.words)) end(if (screen.value.handsFree) "Hands-free session ended." else "Conversation ended.")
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
                if (!speak(sentence, piece)) {
                    interrupted("Couldn’t play the spoken answer.")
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
            var askingAssistant = false
            try {
                val message = messages.voice(Origin.TALK, question)
                if (message != null) switching.clear()
                val local = message ?: switching.hear(question, context.directGlasses()) { target ->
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
                    askingAssistant = true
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
                if (closing || id != turn) return@launch
                val problem = when {
                    !askingAssistant -> "I couldn’t finish that command. Check WhatsApp before sending again."
                    plan.limited.value -> "ChatGPT usage limit reached. Manage usage in your account."
                    plan.notShared.value -> "Allow Prism to use your ChatGPT plan in Usage settings."
                    else -> "I couldn’t get an answer. Check your connection and assistant settings."
                }
                if (screen.value.automatic) recoverTurn(problem) else end(problem)
            }
        }
    }

    /** A failed turn should not revoke Listen on connect. Never retry a send or a question. */
    private fun recoverTurn(problem: String) {
        // Invalidate late streamed text, unfinished speech and every local confirmation.
        val notice = "interrupted-${++turn}"
        cancelLocal()
        pending.clear()
        pending.add(notice)
        first = false
        finished = true
        screen.update { it.copy(answer = problem, firstSoundMs = null) }
        // The normal utterance completion callback rearms the offline wake detector.
        if (!speak(problem, notice, flush = true)) {
            interrupted("Couldn’t play the spoken answer.")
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
                armInput()
            }
        }
    }

    private fun resetListening() {
        turn++
        job?.cancel()
        switching.clear()
        pending.clear()
        tts?.stop()
        voice?.stop()
        messages.cancelVoice(Origin.TALK)
        listenAgain()
    }

    private class AudioFailure(cause: Exception) : Exception(
        (cause as? IllegalStateException)?.message?.take(140) ?: "Couldn’t use this audio device.", cause
    )

    private inline fun audioOperation(action: () -> Unit) {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw AudioFailure(e)
        }
    }

    private fun interrupted(reason: String) {
        scope.launch { if (!closing) lost(reason) }
    }

    private fun end(why: String) {
        scope.launch { if (!closing) finish(why) }
    }

    override fun close() {
        if (closing) return
        closing = true
        scope.cancel()
        // Mic teardown must not depend on another app's TTS service or a live transport.
        voice?.close()
        runCatching { tts?.stop() }
        runCatching { speaker?.cut() }
        route?.release()
        listener?.close()
        runCatching { signal?.release() }
        runCatching { ears?.stop() }
        runCatching { live?.close() }
        runCatching { speaker?.close() }
        runCatching { tts?.shutdown() }
        recent.clear()
        messages.cancelVoice(Origin.TALK)
        switching.clear()
    }
}
