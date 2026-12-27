// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.PhoneAccessKey
import com.macedonga.visor.core.assistant.Provider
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
    val account = config.provider == Provider.CHATGPT && config.enabled && config.readyForVoice &&
        consent[config.service.id] == true
    LifecycleResumeEffect(Unit) {
        revision++
        view.pairs.refresh()
        onPauseOrDispose { }
    }
    Page("Glasses camera", back) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(accent.copy(.21f), Glass)),
            RoundedCornerShape(26.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Camera, null, Modifier.size(21.dp), tint = accent)
                Spacer(Modifier.width(9.dp))
                Text("Ask about your view", color = accent, style = Visor.type.label)
            }
            val phrase = if (direct) "Hey Meta" else style.phrase
            Text("“$phrase, what am I looking at?”", color = White, fontWeight = FontWeight.SemiBold,
                fontSize = 25.sp, lineHeight = 31.sp, style = Visor.type.title)
        }
        if (direct) {
            Note("Prism uses the camera on your directly paired glasses. Your normal glasses wake phrase applies. Other direct features have their own history settings.")
            Group {
                PrismToggle("Visual questions", "Let your selected assistant see a photo when you ask about your view.",
                    config.vision, { Icon(Icons.Camera, null, tint = accent) }) { enabled ->
                    view.store.update { it.copy(vision = enabled) }
                    if (!enabled) camera.disable()
                }
                Rule()
                Detail(Icons.Voice, config.provider.label, "Change assistant") { open(ProvidersKey) }
            }
            Action("Manage glasses", primary = false) { open(DevicesKey) }
        } else {
            Note("When you ask a visual question, Prism briefly opens the glasses camera and sends one photo and your question to ChatGPT. No phone camera, gallery or saved copy in Prism.")
            if (linked != null) {
                Group {
                    Detail(Icons.Glasses, linked.name, "Linked to " + target?.name.orEmpty(), tint = accent)
                    Rule()
                    Detail(Icons.Close, "Turn off glasses camera", "Remove this link from Prism") { camera.disable() }
                }
            }
            when {
                !remember(revision) { camera.installed() } -> {
                    Section("Camera access")
                    Note("Bluetooth gives Prism audio only. No Meta AI connection was found on this phone. Voice still works with Prism alone.")
                    if (!saved.isNullOrEmpty() || canEnroll) {
                        Note("Direct control can use the glasses camera independently. Switching control pauses Bluetooth hands-free.")
                        Action("Review direct control", icon = Icons.Glasses) { open(DevicesKey) }
                    } else {
                        Note("For camera access without another app, Prism needs an existing direct pairing backup. A new Bluetooth pairing cannot create one.")
                        Detail(Icons.Glasses, "I have a pairing backup", "Import an existing owner pairing") { open(TransferKey) }
                    }
                }
                target == null -> Action("Choose your glasses", icon = Icons.Glasses) { open(BluetoothKey) }
                !remember(revision) { Need.NEARBY.granted(context) } ->
                    Action("Allow Nearby devices", icon = Icons.Shield) { open(PhoneAccessKey) }
                !account || route != Route.COMPANION -> {
                    Note("Select ChatGPT and allow questions before linking your glasses camera.")
                    Action("Set up ChatGPT", icon = Icons.Voice) { view.select(Provider.CHATGPT, open) }
                }
                !config.vision -> Action("Enable visual questions") { view.store.update { it.copy(vision = true) } }
                else -> CameraApproval(camera, target, linked, revision, { revision++ })
            }
            Note("Say “" + style.phrase + "” near your phone during hands-free mode. The glasses’ capture light stays under the device’s control.")
        }
    }
}

@Composable
private fun CameraApproval(
    camera: GlassesVision, pair: SavedHeadset, linked: CameraLink?, revision: Int, refresh: () -> Unit,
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
                        Note("Select the same pair as “" + pair.name + "”. This allows Prism to share one photo with ChatGPT each time you ask about your view.")
                        if (choices.isEmpty()) Note("Put on your glasses and check their connection in Meta AI.")
                        for (device in choices) {
                            val title = if (choices.count { it.name == device.name } > 1)
                                device.name + " · " + device.id.takeLast(5) else device.name
                            Action("Use " + title, icon = Icons.Glasses, enabled = device.connected && !busy) {
                                busy = true
                                message = ""
                                scope.launch {
                                    try {
                                        if (!camera.approve(pair, device)) message = "Connect the same glasses for media audio and camera access."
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
                        Note("Ready for visual questions", color = accent)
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
