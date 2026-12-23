// The wavy progress lines and circles of LastStats (UpdateInstallSheet, OnboardingFlow, M3BusyCard), in one place.
package com.picochat.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.picochat.app.ui.theme.LocalReducedMotion

/**
 * Something is coming in (a model, a voice): Material 3 Expressive wavy line, rippling while it works.
 * [value] is the share done (0 to 1), null when it is not known. The line goes flat when [paused].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun M3WavyProgress(
    value: Float?,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.2f),
) {
    if (value == null && !paused) {
        LinearWavyProgressIndicator(modifier.fillMaxWidth(), color = color, trackColor = trackColor)
        return
    }
    val shown by animateFloatAsState((value ?: 0f).coerceIn(0f, 1f), label = "wavyProgress")
    LinearWavyProgressIndicator(
        progress = { shown },
        modifier = modifier.fillMaxWidth(),
        color = color,
        trackColor = trackColor,
        // The default wave only starts at 10 %: minutes of a flat line for a model of several gigabytes.
        amplitude = { p -> if (paused || p <= 0f || p >= 1f) 0f else 1f },
        waveSpeed = if (LocalReducedMotion.current) 0.dp else WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
    )
}

/** Wavy circle: the wait of a list or a page. [value] as in [M3WavyProgress]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun M3WavyCircle(
    modifier: Modifier = Modifier,
    value: Float? = null,
    size: Dp = 48.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.2f),
) {
    // The line of the component is made for 48 dp: thinner in a small circle, or the waves melt together.
    val width = with(LocalDensity.current) { (size / 12).coerceIn(2.dp, 4.dp).toPx() }
    val stroke = remember(width) { Stroke(width, cap = StrokeCap.Round) }
    val wavelength = if (size < 48.dp) size / 3.2f else WavyProgressIndicatorDefaults.CircularWavelength
    if (value == null) {
        CircularWavyProgressIndicator(
            modifier.size(size), color = color, trackColor = trackColor, stroke = stroke, trackStroke = stroke, wavelength = wavelength,
        )
    } else {
        val shown by animateFloatAsState(value.coerceIn(0f, 1f), label = "wavyCircle")
        CircularWavyProgressIndicator(
            progress = { shown }, modifier = modifier.size(size), color = color, trackColor = trackColor,
            stroke = stroke, trackStroke = stroke, wavelength = wavelength,
        )
    }
}
