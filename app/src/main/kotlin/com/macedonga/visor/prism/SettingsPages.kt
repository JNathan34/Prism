// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.BuildConfig
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun OptionsPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val active by view.talk.state.collectAsStateWithLifecycle()
    val direct = route == Route.DIRECT
    val context = LocalContext.current
    val voice = remember(config.provider) { VoiceStyle.read(context, config.provider) }
    Page("Settings", back) {
        Group {
            Detail(Icons.Shield, "Setup & permissions", "Bluetooth, microphone and background access") { open(PhoneAccessKey) }
            Rule()
            Detail(Icons.Glasses, "Glasses", if (direct) "Direct control" else LocalStyle.current.deviceName) { open(DevicesKey) }
            Rule()
            Detail(Icons.Ear, "Hands-free", if (active.automatic) "Listen on connect · On" else "Set up “${LocalStyle.current.phrase}”") {
                open(if (active.active) VoiceKey else HandsFreeKey)
            }
        }
        Section("Your assistant")
        Group {
            Detail(Icons.Voice, "Choose an assistant", config.provider.label) { open(ProvidersKey) }
            Rule()
            Detail(Icons.Plug, "Account & model", config.provider.label + " · Sign-in and connection") {
                view.mode.selectProvider(config.provider)
                open(AccountKey)
            }
            Rule()
            Detail(Icons.Ear, "Wake phrase", LocalStyle.current.phrase) { open(WakeKey) }
            Rule()
            Detail(Icons.Speaker, "Voice and speed", voice.voice.title + " · " + voice.pace + "%") { open(SoundKey) }
            Rule()
            Detail(Icons.Settings, "Customise Prism", "Colour, glasses name, buttons and replies") { open(StyleKey) }
            Rule()
            Detail(Icons.Mic, "Talk", if (active.active) "Return to voice session" else "Audio device and live voice") { open(VoiceKey) }
        }
        Section("More")
        Group {
            Detail(Icons.Chat, "WhatsApp", "Drafts, replies and linked devices", tint = Mint,
                trailing = { WhatsAppMark(30.dp) }) { open(MessagesKey) }
            Rule()
            Detail(Icons.Gallery, "Photos and videos") { open(LibraryKey) }
            Rule()
            Detail(Icons.Lines, "Assistant conversations") { open(MetaAiKey) }
            if (direct) {
                Rule()
                Detail(Icons.Touch, "Glasses controls", "Capture, notifications, touch and connectivity") { open(SettingsKey) }
            }
            Rule()
            Detail(Icons.Code, "Advanced assistant settings", "Languages, live audio and tools") { open(AssistantSettingsKey) }
            Rule()
            Detail(Icons.Info, "About Prism", "Version ${BuildConfig.VERSION_NAME}") { open(CreditsKey) }
        }
    }
}

@Composable
internal fun LibraryPage(open: (NavKey) -> Unit, back: () -> Unit) {
    Page("Photos and videos", back) {
        Group {
            Detail(Icons.Gallery, "Prism gallery", "Photos and videos already imported into Prism.") { open(MediaKey) }
            Rule()
            Detail(Icons.Glasses, "Manage glasses", "Check direct control and imports.") { open(DevicesKey) }
        }
        Note("You can still use the glasses’ capture button. For visual questions, link a camera in Glasses. Media imports need direct control.")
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
            Detail(Icons.Code, "Visor", "Original project by macedonga and contributors") { visit("https://github.com/macedonga/visor") }
            Rule()
            Detail(Icons.Chat, "Whatsmeow", "Optional WhatsApp link · MPL 2.0") { visit("https://github.com/tulir/whatsmeow") }
            Rule()
            Detail(Icons.Archive, "Licences and notices", "GNU AGPL v3 · Prism source accompanies the installer.") { open(NoticesKey) }
        }
        Section("Your data")
        Note("Hands-free and English Talk recognise speech on this phone and send questions as text. If linked, the glasses camera shares a single photo with ChatGPT when you ask about your view. Recent turns stay in memory for the session. Live shares audio. Other Talk languages use Android speech services. Direct control has separate history settings.")
        Note("Talk sessions stop after 90 seconds of inactivity or 15 minutes total. Listen on connect keeps monitoring with the mic off between connections. An optional linked device keeps its session on this phone until unlinked.")
        Note("Prism is provided without warranty. Bluetooth pairing does not include Meta firmware updates or factory activation.")
    }
}

@Composable
internal fun NoticesPage(back: () -> Unit, voiceOnly: Boolean = false) {
    val context = LocalContext.current
    val notices by produceState<List<String>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val files = if (voiceOnly) listOf("supertonic.txt")
                else listOf("agpl-3.0.txt", "brands.txt", "inter-ofl.txt", "linked-device.txt", "voice.txt", "supertonic.txt", "meta-wearables.txt")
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
