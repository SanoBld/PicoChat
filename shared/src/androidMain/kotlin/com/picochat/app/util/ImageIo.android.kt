package com.picochat.app.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

actual fun encodePng(image: ImageBitmap): ByteArray? {
    val out = ByteArrayOutputStream()
    return if (image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
}

actual fun copyImageToClipboard(bytes: ByteArray): Boolean = runCatching {
    val app = AndroidContext.app
    // The clipboard holds an address: the other app reads the file through our provider.
    val file = File(app.cacheDir, "copied-image").apply { writeBytes(bytes) }
    val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    val clip = ClipData("PicoChat", arrayOf("image/*"), ClipData.Item(uri))
    (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
}.isSuccess
