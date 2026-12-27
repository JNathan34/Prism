// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import com.macedonga.visor.core.design.Visor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.assistant.TtsPath
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlin.math.roundToInt

@Composable
internal fun SoundPage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val config by view.store.config.collectAsStateWithLifecycle()
    val provider = config.provider
    val accent = LocalStyle.current.finish.accent
    var style by remember(provider) { mutableStateOf(VoiceStyle.read(context, provider)) }
    var separate by remember(provider) { mutableStateOf(VoiceStyle.separate(context, provider)) }
    fun choose(value: VoiceStyle) {
        style = value
        value.save(context, if (separate) provider else null)
        if (config.tts != TtsPath.PHONE) view.store.update { it.copy(tts = TtsPath.PHONE) }
    }
    Page("Voice and speed", back) {
        Note("To hear a sample, use your wake phrase and say “Test my voice”. The reply plays on your glasses.")
        Group {
            Column(Modifier.selectableGroup()) {
                for ((index, voice) in PrismVoice.entries.withIndex()) {
                    if (index > 0) Rule(18.dp)
                    Option(voice.title, config.tts == TtsPath.PHONE && style.voice == voice, voice.description) {
                        choose(style.copy(voice = voice))
                    }
                }
                Rule(18.dp)
                Option("Built-in voice", config.tts == TtsPath.GLASSES, "Use the glasses’ own voice where supported.") {
                    view.store.update { it.copy(tts = TtsPath.GLASSES) }
                }
            }
        }
        if (config.tts == TtsPath.PHONE) {
            Section("Speaking speed", style.pace.toString() + "%")
            Slider(style.pace.toFloat(), { style = style.copy(pace = it.roundToInt()) },
                valueRange = 80f..125f, steps = 8, onValueChangeFinished = { choose(style) },
                colors = SliderDefaults.colors(
                    thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Visor.colors.control,
                    activeTickColor = Ink.copy(.65f), inactiveTickColor = Dim.copy(.45f),
                ))
            Group {
                PrismToggle("Only for " + provider.label, "Keep a separate English voice for this assistant.", separate,
                    { Icon(Icons.Speaker, null, Modifier.size(24.dp), tint = White) }) { yes ->
                    separate = yes
                    if (yes) style.save(context, provider) else {
                        VoiceStyle.useDefault(context, provider)
                        style = VoiceStyle.read(context)
                    }
                }
            }
        }
        if (config.tts == TtsPath.CLOUD) Note("A cloud voice is selected under Assistant tools.")
        MenuRow(Icons.Info, "Voice model terms") { open(VoiceTermsKey) }
    }
}