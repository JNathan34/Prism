// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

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

internal val Ice = Color(0xFFA4C9FF)
internal val Lilac = Color(0xFFBEAEFF)
internal val Mint = Color(0xFF64E5BB)
internal val Glass = Color(0xFF17191F)
internal val RowLine = Color(0x18FFFFFF)
internal val Ink = Color(0xFF090A0E)
internal val White = Color(0xFFF6F7FC)
internal val Dim = Color(0xFFB0B4C1)
internal val Soft = Color(0xFF989EAE)
internal val Highlight = Color(0xFF24334B)
internal val CardShape = RoundedCornerShape(24.dp)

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
        Provider.OPENAI -> Color(0xFF0B0C0E)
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
    val fg = if (danger) Color(0xFFFF9C97) else if (primary) Ink else White
    val bg = if (danger) Color(0xFF3F2428) else if (primary) White else Color(0xFF24262D)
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
    Column(modifier.fillMaxWidth().clip(CardShape).background(Glass).border(1.dp, Color(0x0CFFFFFF), CardShape),
        content = body)
}

@Composable
internal fun Rule(start: Dp = 62.dp) {
    Spacer(Modifier.fillMaxWidth().padding(start = start, end = 18.dp).height(1.dp).background(RowLine))
}

@Composable
internal fun Detail(
    icon: ImageVector, title: String, sub: String = "", tint: Color = Ice,
    trailing: @Composable (() -> Unit)? = null, leading: @Composable (() -> Unit)? = null, action: (() -> Unit)? = null,
) {
    val tap = if (action == null) Modifier else Modifier.clickable(role = Role.Button, onClick = action)
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min = 62.dp).padding(horizontal = 18.dp, vertical = 14.dp),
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
                verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        }
    }
}
