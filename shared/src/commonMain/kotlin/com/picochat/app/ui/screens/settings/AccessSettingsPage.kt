// Optional access to the phone (contacts, messages, notifications, calendar) and the notification options.
// Everything is off until the person turns it on.
// Ported from Flutter: lib/screens/settings/access_settings_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.DeviceData
import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.launch

@Composable
fun AccessSettingsPage(nav: NavController) {
    // Back from Android's notification access screen: keep what was really granted.
    val visible by AppVisibility.visible.collectAsState()
    LaunchedEffect(visible) {
        if (visible && Prefs.accNotif.value && !DeviceData.notifAccess()) Prefs.accNotif.set(false)
    }
    SettingsPageFrame(nav, tr("acc_title")) {
        if (!DeviceData.supported) SettingsNote(Icons.Rounded.Info, tr("acc_android_only"))
        SettingsSection(tr("acc_section"), footer = tr(if (Prefs.cloudEnabled.value) "acc_note_cloud" else "acc_note")) {
            row { AccessSwitch(Icons.Rounded.Contacts, "contacts", Prefs.accContacts, "contacts") }
            row { AccessSwitch(Icons.Rounded.Sms, "sms", Prefs.accSms, "sms") }
            row { AccessSwitch(Icons.Rounded.NotificationsActive, "notif", Prefs.accNotif, "notif") }
            row { AccessSwitch(Icons.Rounded.Event, "cal", Prefs.accCalendar, "calendar") }
        }
    }
}

@Composable
private fun AccessSwitch(icon: ImageVector, key: String, pref: BoolPref, what: String) {
    val scope = rememberCoroutineScope()
    SettingSwitchRow(
        icon = icon,
        title = tr("acc_$key"),
        subtitle = tr("acc_${key}_sub"),
        value = pref.value && DeviceData.supported,
        onChanged = if (!DeviceData.supported) null else ({ v ->
            if (!v) pref.set(false) else scope.launch {
                val granted = DeviceData.enable(what)
                // Notifications are granted on a system screen: on until the person comes back and it is checked.
                if (granted || what == "notif") pref.set(true) else M3Overlay.toast(tr("acc_denied"))
            }
        }),
    )
}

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
