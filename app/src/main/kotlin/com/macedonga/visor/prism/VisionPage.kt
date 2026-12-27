// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.connection.GLASSES_CAMERA_KEYS
import com.macedonga.visor.core.settings.asBool
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.serialization.Serializable

@Serializable data object VisionKey : NavKey

@Composable
internal fun VisionPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val state = glassesState(view)
    val settings by view.settings.state.collectAsStateWithLifecycle()
    val config by view.store.config.collectAsStateWithLifecycle()
    val cameraOff = state.connected && settings.readAt != null && GLASSES_CAMERA_KEYS.any {
        settings.stored[it]?.let { value -> !asBool(value) } == true
    }
    Page("Glasses camera", back) {
        Group {
            PrismToggle("Visual questions", "Let " + config.provider.label + " see a photo when you ask about your view.",
                config.vision, { Icon(Icons.Camera, null, Modifier.size(24.dp), tint = White) }) { yes ->
                view.store.update { it.copy(vision = yes, alwaysPhoto = false) }
            }
        }
        when {
            !state.direct -> Action("Set up glasses") { open(DevicesKey) }
            !config.vision -> Note("You can still take and import photos and videos.")
            !state.connected -> Note("Waiting for your glasses. Prism will never switch to the phone camera.")
            !state.configured -> Action("Connect assistant") { open(VoiceHubKey) }
            config.alwaysPhoto -> Group {
                Detail(Icons.Info, "Every question includes a photo", "Tap to go back to taking a photo only when needed.") {
                    view.store.update { it.copy(alwaysPhoto = false) }
                }
            }
            cameraOff -> Detail(Icons.Info, "Waiting for camera access", "Check the camera settings on your glasses.") { open(SettingsKey) }
            else -> Note("After your wake phrase, ask “What am I looking at?” Prism waits for a new photo from your glasses.")
        }
        if (state.direct) Group {
            Detail(Icons.Gallery, "Gallery", "Import photos and videos from your glasses.") { open(MediaKey) }
            Rule()
            Detail(Icons.Live, "Live view", "See the camera view and record a clip.") { open(LiveKey) }
            Rule()
            MenuRow(Icons.Settings, "Camera settings") { open(TopicKey(com.macedonga.visor.settings.Topic.CAMERA.name)) }
        }
    }
}