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
    val cancel = { requests.complete(task, false) }
    Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PrismSetup(view, open = { key -> requests.complete(task, false); open(key) }, back = cancel,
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

internal fun Context.voiceRequests(needs: List<Need>) =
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

/** One permission centre, also used for contextual requests from the native gallery and settings. */
@Composable
internal fun PrismSetup(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit,
    request: PermissionTask? = null, model: PhoneAccessModel = hiltViewModel(), home: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    val active by view.mode.route.collectAsStateWithLifecycle()
    val state by view.connection.state.collectAsStateWithLifecycle()
    val address = model.address()?.takeIf { device -> pairs.orEmpty().any { it.address.equals(device, true) } }
        ?: pairs.orEmpty().singleOrNull()?.address
    var revision by remember { mutableIntStateOf(0) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var optional by rememberSaveable { mutableStateOf(false) }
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
    fun allowed(need: Need): Boolean = when (need) {
        Need.COMPANION -> address != null && com.macedonga.visor.phone.companionAssociated(context, address)
        else -> need.granted(context)
    }
    fun ask(needs: List<Need>) {
        note = ""
        val missing = context.voiceRequests(needs)
        when {
            missing.isNotEmpty() -> permissions.launch(missing)
            Need.NOTIFY in needs && !androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled() -> context.launchSafely(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            else -> openAppPage(context)
        }
    }
    fun requestOne(need: Need) {
        when {
            need == Need.LISTENER -> openListenerPage(context)
            allowed(need) -> openAppPage(context)
            need == Need.COMPANION && address == null -> note = "Import your glasses pairing first."
            need == Need.COMPANION && !allowed(Need.NEARBY) -> ask(listOf(Need.NEARBY))
            need == Need.COMPANION -> associateCompanion(context, address,
                { companion.launch(IntentSenderRequest.Builder(it).build()) },
                { note = "Android couldn’t associate this device." })
            else -> ask(listOf(need))
        }
    }
    if (request != null) {
        // The same permission hub can focus on a single optional feature without losing the
        // operation behind it. The user continues explicitly after reviewing Android's decision.
        val missing = remember(revision, request, address) { request.needs.filterNot(::allowed) }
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

    val access = remember(revision, address, state.target) { Need.entries.associateWith(::allowed) }
    @Composable fun RowFor(need: Need, text: String = stringResource(need.title), why: String = stringResource(need.why)) {
        val ok = access[need] == true
        val icon = when (need) {
            Need.NEARBY -> PrismGlyphs.Bluetooth
            Need.COMPANION -> PrismGlyphs.Frames
            Need.NOTIFY -> Icons.Bell
            Need.WIFI -> Icons.Wifi
            Need.NETWORK -> Icons.Globe
            Need.LISTENER -> Icons.Mirror
            Need.CONTACTS -> Icons.People
            Need.SMS -> PrismGlyphs.Messages
            Need.CALLS, Need.CALL_CONTROL -> Icons.Phone
            Need.LOCATION, Need.LOCATION_ALWAYS -> Icons.Pin
            Need.CALENDAR -> Icons.Timer
        }
        Detail(icon, text, why, trailing = { AccessMark(ok) }) { requestOne(need) }
    }
    Page("Permissions", back) {
        Section("Glasses")
        Group {
            RowFor(Need.NEARBY, "Nearby devices", "Connect to your saved Ray-Bans.")
            Rule()
            RowFor(Need.COMPANION, "Auto-reconnect", "Let Android wake Prism when your glasses come back in range.")
            Rule()
            RowFor(Need.NOTIFY, "Notifications", "Show battery levels and shortcuts.")
        }
        if (settings) Action("Open Android settings") { openAppPage(context) }
        if (note.isNotEmpty()) Note(note)
        when {
            !access.getValue(Need.NEARBY) -> Action("Allow nearby devices") { requestOne(Need.NEARBY) }
            address == null -> Action("Set up glasses") { open(DevicesKey) }
            active != Route.DIRECT || com.macedonga.visor.connection.GlassesService.stoppedByUser -> {
                Note("For hands-free use, allow auto-reconnect above. Leave notifications off if you don’t want a battery readout.")
                Action("Connect glasses", icon = PrismGlyphs.Bluetooth) {
                    if (view.connect()) home() else note = "Couldn’t connect. Check Bluetooth and try again."
                }
            }
        }
        Section("Optional")
        Group {
            RowFor(Need.WIFI, "Nearby Wi-Fi", "Import photos and videos from your glasses.")
            if (Build.VERSION.SDK_INT >= 37) {
                Rule()
                RowFor(Need.NETWORK, "Local network", "Connect to the glasses’ Wi-Fi network.")
            }
            Rule()
            RowFor(Need.LISTENER, "Notification access", "Read and reply to messages you choose.")
            Rule()
            RowFor(Need.CONTACTS, "Contacts", "Find a contact by name.")
            Rule()
            Detail(Icons.Apps, if (optional) "Fewer permissions" else "Other permissions", trailing = {
                Icon(if (optional) Icons.Minus else Icons.Plus, null, Modifier.size(20.dp), tint = Soft)
            }) { optional = !optional }
            if (optional) {
                for (need in listOf(Need.SMS, Need.CALLS, Need.CALL_CONTROL, Need.CALENDAR, Need.LOCATION,
                    Need.LOCATION_ALWAYS)) {
                    Rule()
                    if (need == Need.LOCATION) RowFor(need, "Location", "Add places to your captures and answer local questions.")
                    else RowFor(need)
                }
                Rule()
                MenuRow(Icons.Plug, "Spotify") { open(MusicSettingsKey) }
            }
        }
        Note("Voice uses the microphones in your glasses. Prism never asks Android for microphone access.")
    }
}