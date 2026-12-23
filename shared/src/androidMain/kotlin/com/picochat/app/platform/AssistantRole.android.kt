package com.picochat.app.platform

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.picochat.app.util.AndroidContext

actual object AssistantRole {
    actual val supported = true

    actual fun held(): Boolean {
        val app = AndroidContext.app
        if (Build.VERSION.SDK_INT >= 29) return app.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        return Settings.Secure.getString(app.contentResolver, "assistant")?.let(ComponentName::unflattenFromString)?.packageName == app.packageName
    }

    /** "Digital assistant app" page. Some phones hide it: then the list of default apps, then all the settings. */
    actual fun openSettings() {
        val pages = listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)
        for (page in pages) {
            if (runCatching { AndroidContext.app.startActivity(Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }
}
