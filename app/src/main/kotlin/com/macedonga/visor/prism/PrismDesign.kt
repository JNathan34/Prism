// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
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

/** Provider symbols sit directly on the surface, with no extra layers of nested tiles. */
@Composable
internal fun ProviderSymbol(provider: Provider?, size: Dp = 29.dp) {
    if (provider != null && provider !in listOf(Provider.GEMINI, Provider.CLAUDE, Provider.CHATGPT, Provider.OPENAI)) {
        Icon(when (provider) {
            Provider.GROK -> Icons.Globe
            Provider.GROQ -> Icons.Bolt
            Provider.OPENROUTER -> Icons.Plug
            else -> Icons.Code
        }, null, Modifier.size(size), tint = Ice)
        return
    }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 32f, this.size.height / 32f, pivot = Offset.Zero) {
            when (provider) {
                null -> {
                    val loop = Path().apply {
                        moveTo(16f, 14.6f)
                        cubicTo(13f, 10.1f, 11f, 7.1f, 8.6f, 7.65f)
                        cubicTo(4.4f, 8.1f, 1.6f, 16f, 1.85f, 20.2f)
                        cubicTo(2.1f, 25.7f, 6.4f, 26.7f, 9.95f, 22f)
                        cubicTo(13.65f, 17.1f, 18.7f, 7.5f, 22.9f, 7.5f)
                        cubicTo(28f, 7.5f, 31f, 17.25f, 29.95f, 21.7f)
                        cubicTo(29.1f, 25.5f, 25.2f, 26.2f, 22.15f, 22.1f)
                        lineTo(16f, 14.6f)
                    }
                    drawPath(loop, Brush.linearGradient(listOf(Color(0xFF66C4FF), Color(0xFF3882FF)),
                        Offset(2f, 0f), Offset(27f, 20f)), style = Stroke(3.35f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                Provider.CLAUDE -> repeat(12) { i ->
                    rotate(i * 30f + 11f, Offset(16f, 16f)) {
                        drawLine(Color(0xFFFF946D), Offset(16f, 15.8f), Offset(16f, 1.9f + (i % 3) * 0.7f), 3.1f, StrokeCap.Round)
                    }
                }
                Provider.GEMINI -> {
                    drawPath(Path().apply {
                        moveTo(16f, 0.4f)
                        cubicTo(17.95f, 9.6f, 22.2f, 14.2f, 31.6f, 16f)
                        cubicTo(22.2f, 17.8f, 17.8f, 22.2f, 16f, 31.6f)
                        cubicTo(14.2f, 22.2f, 9.8f, 17.8f, .4f, 16f)
                        cubicTo(9.8f, 14.2f, 14.05f, 9.6f, 16f, .4f)
                    }, Brush.sweepGradient(listOf(Color(0xFF6999FF), Color(0xFF5585FF), Color(0xFF53CEAD),
                        Color(0xFFF8D368), Color(0xFFF67175), Color(0xFF8D87FF), Color(0xFF6999FF)), Offset(16f, 16f)))
                }
                else -> repeat(6) { i ->
                    rotate(60f * i, Offset(16f, 16f)) {
                        drawPath(Path().apply {
                            moveTo(11.1f, 18.8f)
                            lineTo(11.1f, 9.65f)
                            lineTo(17.4f, 6.0f)
                            cubicTo(22.6f, 3.0f, 28.3f, 6.65f, 28.3f, 12.3f)
                            cubicTo(28.3f, 13.7f, 27.83f, 15.1f, 27.25f, 16.0f)
                        }, White, style = Stroke(2.05f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
    }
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
internal fun Section(title: String, trailing: String = "", action: () -> Unit = {}) {
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = Visor.type.heading, color = White, fontWeight = FontWeight.SemiBold)
        if (trailing.isNotEmpty()) {
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = action).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                Text(trailing, style = Visor.type.label, color = Ice, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
    trailing: @Composable (() -> Unit)? = null, action: (() -> Unit)? = null,
) {
    val tap = if (action == null) Modifier else Modifier.clickable(role = Role.Button, onClick = action)
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min = 62.dp).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(25.dp), tint = tint)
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
internal fun Note(text: String, modifier: Modifier = Modifier, color: Color = Dim) {
    Text(text, modifier, style = Visor.type.label, color = color, fontSize = 14.sp, lineHeight = 20.sp)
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
