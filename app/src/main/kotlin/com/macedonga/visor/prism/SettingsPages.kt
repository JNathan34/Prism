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
    Detail(icon, label, if (big) value else "", tint = LocalStyle.current.finish.accent,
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
    val route by view.mode.route.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val active by view.talk.state.collectAsStateWithLifecycle()
    val phone = route == Route.PHONE_GEMINI
    val direct = route == Route.DIRECT
    val context = LocalContext.current
    var voice by remember(config.provider) { mutableStateOf(VoiceStyle.read(context, config.provider)) }
    LifecycleResumeEffect(config.provider) {
        voice = VoiceStyle.read(context, config.provider)
        onPauseOrDispose { }
    }
    val consent by view.store.consent.collectAsStateWithLifecycle()
    val provider = when {
        phone -> "Gemini app"
        config.enabled && config.readyForVoice && consent[config.service.id] == true -> config.provider.label
        else -> "Choose"
    }
    Page("Settings", back) {
        Group {
            MenuRow(Icons.Voice, "Assistant", provider) { open(ProvidersKey) }
            if (!phone) {
                Rule()
                if (!direct) {
                    MenuRow(Icons.Ear, "Hands-free", when {
                        active.muted -> "Paused"
                        active.automatic -> "On"
                        else -> "Off"
                    }) { open(if (active.active) VoiceKey else PhoneAccessKey) }
                    Rule()
                    MenuRow(Icons.Mic, "Wake phrase", LocalStyle.current.phrase) { open(WakeKey) }
                    Rule()
                }
                MenuRow(Icons.Speaker, "Voice and speed", voice.voice.title) { open(SoundKey) }
            } else {
                Rule()
                MenuRow(Icons.Ear, "Hey Google", "Phone") { open(GeminiKey) }
            }
        }
        Group {
            MenuRow(PrismGlyphs.Frames, "Glasses") { open(DevicesKey) }
            Rule()
            MenuRow(Icons.Camera, "Glasses camera") { open(VisionKey) }
            Rule()
            MenuRow(Icons.Shield, "Setup & permissions") { open(PhoneAccessKey) }
        }
        Group {
            MenuRow(Icons.Settings, "Customise Prism") { open(StyleKey) }
            Rule()
            MenuRow(Icons.Apps, "More features") { open(MoreKey) }
            Rule()
            MenuRow(Icons.Info, "About Prism", BuildConfig.VERSION_NAME) { open(CreditsKey) }
        }
    }
}

@Composable
internal fun MorePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val route by view.mode.route.collectAsStateWithLifecycle()
    val active by view.talk.state.collectAsStateWithLifecycle()
    Page("More features", back) {
        Group {
            MenuRow(Icons.Chat, "WhatsApp") { open(MessagesKey) }
            Rule()
            MenuRow(Icons.Gallery, "Photos and videos") { open(if (route == Route.DIRECT) MediaKey else LibraryKey) }
            if (route != Route.PHONE_GEMINI) {
                Rule()
                MenuRow(Icons.Lines, "Assistant conversations") { open(MetaAiKey) }
                Rule()
                MenuRow(Icons.Voice, "Talk and Live") { open(VoiceKey) }
                if (route != Route.DIRECT) {
                    Rule()
                    MenuRow(Icons.Ear, "Timed listening") { open(if (active.active) VoiceKey else HandsFreeKey) }
                }
            }
        }
        Section("Advanced")
        Group {
            if (route != Route.PHONE_GEMINI) {
                MenuRow(Icons.Code, "Assistant settings") { open(AssistantSettingsKey) }
                Rule()
            }
            MenuRow(Icons.Glasses, "Direct control") { open(ControllerKey) }
            if (route == Route.DIRECT) {
                Rule()
                MenuRow(Icons.Touch, "Glasses controls") { open(SettingsKey) }
            }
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
            Detail(Icons.Code, "Prism on GitHub", "Source, releases and help") { visit("https://github.com/JNathan34/Prism") }
            Rule()
            Detail(Icons.Code, "Visor", "Original project by macedonga and contributors") { visit("https://github.com/macedonga/visor") }
            Rule()
            Detail(Icons.Chat, "Whatsmeow", "Optional WhatsApp link · MPL 2.0") { visit("https://github.com/tulir/whatsmeow") }
            Rule()
            Detail(Icons.Archive, "Licences and notices", "GNU AGPL v3 · Prism source accompanies the installer.") { open(NoticesKey) }
        }
        Section("Your data")
        Note("Hands-free and English Talk recognise speech on this phone and send questions as text. For a visual question, the linked camera sends one photo to the assistant you approved. The Gemini app handles its own audio. Photos in phone mode require a manual share. Recent turns stay in memory for the session. Live shares audio. Other Talk languages use Android speech services. Direct control has separate history settings.")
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
