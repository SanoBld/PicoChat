// What the notifications of the downloads show.
// Ported from Flutter: lib/screens/settings/access_settings_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.launch

@Composable
fun NotificationsSettingsPage(nav: NavController) {
    SettingsPageFrame(nav, tr("n_title")) {
        if (!NotifService.supported) SettingsNote(Icons.Rounded.Info, tr("acc_android_only"))
        SettingsSection(tr("n_downloads")) {
            row { NotificationSwitch(Icons.Rounded.Downloading, "background", Prefs.notifBackground) }
            row { NotificationSwitch(Icons.Rounded.Percent, "progress", Prefs.notifProgress) }
            row { NotificationSwitch(Icons.Rounded.CheckCircleOutline, "done", Prefs.notifDone) }
        }
    }
}

@Composable
private fun NotificationSwitch(icon: ImageVector, key: String, pref: BoolPref) {
    val scope = rememberCoroutineScope()
    SettingSwitchRow(
        icon = icon,
        title = tr("n_$key"),
        subtitle = tr("n_${key}_sub"),
        value = pref.value && NotifService.supported,
        onChanged = if (!NotifService.supported) null else ({ v ->
            pref.set(v)
            if (v) scope.launch { NotifService.requestPermission() }
        }),
    )
}
