// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import com.macedonga.visor.metaai.MetaAiModel
import com.macedonga.visor.metaai.MetaAiScreen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.gallery.GalleryRoute
import com.macedonga.visor.gallery.GalleryViewModel
import com.macedonga.visor.ui.VisorIcons

/** Leave the library and all in-progress, retry and undo controls with the native gallery. */
@Composable
internal fun PrismGallery(back: () -> Unit, glasses: () -> Unit, model: GalleryViewModel = hiltViewModel()) {
    val listed by model.items.collectAsStateWithLifecycle()
    val removing by model.undoable.collectAsStateWithLifecycle()
    val transfers by model.inFlight.collectAsStateWithLifecycle()
    val problem by model.problem.collectAsStateWithLifecycle()
    val connected by model.ready.collectAsStateWithLifecycle()
    if (listed?.isNotEmpty() == true || removing > 0 || transfers.isNotEmpty() || problem != null) {
        GalleryRoute(model)
        return
    }
    EmptyLibrary(
        title = "Gallery", back = back, loading = listed == null, symbol = VisorIcons.Gallery,
        heading = "No captures yet",
        text = if (connected) "Press the capture button on your glasses to take a photo. You’ll see it here when it’s ready to import."
            else "Connect your glasses to import photos and videos. Once saved, you can view them here offline.",
        action = if (connected) null else "My glasses", icon = PrismGlyphs.Frames, go = glasses,
    )
}

@Composable
internal fun PrismChats(
    back: () -> Unit, onSettings: () -> Unit, onMemories: () -> Unit, onSession: (String) -> Unit,
    model: MetaAiModel = hiltViewModel(),
) {
    val config by model.diary.config.collectAsStateWithLifecycle()
    val turns by model.diary.turns.collectAsStateWithLifecycle()
    val deleted by model.diary.deleted.collectAsStateWithLifecycle()
    if (config.hasModel || turns.isNotEmpty() || deleted.isNotEmpty()) {
        MetaAiScreen(onSettings, onMemories, onSession, model)
        return
    }
    EmptyLibrary(
        title = "Chats", back = back, symbol = PrismGlyphs.Messages,
        heading = "No conversations yet",
        text = "Connect an assistant to ask questions on your glasses and revisit the answers here.",
        action = "Set up assistant", icon = VisorIcons.Voice, go = onSettings,
        end = {
            IconButton(onClick = onMemories) {
                Icon(VisorIcons.Memory, "Memories", Modifier.size(21.dp), tint = White)
            }
        },
    )
}

@Composable
private fun EmptyLibrary(
    title: String, back: () -> Unit, symbol: ImageVector, heading: String, text: String,
    action: String?, icon: ImageVector, go: () -> Unit, loading: Boolean = false,
    end: @Composable (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            Header(title, back, end)
            if (loading) return@Column
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                    .padding(horizontal = 38.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val frame = RoundedCornerShape(18.dp)
                Box(Modifier.size(120.dp, 108.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.offset(x = (-8).dp, y = (-6).dp).rotate(-12f)
                        .size(88.dp, 74.dp).background(Highlight, frame))
                    Box(Modifier.offset(x = 7.dp, y = 4.dp).rotate(5f)
                        .size(88.dp, 74.dp).background(Visor.colors.raised, frame)
                        .border(1.dp, RowLine, frame), contentAlignment = Alignment.Center) {
                        Icon(symbol, null, Modifier.size(42.dp), tint = Ice)
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text(heading, style = Visor.type.title, fontWeight = FontWeight.SemiBold,
                    color = White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Note(text, center = true)
                if (action != null) {
                    Spacer(Modifier.height(24.dp))
                    Action(action, icon = icon, onClick = go)
                }
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}
