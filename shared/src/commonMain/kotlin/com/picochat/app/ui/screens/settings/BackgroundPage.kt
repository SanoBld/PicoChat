// What keeps running when PicoChat is not in front. Every item is the person's choice.
// Ported from Flutter: lib/screens/settings/background_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import com.picochat.app.platform.SystemNotifications
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.util.platformName
import kotlinx.coroutines.launch

@Composable
fun BackgroundPage(nav: NavController) {
    val android = SystemNotifications.keepsAlive
    val desktop = platformName == "desktop"
    val on = Prefs.bgSync.value || (android && (Prefs.bgAnswers.value || Prefs.notifBackground.value)) || (desktop && Prefs.bgClose.value)

    SettingsPageFrame(nav, tr("bg_title")) {
        SettingsStatusCard(
            on = on,
            title = tr(if (on) "bg_on" else "bg_off"),
            subtitle = tr("bg_status_sub"),
            iconOn = Icons.Rounded.Layers,
            iconOff = Icons.Rounded.LayersClear,
        )
        SettingsSection(tr("bg_what"), footer = tr("bg_note")) {
            row { BackgroundSwitch(Icons.Rounded.Sync, "sync", Prefs.bgSync, missing = null) }
            val phoneOnly = if (android) null else "bg_mobile_only"
            row { BackgroundSwitch(Icons.AutoMirrored.Rounded.Chat, "answers", Prefs.bgAnswers, phoneOnly) }
            row { BackgroundSwitch(Icons.Rounded.Downloading, "downloads", Prefs.notifBackground, phoneOnly) }
            row { BackgroundSwitch(Icons.Rounded.CloseFullscreen, "close", Prefs.bgClose, if (desktop) null else "bg_desktop_only") }
        }
    }
}

/** [missing] is the text key that says where the option exists, when it does not exist here. */
@Composable
private fun BackgroundSwitch(icon: ImageVector, key: String, pref: BoolPref, missing: String?) {
    val scope = rememberCoroutineScope()
    SettingSwitchRow(
        icon = icon,
        title = tr("bg_$key"),
        subtitle = tr(missing ?: "bg_${key}_sub"),
        value = pref.value && missing == null,
        onChanged = if (missing != null) null else ({ v ->
            pref.set(v)
            // The work shows a notification on Android: ask for the right to post it.
            if (v && SystemNotifications.keepsAlive) scope.launch { NotifService.requestPermission() }
        }),
    )
}
