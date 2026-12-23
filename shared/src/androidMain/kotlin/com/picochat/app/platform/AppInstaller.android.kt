// Ported from LastStats: app/.../system/update/UpdateInstaller.kt
package com.picochat.app.platform

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.picochat.app.core.platformKey
import com.picochat.app.data.update.InstallKind
import com.picochat.app.util.AndroidContext
import java.io.File

internal actual object AppInstaller {
    actual fun kind() = InstallKind(platformKey())

    actual fun allowed(): Boolean = AndroidContext.app.packageManager.canRequestPackageInstalls()

    actual fun askAllowed() {
        start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${AndroidContext.app.packageName}")))
    }

    /** Android shows its own question, then replaces the app. */
    actual fun install(path: String): Boolean = runCatching {
        val app = AndroidContext.app
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", File(path))
        start(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }.getOrDefault(false)

    private fun start(intent: Intent): Boolean =
        runCatching { AndroidContext.app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}
