package com.picochat.app.platform

/** Keeps the device from sleeping while PicoChat works out of sight (see domain/BackgroundService). */
expect object KeepAwake {
    /** Computers: the person may prefer the computer to sleep. Android needs it to work with the screen off. */
    val optional: Boolean

    fun set(on: Boolean)

    /** The system slows this app down in the background to save the battery (Android), and the person can change it. */
    fun batteryRestricted(): Boolean

    /** Asks the system to lift that limit. */
    fun askUnrestricted()
}
