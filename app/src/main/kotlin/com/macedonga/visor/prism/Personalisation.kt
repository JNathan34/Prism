// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import com.macedonga.visor.core.design.VisorColors
import com.macedonga.visor.core.design.VisorTheme
import androidx.compose.foundation.shape.RoundedCornerShape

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

internal enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

internal enum class Finish(val title: String, val light: Color, val shade: Color, val night: Color) {
    GLACIER("Glacier", Color(0xFFF1F7FF), Color(0xFF9BB9E7), Color(0xFFA8CFFF)),
    ORCHID("Orchid", Color(0xFFFFF1FF), Color(0xFFB6A4E8), Color(0xFFCEB4FF)),
    DUNE("Dune", Color(0xFFFFF6E5), Color(0xFFECA988), Color(0xFFFFC29A)),
    SAGE("Sage", Color(0xFFF0FFF1), Color(0xFF84C7BC), Color(0xFF94E4C8)),
    SILVER("Silver", Color(0xFFFBFBFD), Color(0xFFAFB6C0), Color(0xFFEEF1F6));

    val accent @Composable get() = if (!LightMode) night else when (this) {
        GLACIER -> Color(0xFF245DAE)
        ORCHID -> Color(0xFF6544A4)
        DUNE -> Color(0xFF974317)
        SAGE -> Color(0xFF006A56)
        SILVER -> Color(0xFF384453)
    }
}

internal data class Personalisation(
    val finish: Finish = Finish.GLACIER,
    val deviceName: String = "Wayfarer Gen 2",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val favourites: List<Provider> = defaults,
    val buttons: List<HomeButton> = HomeButton.defaults,
) {
    fun update(context: Context) {
        context.getSharedPreferences(BOOK, Context.MODE_PRIVATE).edit {
            putString("finish", finish.name)
            putString("name", deviceName.trim().take(32).ifBlank { "Wayfarer Gen 2" })
            putString("theme", theme.name)
            putString("favourites", favourites.joinToString(",") { it.name })
            putString("buttons", buttons.joinToString(",") { it.name })
        }
    }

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
                theme = ThemeMode.entries.find { it.name == prefs.getString("theme", "") } ?: ThemeMode.SYSTEM,
                favourites = (pinned + defaults).distinct().take(4),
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
    val dark = when (current.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val activity = LocalActivity.current
    SideEffect {
        activity?.window?.let {
            val bars = WindowCompat.getInsetsController(it, it.decorView)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalStyle provides current, LocalChangeStyle provides update) {
        VisorTheme(colors = prismColors(dark), content = content)
    }
}

internal fun prismColors(dark: Boolean) = if (dark) VisorColors(
    canvas = Color(0xFF0C0D10), surface = Color(0xFF1B1D21), raised = Color(0xFF25272C),
    control = Color(0xFF383B42), hairline = Color(0x1AFFFFFF),
    textPrimary = Color(0xFFF7F8FA), textSecondary = Color(0xFFB7BBC4), textTertiary = Color(0xFF9CA2AE),
) else VisorColors(
    canvas = Color(0xFFF4F5F7), surface = Color(0xFFFFFFFF), raised = Color(0xFFE7EAF0),
    control = Color(0xFFD9DFE7), hairline = Color(0x191A2233),
    textPrimary = Color(0xFF13161B), textSecondary = Color(0xFF4A535F), textTertiary = Color(0xFF5F6876),
    signal = Color(0xFFAD2D2D), lightWarm = Color(0xFF3868A8), lightNeutral = Color(0xFF445B76), lightCold = Color(0xFF694DA4),
)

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
            if (summary.isNotBlank()) Text(summary, Modifier.padding(top = 4.dp), color = Dim, style = Visor.type.label, lineHeight = 19.sp)
        }
        Switch(value, null, colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Ink,
            uncheckedTrackColor = Visor.colors.control, uncheckedThumbColor = Dim, uncheckedBorderColor = Color.Transparent))
    }
}

@Composable
internal fun StylePage(view: PrismViewModel, open: (NavKey) -> Unit, back: () -> Unit) {
    val style = LocalStyle.current
    val change = LocalChangeStyle.current
    var name by rememberSaveable(style.deviceName) { mutableStateOf(style.deviceName) }
    Page("Appearance", back) {
        Section("Theme")
        Group {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEachIndexed { index, theme ->
                    if (index > 0) Rule()
                    Option(theme.label, theme == style.theme, icon = {
                        val paper = when (theme) {
                            ThemeMode.SYSTEM -> listOf(Color.White, Color.White, Color(0xFF181A1E), Color(0xFF181A1E))
                            ThemeMode.LIGHT -> listOf(Color.White, Color.White)
                            ThemeMode.DARK -> listOf(Color(0xFF181A1E), Color(0xFF181A1E))
                        }
                        Box(Modifier.size(24.dp).clip(CircleShape)
                            .background(Brush.linearGradient(*paper.mapIndexed { i, c ->
                                (if (paper.size > 2) listOf(0f, .49f, .51f, 1f)[i] else i.toFloat()) to c
                            }.toTypedArray())).border(1.dp, Soft.copy(alpha = .5f), CircleShape))
                    }) { change(style.copy(theme = theme)) }
                }
            }
        }
        Section("Home colour", style.finish.title)
        Group {
            Wayfarers(Modifier.fillMaxWidth().padding(horizontal = 33.dp), compact = true)
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 16.dp).selectableGroup(),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                for (finish in Finish.entries) {
                    val selected = style.finish == finish
                    Box(Modifier.size(48.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton) {
                        change(style.copy(finish = finish))
                    }.semantics { contentDescription = finish.title }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(39.dp).then(if (selected) Modifier.border(1.5.dp, White, CircleShape) else Modifier)
                            .padding(4.dp).clip(CircleShape).background(Brush.linearGradient(listOf(finish.light, finish.shade))),
                            contentAlignment = Alignment.Center) {
                            if (selected) Icon(Icons.Check, null, Modifier.size(18.dp), tint = Color(0xFF1F293B))
                        }
                    }
                }
            }
        }
        Group { MenuRow(Icons.Apps, "Bottom buttons") { open(ButtonsKey) } }
        Section("Glasses name")
        Field("Name in Prism", name, { name = it.take(32) })
        if (name != style.deviceName) Action("Save name", enabled = name.isNotBlank()) {
            change(style.copy(deviceName = name.trim()))
        }
    }
}