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
    Page("Settings", back) {
        Group {
            Detail(Icons.Voice, "Assistant", if (route == Route.META) "Meta AI" else config.provider.label) { open(ProvidersKey) }
            Rule()
            Detail(Icons.Plug, "${config.provider.label} connection", "Sign-in and model selection") { open(AccountKey) }
            Rule()
            Detail(Icons.Mic, "Talk", if (active.active) "Return to voice session" else "Audio device and live voice") { open(VoiceKey) }
            Rule()
            Detail(Icons.Ear, "Hands-free", "Local “Hey Meta” and Bluetooth audio") { open(if (active.active) VoiceKey else HandsFreeKey) }
            Rule()
            Detail(Icons.Settings, "Advanced assistant settings", "Languages, voice, instructions and tools") { open(AssistantSettingsKey) }
        }
        Group {
            Detail(Icons.Glasses, "Glasses", if (direct) "Managed by Prism" else "Managed by Meta AI") { open(DevicesKey) }
            Rule()
            Detail(Icons.Chat, "WhatsApp", "Drafts, replies and linked devices", tint = Mint) { open(MessagesKey) }
            Rule()
            Detail(Icons.Gallery, "Photos and videos") { open(LibraryKey) }
            if (direct) {
                Rule()
                Detail(Icons.Touch, "Glasses controls", "Capture, notifications, touch and connectivity") { open(SettingsKey) }
            }
        }
        Group {
            Detail(Icons.Shield, "Phone permissions") { open(PhoneAccessKey) }
            Rule()
            Detail(Icons.Lines, "Assistant conversations") { open(MetaAiKey) }
            Rule()
            Detail(Icons.Info, "About Prism", "Version ${BuildConfig.VERSION_NAME}") { open(CreditsKey) }
        }
    }
}

@Composable
internal fun LibraryPage(open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    Page("Photos and videos", back) {
        Group {
            Detail(Icons.Camera, "Import with Meta AI", "For glasses managed by the official app.") {
                context.launchApp(META_PACKAGE)
            }
            Rule()
            Detail(Icons.Gallery, "Prism gallery", "View photos and videos imported with Prism.") { open(MediaKey) }
            Rule()
            Detail(Icons.Phone, "Phone gallery", "Open your saved pictures and videos.") {
                context.launchSafely(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY))
            }
        }
        Note("The capture button works on the glasses. Import in the app that manages them. Finish any transfers before changing apps.")
        Action("Manage glasses", primary = false, icon = Icons.Glasses) { open(DevicesKey) }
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
        Note("Hands-free recognises English locally and sends questions as text to your assistant. Talk keeps recent turns in memory for the session. Your chosen provider and Android speech services may process voice or text. The glasses assistant has separate history and memory settings.")
        Note("Voice sessions stop on loss of the selected audio route, after 90 seconds of inactivity or after 15 minutes. An optional linked device keeps its session on this phone until unlinked.")
        Note("Prism is provided without warranty. Use the official app for firmware updates and for Meta’s own account integrations.")
    }
}

@Composable
internal fun NoticesPage(back: () -> Unit) {
    val context = LocalContext.current
    val notices by produceState<List<String>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            listOf("agpl-3.0.txt", "inter-ofl.txt", "linked-device.txt", "voice.txt").flatMap { file ->
                context.assets.open("licenses/$file").bufferedReader().use { it.readText() }
                    .split(Regex("\\r?\\n\\s*\\r?\\n")).filter(String::isNotBlank)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            Header("Licences and notices", back)
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(21.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(notices) { paragraph -> Text(paragraph, style = Visor.type.body, color = White, fontSize = 14.sp) }
            }
        }
    }
}
