package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Interests
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import com.picochat.app.AppContainer
import com.picochat.app.core.tx
import com.picochat.app.data.store.Prefs
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.data.store.collectAsState
import kotlinx.coroutines.launch

/**
 * The big groups of the Appearance page open as pages of their own (covers, interface, widgets),
 * so the colours stay on top and nothing needs a long scroll to the bottom.
 */
@Composable
internal fun AppearanceSubPageLinks(nav: NavController) {
    SettingsSection(tx("ap_sub_title")) {
        row {
            SettingActionRow(
                Icons.Rounded.Interests, tx("shape_title"),
                subtitle = tx("shape_covers"),
                onClick = { nav.push("settings_shapes") { n -> SettingsPageFrame(n, tx("shape_title")) { AppearanceShapeSections() } } },
            )
        }
        row {
            SettingActionRow(
                Icons.Rounded.TouchApp, tx("ap_sub_ui"),
                subtitle = tx("ap_sub_ui_s"),
                onClick = { nav.push("settings_interface") { n -> SettingsPageFrame(n, tx("ap_sub_ui")) { AppearanceInterfaceSections() } } },
            )
        }
    }
}
