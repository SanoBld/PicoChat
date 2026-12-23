package com.picochat.app.platform

actual object AssistantRole {
    actual val supported = false
    actual fun held() = false
    actual fun openSettings() = Unit
}
