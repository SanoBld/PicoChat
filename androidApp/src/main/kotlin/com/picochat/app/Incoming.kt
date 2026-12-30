package com.picochat.app

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.picochat.app.platform.IncomingFiles
import com.picochat.app.util.LocalFile
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What another app sends: the "Share" menu and "Open with" (photos, documents, texts). */
internal object Incoming {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True when the intent was one of these. */
    fun handle(context: Context, intent: Intent): Boolean {
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.stream())
            Intent.ACTION_SEND_MULTIPLE -> intent.streams()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT })
            else -> return false
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (intent.action == Intent.ACTION_VIEW && uris.isEmpty()) return false
        val app = context.applicationContext
        scope.launch {
            // Only what other apps lend through a provider: a "file:" address could point inside PicoChat.
            val own = "${app.packageName}.files"
            val files = uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority != own }
                .take(IncomingFiles.MAX_FILES)
                .mapNotNull { read(app, it) }
            IncomingFiles.post(text, files)
        }
        return true
    }

    private fun read(context: Context, uri: Uri): LocalFile? = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > IncomingFiles.MAX_BYTES) {
                    IncomingFiles.refused()
                    return@runCatching null
                }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        } ?: return@runCatching null
        LocalFile(name(context, uri), bytes)
    }.getOrNull()

    /** The name the other app gives; the extension comes from the type when the name has none. */
    private fun name(context: Context, uri: Uri): String {
        val given = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        if ('.' in given) return given
        val ext = context.contentResolver.getType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        return if (ext == null) given else "$given.$ext"
    }

    @Suppress("DEPRECATION")
    private fun Intent.stream(): Uri? = getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun Intent.streams(): List<Uri> = getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
}
