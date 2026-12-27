// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.PhoneAccessKey
import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
import com.macedonga.visor.ui.VisorIcons as Icons
import com.macedonga.visor.ui.allows
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun HandsFreePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val headset by view.headset.target.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val provider = config.provider
    val assistant = config
    val authorised = assistant.readyForVoice && consent[assistant.service.id] == true
    var duration by rememberSaveable { mutableStateOf(WakeDuration.HALF_HOUR) }
    var foreground by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf(emptyList<AudioChoice>()) }
    var temporary by remember { mutableStateOf(view.takeOneUse()) }
    var useOnce by remember { mutableStateOf(temporary != null) }
    var allowed by remember { mutableStateOf(false) }
    var microphone by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var pendingAuto by remember { mutableStateOf(false) }
    val automatic = remember(context) { AutoListen(context) }
    fun refresh() {
        allowed = context.allows(Manifest.permission.BLUETOOTH_CONNECT)
        devices = if (allowed) audioChoices(context).filter { it.bluetooth } else emptyList()
        if (temporary !in devices) temporary = null
        microphone = Need.MIC.granted(context)
        notifications = canShowVoice(context)
        pendingAuto = automatic.read() != null
    }
    LifecycleResumeEffect(Unit) {
        foreground = true
        refresh()
        onPauseOrDispose { foreground = false; temporary = null }
    }
    LaunchedEffect(foreground, voice.active) {
        if (voice.active) {
            temporary = null
            return@LaunchedEffect
        }
        if (!foreground) return@LaunchedEffect
        while (isActive) {
            delay(1500)
            refresh()
        }
    }
    val selected = if (useOnce) temporary else headset?.audio(devices)
    val autoTarget = headset?.takeUnless { useOnce || route == Route.DIRECT }
    fun askForVoice() = open(PhoneAccessKey)
    fun prepare(): Boolean {
        refresh()
        if (selected == null || selected !in devices || !notifications || !microphone || !authorised ||
            voice.active || route == Route.DIRECT) {
            note = "Settings changed. Check your connection and try again."
            return false
        }
        view.mode.selectProvider(provider)
        note = ""
        return true
    }
    if (voice.active && voice.handsFree) {
        PrivateScreen()
        val draft by view.outbox.draft.collectAsStateWithLifecycle()
        AssistantStandby(view, voice, draft?.destination == Destination.APP, back, open)
        return
    }
    Page("Hands-free", back) {
        if (voice.active) {
            Action("Return to active session", icon = Icons.Voice) { open(VoiceKey) }
            Note("End this session to change your device or listening time.")
            return@Page
        }
        Text("“${LocalStyle.current.phrase}”", style = Visor.type.title, color = White, fontSize = 32.sp,
            letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)
        Note("Speak near your phone. Ask in one breath, or pause for the tone. Replies play through the glasses.")
        Group {
            Detail(Icons.Glasses, selected?.name ?: headset?.name ?: "Choose glasses",
                when {
                    selected != null && useOnce -> "Connected · Only for this session"
                    selected != null -> "Connected for media"
                    autoTarget != null -> "Saved · Waiting for media audio"
                    else -> "Pair or use a connected headset"
                }, tint = if (selected != null) Mint else Ice) { open(BluetoothKey) }
            Rule()
            Detail(Icons.Voice, provider.label, if (authorised) assistant.answerModel else "Connect your assistant",
                leading = { ProviderSymbol(provider, 26.dp) }) {
                if (authorised) open(ProvidersKey)
                else { view.mode.selectProvider(provider); open(AccountKey) }
            }
            Rule()
            Detail(Icons.Ear, "Wake phrase", LocalStyle.current.phrase) { open(WakeKey) }
            Rule()
            Detail(Icons.Speaker, "Voice and speed", "Preview and choose your voice") { open(SoundKey) }
        }
        if (note.isNotBlank()) Note(note, color = Ice)
        if (voice.phase == VoicePhase.ENDED && voice.message.isNotEmpty()) Note(voice.message, color = Ice)
        when {
            route == Route.DIRECT -> {
                Action("Use Bluetooth instead", icon = Icons.Plug) {
                    if (view.mode.switch(Route.COMPANION)) open(PhoneAccessKey)
                }
                return@Page
            }
            useOnce -> Note("Listen on connect needs a saved Bluetooth address. This device can only start manually.")
            else -> {
                Text("Listen on connect", style = Visor.type.heading, color = White)
                Note("Set up once. The phone mic turns on with the saved pair and off when it disconnects. The notification lets you pause at any time.")
                Action(if (pendingAuto) "Review auto-listening" else "Set up auto-listening", icon = Icons.Bolt) { open(PhoneAccessKey) }
                if (pendingAuto) Detail(Icons.Close, "Turn off auto-listening") { automatic.clear(); refresh() }
            }
        }
        // Some Bluetooth stacks redact addresses. Such a port is always a manual, one-session choice.
        val unnamed = devices.filter { it.identity == null }
        if (unnamed.isNotEmpty() && temporary == null) {
            Note("Android is hiding the Bluetooth address. Select your device for this session.")
            Group {
                unnamed.forEach { device ->
                    Detail(Icons.Ear, device.name, "Use once · Audio port " + device.id) {
                        useOnce = true
                        temporary = device
                    }
                }
            }
        }
        if (selected != null) {
            Group {
                Detail(Icons.Pulse, "Test “${LocalStyle.current.phrase}” offline",
                    "Check the mic and hear a reply for one minute. No sign-in or messages.") {
                    refresh()
                    if (!microphone || !notifications) askForVoice()
                    else if (selected in devices) view.talk.start(selected, live = false, wake = WakeDuration.TEST)
                }
                Rule()
                Detail(Icons.Voice, "Try a conversation", "Talk without a wake phrase or use Live audio.") { open(VoiceKey) }
            }
        }
        if (!useOnce) Detail(Icons.Timer, "One-time session", "Choose a time limit or add a Quick Settings tile.") { manual = !manual }
        if (manual || useOnce) {
            Durations(duration) { duration = it }
            Note("English speech recognition runs locally. Questions are sent as text to " +
                provider.label + ". An approved camera can share one photo with ChatGPT for a visual question. Disconnecting stops the mic.")
            when {
                selected == null -> Action("Choose glasses", icon = Icons.Glasses) { open(BluetoothKey) }
                !authorised -> Action("Set up " + provider.label, icon = Icons.Plug) {
                    view.mode.selectProvider(provider)
                    open(AccountKey)
                }
                !microphone || !notifications -> Action("Setup & permissions", icon = Icons.Mic, onClick = ::askForVoice)
                else -> {
                    Action("Start listening", icon = Icons.Voice) {
                        if (prepare()) view.talk.start(selected, live = false, wake = duration)
                    }
                    if (selected.identity != null) Detail(Icons.Bolt, "Start from Quick Settings",
                        "Start a one-time session after unlocking. Tap the tile again to stop.") {
                        if (prepare()) addTalkTile(context, selected, duration)
                    }
                }
            }
        }
        Detail(Icons.Info, "Voice model terms", "Using these voices means accepting the model’s use restrictions.") { open(VoiceTermsKey) }
        Note("Pick “Hey Jarvis” to leave the original “Hey Meta” available to the glasses.")
    }
}

@Composable
private fun Durations(current: WakeDuration, change: (WakeDuration) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Glass).padding(4.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically) {
        WakeDuration.entries.filterNot { it == WakeDuration.TEST }.forEach { option ->
            val active = option == current
            Box(Modifier.weight(if (option == WakeDuration.MANUAL) 1.45f else 1f)
                .clip(RoundedCornerShape(20.dp)).background(if (active) White else Glass)
                .selectable(active, role = Role.RadioButton) { change(option) }
                .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(option.label, style = Visor.type.label, fontSize = 14.sp,
                    color = if (active) Ink else White, textAlign = TextAlign.Center)
            }
        }
    }
}
