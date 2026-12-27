// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.PhoneAccessKey
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.phone.associateCompanion
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.PhoneAccessModel
import com.macedonga.visor.settings.openAppPage
import com.macedonga.visor.settings.openListenerPage
import com.macedonga.visor.ui.VisorIcons as Icons
import com.macedonga.visor.ui.allows
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.Serializable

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

/** Ask for Bluetooth first. Prism voice can then request the microphone and notification together. */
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
    val phone = route == Route.PHONE_GEMINI
    val nearby = access[Need.NEARBY] == true
    val progress = when {
        !nearby -> 1
        device == null -> 2
        !phone && !ready -> 3
        else -> 4
    }
    val steps = if (phone) 2 else 4
    var details by rememberSaveable { mutableStateOf(false) }
    Page("Setup & permissions", back) {
        if (!direct && !voice.active) {
            if (progress <= steps) {
                Text("Step $progress of $steps", color = accent, style = Visor.type.label, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (n in 1..steps) Spacer(Modifier.height(4.dp).weight(1f)
                        .background(if (n <= progress) accent else Color(0xFF30333D), CircleShape))
                }
            }
            val heading = when {
                !nearby -> "Find your glasses"
                device == null -> "Choose your glasses"
                phone -> "Use Gemini on your phone"
                !ready -> "Who should answer?"
                !complete -> "Allow hands-free voice"
                else -> "Say “${LocalStyle.current.phrase}”"
            }
            Text(heading, color = White, style = Visor.type.title, fontWeight = FontWeight.SemiBold)
            when {
                !nearby -> {
                    Note("Allow Nearby devices so Prism can find your Wayfarers over Bluetooth. The microphone stays off.")
                    Action("Allow nearby devices", icon = PrismGlyphs.Bluetooth) { ask(listOf(Need.NEARBY)) }
                }
                device == null -> {
                    Note("If your Wayfarers are already paired, put them on and select them from the connected devices.")
                    Action("Find my glasses", icon = Icons.Glasses) { open(BluetoothKey) }
                }
                phone -> {
                    Note("Say “Hey Google” near the phone with Voice Match on. Choose your glasses in Samsung’s Media output. Prism’s microphone stays off.")
                    Action("Done", icon = Icons.Check, onClick = home)
                }
                !ready -> {
                    Note("Use the Gemini app on this phone, sign in to ChatGPT or choose another assistant.")
                    Action("Choose an assistant", icon = Icons.Voice) { open(ProvidersKey) }
                }
                !complete -> {
                    Note("Prism uses your phone mic for “${LocalStyle.current.phrase}”. The notification lets you pause or stop listening.")
                    Action(if (context.voiceRequests().isEmpty()) "Enable voice notifications" else "Allow voice permissions",
                        icon = Icons.Shield) { ask(voiceNeeds) }
                }
                else -> {
                    Note("The phone listens locally while your glasses are connected, even when locked. " +
                        config.provider.label + " receives your question after the wake phrase. Replies play in your glasses.")
                    Action("Enable auto-listening", icon = Icons.Mic) {
                        if (voiceNeeds.all(context::voiceAccess) && device == view.headset.target.value && !view.talk.state.value.active &&
                            view.store.config.value == config && view.store.allows(config.service) &&
                            view.mode.route.value == route) {
                            view.mode.selectProvider(config.provider)
                            view.talk.listenOnConnect(device)
                            if (view.talk.state.value.active) home() else note = view.talk.state.value.message
                        } else {
                            revision++
                            note = "Settings changed. Check your access and device."
                        }
                    }
                    Note("Pause from the notification. After a restart, Android may ask you to tap Resume.")
                }
            }
            if (settings && (!nearby || (!phone && !complete))) Action("Android app settings", primary = false) { openAppPage(context) }
            if (device != null && nearby && audio == null) {
                Note("Your glasses are saved. Check Media output if you can’t hear them.")
            }
        } else if (voice.active) {
            Action(if (enabled) "Manage automatic listening" else "Return to conversation", icon = Icons.Voice) { open(VoiceKey) }
        }
        if (note.isNotEmpty()) Note(note, color = accent)
        if (!direct && device != null && nearby) Group {
            MenuRow(PrismGlyphs.Frames, "Glasses", if (audio != null) "Connected" else "Saved") {
                open(if (voice.active) VoiceKey else BluetoothKey)
            }
            if (ready || phone) {
                Rule()
                MenuRow(Icons.Voice, "Assistant", if (phone) "Gemini app" else config.provider.label) { open(ProvidersKey) }
            }
            if (!phone && ready) {
                Rule()
                MenuRow(Icons.Ear, "Wake phrase", LocalStyle.current.phrase) { open(WakeKey) }
            }
        }
        if (!direct && !phone && complete && !voice.active && audio != null) {
            Group {
                Detail(Icons.Pulse, "Test “${LocalStyle.current.phrase}” offline", "Check the mic and your glasses audio.") {
                    if (device.audio(audioChoices(context)) == audio && voiceNeeds.all(context::voiceAccess)) {
                        view.talk.start(audio, live = false, wake = WakeDuration.TEST)
                        if (view.talk.state.value.active) open(VoiceKey)
                    } else note = "Check your media connection and voice access."
                }
            }
        }
        Group {
            Detail(Icons.Shield, "All permissions", trailing = {
                Icon(if (details) Icons.ChevronDown else Icons.Chevron, null, Modifier.size(19.dp), tint = Dim)
            }) { details = !details }
        }
        if (details) {
            Group {
                for ((i, need) in voiceNeeds.withIndex()) {
                    if (i != 0) Rule()
                    val ok = access[need] == true
                    val (icon, name, reason) = when (need) {
                        Need.NEARBY -> Triple(Icons.Glasses, "Nearby devices", "Find and connect your glasses")
                        Need.MIC -> Triple(Icons.Mic, "Microphone", if (phone) "Not needed for phone Gemini" else "Use the phone mic for “${LocalStyle.current.phrase}”")
                        else -> Triple(Icons.Bell, "Notifications", if (phone) "Not needed for phone Gemini" else "See mic status and pause listening")
                    }
                    Detail(icon, name, reason, tint = accent, trailing = { AccessMark(ok) }) {
                        if (ok) openAppPage(context) else ask(listOf(need))
                    }
                }
            }
            val unrestricted = remember(revision) { context.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName) }
            Group {
                if (!phone) {
                    Detail(Icons.Battery, "Background activity", if (unrestricted) "Battery use is unrestricted"
                        else "If Samsung stops Prism, choose Battery then Unrestricted in App info.", tint = accent) { openAppPage(context) }
                    Rule()
                }
                Detail(Icons.Camera, "Glasses camera", if (phone) "Review a photo before sharing" else "Optional · One photo for a visual question", tint = accent) { open(VisionKey) }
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
        }
        if (direct || !phone && (complete || details))
            Detail(Icons.Info, "Voice model terms", "Using the included voices means accepting the model’s use restrictions.") { open(VoiceTermsKey) }
    }
}
