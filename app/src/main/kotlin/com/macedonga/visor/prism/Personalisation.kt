// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons
import kotlin.math.sin

internal enum class Finish(val title: String, val light: Color, val shade: Color, val accent: Color) {
    GLACIER("Glacier", Color(0xFFF1F7FF), Color(0xFF9BB9E7), Color(0xFFA8CFFF)),
    ORCHID("Orchid", Color(0xFFFFF1FF), Color(0xFFB6A4E8), Color(0xFFCEB4FF)),
    DUNE("Dune", Color(0xFFFFF6E5), Color(0xFFECA988), Color(0xFFFFC29A)),
    SAGE("Sage", Color(0xFFF0FFF1), Color(0xFF84C7BC), Color(0xFF94E4C8)),
    SILVER("Silver", Color(0xFFFBFBFD), Color(0xFFAFB6C0), Color(0xFFEEF1F6)),
}

internal data class Personalisation(
    val finish: Finish = Finish.GLACIER,
    val deviceName: String = "Wayfarer Gen 2",
    val chimes: Boolean = true,
    val favourites: List<Provider> = defaults,
    val buttons: List<HomeButton> = HomeButton.defaults,
    val wakeName: String = "Jarvis",
) {
    fun update(context: Context) {
        context.getSharedPreferences(BOOK, Context.MODE_PRIVATE).edit {
            putString("finish", finish.name)
            putString("name", deviceName.trim().take(32).ifBlank { "Wayfarer Gen 2" })
            putBoolean("chimes", chimes)
            putString("wake_name", WakeName.parse(wakeName)?.name ?: "Jarvis")
            putString("favourites", favourites.joinToString(",") { it.name })
            putString("buttons", buttons.joinToString(",") { it.name })
        }
    }

    val wake get() = WakeName.parse(wakeName) ?: WakeName.JARVIS
    val phrase get() = wake.phrase

    fun shortcuts(selected: Provider): List<Provider> {
        val pinned = (favourites + defaults).distinct().take(4)
        return if (selected in pinned) pinned else pinned.take(3) + selected
    }

    companion object {
        const val BOOK = "prism_style"
        val defaults = listOf(Provider.CHATGPT, Provider.META, Provider.GEMINI, Provider.CLAUDE)
        fun read(context: Context): Personalisation {
            val prefs = context.getSharedPreferences(BOOK, Context.MODE_PRIVATE)
            val pinned = prefs.getString("favourites", null).orEmpty().split(",").mapNotNull { id ->
                Provider.entries.firstOrNull { it.name == id }
            }.distinct().take(4)
            return Personalisation(
                finish = Finish.entries.firstOrNull { it.name == prefs.getString("finish", null) } ?: Finish.GLACIER,
                deviceName = prefs.getString("name", null)?.trim()?.take(32)?.takeIf { it.isNotEmpty() } ?: "Wayfarer Gen 2",
                chimes = prefs.getBoolean("chimes", true),
                favourites = (pinned + defaults).distinct().take(4),
                wakeName = WakeName.parse(prefs.getString("wake_name", null))?.name ?: "Jarvis",
                buttons = HomeButton.restore(prefs.getString("buttons", null)),
            )
        }
    }
}

internal val LocalStyle = compositionLocalOf { Personalisation() }
internal val LocalChangeStyle = staticCompositionLocalOf<(Personalisation) -> Unit> { {} }

@Composable
internal fun PrismStyle(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var current by remember { mutableStateOf(Personalisation.read(context)) }
    val update = remember(context) { { value: Personalisation -> value.update(context); current = value } }
    CompositionLocalProvider(LocalStyle provides current, LocalChangeStyle provides update, content = content)
}

@Composable
internal fun SoundBars(modifier: Modifier, tint: Color, phase: Float = 0f) {
    Canvas(modifier) {
        val widths = floatArrayOf(0.18f, 0.39f, 0.69f, 0.91f, 0.55f, 0.36f, 0.74f, 0.99f, 0.63f, 0.4f, 0.17f)
        val dx = size.width / widths.size
        for ((i, fraction) in widths.withIndex()) {
            val amplitude = if (phase == 0f) fraction else
                (0.56f + 0.4f * sin(phase + i * 0.93f)) * fraction
            val radius = (size.height - dx * .76f) * amplitude * .5f
            val x = (i + .5f) * dx
            drawLine(tint, Offset(x, center.y - radius), Offset(x, center.y + radius), dx * .62f, StrokeCap.Round)
        }
    }
}

private val favouriteSaver = listSaver<List<Provider>, String>(
    save = { options -> options.map { it.name } },
    restore = { ids -> ids.mapNotNull { id -> Provider.entries.firstOrNull { it.name == id } } },
)

@Composable
internal fun PrismToggle(
    title: String, summary: String, value: Boolean, leading: @Composable () -> Unit, change: (Boolean) -> Unit,
) {
    val accent = LocalStyle.current.finish.accent
    Row(Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = change)
        .heightIn(min = 63.dp).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        leading()
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 10.dp)) {
            Text(title, color = White, style = Visor.type.body, fontWeight = FontWeight.Medium)
            Text(summary, Modifier.padding(top = 4.dp), color = Dim, style = Visor.type.label, lineHeight = 19.sp)
        }
        Switch(value, null, colors = SwitchDefaults.colors(checkedTrackColor = accent))
    }
}

@Composable
internal fun StylePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val style = LocalStyle.current
    val change = LocalChangeStyle.current
    val accent = style.finish.accent
    val config by view.store.config.collectAsStateWithLifecycle()
    val route by view.mode.route.collectAsStateWithLifecycle()
    val phone = route == Route.PHONE_GEMINI
    var name by rememberSaveable { mutableStateOf(style.deviceName) }
    var instructions by rememberSaveable { mutableStateOf(config.instructions) }
    var pinned by rememberSaveable(stateSaver = favouriteSaver) { mutableStateOf(style.favourites) }
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    val saved = instructions == config.instructions && name.trim() == style.deviceName && pinned == style.favourites
    val canSave = !saved && name.isNotBlank() && pinned.size == 4
    val leave = { if (saved) back() else confirmExit = true }
    val save = {
        change(style.copy(deviceName = name.trim(), favourites = pinned))
        if (instructions != config.instructions) view.store.update { it.copy(instructions = instructions.trim()) }
        confirmExit = false
        back()
    }
    BackHandler(!saved) { leave() }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false }, containerColor = Glass,
        title = { Text("Save your changes?", color = White) },
        text = { Text(if (canSave) "Save your changes before leaving?"
            else "A name and four shortcuts are needed to save.", color = Dim) },
        confirmButton = {
            TextButton(onClick = { if (canSave) save() else confirmExit = false }) {
                Text(if (canSave) "Save" else "Keep editing", color = accent)
            }
        },
        dismissButton = { TextButton(onClick = { confirmExit = false; back() }) { Text("Discard", color = White) } },
    )
    Page("Customise Prism", leave, end = {
        if (canSave) TextButton(onClick = save) { Text("Save", color = accent, fontWeight = FontWeight.SemiBold) }
    }) {
        DeviceCard(HomeState(Route.COMPANION, config.provider, false, false, null, false, false, false),
            compact = true, preview = name.trim().ifBlank { "Wayfarer Gen 2" }, onClick = {})
        Section("Colour", style.finish.title)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (finish in Finish.entries) {
                val selected = style.finish == finish
                Box(Modifier.size(55.dp).clip(CircleShape)
                    .selectable(selected, role = Role.RadioButton) { change(style.copy(finish = finish)) }
                    .semantics { contentDescription = finish.title }
                    .border(2.dp, if (selected) finish.accent else Color.Transparent, CircleShape)
                    .padding(5.dp).background(Brush.linearGradient(listOf(finish.light, finish.shade)), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (selected) Icon(Icons.Check, null, Modifier.size(22.dp), tint = Ink)
                }
            }
        }
        Field("Glasses name", name, { name = it.take(32) })
        if (phone) {
            Group { MenuRow(Icons.Apps, "Bottom buttons") { open(ButtonsKey) } }
        } else {
            Group {
                Detail(Icons.Ear, "Wake phrase", LocalStyle.current.phrase) { open(WakeKey) }
                Rule()
                Detail(Icons.Speaker, "Voice and speed", "Preview six voices", tint = accent) { open(SoundKey) }
                Rule()
                Detail(Icons.Apps, "Bottom buttons", style.buttons.joinToString(" · ") { it.title }, tint = accent) { open(ButtonsKey) }
                Rule()
                PrismToggle("Listening tones", "Play a tone when Prism waits for your question", style.chimes,
                    leading = { Icon(Icons.Bell, null, Modifier.size(25.dp), tint = accent) }) {
                    change(style.copy(chimes = it))
                }
            }
            var showShortcuts by rememberSaveable { mutableStateOf(false) }
            Group {
                Detail(Icons.Apps, "Voice shortcuts", "Set four assistants to switch by number",
                    trailing = { Icon(if (showShortcuts) Icons.ChevronDown else Icons.Chevron, null, tint = Soft) }) {
                    showShortcuts = !showShortcuts
                }
            }
            if (showShortcuts) {
                Note("Tap in order to pick four. A new choice replaces the fourth. Say “List my shortcuts” to hear the order.")
                Group {
                    for ((index, item) in assistantOptions.withIndex()) {
                        if (index != 0) Rule()
                        val included = item in pinned
                        Row(Modifier.fillMaxWidth().toggleable(included, role = Role.Checkbox) {
                            pinned = if (it) (pinned.take(3) + item) else pinned - item
                        }.padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ProviderSymbol(item, 31.dp)
                            Text(item.label, Modifier.weight(1f).padding(horizontal = 14.dp), color = White, style = Visor.type.body)
                            if (included) {
                                Box(Modifier.size(25.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
                                    Text((pinned.indexOf(item) + 1).toString(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                                }
                            } else Icon(Icons.Plus, null, Modifier.size(20.dp), tint = Dim)
                        }
                    }
                }
                if (pinned.size < 4) Note("Choose " + (4 - pinned.size) + " more to save.", color = accent)
            }
            Section("How should it reply?")
            Field("Custom instructions", instructions, { instructions = it.take(maxOf(1600, config.instructions.length)) }, lines = 6)
            Note("For example, “Keep it brief and use British English.” The first 1,600 characters are shared with the assistant on voice requests.")
        }
        if (name.isBlank()) Note("Enter a name for your glasses.", color = accent)
        Action(if (saved) "Saved" else "Save changes", icon = Icons.Check, enabled = canSave, onClick = save)
    }
}
