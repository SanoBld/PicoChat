package com.picochat.app.platform

import android.content.ClipData
import android.content.Intent
import androidx.core.content.FileProvider
import com.picochat.app.util.AndroidContext
import java.io.File

internal actual val shareSheet = true

internal actual suspend fun openShareSheet(path: String?, mime: String, text: String?): Boolean = runCatching {
    val app = AndroidContext.app
    val send = Intent(Intent.ACTION_SEND).setType(mime)
    if (path != null) {
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", File(path))
        send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The clip gives the share sheet the right to read the file, for its preview
        send.clipData = ClipData.newRawUri("", uri)
    }
    if (!text.isNullOrEmpty()) send.putExtra(Intent.EXTRA_TEXT, text)
    val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    AndroidPlatform.activity?.startActivity(chooser) ?: app.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess
