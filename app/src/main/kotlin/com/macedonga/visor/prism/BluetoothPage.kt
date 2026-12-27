// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.R
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.openAppPage
import com.macedonga.visor.setup.BondFailed
import com.macedonga.visor.setup.NearbyPair
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun BluetoothPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val saved by view.headset.target.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val nearby = view.nearby
    val scope = rememberCoroutineScope()
    var foreground by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(Need.NEARBY.granted(context)) }
    var on by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf<NearbyPair?>(null) }
    var seen by remember { mutableStateOf(emptyList<NearbyPair>()) }
    var bonded by remember { mutableStateOf(emptyList<NearbyPair>()) }
    var audio by remember { mutableStateOf(emptyList<AudioChoice>()) }
    var status by remember { mutableStateOf("") }
    fun refresh() {
        allowed = Need.NEARBY.granted(context)
        on = allowed && runCatching { nearby.enabled }.getOrDefault(false)
        if (allowed) denied = false
        if (!on) { scanning = false; seen = emptyList() }
        audio = if (on) audioChoices(context).filter { it.bluetooth } else emptyList()
        bonded = if (on) nearby.bonded() else emptyList()
    }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        denied = !allowed
        if (on) scanning = true
    }
    LifecycleResumeEffect(Unit) {
        foreground = true
        refresh()
        onPauseOrDispose { foreground = false; scanning = false }
    }
    LaunchedEffect(foreground, allowed) {
        while (isActive && foreground && allowed) {
            delay(1500)
            refresh()
        }
    }
    LaunchedEffect(foreground, scanning, voice.active) {
        if (!scanning || !foreground || voice.active) return@LaunchedEffect
        status = ""
        seen = emptyList()
        try {
            withTimeoutOrNull(25_000) { nearby.scan().collect { seen = it } }
            if (seen.isEmpty() && audio.isEmpty()) status = "No glasses found. Check for the blue light and try again."
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            status = "Bluetooth scan stopped. Check Nearby devices and try again."
        }
        scanning = false
        refresh()
    }
    fun pair(selected: NearbyPair) {
        if (pairing != null || voice.active) return
        scanning = false
        status = ""
        pairing = selected
        scope.launch {
            try {
                val identity = nearby.bond(selected.address)
                if (!view.headset.save(identity, selected.name)) {
                    status = "Select the connected audio device below."
                }
                seen = emptyList()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failed: BondFailed) {
                status = when (failed.why) {
                    BondFailed.Why.REFUSED -> "Pairing was declined. Put the glasses back in pairing mode to retry."
                    BondFailed.Why.NO_ANSWER -> "No pairing response. Check the case light or try Samsung Bluetooth settings."
                    BondFailed.Why.BLUETOOTH_OFF -> "Turn on Bluetooth and try again."
                }
            } catch (_: Exception) {
                status = "Couldn’t pair. Check Nearby devices and Bluetooth."
            } finally {
                pairing = null
                refresh()
            }
        }
    }
    val ready = saved?.audio(audio)
    val candidates = pairingCandidates(seen, bonded, audio, saved)
    Page("Pair glasses", back) {
        Image(painterResource(R.drawable.prism_wayfarer), "Ray-Ban Meta Wayfarer",
            Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(.73f).heightIn(max = 136.dp))
        if (voice.active) {
            Action("Return to active session", icon = Icons.Voice) { open(VoiceKey) }
            Note("End your voice session before changing the Bluetooth device.")
            return@Page
        }
        if (pairing != null) {
            Group { Detail(Icons.Plug, "Pairing with " + pairing?.name, "Accept the Android pairing request.",
                trailing = { CircularProgressIndicator(Modifier.size(22.dp), color = Ice, strokeWidth = 2.dp) }) }
            return@Page
        }
        if (status.isNotEmpty()) Note(status, color = Ice)
        val current = saved
        if (current != null) {
            Group {
                Detail(Icons.Glasses, current.name,
                    if (ready != null) "Connected for calls" else "Saved · Waiting for call audio",
                    tint = if (ready != null) Mint else Ice)
            }
            if (ready != null) {
                Action("Set up “Hey Meta”", icon = Icons.Voice) { open(HandsFreeKey) }
            } else if (on) {
                Note("Turn on Calls for the glasses in Bluetooth settings. If Samsung lists a different audio connection, select it below.")
                Action("Bluetooth settings", icon = Icons.Settings) { context.openBluetooth() }
            }
        }
        val connected = audio.filter { it != ready }
        if (connected.isNotEmpty()) {
            Section("Connected for calls")
            Group {
                connected.forEachIndexed { i, device ->
                    if (i > 0) Rule()
                    val suffix = device.identity?.takeLast(5)?.let { "  ·  " + it } ?: ""
                    Detail(Icons.Ear, device.name, "Use this microphone and speakers" + suffix) {
                        if (device in audioChoices(context)) {
                            scanning = false
                            status = ""
                            view.chooseAudio(device)
                            open(HandsFreeKey)
                        } else refresh()
                    }
                }
            }
        }
        if (ready == null && (current == null || connected.isEmpty())) {
            Text("Find your Wayfarers", style = Visor.type.heading, color = White)
            Note("Already paired with your phone? Turn the glasses on and select them here.")
            Note("For a new pair, put the glasses in the open case. Hold the button on the back for about 5 seconds, until the light flashes blue.")
        }
        when {
            !allowed -> {
                Action("Allow Nearby devices", icon = Icons.Glasses) { access.launch(Need.NEARBY.ask(context)) }
                Note("Prism needs Bluetooth access to find and pair your glasses. The microphone stays off during setup.")
                if (denied) Action("Open app permissions", primary = false) { openAppPage(context) }
            }
            !on -> Action("Turn on Bluetooth", icon = Icons.Plug) { context.openBluetooth() }
            else -> {
                if (scanning) {
                    Group { Detail(Icons.Pulse, "Looking for glasses…", "Stop search",
                        trailing = { CircularProgressIndicator(Modifier.size(21.dp), color = Ice, strokeWidth = 2.dp) }) {
                        scanning = false
                    } }
                } else {
                    Action(if (current != null) "Find another pair" else "Search nearby",
                        icon = Icons.Refresh, primary = current == null && connected.isEmpty()) { scanning = true }
                }
                if (candidates.isNotEmpty()) {
                    Group {
                        candidates.forEachIndexed { i, item ->
                            if (i > 0) Rule()
                            val label = when {
                                item.bonded -> "Already paired · Select"
                                item.pairing -> "In pairing mode · Pair"
                                else -> "Tap to pair"
                            }
                            Detail(Icons.Glasses, item.name, label + "  ·  " + item.address.takeLast(5),
                                tint = if (item.pairing) Mint else Ice) { pair(item) }
                        }
                    }
                }
                if (current == null) Detail(Icons.Settings, "Bluetooth settings", "Check Calls if your glasses don’t appear.") {
                    context.openBluetooth()
                }
            }
        }
        if (current != null) Detail(Icons.Close, "Forget in Prism", "Keep the Bluetooth pairing on your phone.") {
            status = ""
            view.headset.forget()
        }
        Note("Bluetooth handles voice. Brand-new glasses may need activation in Meta AI first. Keep Meta AI for camera imports and updates.")
    }
}
