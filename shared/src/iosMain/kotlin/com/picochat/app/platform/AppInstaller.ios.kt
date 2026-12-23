package com.picochat.app.platform

import com.picochat.app.core.platformKey
import com.picochat.app.data.update.InstallKind

/** iOS never lets an app replace itself: the page of the release opens instead. */
internal actual object AppInstaller {
    actual fun kind() = InstallKind(platformKey())
    actual fun allowed() = true
    actual fun askAllowed() = Unit
    actual fun install(path: String) = false
}
