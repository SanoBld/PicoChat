package com.picochat.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** System back: the button or gesture on Android, the swipe from the edge on iPhone, Escape on computers. The last one shown wins. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/**
 * System back with the gesture of Android and iPhone: while the finger drags from the edge, [onProgress] gets
 * the progress (0 to 1) and whether the swipe started on the left edge, so the page can follow it. [onBack]
 * runs when the gesture is released (or the back button pressed), [onCancel] when it is abandoned.
 * On computers only Escape comes here, without any progress. An open dialog gets it first.
 */
@Composable
expect fun PlatformPredictiveBackHandler(
    enabled: Boolean,
    onProgress: (progress: Float, fromLeft: Boolean) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
)

/** The "back" button on the side of a mouse. Nothing on phones: Android turns it into its own back. */
expect fun Modifier.mouseBack(onBack: () -> Unit): Modifier
