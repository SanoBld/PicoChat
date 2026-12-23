package com.picochat.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/** Red of the smile in the app icon, the same as the dot of the LastStats icon. */
val LogoRed = Color(0xFFFF2020)

/**
 * The PicoChat mark (two eyes and a smile). One colour that follows the theme, or the colours of the app icon
 * with [smile] = [LogoRed], for plain backgrounds only: red does not read well on a coloured shape.
 */
@Composable
fun AppMark(size: Dp, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary, smile: Color = tint) {
    Canvas(modifier.size(size)) {
        // Same drawing as app_logo.svg, on a 1024 grid
        val k = this.size.minDimension / 1024f
        val eye = Size(96f * k, 250f * k)
        val round = CornerRadius(48f * k)
        drawRoundRect(tint, Offset(300f * k, 232f * k), eye, round)
        drawRoundRect(tint, Offset(628f * k, 232f * k), eye, round)
        val mouth = Path().apply {
            moveTo(236f * k, 600f * k)
            quadraticTo(512f * k, 860f * k, 788f * k, 600f * k)
        }
        drawPath(mouth, smile, style = Stroke(width = 96f * k, cap = StrokeCap.Round))
    }
}
