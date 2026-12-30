package com.picochat.app.platform

/** Computers: what the system itself can do for PicoChat. Phones do these their own way (widgets, quick actions). */
expect object SystemStartup {
    /** Can open with the session. Only an installed PicoChat knows where it is. */
    val supported: Boolean

    /** A keyboard shortcut can bring PicoChat from any program. */
    val hotKeySupported: Boolean

    fun enabled(): Boolean

    /** False when the system refused. */
    fun set(on: Boolean): Boolean
}
