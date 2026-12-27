// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.assistant.service
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.serialization.Serializable

@Serializable data object GeminiKey : NavKey

internal const val GEMINI_APP = "com.google.android.apps.bard"

/** Use the public app launcher. No Google credentials, hidden commands or speech leave Prism. */
internal fun Context.geminiLauncher(): Intent? =
    packageManager.getLaunchIntentForPackage(GEMINI_APP)?.takeIf { it.component?.packageName == GEMINI_APP }

internal fun Context.openPhoneGemini(): Boolean = geminiLauncher()?.let { launchSafely(it) } ?: false

/** Android advertises share support separately from the launch activity. Match JPEG, never a web search. */
internal fun Context.geminiAcceptsPhotos(): Boolean {
    val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").setPackage(GEMINI_APP)
    return packageManager.queryIntentActivities(send, PackageManager.MATCH_DEFAULT_ONLY).any { entry ->
        val target = entry.activityInfo
        target != null && target.packageName == GEMINI_APP && target.exported && target.enabled &&
            (target.permission == null || checkSelfPermission(target.permission) == PackageManager.PERMISSION_GRANTED)
    }
}

@Composable
internal fun GeminiPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val route by view.mode.route.collectAsStateWithLifecycle()
    val voice by view.talk.state.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val sharing by view.store.consent.collectAsStateWithLifecycle()
    var installed by remember { mutableStateOf(context.geminiLauncher() != null) }
    LifecycleResumeEffect(Unit) {
        installed = context.geminiLauncher() != null
        onPauseOrDispose { }
    }
    val phone = route == Route.PHONE_GEMINI
    val slot = view.store.previewProvider(Provider.GEMINI)
    val connected = slot.readyForVoice && sharing[slot.service.id] == true
    val inApp = !phone && config.provider == Provider.GEMINI && connected
    val phrase = if (route == Route.DIRECT) "Hey Meta" else LocalStyle.current.phrase

    Page("Gemini", back) {
        Group {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProviderSymbol(Provider.GEMINI, 36.dp)
                    Text("Gemini on your phone", Modifier.weight(1f).padding(start = 12.dp),
                        style = Visor.type.heading, fontWeight = FontWeight.SemiBold, color = White)
                }
                Note("Use your existing Google account. Say “Hey Google” near your phone and select your glasses in Media output.")
                if (!installed) Note("No standalone Gemini app found. If you use the Google app, check Voice Match.")
                if (phone) {
                    Note("Selected · Prism’s mic is off", color = Mint)
                    if (installed) Action("Open Gemini", icon = PrismGlyphs.Expand) {
                        if (!context.openPhoneGemini()) installed = false
                    }
                } else {
                    if (route == Route.DIRECT) Note("This disconnects direct control and keeps your pairing saved.")
                    if (voice.active) Note("This ends Prism’s current voice session and turns off auto-listening.")
                    Action("Use phone Gemini", icon = Icons.Check) {
                        if (view.usePhoneGemini()) open(PrismKey)
                    }
                }
            }
        }
        Group {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Gemini in Prism", style = Visor.type.heading, fontWeight = FontWeight.SemiBold, color = White)
                Note("Say “$phrase” for voice answers. Link the glasses camera to ask about your view. This uses a Google AI Studio key and may cost money.")
                Action(when {
                    inApp -> "Manage Gemini key"
                    connected -> "Use Gemini in Prism"
                    else -> "Set up with an API key"
                }, primary = inApp, icon = Icons.Plug) {
                    if (view.select(Provider.GEMINI, open)) open(PrismKey)
                }
            }
        }
        Note("The glasses control the listening light. Phone Gemini can only see photos you share.")
        if (phone || inApp) Group {
            Detail(Icons.Camera, "Glasses camera", if (phone) "Take and review a photo before sharing" else "Set up visual questions") { open(VisionKey) }
            if (phone) {
                Rule()
                Detail(Icons.Settings, "Phone assistant settings") {
                    val voiceSettings = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
                    val settings = if (voiceSettings.resolveActivity(context.packageManager) != null) voiceSettings
                        else Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                    context.launchSafely(settings)
                }
            }
        }
    }
}
