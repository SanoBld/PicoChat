// What keeps running when PicoChat is not in front. Every item is the person's choice.
// Ported from Flutter: lib/screens/settings/background_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import com.picochat.app.platform.KeepAwake
import com.picochat.app.platform.SystemNotifications
import com.picochat.app.platform.SystemStartup
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.util.platformName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BackgroundPage(nav: NavController) {
    val android = SystemNotifications.keepsAlive
    val desktop = platformName == "desktop"
    val on = Prefs.bgSync.value || Prefs.bgAnswers.value || Prefs.notifBackground.value || (desktop && Prefs.bgClose.value)

    SettingsPageFrame(nav, tr("bg_title")) {
        SettingsStatusCard(
            on = on,
            title = tr(if (on) "bg_on" else "bg_off"),
            subtitle = tr("bg_status_sub"),
            iconOn = Icons.Rounded.Layers,
            iconOff = Icons.Rounded.LayersClear,
        )
        // What each system allows is only said on that system: a computer has nothing to add.
        val note = if (desktop) null else tr(if (android) "bg_note_android" else "bg_note_ios")
        SettingsSection(tr("bg_what"), footer = note) {
            row { BackgroundSwitch(Icons.AutoMirrored.Rounded.Chat, "answers", Prefs.bgAnswers, subtitle = workSubtitle("answers", android, desktop)) }
            row { BackgroundSwitch(Icons.Rounded.Downloading, "downloads", Prefs.notifBackground, subtitle = workSubtitle("downloads", android, desktop)) }
            row { BackgroundSwitch(Icons.Rounded.Sync, "sync", Prefs.bgSync, subtitle = tr(if (desktop) "bg_sync_pc" else "bg_sync_sub")) }
            if (KeepAwake.optional) row { BackgroundSwitch(Icons.Rounded.Bedtime, "awake", Prefs.bgAwake) }
            if (desktop) row { BackgroundSwitch(Icons.Rounded.CloseFullscreen, "close", Prefs.bgClose) }
        }
        if (SystemStartup.supported || SystemStartup.hotKeySupported) {
            SettingsSection(tr("sys_title")) {
                if (SystemStartup.supported) row { StartWithSessionRow() }
                if (SystemStartup.hotKeySupported) {
                    row {
                        SettingSwitchRow(
                            icon = Icons.Rounded.Keyboard,
                            title = tr("sys_hotkey"),
                            subtitle = tr("sys_hotkey_sub"),
                            value = Prefs.globalHotKey.value,
                            onChanged = { Prefs.globalHotKey.set(it) },
                        )
                    }
                }
            }
        }
        if (android) SettingsSection(tr("bg_battery_title")) { row { BatteryRow() } }
    }
}

/** The state is the system's, not a setting of PicoChat: the person can also change it there. */
@Composable
private fun StartWithSessionRow() {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { on = withContext(Dispatchers.IO) { SystemStartup.enabled() } }
    SettingSwitchRow(
        icon = Icons.Rounded.PowerSettingsNew,
        title = tr("sys_startup"),
        subtitle = tr("sys_startup_sub"),
        value = on,
        onChanged = { v ->
            on = v
            scope.launch {
                on = withContext(Dispatchers.IO) {
                    SystemStartup.set(v)
                    SystemStartup.enabled()
                }
            }
        },
    )
}

/** What "in the background" means on this system. */
@Composable
private fun workSubtitle(key: String, android: Boolean, desktop: Boolean): String =
    tr(if (android) "bg_${key}_sub" else if (desktop) "bg_${key}_pc" else "bg_ios")

/** Many phones stop the apps that work with the screen off, even with a notification. */
@Composable
private fun BatteryRow() {
    val visible by AppVisibility.visible.collectAsState()
    var restricted by remember { mutableStateOf(KeepAwake.batteryRestricted()) }
    // The question of the system opens over the app, which is not always told when it closes.
    LaunchedEffect(visible) {
        while (visible) {
            restricted = KeepAwake.batteryRestricted()
            delay(1000)
        }
    }
    SettingTile(
        title = tr("bg_battery"),
        icon = Icons.Rounded.BatteryChargingFull,
        subtitle = tr(if (restricted) "bg_battery_sub" else "bg_battery_ok"),
        trailing = if (restricted) {
            { M3LabelButton(tr("n_allow"), onClick = KeepAwake::askUnrestricted, kind = M3ButtonKind.Tonal, height = 40.dp) }
        } else {
            null
        },
    )
}

@Composable
private fun BackgroundSwitch(
    icon: ImageVector,
    key: String,
    pref: BoolPref,
    subtitle: String = tr("bg_${key}_sub"),
) {
    val scope = rememberCoroutineScope()
    SettingSwitchRow(
        icon = icon,
        title = tr("bg_$key"),
        subtitle = subtitle,
        value = pref.value,
        onChanged = { v ->
            pref.set(v)
            // The work shows a notification on Android: ask for the right to post it.
            if (v && SystemNotifications.keepsAlive) scope.launch { NotifService.requestPermission() }
        },
    )
}
