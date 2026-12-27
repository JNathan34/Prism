// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.AssistantSettingsKey
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.liveService
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.openAppPage
import com.macedonga.visor.ui.VisorIcons as Icons
import com.macedonga.visor.ui.allows
import kotlin.math.abs
import kotlin.math.sin

internal fun chooseDevice(devices: List<AudioChoice>, choice: Int?): AudioChoice? =
    if (choice != null) devices.firstOrNull { it.id == choice }
    else devices.singleOrNull { it.bluetooth }

@Composable
internal fun VoicePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val state by view.talk.state.collectAsStateWithLifecycle()
    val draft by view.outbox.draft.collectAsStateWithLifecycle()
    val label = config.provider.label
    val available = config.readyForVoice && config.enabled && consent[config.service.id] == true
    val liveReady = config.hasLiveModel && config.liveService?.let { consent[it.id] } == true
    var live by remember(config.liveProvider) { mutableStateOf(liveReady && config.liveSameProvider) }
    var routes by remember { mutableStateOf(audioChoices(context)) }
    var choice by remember { mutableStateOf<Int?>(null) }
    var denied by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var nearby by remember { mutableStateOf(context.allows(Manifest.permission.BLUETOOTH_CONNECT)) }
    var pending by remember { mutableStateOf<AudioChoice?>(null) }
    val preferred by view.headset.target.collectAsStateWithLifecycle()
    val selected = if (choice == null && preferred != null) preferred?.audio(routes) else chooseDevice(routes, choice)
    val useLive = live && liveReady
    val title = if ((state.active && state.live) || (!state.active && useLive))
        "${config.liveProvider?.label} Live" else label
    fun refresh() {
        nearby = context.allows(Manifest.permission.BLUETOOTH_CONNECT)
        routes = audioChoices(context)
        if (Need.MIC.granted(context)) denied = false
    }
    fun begin(device: AudioChoice) {
        refresh()
        if (!Need.MIC.granted(context) || (device.bluetooth && !nearby)) {
            denied = true
            return
        }
        if (device !in routes) { notice = "Audio device changed. Select it again."; return }
        notice = ""
        view.mode.selectProvider(config.provider)
        view.talk.start(device, useLive)
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        val start = pending
        pending = null
        if (start != null) begin(start)
        else if (!nearby) denied = true
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        view.outbox.expire()
        onPauseOrDispose { }
    }
    if (state.active) {
        PrivateScreen()
        CallScreen(if (state.testOnly) "Offline test" else title, state,
            !state.testOnly && draft?.destination == Destination.APP, back, view.talk::toggleMute,
            view.talk::cut, view.talk::stop) { open(MessagesKey) }
        return
    }
    Page("Talk", back, { RoundAction(Icons.Settings, "Voice and model settings") { open(AssistantSettingsKey) } }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SoundOrb(VoiceState(), Modifier.size(139.dp))
            Text(title, color = White, style = Visor.type.title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Note(if (useLive) "Live voice  ·  ${config.effectiveLiveModel}" else if (available)
                config.answerModel else "Finish setup to start talking", Modifier.padding(top = 3.dp), Ice)
        }
        if (state.message.isNotEmpty()) Note(state.message, color = if (state.firstSoundMs == null) Ice else Dim)
        if (notice.isNotEmpty()) Note(notice, color = Ice)
        if (!available && !useLive) {
            Action("Set up $label", icon = Icons.Plug) { open(AccountKey) }
            Action("Choose another assistant", primary = false) { open(ProvidersKey) }
        } else {
            if (selected != null) {
                Action("Start on ${selected.name}", icon = Icons.Voice) {
                    val needed = buildList {
                        if (!Need.MIC.granted(context)) add(Manifest.permission.RECORD_AUDIO)
                        if (selected.bluetooth && !nearby) add(Manifest.permission.BLUETOOTH_CONNECT)
                        if (Build.VERSION.SDK_INT >= 33 && !Need.NOTIFY.granted(context))
                            add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    if (needed.isEmpty()) begin(selected)
                    else { pending = selected; permissions.launch(needed.toTypedArray()) }
                }
            }
            if (denied) {
                Note("Grant microphone access to talk. For the Wayfarers, also allow Nearby devices.")
                Action("Review permissions", primary = false) { openAppPage(context) }
            }
            Detail(Icons.Ear, "Hands-free", "Say “Hey Meta” to start each question. English recognition runs on this phone.") {
                open(HandsFreeKey)
            }
            Section("Audio", "Refresh") { refresh() }
            Group {
                if (routes.none { it.bluetooth }) {
                    Detail(Icons.Glasses, if (nearby) "Connect your glasses" else "Find Bluetooth audio",
                        if (nearby) "Turn on Calls for your glasses in Bluetooth settings." else "Allow Nearby devices to use your Wayfarers.") {
                        if (nearby) open(BluetoothKey)
                        else permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                    }
                    Rule()
                }
                routes.forEachIndexed { index, device ->
                    if (index > 0) Rule()
                    Detail(if (device.bluetooth) Icons.Glasses else Icons.Phone, device.name,
                        if (device.bluetooth) "Bluetooth microphone and speakers" else "Built-in microphone and loudspeaker",
                        trailing = { if (selected == device) Icon(Icons.Check, "Selected", tint = Mint) }) {
                        choice = device.id
                        notice = ""
                    }
                }
            }
            if (selected == null) Note("Choose an audio device. Prism will stop if you lose the connection.")
            if (liveReady || config.provider.live) {
                Section("Conversation")
                Group {
                    Detail(Icons.Mic, "Talk", "Spoken replies and local WhatsApp commands.",
                        trailing = { if (!useLive) Icon(Icons.Check, "Selected", tint = Mint) }) { live = false }
                    Rule()
                    val liveName = if (liveReady) config.liveProvider!!.label else label
                    Detail(Icons.Bolt, "$liveName Live", "Two-way audio · API charges apply. No message commands.",
                        tint = Lilac, trailing = { if (useLive) Icon(Icons.Check, "Selected", tint = Mint) }) {
                        if (!liveReady && config.provider.live && config.provider != Provider.OPENAI_COMPATIBLE) {
                            view.store.switchLiveProvider(config.provider)
                        }
                        val next = view.store.config.value
                        if (next.hasLiveModel && next.liveService?.let(view.store::allows) == true) live = true
                        else open(AssistantSettingsKey)
                    }
                }
            }
            Note(if (useLive) "Your microphone audio streams to ${config.liveProvider?.label} for this session. No camera is used."
                else "Talk uses Android speech services, preferring on-device recognition. Recognised questions go to $label. Android services may use the network.")
            if (!useLive) Note("Try “Which assistant am I using?” or “Switch to Gemini”. Say “Confirm switch” to start a fresh chat.")
            if (draft?.destination == Destination.APP) Action("Review WhatsApp draft", primary = false) { open(MessagesKey) }
        }
        Section("Quick Settings")
        Group {
            val instant = selected?.takeIf { it.bluetooth && it.identity != null && available }
            if (instant != null) {
                Detail(Icons.Bolt, "Set up one-tap Talk",
                    "Start the microphone on ${instant.name} from the Talk tile after unlocking. Tap again to end. Uses standard Talk.") {
                    addTalkTile(context, instant)
                }
                Rule()
            }
            Detail(Icons.Apps, "Add a Talk shortcut", "Open the audio picker from Quick Settings. This turns off one-tap microphone start.") {
                addTalkTile(context, null)
            }
        }
        if (state.firstSoundMs != null) Note("Last reply began synthesising ${state.firstSoundMs} ms after transcription.")
        Note("Sessions end after 90 seconds of inactivity or 15 minutes total.")
    }
}

@Composable
internal fun CallScreen(
    title: String, state: VoiceState, hasDraft: Boolean, back: () -> Unit,
    mute: () -> Unit, cut: () -> Unit, end: () -> Unit, messages: () -> Unit,
) {
    val phase = when {
        state.automatic && state.muted -> "Auto-listening paused"
        state.standby == Standby.SYSTEM_MUTED -> "Phone microphone muted"
        state.standby == Standby.BUSY -> "Waiting for call to end"
        state.standby == Standby.BLOCKED -> "Check Bluetooth audio"
        state.standby == Standby.RETRYING || state.standby == Standby.SETTLING -> "Checking connection"
        state.waiting -> "Waiting for glasses"
        state.muted -> "Microphone muted"
        state.phase == VoicePhase.OPENING -> "Connecting…"
        state.phase == VoicePhase.ARMED -> "Say “Hey Meta”"
        state.phase == VoicePhase.THINKING -> "Thinking…"
        state.phase == VoicePhase.SPEAKING -> "Speaking"
        else -> "Listening"
    }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Header(title, back)
            Note(state.device + (if (state.automatic) "  ·  Listen on connect" else
                state.wake?.let { "  ·  " + it.label } ?: ""), color = Ice)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val orb = (maxHeight * .46f).coerceIn(122.dp, 248.dp)
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(15.dp)) {
                if (state.waiting) {
                    Box(Modifier.size(orb * .78f).background(Brush.radialGradient(listOf(
                        Lilac.copy(.20f), Ice.copy(.07f), Color.Transparent))), contentAlignment = Alignment.Center) {
                        Icon(Icons.Glasses, null, Modifier.size(orb * .38f), tint = if (state.muted) Soft else Ice)
                    }
                } else SoundOrb(state, Modifier.size(orb))
                Text(phase, style = Visor.type.title, color = White, fontSize = 26.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                state.standby?.let { Text(it.explanation, style = Visor.type.body, color = Dim, textAlign = TextAlign.Center) }
                if (state.testOnly && state.heard.isEmpty()) Note("Try “Hey Meta, can you hear me?”")
                if (state.heard.isNotBlank()) Text(state.heard, style = Visor.type.body, color = Dim, textAlign = TextAlign.Center)
                if (state.answer.isNotBlank()) Text(state.answer, style = Visor.type.body, color = White, textAlign = TextAlign.Center)
                if (state.firstSoundMs != null) Note("${state.firstSoundMs} ms to speech after transcription")
                if (hasDraft) Action("Review WhatsApp draft", primary = false, icon = Icons.Chat, onClick = messages)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val control = if (state.automatic) (if (state.muted) "Resume" else "Pause")
                        else if (state.muted) "Unmute" else "Mute"
                    Action(control, Modifier.weight(1f), if (state.automatic && !state.muted) Icons.Pause else Icons.Mic,
                        primary = false, onClick = mute)
                    if (state.standby == Standby.BLOCKED || state.standby == Standby.RETRYING) {
                        Action("Retry", Modifier.weight(1f), Icons.Refresh, primary = false, onClick = cut)
                    } else if (!state.waiting) {
                        Action(if (state.live) "Cut audio" else "Interrupt", Modifier.weight(1f), Icons.Pause, primary = false,
                            enabled = state.phase == VoicePhase.THINKING || state.phase == VoicePhase.SPEAKING, onClick = cut)
                    }
                }
                Action(if (state.automatic) "Turn off auto-listening" else "End session",
                    icon = Icons.Close, danger = true, onClick = end)
            }
        }
    }
}

@Composable
private fun SoundOrb(state: VoiceState, modifier: Modifier = Modifier) {
    val swing = if (state.active && !state.muted) {
        val transition = rememberInfiniteTransition(label = "Voice")
        transition.animateFloat(0f, 6.283185f, infiniteRepeatable(tween(2640, easing = LinearEasing)), label = "Pulse")
    } else remember { mutableFloatStateOf(0f) }
    val level = animateFloatAsState(state.level / 100f, tween(110), label = "Level")
    Canvas(modifier) {
        val t = swing.value
        val at = center
        val main = if (state.muted) Soft else Ice
        val accent = if (state.muted) Glass else Lilac
        val outer = size.minDimension * .5f
        val radius = outer * (.62f + .033f * sin(t) + .065f * level.value)
        drawCircle(Brush.radialGradient(listOf(main.copy(.3f), main.copy(.13f), Color.Transparent), at, outer), outer)
        drawCircle(Brush.sweepGradient(listOf(main, accent, main), at), radius + 3.dp.toPx())
        drawCircle(Brush.radialGradient(listOf(Color(0xFF31425B), Color(0xFF151B2C), Color(0xFF0D1322)),
            at - Offset(radius * .27f, radius * .42f), radius * 1.55f), radius)
        drawCircle(Color.White.copy(.18f), radius * 1.135f, style = Stroke(width = 1.dp.toPx()))
        for (i in -3..3) {
            val x = at.x + radius * .152f * i
            val base = when (abs(i)) { 0 -> .4f; 1 -> .265f; 2 -> .18f; else -> .09f }
            val stretch = if (state.active && !state.muted) (.94f + sin(t * 3f + i * .8f) * .3f) + level.value * .84f else 1f
            val height = radius * base * stretch
            drawLine(if (state.muted) Soft else White, Offset(x, at.y - height), Offset(x, at.y + height),
                radius * .074f, cap = StrokeCap.Round)
        }
    }
}
