@file:OptIn(ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION") // its replacement, navigationevent, has a version of its own to keep in step

package com.picochat.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackEventCompat
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.backhandler.PredictiveBackHandler
import kotlin.coroutines.cancellation.CancellationException

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

@Composable
actual fun PlatformPredictiveBackHandler(
    enabled: Boolean,
    onProgress: (progress: Float, fromLeft: Boolean) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    val progress by rememberUpdatedState(onProgress)
    val cancel by rememberUpdatedState(onCancel)
    val back by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            events.collect { e -> progress(e.progress, e.swipeEdge == BackEventCompat.EDGE_LEFT) }
            back()
        } catch (e: CancellationException) {
            // The gesture was abandoned: the page goes back into place
            cancel()
            throw e
        }
    }
}

actual fun Modifier.mouseBack(onBack: () -> Unit): Modifier = this
