package com.picochat.app

import com.picochat.app.platform.IncomingFiles
import com.picochat.app.platform.LaunchActions
import com.picochat.app.platform.LaunchLinks

/** A picochat:// link: a quick action of the icon, Siri, the Shortcuts app or another app. Called from Swift. */
fun openLaunchLink(link: String) {
    LaunchLinks.parse(link)?.let(LaunchActions::post)
}

/** A file opened with PicoChat. Read at once: iOS only lends it during the call. */
fun openLaunchFile(path: String) {
    IncomingFiles.post("", IncomingFiles.read(listOf(path)))
}
