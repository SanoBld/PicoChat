package com.picochat.app.ui.components

import platform.UIKit.UIPasteboard

actual fun copyToClipboard(text: String) {
    UIPasteboard.generalPasteboard.string = text
}

actual fun clipboardText(): String = UIPasteboard.generalPasteboard.string.orEmpty()
