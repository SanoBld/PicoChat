package com.picochat.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.picochat.app.util.AndroidContext

actual fun copyToClipboard(text: String) {
    val cm = AndroidContext.app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("PicoChat", text))
}

actual fun clipboardText(): String {
    val cm = AndroidContext.app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(AndroidContext.app)?.toString().orEmpty()
}
