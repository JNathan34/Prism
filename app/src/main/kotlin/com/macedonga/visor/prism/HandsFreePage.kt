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
    Page("Timed listening", back) {
        if (voice.active) {
            Action("Return to active session", icon = Icons.Voice) { open(VoiceKey) }
            Note("End this session to change your device or listening time.")
            return@Page
        }
        Text("“${LocalStyle.current.phrase}”", style = Visor.type.title, color = White, fontSize = 32.sp,
            letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)
        Note("Speak near your phone. Listening ends when your glasses disconnect or the timer runs out.")
        Durations(duration) { duration = it }
        Group {
            Detail(Icons.Glasses, selected?.name ?: headset?.name ?: "Glasses",
                when {
                    selected != null && useOnce -> "Connected · Only for this session"
                    selected != null -> "Connected for media"
                    autoTarget != null -> "Saved · Waiting for media audio"
                    else -> "No glasses selected"
                }, tint = if (selected != null) Mint else Ice) { open(BluetoothKey) }
            Rule()
            MenuRow(Icons.Voice, "Assistant", if (authorised) provider.label else "Choose") { open(ProvidersKey) }
        }
        if (note.isNotBlank()) Note(note, color = Ice)
        if (voice.phase == VoicePhase.ENDED && voice.message.isNotEmpty()) Note(voice.message, color = Ice)
        if (route == Route.DIRECT) {
            Action("Use Bluetooth instead", icon = Icons.Plug) {
                if (view.mode.switch(Route.COMPANION)) open(PhoneAccessKey)
            }
            return@Page
        }
        if (useOnce) Note("Android hides this device’s address. Select it again for your next session.")
        // Some Bluetooth stacks redact addresses. Such a port is always a manual, one-session choice.
        val unnamed = devices.filter { it.identity == null }
        if (unnamed.isNotEmpty() && temporary == null) {
            Note("Choose a device for this session.")
            Group {
                unnamed.forEach { device ->
                    Detail(Icons.Ear, device.name, "Use once · Audio port " + device.id) {
                        useOnce = true
                        temporary = device
                    }
                }
            }
        }
        when {
            selected == null -> Action("Choose glasses", icon = Icons.Glasses) { open(BluetoothKey) }
            !authorised -> Action("Choose an assistant", icon = Icons.Plug) { open(ProvidersKey) }
            !microphone || !notifications -> Action("Setup & permissions", icon = Icons.Mic, onClick = ::askForVoice)
            else -> {
                Note("Prism sends your question as text to " + provider.label + "." +
                    if (PhotoRecipient.forAssistant(provider) != null && assistant.vision)
                        " If you link the camera, visual questions can include one photo." else "")
                Action("Start listening", icon = Icons.Voice) {
                    if (prepare()) view.talk.start(selected, live = false, wake = duration)
                }
            }
        }
        if (selected != null) Group {
            Detail(Icons.Pulse, "Test “" + LocalStyle.current.phrase + "” offline",
                "One minute, without an account.") {
                refresh()
                if (!microphone || !notifications) askForVoice()
                else if (selected in devices) view.talk.start(selected, live = false, wake = WakeDuration.TEST)
            }
            if (selected.identity != null && authorised && microphone && notifications) {
                Rule()
                Detail(Icons.Bolt, "Start from Quick Settings", "Add a tile to start or stop listening.") {
                    if (prepare()) addTalkTile(context, selected, duration)
                }
            }
        }
        if (!useOnce) Group {
            Detail(Icons.Ear, if (pendingAuto) "Review auto-listening" else "Set up auto-listening",
                "Start whenever your glasses connect.") { open(PhoneAccessKey) }
            if (pendingAuto) {
                Rule()
                Detail(Icons.Close, "Turn off auto-listening") { automatic.clear(); refresh() }
            }
        }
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
