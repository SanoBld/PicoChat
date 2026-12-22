package com.picochat.app.ui.navigation

import androidx.compose.runtime.Composable

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
}

@Composable
actual fun PlatformPredictiveBackHandler(
    enabled: Boolean,
    onProgress: (progress: Float, fromLeft: Boolean) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
}
