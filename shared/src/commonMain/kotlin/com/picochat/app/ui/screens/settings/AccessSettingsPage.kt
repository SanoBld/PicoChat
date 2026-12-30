// Optional access to the phone (contacts, messages, notifications, calendar).
// Everything is off until the person turns it on.
// Ported from Flutter: lib/screens/settings/access_settings_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.DeviceData
import com.picochat.app.l10n.tr
import com.picochat.app.platform.PhoneSource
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
            row { AccessSwitch(Icons.Rounded.Contacts, "contacts", Prefs.accContacts, PhoneSource.CONTACTS) }
            row { AccessSwitch(Icons.Rounded.Sms, "sms", Prefs.accSms, PhoneSource.SMS) }
            row { AccessSwitch(Icons.Rounded.NotificationsActive, "notif", Prefs.accNotif, PhoneSource.NOTIFICATIONS) }
            row { AccessSwitch(Icons.Rounded.Event, "cal", Prefs.accCalendar, PhoneSource.CALENDAR) }
        }
    }
}

@Composable
private fun AccessSwitch(icon: ImageVector, key: String, pref: BoolPref, source: PhoneSource) {
    val scope = rememberCoroutineScope()
    SettingSwitchRow(
        icon = icon,
        title = tr("acc_$key"),
        subtitle = tr("acc_${key}_sub"),
        value = pref.value && DeviceData.supported,
        onChanged = if (!DeviceData.supported) null else ({ v ->
            if (!v) pref.set(false) else scope.launch {
                val granted = DeviceData.enable(source)
                // Notifications are granted on a system screen: on until the person comes back and it is checked.
                if (granted || source == PhoneSource.NOTIFICATIONS) pref.set(true) else M3Overlay.toast(tr("acc_denied"), M3Haptic.Error)
            }
        }),
    )
}
