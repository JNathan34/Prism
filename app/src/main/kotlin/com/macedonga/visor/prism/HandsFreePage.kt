// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.openAppPage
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
    val provider = if (route == Route.META) Provider.CHATGPT else config.provider
    val assistant = if (config.provider == provider) config else view.store.previewProvider(provider)
    val authorised = assistant.readyForVoice && consent[assistant.service.id] == true
    var duration by rememberSaveable { mutableStateOf(WakeDuration.HALF_HOUR) }
    var foreground by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf(emptyList<AudioChoice>()) }
    var temporary by remember { mutableStateOf(view.takeOneUse()) }
    var useOnce by remember { mutableStateOf(temporary != null) }
    var allowed by remember { mutableStateOf(false) }
    var microphone by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(false) }
    var linked by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var confirmAuto by remember { mutableStateOf<SavedHeadset?>(null) }
    var pendingAuto by remember { mutableStateOf(false) }
    val automatic = remember(context) { AutoListen(context) }
    fun refresh() {
        allowed = context.allows(Manifest.permission.BLUETOOTH_CONNECT)
        devices = if (allowed) audioChoices(context).filter { it.bluetooth } else emptyList()
        if (temporary !in devices) temporary = null
        microphone = Need.MIC.granted(context)
        notifications = canShowVoice(context)
        pendingAuto = automatic.read() != null
        if (microphone && notifications) denied = false
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        denied = !microphone || !notifications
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
        linked = view.outbox.link.status().linked
        while (isActive) {
            delay(1500)
            refresh()
        }
    }
    val selected = if (useOnce) temporary else headset?.audio(devices)
    val autoTarget = headset?.takeUnless { useOnce || route == Route.DIRECT }
    fun askForVoice() {
        val needs = buildList {
            if (!microphone) addAll(Need.MIC.ask(context))
            if (!Need.NOTIFY.granted(context)) addAll(Need.NOTIFY.ask(context))
        }
        if (needs.isNotEmpty()) permissions.launch(needs.toTypedArray())
        else context.launchSafely(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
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
        CallScreen(if (voice.testOnly) "Offline test" else config.provider.label, voice,
            !voice.testOnly && draft?.destination == Destination.APP, back, view.talk::toggleMute,
            view.talk::cut, view.talk::stop) { open(MessagesKey) }
        return
    }
    Page("Hands-free", back) {
        if (voice.active) {
            Action("Return to active session", icon = Icons.Voice) { open(VoiceKey) }
            Note("End this session to change your device or listening time.")
            return@Page
        }
        Text("“Hey Meta”", style = Visor.type.title, color = White, fontSize = 32.sp,
            letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)
        Note("Ask " + provider.label + " through the glasses, even with the screen locked. Say the phrase and your question together, or wait for the tone.")
        Group {
            Detail(Icons.Glasses, selected?.name ?: headset?.name ?: "Pair glasses with Prism",
                    if (selected != null && useOnce) "Connected · Only for this session"
                    else if (selected != null) "Bluetooth call audio connected"
                    else if (autoTarget != null) "Saved · Call audio disconnected" else "Choose a connected microphone",
                tint = if (selected != null) Mint else Ice) { open(BluetoothKey) }
            Rule()
            Detail(Icons.Voice, provider.label, if (authorised) assistant.answerModel else "Finish assistant setup",
                tint = Lilac) {
                if (authorised) open(ProvidersKey)
                else { view.mode.selectProvider(provider); open(AccountKey) }
            }
            Rule()
            Detail(Icons.Chat, "WhatsApp", if (linked) "Linked · Confirm by voice before sending"
                else "Link for voice sending or review drafts on your phone", tint = Mint) { open(MessagesKey) }
        }
        if (autoTarget != null) {
            Group {
                Detail(Icons.Bolt, "Listen on connect",
                    when {
                        pendingAuto -> "Stopped by Android · Tap to resume"
                        !allowed -> "Allow Nearby devices for automatic start"
                        !authorised -> "Set up " + provider.label + " to start automatically"
                        !microphone || !notifications -> "Allow mic and notifications to start automatically"
                        else -> "Start on your saved glasses. Mic off between connections."
                    }, tint = Lilac) {
                    when {
                        !allowed -> open(BluetoothKey)
                        !authorised -> { view.mode.selectProvider(provider); open(AccountKey) }
                        !microphone || !notifications -> askForVoice()
                        else -> confirmAuto = autoTarget
                    }
                }
                if (pendingAuto) {
                    Rule()
                    Detail(Icons.Close, "Turn off connection reminders") {
                        automatic.clear()
                        refresh()
                    }
                }
            }
        } else if (useOnce) Note("Listen on connect needs a saved Bluetooth address. This device can only start manually.")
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
        Text(if (autoTarget != null) "Start manually" else "Listening time", style = Visor.type.heading, color = White)
        Durations(duration) { duration = it }
        Note("English wake detection and transcription run on this phone. Only questions after a wake go to " +
            provider.label + ". The glasses mic stays active, uses more battery and may pause music. Stop from the notification.")
        if (note.isNotBlank()) Note(note, color = Ice)
        if (voice.phase == VoicePhase.ENDED && voice.message.isNotEmpty()) Note(voice.message, color = Ice)
        when {
            route == Route.DIRECT -> Action("Use Bluetooth instead", icon = Icons.Plug) { view.mode.switch(Route.COMPANION) }
            selected == null -> Action("Choose glasses", icon = Icons.Glasses) { open(BluetoothKey) }
            !authorised -> Action("Set up " + provider.label, icon = Icons.Plug) {
                view.mode.selectProvider(provider)
                open(AccountKey)
            }
            !microphone || !notifications -> {
                Action("Allow mic and notifications", icon = Icons.Mic, onClick = ::askForVoice)
            }
            else -> {
                Action("Start listening", icon = Icons.Voice) {
                    if (prepare()) {
                        view.talk.start(selected, live = false, wake = duration)
                    }
                }
                if (selected.identity != null) Detail(Icons.Bolt, "Start from Quick Settings",
                    "Set the Talk tile to start “Hey Meta” for " +
                        (if (duration == WakeDuration.MANUAL) "as long as you like" else duration.label) +
                        " after unlocking. Tap again to stop.") {
                    if (prepare()) addTalkTile(context, selected, duration)
                }
            }
        }
        if (selected != null && route != Route.DIRECT) {
            Detail(Icons.Pulse, "Test “Hey Meta” offline",
                "One minute with the glasses mic. See what Prism hears and listen for a test reply. No sign-in or messages.") {
                refresh()
                if (!microphone || !notifications) askForVoice()
                else if (selected in devices) {
                    view.talk.start(selected, live = false, wake = WakeDuration.TEST)
                }
            }
        }
        if (denied) Action("Open app permissions", primary = false) { openAppPage(context) }
        Detail(Icons.Info, "Avoid two answers",
            "Turn off Meta’s own “Hey Meta” in Meta AI. Switch it back on after stopping Prism to use the original assistant.") {
            view.openMeta()
        }
        Note("Try “Hey Meta, WhatsApp Alex saying I’m on my way.” After the readback and tone, say “Send it” or “Cancel”. Say “Hey Meta, stop listening” to finish.")
    }
    confirmAuto?.let { target ->
        AlertDialog(onDismissRequest = { confirmAuto = null },
            title = { Text("Listen on connect?") },
            text = { Text("Prism will listen for “Hey Meta” on " + target.name +
                " whenever its call audio connects, even while your phone is locked. " +
                "The mic turns off when it disconnects. Taking the glasses off may leave them connected.\n\n" +
                "While connected, this uses battery and may pause music. " +
                "Pause or turn off from the notification. After a phone restart you may need to tap Resume.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmAuto = null
                    refresh()
                    if (target == autoTarget && allowed && authorised && microphone && notifications &&
                        foreground && !voice.active) {
                        view.mode.selectProvider(provider)
                        note = ""
                        view.talk.listenOnConnect(target)
                    } else note = "Settings changed. Check your saved glasses and permissions."
                }) { Text("Turn on") }
            },
            dismissButton = { TextButton(onClick = { confirmAuto = null }) { Text("Cancel") } },
        )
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
