package com.picochat.app.platform

actual object SystemStartup {
    actual val supported: Boolean = false
    actual val hotKeySupported: Boolean = false
    actual fun enabled(): Boolean = false
    actual fun set(on: Boolean): Boolean = false
}
