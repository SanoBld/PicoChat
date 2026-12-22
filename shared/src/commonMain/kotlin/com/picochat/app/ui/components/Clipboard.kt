package com.picochat.app.ui.components

/** Copies plain text to the system clipboard. */
expect fun copyToClipboard(text: String)

/** Plain text of the system clipboard, "" when it holds none. */
expect fun clipboardText(): String
