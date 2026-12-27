// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The same rounded stroke and optical size throughout the app bar and bottom navigation. */
internal object PrismGlyphs {
    private fun glyph(name: String, path: String, weight: Float = 1.8f) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.Black),
                strokeLineWidth = weight, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }.build()

    val Frames = glyph("Glasses", "M1.3,8.8 C3.5,8.2 7.6,8.1 10,9.3 Q12,10.1 14,9.3 C16.4,8.1 20.5,8.2 22.7,8.8 " +
        "M2.1,9.1 L2.9,14.5 Q3.2,16.6 6.5,16.6 Q9.1,16.6 9.9,13.9 L10.9,10.3 M21.9,9.1 L21.1,14.5 Q20.8,16.6 17.5,16.6 Q14.9,16.6 14.1,13.9 L13.1,10.3 " +
        "M2,8.6 L4.7,5.2 M22,8.6 L19.3,5.2")
    val Gallery = glyph("Gallery", "M7,3 H17 Q21,3 21,7 V17 Q21,21 17,21 H7 Q3,21 3,17 V7 Q3,3 7,3 Z " +
        "M3.4,16.8 L7.8,12.4 Q9.2,11 10.6,12.4 L16,18 M13.5,15.1 L16,12.6 Q17.3,11.3 18.6,12.6 L20.7,14.7 " +
        "M16.5,8.1 A1.4,1.4 0,1 1,13.7 8.1 A1.4,1.4 0,1 1,16.5 8.1")
    val Messages = glyph("Conversations", "M6.8,17.1 L3.1,19.5 L3.9,15.3 C0.2,10.2 3.5,3.4 10.7,3.4 C15.4,3.4 19.1,6.6 19.1,10.8 C19.1,15.7 13.5,19.4 6.8,17.1 Z " +
        "M20.9,11.5 Q23.2,14.4 20.7,17.6 L21.5,21 L17.7,19.3 Q15.3,20.3 12.6,19.6 M7.3,9 H14 M7.3,12.5 H11.7", 1.65f)
    val Expand = glyph("Open", "M5.5,18.5 L18,6 M6,6 H18 V18", 2f)
    val Bluetooth = glyph("Bluetooth", "M5.5,6.5 L17.8,17.5 L11.4,22 V2 L17.8,6.5 L5.5,17.5", 2f)
    val Settings = glyph("Settings",
        "M10,2.2 H14 L14.75,4.6 Q15.9,5 16.9,5.85 L19.4,5.3 L21.4,8.7 L19.7,10.55 Q20,12 19.7,13.45 " +
        "L21.4,15.3 L19.4,18.7 L16.9,18.15 Q15.9,19 14.75,19.4 L14,21.8 H10 L9.25,19.4 Q8.1,19 7.1,18.15 L4.6,18.7 " +
        "L2.6,15.3 L4.3,13.45 Q4,12 4.3,10.55 L2.6,8.7 L4.6,5.3 L7.1,5.85 Q8.1,5 9.25,4.6 Z " +
        "M15.35,12 A3.35,3.35 0,1 1,8.65 12 A3.35,3.35 0,1 1,15.35 12")
}
