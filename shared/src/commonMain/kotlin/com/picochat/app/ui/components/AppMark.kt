// Ported from LastStats: shared/src/commonMain/kotlin/com/sanobld/laststats/ui/components/AppMark.kt
package com.picochat.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import com.picochat.app.core.IoDispatcher
import com.picochat.app.core.decodeImageBitmap
import com.picochat.app.resources.Res
import kotlinx.coroutines.withContext

private const val GRAY_LOGO = "google_gray"

/**
 * Colour logos of the Google set with their hue (degrees); the grey one is used for grey themes.
 * The two red logos of LastStats are left out on purpose: PicoChat has no red logo, red themes get the orange one.
 */
private val LogoHues = listOf(
    "google_orange" to 33f, "google_yellow" to 38f, "google_lime" to 113f, "google_green" to 145f,
    "google_turquoise" to 173f, "google_cyan" to 193f, "google_blue" to 223f, "google_violet" to 273f, "google_magenta" to 313f,
)

/** The logo whose hue is closest to the app colour. */
internal fun logoKeyFor(primary: Color): String {
    val argb = primary.toArgb()
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    if (max - min < 0.08f) return GRAY_LOGO
    val h = when (max) {
        r -> 60f * (((g - b) / (max - min)) % 6f)
        g -> 60f * ((b - r) / (max - min) + 2f)
        else -> 60f * ((r - g) / (max - min) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return LogoHues.minBy { val d = kotlin.math.abs(it.second - h); minOf(d, 360f - d) }.first
}

/** The brightest logos of the set: on a light page they need more shade than the others. */
private val BrightLogos = setOf("google_orange", "google_yellow", "google_lime", "google_turquoise", "google_cyan")

/** Light themes put the logo on a pale tone of its own colour, where it would hardly show: it is darkened there. */
private fun lightThemeShade(key: String): ColorFilter {
    val v = if (key in BrightLogos) 0.68f else 0.85f
    return ColorFilter.tint(Color(v, v, v), BlendMode.Modulate)
}

private val logoCache = HashMap<String, ImageBitmap>()

/** Loads one logo picture (kept in memory once read). */
@Composable
private fun rememberLogo(key: String): ImageBitmap? {
    val bmp by produceState(logoCache[key], key) {
        value = logoCache[key] ?: withContext(IoDispatcher) { decodeImageBitmap(Res.readBytes("files/app_icons/$key.png")) }
            ?.also { logoCache[key] = it }
    }
    return bmp
}

/**
 * The PicoChat logo (two eyes and a smile) in the Google style of LastStats: the logo of the set that matches
 * the app colour. Transparent around the face, so it sits on any background.
 */
@Composable
fun AppMark(size: Dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val key = logoKeyFor(scheme.primary)
    val bmp = rememberLogo(key)
    Box(modifier.size(size)) {
        if (bmp != null) {
            Image(
                bmp, contentDescription = "PicoChat", modifier = Modifier.size(size),
                colorFilter = when {
                    key == GRAY_LOGO -> ColorFilter.tint(scheme.primary) // the picture is white
                    scheme.surface.luminance() > 0.5f -> lightThemeShade(key)
                    else -> null
                },
                filterQuality = FilterQuality.Medium, // small sizes stay smooth
            )
        }
    }
}
