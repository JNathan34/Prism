// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.PhoneAccessKey
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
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
    val route by view.mode.route.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val nearby = view.nearby
    val scope = rememberCoroutineScope()
    var foreground by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(Need.NEARBY.granted(context)) }
    var on by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf<NearbyPair?>(null) }
    var seen by remember { mutableStateOf(emptyList<NearbyPair>()) }
    var bonded by remember { mutableStateOf(emptyList<NearbyPair>()) }
    var audio by remember { mutableStateOf(emptyList<AudioChoice>()) }
    var status by remember { mutableStateOf("") }
    fun refresh() {
        allowed = Need.NEARBY.granted(context)
        on = allowed && runCatching { nearby.enabled }.getOrDefault(false)
        if (!on) { scanning = false; seen = emptyList() }
        audio = if (on) audioChoices(context).filter { it.bluetooth } else emptyList()
        bonded = if (on) nearby.bonded() else emptyList()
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
                } else {
                    open(PhoneAccessKey)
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
        Wayfarers(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 295.dp).fillMaxWidth(), true, "Ray-Ban Meta Wayfarer")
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
        if (!allowed) {
            Note("Allow Nearby devices in Prism to find your glasses.")
            Action("Setup & permissions", icon = Icons.Shield) { open(PhoneAccessKey) }
            return@Page
        }
        if (!on) {
            Note("Bluetooth is off on this phone.")
            Action("Turn on Bluetooth", icon = PrismGlyphs.Bluetooth) { context.openBluetooth() }
            return@Page
        }
        val current = saved
        if (current != null) {
            Group {
                Detail(Icons.Glasses, current.name,
                    if (ready != null) "Connected for media" else "Saved · Waiting for media audio",
                    tint = if (ready != null) Mint else Ice)
            }
            if (ready != null) {
                Action("Continue setup", icon = Icons.Voice) { open(PhoneAccessKey) }
            } else {
                Note("Turn on Media audio for the glasses in Bluetooth settings. If Samsung lists a different audio connection, select it below.")
                Action("Bluetooth settings", icon = Icons.Settings) { context.openBluetooth() }
            }
        }
        val connected = audio.filter { it != ready }
        if (connected.isNotEmpty()) {
            Section("Connected for media")
            Group {
                connected.forEachIndexed { i, device ->
                    if (i > 0) Rule()
                    val suffix = device.identity?.takeLast(5)?.let { "  ·  " + it } ?: ""
                    Detail(Icons.Ear, device.name, "Use for spoken replies" + suffix) {
                        if (device in audioChoices(context)) {
                            scanning = false
                            status = ""
                            if (device.identity == null && route == Route.PHONE_GEMINI) {
                                status = "Your phone can play Gemini here. Android hides this device’s address, so Prism can’t remember it. Select its paired Bluetooth entry below if available."
                            } else {
                                view.chooseAudio(device)
                                open(if (device.identity == null) HandsFreeKey else PhoneAccessKey)
                            }
                        } else refresh()
                    }
                }
            }
        }
        if (current == null && connected.isEmpty() && candidates.isEmpty()) {
            Text("Find your Wayfarers", style = Visor.type.heading, color = White)
            Note("Already paired? Turn them on and select them here. For a new pair, hold the button on the open case until it flashes blue.")
        }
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
        if (current == null) Detail(Icons.Settings, "Bluetooth settings", "Check Media audio if your glasses don’t appear.") {
            context.openBluetooth()
        }
        if (current != null) Detail(Icons.Close, "Forget in Prism", "Keep the Bluetooth pairing on your phone.") {
            status = ""
            view.headset.forget()
        }
        if (status.isNotEmpty() && current == null && audio.isEmpty()) {
            Note("New glasses may need initial activation by Meta before pairing.")
        }
    }
}
