// What the notifications show, on every system.
// Ported from Flutter: lib/screens/settings/access_settings_page.dart, and from LastStats: NotificationsPage.kt
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import com.picochat.app.platform.SystemNotifications
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun NotificationsSettingsPage(nav: NavController) {
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(NotifService.hasPermission()) }
    // Back from the settings of the system: the answer can have changed (iOS gives it a moment later).
    val visible by AppVisibility.visible.collectAsState()
    LaunchedEffect(visible) {
        repeat(3) {
            allowed = NotifService.hasPermission()
            delay(300)
        }
    }
    val ask: () -> Unit = {
        scope.launch {
            allowed = NotifService.requestPermission()
            // Refused before: the system does not ask twice, only its settings can change it.
            if (!allowed) SystemNotifications.openSettings()
        }
    }

    SettingsPageFrame(nav, tr("n_title")) {
        if (!allowed) PermissionCard(ask)
        SettingsSection(tr("n_downloads")) {
            if (SystemNotifications.keepsAlive) {
                row { NotificationSwitch(Icons.Rounded.Downloading, tr("n_background"), tr("n_background_sub"), Prefs.notifBackground, ask) }
                row { NotificationSwitch(Icons.Rounded.Percent, tr("n_progress"), tr("n_progress_sub"), Prefs.notifProgress, ask) }
            } else if (SystemNotifications.showsProgress) {
                row { NotificationSwitch(Icons.Rounded.Percent, tr("n_progress_dock"), tr("n_progress_dock_sub"), Prefs.notifProgress, ask) }
            }
            row { NotificationSwitch(Icons.Rounded.CheckCircleOutline, tr("n_done"), tr("n_done_sub"), Prefs.notifDone, ask) }
        }
        SettingsSection(tr("bg_answers")) {
            row { NotificationSwitch(Icons.AutoMirrored.Rounded.Chat, tr("n_answers"), tr("n_answers_sub"), Prefs.notifAnswers, ask) }
        }
        SettingsSection(tr("n_title")) {
            row {
                SettingTile(
                    title = tr("n_test"),
                    icon = Icons.Rounded.NotificationsActive,
                    trailing = {
                        M3LabelButton(tr("n_test_send"), onClick = NotifService::showTest, kind = M3ButtonKind.Tonal, enabled = allowed, height = 40.dp)
                    },
                )
            }
        }
    }
}

/** The system blocks the notifications of the app. */
@Composable
private fun PermissionCard(onAllow: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(scheme.errorContainer).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.NotificationsOff, null, tint = scheme.onErrorContainer, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("n_off_title"), color = scheme.onErrorContainer, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(tr("n_off_body"), color = scheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
            M3LabelButton(tr("n_allow"), onClick = onAllow, modifier = Modifier.padding(top = 6.dp), height = 44.dp)
        }
    }
}

@Composable
private fun NotificationSwitch(icon: ImageVector, title: String, subtitle: String, pref: BoolPref, ask: () -> Unit) {
    SettingSwitchRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        value = pref.value,
        onChanged = { v ->
            pref.set(v)
            if (v && !NotifService.hasPermission()) ask()
        },
    )
}
