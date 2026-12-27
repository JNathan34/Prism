// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.PhoneAccessKey
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
import com.macedonga.visor.ui.VisorIcons as Icons
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.RegistrationState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object VisionKey : NavKey

@Composable
internal fun VisionPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val style = LocalStyle.current
    val accent = style.finish.accent
    val pair by view.headset.target.collectAsStateWithLifecycle()
    val saved by view.pairs.stored.collectAsStateWithLifecycle()
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val camera = view.vision
    val approved by camera.approved.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    val direct = route == Route.DIRECT
    val target = pair
    val linked = approved?.takeIf { camera.approvedFor(target) == it }
    val phone = route == Route.PHONE_GEMINI
    val recipient = if (phone) PhotoRecipient.PREVIEW else PhotoRecipient.forAssistant(config.provider)
    val account = config.enabled && config.readyForVoice && consent[config.service.id] == true
    LifecycleResumeEffect(Unit) {
        revision++
        view.pairs.refresh()
        onPauseOrDispose { }
    }
    Page("Glasses camera", back) {
        if (phone) {
            Text("A photo for Gemini", color = White, style = Visor.type.title, fontWeight = FontWeight.SemiBold)
            Note("Review one photo from your glasses, then choose where to share it. “Hey Google” can’t trigger the Ray-Ban camera.")
        } else {
            val phrase = if (direct) "Hey Meta" else style.phrase
            Text("“$phrase, what am I looking at?”", color = White, fontWeight = FontWeight.SemiBold,
                fontSize = 24.sp, lineHeight = 30.sp, style = Visor.type.title)
            if (direct || recipient != null) Note("A visual question sends one new glasses photo to " +
                config.provider.label + ". The glasses control the capture light.")
        }
        if (direct) {
            Group {
                PrismToggle("Visual questions", "Allow the selected assistant to see a fresh photo.",
                    config.vision, { Icon(Icons.Camera, null, tint = accent) }) { enabled ->
                    view.store.update { it.copy(vision = enabled) }
                    if (!enabled) camera.disable()
                }
            }
            Action("Manage glasses", primary = false) { open(DevicesKey) }
        } else {
            if (linked != null && linked.recipient != recipient) {
                Note("This camera is linked for “" + linked.recipient.label + "” only. Choosing it again replaces that approval.")
            }
            when {
                !remember(revision) { camera.installed() } -> {
                    Section("Camera access")
                    Note(if (phone) "Photo preview needs Meta AI with Developer Mode. Bluetooth alone carries sound. A direct pairing uses a separate assistant in Prism."
                        else "Bluetooth carries sound only. To use the glasses camera, connect Meta AI in Developer Mode or use an existing direct pairing.")
                    if (!saved.isNullOrEmpty() || canEnroll) {
                        Action("Review direct control", icon = Icons.Glasses) { open(ControllerKey) }
                    } else {
                        Group { MenuRow(Icons.Archive, "I have a pairing backup") { open(TransferKey) } }
                    }
                }
                !remember(revision) { Need.NEARBY.granted(context) } ->
                    Action("Allow Nearby devices", icon = Icons.Shield) { open(PhoneAccessKey) }
                target == null -> Action("Choose your glasses", icon = Icons.Glasses) { open(BluetoothKey) }
                recipient == null || !phone && (!account || route != Route.COMPANION) -> {
                    Note("Choose Gemini in Prism or ChatGPT to ask about photos by voice.")
                    Action("Choose an assistant", icon = Icons.Voice) { open(ProvidersKey) }
                }
                !phone && !config.vision -> Action("Enable visual questions") { view.store.update { it.copy(vision = true) } }
                else -> key(recipient) {
                    CameraApproval(camera, target, linked?.takeIf { it.recipient == recipient }, recipient, revision, { revision++ })
                }
            }
            if (linked != null) {
                Group { Detail(Icons.Close, "Turn off glasses camera", linked.name + " · " + linked.recipient.label) { camera.disable() } }
            }
        }
    }
}

@Composable
private fun CameraApproval(
    camera: GlassesVision, pair: SavedHeadset, linked: CameraLink?, recipient: PhotoRecipient, revision: Int, refresh: () -> Unit,
) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val accent = LocalStyle.current.finish.accent
    var initialized by remember { mutableStateOf<Boolean?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(revision) { initialized = camera.initialize() }
    if (initialized != true) {
        if (initialized == null) Note("Checking glasses camera…")
        else {
            Note("Couldn’t start the Meta glasses connection. Check that Meta AI is available and paired.")
            Action("Check again", primary = false, onClick = refresh)
        }
        return
    }
    val state by Wearables.registrationState.collectAsStateWithLifecycle()
    var permission by remember(state) { mutableStateOf<CameraAccess?>(null) }
    val ask = rememberLauncherForActivityResult(Wearables.RequestPermissionContract()) { result ->
        val granted = result.getOrNull() == PermissionStatus.Granted
        permission = if (granted) CameraAccess.GRANTED else CameraAccess.DENIED
        message = if (granted) "" else "Camera access was not granted. You can continue using voice."
        refresh()
    }
    LaunchedEffect(Unit) {
        Wearables.registrationErrorStream.collect {
            message = "Couldn’t link Prism. Check Developer Mode in Meta AI and try again."
        }
    }
    LaunchedEffect(state, revision) {
        if (state == RegistrationState.REGISTERED) {
            do {
                permission = try { camera.access() }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { CameraAccess.UNAVAILABLE }
                if (permission == CameraAccess.OFFLINE) delay(2_000)
            } while (isActive && permission == CameraAccess.OFFLINE)
        }
    }
    when (state) {
        RegistrationState.UNAVAILABLE, RegistrationState.AVAILABLE -> {
            Section("Approve the camera")
            Note("This test build uses Developer Mode in your existing Meta AI app. In Settings, open App info, tap the app version five times and enable Developer Mode. Meta may ask you to verify your account.")
            if (state == RegistrationState.AVAILABLE) {
                Action("Link with Meta AI", icon = Icons.Plug, enabled = activity != null) {
                    message = ""
                    runCatching { Wearables.startRegistration(requireNotNull(activity)) }.onFailure {
                        message = "Couldn’t open camera approval. Check your Meta AI connection."
                    }
                }
            } else {
                Note("Waiting for Meta AI to become available…")
                Action("Check again", primary = false, onClick = refresh)
            }
        }
        RegistrationState.REGISTERING -> Note("Waiting for you to approve Prism in Meta AI…")
        RegistrationState.UNREGISTERING -> Note("Disconnecting the camera link…")
        RegistrationState.REGISTERED -> {
            when (permission) {
                null -> Note("Checking camera access…")
                CameraAccess.OFFLINE -> Note("Waiting for your glasses. Put them on and check their connection.")
                CameraAccess.UNAVAILABLE -> {
                    Note("Couldn’t check camera access. Check the Meta AI connection.")
                    Action("Check again", primary = false, onClick = refresh)
                }
                CameraAccess.DENIED -> Action("Allow glasses camera", icon = Icons.Camera) {
                    message = ""
                    runCatching { ask.launch(Permission.CAMERA) }.onFailure {
                        message = "Couldn’t open camera permissions. Check your Meta AI connection."
                    }
                }
                CameraAccess.GRANTED -> {
                    var choices by remember { mutableStateOf(camera.devices()) }
                    var foreground by remember { mutableStateOf(false) }
                    LifecycleResumeEffect(Unit) {
                        foreground = true
                        onPauseOrDispose { foreground = false }
                    }
                    LaunchedEffect(foreground, revision) {
                        while (foreground && isActive) {
                            choices = camera.devices()
                            delay(1_500)
                        }
                    }
                    if (linked == null) {
                        Section("Choose your glasses camera")
                        Note("Select the same pair as “" + pair.name + "”. " + if (recipient == PhotoRecipient.PREVIEW)
                            "Photos are for preview. Nothing is shared automatically."
                        else "This allows Prism to send one photo to " + recipient.label + " for each visual question.")
                        if (choices.isEmpty()) Note("Put on your glasses and check their connection in Meta AI.")
                        for (device in choices) {
                            val title = if (choices.count { it.name == device.name } > 1)
                                device.name + " · " + device.id.takeLast(5) else device.name
                            Action("Use " + title, icon = Icons.Glasses, enabled = device.connected && !busy) {
                                busy = true
                                message = ""
                                scope.launch {
                                    try {
                                        if (!camera.approve(pair, device, recipient)) message = "Connect the same glasses for media audio and camera access."
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (_: Exception) {
                                        message = "Couldn’t link the camera. Check the connection and try again."
                                    } finally { busy = false }
                                }
                            }
                            if (!device.connected) Note("Waiting for " + title + " to connect.")
                        }
                    } else if (choices.any { it.connected && it.id == linked.identifier }) {
                        if (recipient == PhotoRecipient.PREVIEW) ReviewPhoto(camera, pair, linked)
                        else Note("Ready for visual questions with " + recipient.label, color = accent)
                    } else {
                        Note("Waiting for your linked glasses. Prism won’t use another camera.")
                    }
                }
            }
            Action("Unlink from Meta AI", primary = false, enabled = activity != null && !busy) {
                camera.disable()
                message = ""
                runCatching { Wearables.startUnregistration(requireNotNull(activity)) }.onFailure {
                    message = "Camera off in Prism. You can finish removing access in Meta AI."
                }
            }
        }
    }
    if (message.isNotEmpty()) Note(message, color = accent)
}
