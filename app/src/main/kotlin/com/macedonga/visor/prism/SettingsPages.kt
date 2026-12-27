// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.BuildConfig
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable data object MoreKey : NavKey
@Serializable data object ControllerKey : NavKey

/** A single row carries its current value. Explanations live on the screen they explain. */
@Composable
internal fun MenuRow(icon: ImageVector, label: String, value: String = "", action: () -> Unit) {
    val big = LocalDensity.current.fontScale >= 1.3f
    Detail(icon, label, if (big) value else "", tint = White,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!big && value.isNotBlank()) Text(value,
                    Modifier.widthIn(max = 122.dp).padding(start = 6.dp), color = Dim, maxLines = 2,
                    style = Visor.type.label, fontSize = 14.sp, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Chevron, null, Modifier.padding(start = 7.dp).size(17.dp), tint = Soft)
            }
        }, action = action)
}

@Composable
internal fun OptionsPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val state = glassesState(view)
    val prefs by view.notices.choice.collectAsStateWithLifecycle()
    Page("Settings", back) {
        Group {
            MenuRow(PrismGlyphs.Frames, "My glasses", if (state.hasPair) state.status else "Set up") { open(DevicesKey) }
            Rule()
            MenuRow(Icons.Voice, "Assistant", if (!state.configured) "Set up" else state.selected.label) { open(VoiceHubKey) }
            Rule()
            MenuRow(Icons.Mic, "Wake phrase", if (state.connected && state.custom != null) state.phrase else "") { open(WakeKey) }
        }
        Group {
            MenuRow(Icons.Bell, "Notifications", if (prefs.enabled) prefs.display.label else "Off") { open(NoticeKey) }
            Rule()
            MenuRow(Icons.Moon, "Appearance", LocalStyle.current.theme.label) { open(StyleKey) }
            Rule()
            MenuRow(Icons.Shield, "Permissions") { open(PhoneAccessKey) }
        }
        Group {
            MenuRow(Icons.Settings, "Advanced") { open(MoreKey) }
            Rule()
            MenuRow(Icons.Info, "About Prism", BuildConfig.VERSION_NAME) { open(CreditsKey) }
        }
    }
}

@Composable
internal fun MorePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val direct by view.mode.route.collectAsStateWithLifecycle()
    Page("Advanced", back) {
        Group {
            Detail(Icons.Settings, "All glasses settings", "Explore the controls available on your frames.") {
                open(if (direct == Route.DIRECT) SettingsKey else DevicesKey)
            }
            Rule()
            Detail(Icons.Voice, "Assistant tools", "Integrations, memory and advanced model settings.") { open(AssistantSettingsKey) }
            Rule()
            Detail(Icons.Chat, "WhatsApp", "Link your account and review drafts.") { open(MessagesKey) }
        }
        Group {
            Detail(Icons.Archive, "Back up and restore", "Save your settings and pairing.") { open(BackupKey()) }
            Rule()
            Detail(Icons.Computer, "Computers", "Manage devices that can import your captures.") { open(ComputersKey) }
            Rule()
            Detail(Icons.Pulse, "Diagnostics", "Check your glasses connection.") { open(DeviceKey) }
        }
    }
}

@Composable
internal fun CreditsPage(open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    fun visit(url: String) { context.launchSafely(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    Page("About", back) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Brand(72.dp)
            Text("Prism", style = Visor.type.title, fontSize = 31.sp, fontWeight = FontWeight.SemiBold, color = White)
            Note("Android  ·  ${BuildConfig.VERSION_NAME}")
        }
        Note("Prism is an independent, modified Android edition of Visor. It is unaffiliated with Meta, Ray-Ban, WhatsApp and the assistant providers.")
        Group {
            Detail(Icons.Code, "Prism on GitHub", "Source, releases and help") { visit("https://github.com/JNathan34/Prism") }
            Rule()
            Detail(Icons.Code, "Visor", "Original project by macedonga and contributors") { visit("https://github.com/macedonga/visor") }
            Rule()
            Detail(Icons.Chat, "Whatsmeow", "Optional WhatsApp link · MPL 2.0") { visit("https://github.com/tulir/whatsmeow") }
            Rule()
            Detail(Icons.Archive, "Licences and notices", "GNU AGPL v3 · Prism source accompanies the installer.") { open(NoticesKey) }
        }
        Section("Your data")
        Note("Questions come from your glasses. Prism sends them to the service you approve. Visual questions can include a fresh image. Review history and optional audio sharing under Assistant tools.")
        Note("Your glasses listen for the wake phrase. The connection can stay active when the screen is off. Disconnect in My glasses to pause automatic reconnection.")
        Note("Prism is provided without warranty. Bluetooth pairing does not include Meta firmware updates or factory activation.")
    }
}

@Composable
internal fun NoticesPage(back: () -> Unit, voiceOnly: Boolean = false) {
    val context = LocalContext.current
    val notices by produceState<List<String>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val files = if (voiceOnly) listOf("supertonic.txt")
                else listOf("agpl-3.0.txt", "brands.txt", "inter-ofl.txt", "linked-device.txt", "voice.txt", "supertonic.txt")
            files.flatMap { file ->
                context.assets.open("licenses/$file").bufferedReader().use { it.readText() }
                    .split(Regex("\\r?\\n\\s*\\r?\\n")).filter(String::isNotBlank)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            Header(if (voiceOnly) "Voice model terms" else "Licences and notices", back)
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(21.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(notices) { paragraph -> Text(paragraph, style = Visor.type.body, color = White, fontSize = 14.sp) }
            }
        }
    }
}
