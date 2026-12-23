package com.picochat.app.platform

/** iOS alone decides how long an app works in the background. */
actual object KeepAwake {
    actual val optional = false
    actual fun set(on: Boolean) = Unit
    actual fun batteryRestricted() = false
    actual fun askUnrestricted() = Unit
}
