// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.macedonga.visor.PhoneAccessKey
import com.macedonga.visor.settings.PhoneAccessModel
import kotlinx.serialization.Serializable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.phone.associateCompanion
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.openAppPage
import com.macedonga.visor.settings.openListenerPage
import com.macedonga.visor.ui.VisorIcons as Icons
import com.macedonga.visor.ui.allows

@Serializable data object MusicSettingsKey : NavKey

/** Keep a pending operation in memory only. No capture or action resumes after process death. */
internal class PermissionTask(val needs: List<Need>, val result: (Boolean) -> Unit)
internal class PermissionRequests {
    var shown by mutableStateOf<PermissionTask?>(null)
        private set
    fun request(vararg needs: Need, result: (Boolean) -> Unit = {}) {
        if (shown == null) shown = PermissionTask(needs.distinct(), result)
    }
    fun complete(task: PermissionTask, allowed: Boolean) {
        if (shown !== task) return
        shown = null
        task.result(allowed)
    }
}

internal val LocalPermissionRequests = staticCompositionLocalOf { PermissionRequests() }

@Composable
internal fun PermissionOverlay(requests: PermissionRequests, view: PrismViewModel, open: (NavKey) -> Unit) {
    val task = requests.shown ?: return
    val context = LocalContext.current
    val finish = { requests.complete(task, task.needs.all { it.granted(context) }) }
    Dialog(onDismissRequest = finish, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PrismSetup(view, open = { key -> requests.complete(task, false); open(key) }, back = finish,
            request = task, home = finish)
    }
}

@Composable
internal fun MusicSettings(back: () -> Unit, model: PhoneAccessModel = hiltViewModel()) {
    PrivateScreen()
    var id by remember { mutableStateOf(model.spotify.clientId) }
    var secret by remember { mutableStateOf(model.spotify.clientSecret) }
    Page("Spotify", back) {
        Note("Optional credentials for searching Spotify from the glasses.")
        Field("Client ID", id, { id = it })
        Field("Client secret", secret, { secret = it }, hidden = true,
            type = androidx.compose.ui.text.input.KeyboardType.Password)
        Action("Save connection") {
            model.spotify.clientId = id.trim()
            model.spotify.clientSecret = secret.trim()
            back()
        }
    }
}

internal val voiceNeeds = listOf(Need.NEARBY, Need.MIC, Need.NOTIFY)
internal fun Context.voiceAccess(need: Need) = if (need == Need.NOTIFY) canShowVoice(this) else need.granted(this)
internal fun Context.voiceRequests(needs: List<Need> = voiceNeeds) =
    needs.flatMap { it.ask(this).toList() }.distinct().filterNot { allows(it) }.toTypedArray()

@Composable
private fun AccessMark(allowed: Boolean, description: String = "Allowed") {
    val accent = LocalStyle.current.finish.accent
    Box(Modifier.size(26.dp).background(if (allowed) Mint.copy(.15f) else accent.copy(.1f), CircleShape),
        contentAlignment = Alignment.Center) {
        if (allowed) Icon(Icons.Check, description, Modifier.size(17.dp), tint = Mint)
        else Icon(Icons.Chevron, "Set up", Modifier.size(17.dp), tint = accent)
    }
}

/** One place for every phone permission. Only the three voice groups share a request. */
@Composable
internal fun PrismSetup(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit,
    request: PermissionTask? = null, model: PhoneAccessModel = hiltViewModel(), home: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val target by view.headset.target.collectAsStateWithLifecycle()
    val route by view.mode.route.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val ready = config.readyForVoice && consent[config.service.id] == true
    val direct = route == Route.DIRECT
    var revision by remember { mutableIntStateOf(0) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var optional by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        revision++
        settings = result.any { (name, ok) -> !ok && activity?.shouldShowRequestPermissionRationale(name) == false }
        if (result.any { !it.value }) note = "You can change this later in Android app settings."
    }
    val companion = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { revision++ }
    LifecycleResumeEffect(Unit) {
        revision++
        onPauseOrDispose { }
    }
    val access = remember(revision) { voiceNeeds.associateWith(context::voiceAccess) }
    val complete = access.values.all { it }
    val accent = LocalStyle.current.finish.accent
    val device = target
    var inFront by remember { mutableStateOf(false) }
    var routes by remember { mutableStateOf(emptyList<AudioChoice>()) }
    LifecycleResumeEffect(Unit) {
        inFront = true
        onPauseOrDispose { inFront = false }
    }
    LaunchedEffect(device, inFront, access[Need.NEARBY], direct, request) {
        if (device != null && inFront && access[Need.NEARBY] == true && !direct && request == null) {
            while (isActive) {
                routes = audioChoices(context).filter { it.bluetooth }
                delay(1500)
            }
        } else routes = emptyList()
    }
    val audio = device?.audio(routes)
    val enabled = voice.active && voice.automatic
    fun ask(needs: List<Need>) {
        note = ""
        val missing = context.voiceRequests(needs)
        when {
            missing.isNotEmpty() -> permissions.launch(missing)
            Need.NOTIFY in needs && !canShowVoice(context) -> context.launchSafely(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            else -> openAppPage(context)
        }
    }
    fun requestOne(need: Need) {
        when {
            need == Need.LISTENER -> openListenerPage(context)
            need.granted(context) -> openAppPage(context)
            need == Need.COMPANION -> associateCompanion(context, model.address() ?: target?.address,
                { companion.launch(IntentSenderRequest.Builder(it).build()) },
                { note = "Android couldn’t associate this device." })
            else -> ask(listOf(need))
        }
    }
    if (request != null) {
        // The same permission hub can focus on a single optional feature without losing the
        // operation behind it. The user continues explicitly after reviewing Android's decision.
        val missing = remember(revision, request) { request.needs.filterNot { it.granted(context) } }
        Page("Setup & permissions", back) {
            Section("Access for this feature")
            Group {
                for ((index, need) in request.needs.withIndex()) {
                    if (index != 0) Rule()
                    Detail(Icons.Shield, stringResource(need.title), stringResource(need.why),
                        trailing = { AccessMark(need !in missing) }) { requestOne(need) }
                }
            }
            if (missing.isEmpty()) Action("Continue", icon = Icons.Check, onClick = home)
            else if (settings) Action("Android app settings") { openAppPage(context) }
            else Action("Allow access", icon = Icons.Shield) {
                val first = missing.first()
                if (first == Need.LISTENER || first == Need.COMPANION || first == Need.LOCATION_ALWAYS) requestOne(first)
                else ask(missing)
            }
            if (note.isNotEmpty()) Note(note)
            Action("Review all permissions", primary = false) { open(PhoneAccessKey) }
        }
        return
    }
    fun connect() {
        view.mode.selectProvider(config.provider)
        open(AccountKey)
    }
    Page("Setup & permissions", back) {
        if (!enabled && !direct) {
            val stages = listOf(complete, device != null, ready)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Hands-free setup", Modifier.weight(1f), color = White, style = Visor.type.heading, fontWeight = FontWeight.SemiBold)
                Text(stages.count { it }.toString() + " of 3", style = Visor.type.label, color = accent)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (ok in stages) Spacer(Modifier.height(5.dp).weight(1f).background(if (ok) accent else Color(0xFF30333D), CircleShape))
            }
        }
        Group {
            for ((i, need) in voiceNeeds.withIndex()) {
                if (i != 0) Rule()
                val ok = access[need] == true
                val (icon, name, reason) = when (need) {
                    Need.NEARBY -> Triple(Icons.Glasses, "Nearby devices", "Find and connect your glasses")
                    Need.MIC -> Triple(Icons.Mic, "Microphone", "Use the phone mic for “${LocalStyle.current.phrase}”")
                    else -> Triple(Icons.Bell, "Notifications", "See mic status and pause listening")
                }
                Detail(icon, name, reason, tint = accent, trailing = { AccessMark(ok) }) {
                    if (ok) openAppPage(context) else ask(listOf(need))
                }
            }
        }
        if (!complete) {
            Action(if (context.voiceRequests().isEmpty()) "Enable voice notifications" else "Allow voice permissions",
                icon = Icons.Shield) { ask(voiceNeeds) }
        }
        if (note.isNotEmpty()) Note(note, color = accent)
        if (settings && !complete) Action("Android app settings", primary = false) { openAppPage(context) }
        if (!direct) {
            Group {
                Detail(Icons.Glasses, device?.name ?: "Pair glasses", when {
                    device == null -> "Select your Wayfarers"
                    audio != null -> "Connected for media"
                    else -> "Saved · Waiting for media audio"
                },
                    tint = accent, trailing = { AccessMark(device != null, "Saved") }) {
                    when {
                        voice.active -> open(VoiceKey)
                        access[Need.NEARBY] != true -> ask(listOf(Need.NEARBY))
                        else -> open(BluetoothKey)
                    }
                }
                Rule()
                Detail(Icons.Voice, config.provider.label, if (ready) "Configured · " + config.answerModel else "Connect your assistant",
                    tint = accent, leading = { ProviderSymbol(config.provider, 26.dp) },
                    trailing = { AccessMark(ready, "Configured") }) { connect() }
                Rule()
                Detail(Icons.Ear, "Wake phrase", LocalStyle.current.phrase) { open(WakeKey) }
                Rule()
                Detail(Icons.Apps, "Choose another assistant", tint = accent) { open(ProvidersKey) }
            }
            if (device != null && !enabled && audio == null && access[Need.NEARBY] == true) {
                if (routes.isNotEmpty()) {
                    Note("Another media device is connected. If it’s your Wayfarers, select it under Connected for media.", color = accent)
                    Action("Check media output", primary = false) {
                        open(BluetoothKey)
                    }
                } else Note("In Samsung Bluetooth settings, enable Media audio for the glasses. Prism can wait until they connect.")
            }
            when {
                enabled -> {
                    Action(if (voice.muted) "Resume automatic listening" else "Manage automatic listening", icon = Icons.Ear) {
                        if (voice.muted) view.talk.toggleMute()
                        open(VoiceKey)
                    }
                }
                voice.active -> Action("Return to conversation", icon = Icons.Voice) { open(VoiceKey) }
                !complete -> Note("Allow voice access, save your glasses and connect an assistant. Listening stays off until you turn it on.")
                device == null -> Action("Find my glasses", icon = Icons.Glasses) { open(BluetoothKey) }
                !ready -> Action("Connect " + config.provider.label, icon = Icons.Plug) { connect() }
                else -> {
                    Note("Your phone mic listens for “${LocalStyle.current.phrase}” while the glasses are connected, even when locked. Keep the phone within earshot. Replies play through the glasses.")
                    Note("Wake detection runs locally. " + config.provider.label +
                        " receives your question after waking. Music can dip during replies. Pause or stop from the notification.")
                    Detail(Icons.Info, "Voice model terms", "Using these voices means accepting the model’s use restrictions.") { open(VoiceTermsKey) }
                    Action("Enable auto-listening", icon = Icons.Mic) {
                        if (voiceNeeds.all(context::voiceAccess) && device == view.headset.target.value && !view.talk.state.value.active &&
                            view.store.config.value == config && view.store.allows(config.service)) {
                            view.mode.selectProvider(config.provider)
                            view.talk.listenOnConnect(device)
                            if (view.talk.state.value.active) home() else note = view.talk.state.value.message
                        } else {
                            revision++
                            note = "Settings changed. Check your access and device."
                        }
                    }
                    Note("If Android stops Prism after a restart, tap Resume once. You can leave your phone assistant as it is.")
                }
            }
            if (complete && !voice.active && audio != null) {
                Detail(Icons.Pulse, "Test “${LocalStyle.current.phrase}” offline", "Test the phone mic and the voice in your glasses. Nothing is sent.") {
                    if (device.audio(audioChoices(context)) == audio && voiceNeeds.all(context::voiceAccess)) {
                        view.talk.start(audio, live = false, wake = WakeDuration.TEST)
                        if (view.talk.state.value.active) open(VoiceKey)
                    } else note = "Check your media connection and voice access."
                }
            }
        }
        val unrestricted = remember(revision) { context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName) }
        Group {
            Detail(Icons.Battery, "Background activity", if (unrestricted) "Battery use is unrestricted"
                else "If Samsung stops Prism, choose Battery then Unrestricted in App info.", tint = accent) { openAppPage(context) }
            Rule()
            Detail(Icons.Camera, "Glasses camera", "Optional · One photo for a visual question", tint = accent) { open(VisionKey) }
            Rule()
            Detail(Icons.Shield, "Optional permissions", "Contacts, replies and device features", tint = accent,
                trailing = { Icon(if (optional) Icons.ChevronDown else Icons.Chevron, null, Modifier.size(19.dp), tint = Dim) }) {
                optional = !optional
            }
        }
        if (optional) {
            Note("Only enable features you use. These are separate from hands-free voice.")
            val optionalNeeds = listOf(Need.CONTACTS, Need.LISTENER) + if (more)
                Need.entries.filterNot { it in voiceNeeds || it == Need.CONTACTS || it == Need.LISTENER ||
                    (it == Need.NETWORK && Build.VERSION.SDK_INT < 37) } else emptyList()
            Group {
                for ((i, need) in optionalNeeds.withIndex()) {
                    val ok = remember(revision, need) { need.granted(context) }
                    if (i > 0) Rule()
                    Detail(when (need) {
                        Need.CONTACTS -> Icons.People
                        Need.LISTENER -> Icons.Reply
                        else -> Icons.Shield
                    }, stringResource(need.title), when (need) {
                        Need.CONTACTS -> "Find WhatsApp recipients by name"
                        Need.LISTENER -> "Reply to WhatsApp notifications. Android grants access across apps."
                        else -> stringResource(need.why)
                    }, tint = accent, trailing = { AccessMark(ok) }) {
                        requestOne(need)
                    }
                    if (!ok && need.restricted(context)) {
                        Note("If Android blocks this, open App info and review restricted settings.", Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                    }
                }
                if (more) {
                    Rule()
                    Detail(Icons.Speaker, "Spotify", "Optional search credentials") { open(MusicSettingsKey) }
                }
                if (!more) {
                    Rule()
                    Detail(Icons.Plus, "More device permissions", "Calls, calendar, location and direct control") { more = true }
                }
            }
            Action("Android app settings", primary = false) { openAppPage(context) }
        }
        if (enabled || direct || !complete || device == null || !ready)
            Detail(Icons.Info, "Voice model terms", "Using the included voices means accepting the model’s use restrictions.") { open(VoiceTermsKey) }
    }
}
