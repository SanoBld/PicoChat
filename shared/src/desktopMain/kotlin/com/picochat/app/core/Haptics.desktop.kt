package com.picochat.app.core

import androidx.compose.runtime.Composable

@Composable
actual fun rememberPlatformHaptics(): (M3Haptic) -> Unit = { }
