// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.settings.Need
import com.macedonga.visor.ui.VisorIcons as Icons

@Composable
internal fun DevicesPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val state = glassesState(view)
    val permissions = LocalPermissionRequests.current
    val pairs by view.pairs.stored.collectAsStateWithLifecycle()
    var note by remember { mutableStateOf("") }
    var guide by rememberSaveable { mutableStateOf(false) }
    val connect = {
        if (!view.connect()) note = "Couldn’t start the connection. Check Nearby devices in Permissions."
    }
    fun nearby(then: () -> Unit) {
        if (Need.NEARBY.granted(context)) then()
        else permissions.request(Need.NEARBY) { ok -> if (ok) then() }
    }
    Page(if (state.hasPair) "My glasses" else "Set up glasses", back) {
        when {
            pairs == null -> Note("Checking for a saved pairing…")
            !state.hasPair -> {
                Wayfarers(Modifier.fillMaxWidth().padding(horizontal = 20.dp), true)
                if (canEnroll) {
                    Note("Sign in to Meta once to pair these glasses directly.")
                    Action("Pair glasses", icon = Icons.Glasses) {
                        nearby {
                            view.mode.switch(Route.DIRECT)
                            open(OnboardingKey())
                        }
                    }
                } else {
                    Text("Bring your pairing from Visor", style = Visor.type.heading, color = White,
                        fontWeight = FontWeight.SemiBold)
                    Note("Use one encrypted backup to give Prism access to the microphones, camera and settings in your glasses.")
                }
                Action("Import pairing", icon = Icons.Archive, primary = !canEnroll) { open(TransferKey) }
                Group {
                    Detail(Icons.Info, "I need a backup", trailing = {
                        Icon(if (guide) Icons.Minus else Icons.Plus, null, Modifier.size(21.dp), tint = Dim)
                    }) { guide = !guide }
                    if (guide) {
                        Rule()
                        Detail(Icons.Glasses, "1. Connect in Visor", "If you removed Visor, reinstall its official Android release and pair your glasses.")
                        Rule()
                        Detail(Icons.Shield, "2. Save an encrypted backup", "In Visor settings, open Back up and restore. Turn on Include keys and accounts, then set a passphrase and save the file.")
                        Rule()
                        Detail(Icons.Pause, "3. Stop Visor", "Force stop Visor in Android app settings. Leave the glasses paired, return here and tap Import pairing.")
                        Rule()
                        Detail(PrismGlyphs.Expand, "Visor releases", "github.com/macedonga/visor") {
                            context.launchSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/macedonga/visor/releases/latest")))
                        }
                    }
                }
                Note("Keep the backup private. If you already have one, you can skip reinstalling Visor.")
            }
            else -> {
                Group {
                    Wayfarers(Modifier.fillMaxWidth().padding(horizontal = 40.dp), compact = true)
                    Detail(PrismGlyphs.Frames, LocalStyle.current.deviceName, state.status, tint = if (state.connected) Mint else Dim)
                    if (state.connected && (state.battery != null || state.case != null)) {
                        Rule(18.dp)
                        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            state.battery?.let { Charge(PrismGlyphs.Frames, "Glasses", it, state.charging) }
                            state.case?.let { Charge(Icons.Case, "Case", it, false) }
                        }
                    }
                }
                when {
                    !state.direct || !state.allowed -> {
                        Note("Stop Visor and any other glasses controller first. Prism reconnects automatically until you disconnect here.")
                        Action("Connect glasses", icon = PrismGlyphs.Bluetooth) { nearby(connect) }
                    }
                    state.rejected -> {
                        Note("These glasses rejected the saved pairing. Check that Visor is stopped and that this backup is for this pair.")
                        Action("Try again", icon = Icons.Refresh) { nearby(connect) }
                    }
                    !state.connected && !state.importing -> {
                        Note("Put your glasses on and keep Bluetooth on. Prism will keep trying while the screen is locked.")
                        Action("Retry now", icon = Icons.Refresh, primary = false) { nearby(connect) }
                    }
                    !state.configured -> Action("Connect " + state.selected.label) { open(AccountKey) }
                }
                if (note.isNotEmpty()) Note(note, color = Visor.colors.signal)
                if (state.direct) Group {
                    MenuRow(Icons.Voice, "Assistant", state.selected.label) { open(VoiceHubKey) }
                    Rule()
                    MenuRow(Icons.Gallery, "Gallery", if (state.fresh > 0) state.fresh.toString() + " new" else "") { open(MediaKey) }
                    Rule()
                    MenuRow(Icons.Camera, "Camera") { open(VisionKey) }
                    Rule()
                    MenuRow(Icons.Settings, "All glasses settings") { open(SettingsKey) }
                }
                Group {
                    MenuRow(Icons.Shield, "Permissions") { open(PhoneAccessKey) }
                    if (state.direct) {
                        Rule()
                        MenuRow(Icons.Pulse, "Device details") { open(HomeKey) }
                        Rule()
                        Detail(Icons.Pause, "Disconnect", "Stop automatic reconnection and keep the pairing.") {
                            view.mode.switch(Route.IDLE)
                        }
                    } else {
                        Rule()
                        MenuRow(Icons.Glasses, "Saved glasses") { open(GlassesKey) }
                    }
                }
            }
        }
    }
}