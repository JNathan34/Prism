package com.macedonga.visor.core.design

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Black, white and greys; [signal] marks state only (recording, live, critical battery, errors), never a button. */
@Immutable
data class VisorColors(
    val canvas: Color = Color(0xFF090A0E),
    val surface: Color = Color(0xFF17191F),
    val raised: Color = Color(0xFF21232A),
    val control: Color = Color(0xFF333640),
    val hairline: Color = Color(0x14FFFFFF),
    val textPrimary: Color = Color(0xFFFFFFFF),
    val textSecondary: Color = Color(0xFFB4B8C6),
    val textTertiary: Color = Color(0xFF959BA9),
    val signal: Color = Color(0xFFFF706C),
    /** The glasses' light, from the colour of a searching lamp to the cold rim of glasses far away. */
    val lightWarm: Color = Color(0xFFADCBFF),
    val lightNeutral: Color = Color(0xFFD7E6FF),
    val lightCold: Color = Color(0xFFAC9DFF),
)

val LocalVisorColors = staticCompositionLocalOf { VisorColors() }
