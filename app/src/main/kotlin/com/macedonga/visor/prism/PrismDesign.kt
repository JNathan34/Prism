// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism
import androidx.compose.foundation.selection.selectable

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macedonga.visor.R
import com.macedonga.visor.core.assistant.Provider
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.ui.VisorIcons as Icons

// These follow the same palette as the gallery, pairing flow and native settings screens.
internal val LightMode @Composable get() = Visor.colors.canvas.red > .5f
internal val Ice @Composable get() = if (LightMode) Color(0xFF245BA7) else Color(0xFFA9C9FF)
internal val Lilac @Composable get() = if (LightMode) Color(0xFF6A48AB) else Color(0xFFC2B7FF)
internal val Mint @Composable get() = if (LightMode) Color(0xFF006F4B) else Color(0xFF6FDFBC)
internal val Glass @Composable get() = Visor.colors.surface
internal val RowLine @Composable get() = Visor.colors.hairline
internal val Ink @Composable get() = Visor.colors.canvas
internal val White @Composable get() = Visor.colors.textPrimary
internal val Dim @Composable get() = Visor.colors.textSecondary
internal val Soft @Composable get() = Visor.colors.textTertiary
internal val Highlight @Composable get() = if (LightMode) Color(0xFFE0EAFE) else Color(0xFF25334A)
internal val CardShape = RoundedCornerShape(21.dp)

@Composable
internal fun Brand(size: Dp = 33.dp) {
    Image(painterResource(R.drawable.prism_mark), contentDescription = null, modifier = Modifier.size(size))
}

/** Artwork is bundled unchanged from each publisher. See docs/THIRD-PARTY.md. */
@Composable
internal fun ProviderSymbol(provider: Provider?, size: Dp = 32.dp) {
    val image = when (provider) {
        Provider.CHATGPT -> R.drawable.prism_chatgpt
        Provider.GEMINI -> R.drawable.prism_gemini
        Provider.CLAUDE -> R.drawable.prism_claude
        Provider.OPENAI -> R.drawable.prism_openai
        Provider.GROK -> R.drawable.prism_grok
        Provider.GROQ -> R.drawable.prism_groq
        Provider.OPENROUTER -> R.drawable.prism_openrouter
        Provider.META, null -> R.drawable.prism_meta
        Provider.OPENAI_COMPATIBLE -> null
    }
    val bg = when (provider) {
        Provider.OPENAI, Provider.GROK -> Color(0xFF0B0C0E)
        Provider.OPENAI_COMPATIBLE -> Highlight
        Provider.OPENROUTER -> Color.White
        else -> Color.Transparent
    }
    val shape = RoundedCornerShape(size * 0.265f)
    Box(Modifier.size(size).clip(shape).background(bg).border(1.dp, RowLine, shape),
        contentAlignment = Alignment.Center) {
        if (image == null) Icon(Icons.Code, null, Modifier.size(size * 0.68f), tint = Ice)
        else Image(painterResource(image), null, Modifier.requiredSize(when (provider) {
            Provider.OPENAI -> size * 1.48f
            Provider.OPENROUTER -> size * 0.74f
            else -> size
        }))
    }
}

@Composable
internal fun WhatsAppMark(size: Dp = 28.dp) {
    Image(painterResource(R.drawable.prism_whatsapp), null,
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)))
}

@Composable
internal fun RoundAction(icon: ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, description, Modifier.size(25.dp), tint = White)
    }
}

@Composable
internal fun Action(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = true,
    enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit,
) {
    val fg = if (danger) Visor.colors.signal else if (primary) Ink else White
    val bg = if (danger) Visor.colors.signal.copy(alpha = .10f) else if (primary) White else Visor.colors.raised
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(32.dp))
        .background(if (enabled) bg else Glass)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(23.dp), tint = if (enabled) fg else Soft)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = Visor.type.body, color = if (enabled) fg else Soft, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Section(title: String, trailing: String = "", action: (() -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = Visor.type.heading, color = White, fontWeight = FontWeight.SemiBold)
        if (trailing.isNotEmpty()) {
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                .then(if (action != null) Modifier.clickable(role = Role.Button, onClick = action) else Modifier)
                .padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                Text(trailing, style = Visor.type.label, color = LocalStyle.current.finish.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun Group(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(CardShape).background(Glass),
        content = body)
}

@Composable
internal fun Rule(start: Dp = 62.dp) {
    Spacer(Modifier.fillMaxWidth().padding(start = start, end = 18.dp).height(1.dp).background(RowLine))
}

@Composable
internal fun Detail(
    icon: ImageVector, title: String, sub: String = "", tint: Color = White,
    trailing: @Composable (() -> Unit)? = null, leading: @Composable (() -> Unit)? = null, action: (() -> Unit)? = null,
) {
    val tap = if (action == null) Modifier else Modifier.clickable(role = Role.Button, onClick = action)
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min = 60.dp).padding(horizontal = 17.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (leading == null) Icon(icon, null, Modifier.size(25.dp), tint = tint) else leading()
        Spacer(Modifier.width(17.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Visor.type.body, fontWeight = FontWeight.Medium, color = White)
            if (sub.isNotEmpty()) Text(sub, Modifier.padding(top = 3.dp), style = Visor.type.label,
                color = Dim, lineHeight = 19.sp)
        }
        if (trailing != null) trailing()
        else if (action != null) Icon(Icons.Chevron, null, Modifier.padding(start = 10.dp).size(19.dp), tint = Soft)
    }
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, color: Color = Dim, center: Boolean = false) {
    Text(text, modifier, style = Visor.type.label, color = color, fontSize = 14.sp, lineHeight = 20.sp,
        textAlign = if (center) TextAlign.Center else TextAlign.Start)
}

@Composable
internal fun Header(title: String, back: () -> Unit, end: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp).heightIn(min = 62.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RoundAction(Icons.ChevronLeft, "Back", onClick = back)
        Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), style = Visor.type.heading,
            fontWeight = FontWeight.SemiBold, color = White)
        if (end != null) end()
    }
}

@Composable
internal fun Page(
    title: String, back: () -> Unit, end: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            Header(title, back, end)
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(start = 21.dp, end = 21.dp, top = 7.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        }
    }
}

@Composable
internal fun Option(
    title: String, selected: Boolean, summary: String = "", icon: @Composable (() -> Unit)? = null,
    action: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = action)
        .heightIn(min = 58.dp).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = White, style = Visor.type.body, fontWeight = FontWeight.Medium)
            if (summary.isNotBlank()) Note(summary, Modifier.padding(top = 3.dp))
        }
        if (selected) Icon(Icons.Check, null, Modifier.size(22.dp), tint = LocalStyle.current.finish.accent)
    }
}