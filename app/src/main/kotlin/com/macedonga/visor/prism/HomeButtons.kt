// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.*
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlinx.serialization.Serializable

@Serializable data object ButtonsKey : NavKey

internal enum class HomeButton(val title: String, val icon: ImageVector?) {
    GLASSES("Glasses", PrismGlyphs.Frames),
    GALLERY("Gallery", PrismGlyphs.Gallery),
    WHATSAPP("WhatsApp", null),
    CHATS("Chats", PrismGlyphs.Messages),
    TALK("Talk", Icons.Mic),
    CAMERA("Camera", Icons.Camera),
    ASSISTANTS("Assistants", Icons.Apps),
    VOICE("Voice", Icons.Speaker),
    SETUP("Setup", Icons.Shield);

    fun destination(direct: Boolean): NavKey = when (this) {
        GLASSES -> if (direct) HomeKey else DevicesKey
        GALLERY -> if (direct) MediaKey else LibraryKey
        WHATSAPP -> MessagesKey
        CHATS -> MetaAiKey
        TALK -> VoiceKey
        CAMERA -> VisionKey
        ASSISTANTS -> ProvidersKey
        VOICE -> SoundKey
        SETUP -> PhoneAccessKey
    }

    companion object {
        val defaults = listOf(GLASSES, GALLERY, WHATSAPP, CHATS)
        fun restore(raw: String?): List<HomeButton> {
            val saved = raw.orEmpty().split(",").mapNotNull { key -> entries.find { it.name == key } }
            return (saved + defaults).distinct().take(4)
        }
    }
}

/** Moving an existing button swaps the pair so the bar always contains four different actions. */
internal fun List<HomeButton>.place(index: Int, button: HomeButton): List<HomeButton> {
    val old = indexOf(button)
    return toMutableList().apply {
        if (old >= 0) this[old] = this[index]
        this[index] = button
    }
}

@Composable
internal fun ButtonsPage(back: () -> Unit) {
    val style = LocalStyle.current
    val change = LocalChangeStyle.current
    val buttons = style.buttons
    val accent = style.finish.accent
    var position by rememberSaveable { mutableIntStateOf(0) }
    Page("Bottom buttons", back) {
        Note("Choose a position, then pick what opens there. Tapping a button already on the bar swaps its position.")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth < 330.dp || LocalDensity.current.fontScale > 1.25f) 2 else 4
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in buttons.indices.chunked(columns)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (index in row) {
                            val button = buttons[index]
                            val selected = position == index
                            val shape = RoundedCornerShape(18.dp)
                            Column(Modifier.weight(1f).clip(shape).background(if (selected) accent.copy(.13f) else Glass)
                                .border(1.dp, if (selected) accent else Color.Transparent, shape)
                                .selectable(selected, role = Role.RadioButton) { position = index }
                                .semantics { contentDescription = "Position " + (index + 1) + ", " + button.title }
                                .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text((index + 1).toString(), style = Visor.type.label, fontSize = 12.sp, color = if (selected) accent else Soft)
                                Spacer(Modifier.height(8.dp))
                                if (button.icon == null) WhatsAppMark(26.dp)
                                else Icon(button.icon, null, Modifier.size(26.dp), tint = if (selected) accent else White)
                                Text(button.title, Modifier.padding(top = 6.dp), style = Visor.type.label, fontSize = 12.sp,
                                    color = if (selected) accent else White, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
        Section("Button " + (position + 1))
        Group(Modifier.selectableGroup()) {
            for ((i, item) in HomeButton.entries.withIndex()) {
                if (i > 0) Rule()
                val at = buttons.indexOf(item)
                val selected = at == position
                Row(Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton) {
                    change(style.copy(buttons = buttons.place(position, item)))
                }.heightIn(min = 57.dp).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (item.icon == null) WhatsAppMark(25.dp)
                    else Icon(item.icon, null, Modifier.size(25.dp), tint = if (selected) accent else White)
                    Text(item.title, Modifier.weight(1f).padding(horizontal = 16.dp), style = Visor.type.body, color = White)
                    if (selected) Icon(Icons.Check, null, Modifier.size(21.dp), tint = accent)
                    else if (at >= 0) Note("Swap with " + (at + 1), color = Dim)
                }
            }
        }
        Action("Restore original buttons", primary = false, enabled = buttons != HomeButton.defaults) {
            change(style.copy(buttons = HomeButton.defaults))
            position = 0
        }
        Note("Changes save automatically. All features stay available in Settings.")
    }
}
