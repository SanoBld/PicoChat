package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.util.appDataDir

/** What stays on the device and what goes online. */
@Composable
fun PrivacyPage(nav: NavController) {
    SettingsPageFrame(nav, tr("set_privacy")) {
        SettingsStatusCard(
            on = true,
            title = tr(if (Prefs.cloudEnabled.value) "home_hint_local_cloud" else "home_hint_local"),
            subtitle = tr("priv_local"),
            iconOn = Icons.Rounded.Lock,
            iconOff = Icons.Rounded.Lock,
        )
        SettingsSection(tr("set_privacy")) {
            point(Icons.Rounded.PhoneAndroid, "pv_1")
            if (Prefs.cloudEnabled.value) point(Icons.Rounded.Cloud, "pv_cloud") else point(Icons.Rounded.CloudOff, "pv_2")
            point(Icons.Rounded.Download, "pv_3")
            point(Icons.Rounded.PersonOff, "pv_4")
            row { SettingTile(title = tr("priv_token"), icon = Icons.Rounded.Key) }
            row {
                val dir = remember { appDataDir() }
                SettingTile(
                    title = tr("set_storage"),
                    subtitle = dir,
                    icon = Icons.Rounded.Folder,
                    onClick = { M3Overlay.copy(dir, tr("copied")) },
                )
            }
        }
    }
}

private fun SettingsSectionScope.point(icon: ImageVector, key: String) = row {
    SettingTile(title = tr("${key}_t"), subtitle = tr("${key}_s"), icon = icon)
}
