// Ported from LastStats: InstallerHost of system/SystemHost.kt
package com.picochat.app.platform

import com.picochat.app.data.update.InstallKind

/** Installs a new version of the app from a downloaded file. */
internal expect object AppInstaller {
    /** How this copy was installed. Looks at the disk: not on the main thread. */
    fun kind(): InstallKind

    /** The person lets PicoChat install apps (Android asks for it once, the others never do). */
    fun allowed(): Boolean

    /** Opens the page of the system where the person allows it. */
    fun askAllowed()

    /**
     * Starts the installation. On computers the app then quits, and opens again once it is replaced.
     * False when it could not start.
     */
    fun install(path: String): Boolean
}
