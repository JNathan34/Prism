// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.serialization.Serializable

@Serializable data object WakeKey : NavKey

@Composable
internal fun WakePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val style = LocalStyle.current
    val change = LocalChangeStyle.current
    val accent = style.finish.accent
    val presets = listOf("Jarvis", "Meta", "Prism")
    var custom by rememberSaveable { mutableStateOf(if (style.wakeName in presets) "" else style.wakeName) }
    var chosen by rememberSaveable { mutableStateOf(style.wakeName.takeIf { it in presets }) }
    val candidate = WakeName.parse(chosen ?: custom)
    val state by view.talk.state.collectAsStateWithLifecycle()
    val busy = state.active && (!state.automatic || state.phase !in setOf(VoicePhase.ARMED, VoicePhase.WAITING))
    Page("Wake phrase", back) {
        Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(accent.copy(.22f), Glass)),
            RoundedCornerShape(27.dp)).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Note("Start with", color = accent)
                Text(candidate?.phrase ?: "Hey …", color = White, style = Visor.type.title,
                    fontWeight = FontWeight.SemiBold, fontSize = 27.sp)
            }
            SoundBars(Modifier.size(65.dp, 41.dp), accent)
        }
        Group(Modifier.selectableGroup()) {
            for ((i, name) in (presets + "Custom name").withIndex()) {
                if (i > 0) Rule()
                val option = presets.getOrNull(i)
                val selected = chosen == option
                Detail(Icons.Ear, if (option == null) name else "Hey $name", when (name) {
                    "Jarvis" -> "Keeps Meta’s wake phrase separate"
                    "Meta" -> "The built-in assistant might also answer"
                    else -> ""
                }, tint = if (selected) accent else Dim, trailing = {
                    if (selected) Icon(Icons.Check, "Selected", tint = accent)
                }) { chosen = option }
            }
        }
        if (chosen == null) {
            Field("Name after Hey", custom, { custom = it.take(20) })
            Note("Use one English name with 3 to 16 letters. Try two or three syllables. Some names are harder to recognise.")
        }
        if (busy) Action("Return to conversation", icon = Icons.Voice) { open(VoiceKey) }
        else Action(if (candidate?.name == style.wakeName) "Done" else "Save wake phrase",
            icon = Icons.Check, enabled = candidate != null) {
            if (candidate != null && candidate.name != style.wakeName) {
                change(style.copy(wakeName = candidate.name))
                view.talk.reconfigure?.invoke()
            }
            back()
        }
        Note("For Bluetooth hands-free, say the phrase within earshot of your phone. Keep speaking or wait for the tone. Your choice stays local to Prism.")
    }
}
