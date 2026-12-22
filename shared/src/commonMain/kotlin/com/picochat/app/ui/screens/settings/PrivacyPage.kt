package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
            title = tr("home_hint_local"),
            subtitle = tr("priv_local"),
            iconOn = Icons.Rounded.Lock,
            iconOff = Icons.Rounded.Lock,
        )
        SettingsSection(tr("set_privacy")) {
            row { SettingTile(title = tr("priv_net"), icon = Icons.Rounded.Public) }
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
