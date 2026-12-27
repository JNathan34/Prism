// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.core.assistant.TtsPath
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons

@Composable
internal fun VoiceHub(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val state = glassesState(view)
    val config by view.store.config.collectAsStateWithLifecycle()
    val voice = when (config.tts) {
        TtsPath.PHONE -> VoiceStyle.read(LocalContext.current, config.provider).voice.title
        TtsPath.GLASSES -> "Built in"
        TtsPath.CLOUD -> "Cloud"
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var instructions by rememberSaveable(config.instructions) { mutableStateOf(config.instructions) }
    Page("Assistant", back) {
        Group {
            Detail(Icons.Apps, config.provider.label,
                if (state.configured) "Connected" else method(config.provider),
                leading = { ProviderSymbol(config.provider, 38.dp) }) { open(AccountKey) }
            Rule(72.dp)
            MenuRow(Icons.Apps, "Change assistant") { open(ProvidersKey) }
        }
        if (config.phraseBaseUrl.isNotBlank()) {
            Group {
                PrismToggle("Separate server for custom phrases",
                    if (config.usePhraseServer) "Turn off to use " + config.provider.label + " for every wake phrase."
                    else "All wake phrases use " + config.provider.label + ".",
                    config.usePhraseServer, { Icon(Icons.Apps, null, Modifier.size(24.dp), tint = White) }) { yes ->
                    view.store.update { it.copy(usePhraseServer = yes) }
                }
            }
        }
        if (!state.configured) {
            Note("Connect once to answer through your glasses, even when your phone is locked.")
            Action("Connect " + config.provider.label) { open(AccountKey) }
        } else {
            Group {
                PrismToggle("Answer on glasses",
                    if (state.connected && state.registered) "Ready for your wake phrase" else "Automatically when connected",
                    config.enabled, { Icon(Icons.Voice, null, Modifier.size(24.dp), tint = White) }) { yes ->
                    view.store.update { it.copy(enabled = yes) }
                }
            }
            if (!state.direct) Action("Set up glasses") { open(DevicesKey) }
        }
        Group {
            MenuRow(Icons.Mic, "Wake phrase", if (state.connected && state.custom != null) state.phrase else "") { open(WakeKey) }
            Rule()
            MenuRow(Icons.Speaker, "Voice and speed", voice) { open(SoundKey) }
            Rule()
            MenuRow(Icons.Camera, "Visual questions", if (config.vision) "On" else "Off") { open(VisionKey) }
        }
        if (editing) {
            Field("How should I answer?", instructions, { instructions = it.take(maxOf(1600, config.instructions.length)) }, lines = 6)
            Note("For example, “Keep it brief and use British English.” These instructions are shared with your assistant.")
            Action("Save instructions") {
                view.store.update { it.copy(instructions = instructions.trim()) }
                editing = false
            }
        } else Group {
            MenuRow(Icons.Rename, "Custom instructions") { editing = true }
            Rule()
            MenuRow(PrismGlyphs.Messages, "Conversations") { open(MetaAiKey) }
        }
        if (state.configured && state.enabled && state.registered) {
            Note("After your wake phrase, try “What am I looking at?” or “Can you hear me?”")
        }
    }
}