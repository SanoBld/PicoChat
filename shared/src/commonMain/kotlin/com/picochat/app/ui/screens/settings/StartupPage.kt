package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.picochat.app.AppContainer
import com.picochat.app.core.L
import com.picochat.app.core.tx
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.AppTab
import com.picochat.app.ui.navigation.NavController

/** Tab opened at launch, and the animation that plays first. */
@Composable
fun StartupPage(nav: NavController) {
    val settings = AppContainer.instance.settings
    val tab by settings.collectAsState(Prefs.startupTab)
    val openingAnim by settings.collectAsState(Prefs.openingAnim)

    SettingsPageFrame(nav, L.settingsStartupPage) {
        SettingsSection(L.settingsStartupTab) {
            row {
                SettingChoiceRow(
                    icon = Icons.Rounded.RocketLaunch,
                    title = L.settingsStartupTab,
                    description = tx("ui_choose_the_tab_display"),
                    options = AppTab.entries.map { ChoiceOption(it.id.toString(), it.label, it.filled) },
                    value = AppTab.byId(tab).id.toString(),
                    onChanged = { v -> settings.put(Prefs.startupTab, v.toIntOrNull() ?: 0) },
                )
            }
        }
        SettingsSection(tx("anim_sec")) {
            row {
                SettingSwitchRow(
                    Icons.Rounded.AutoAwesome, tr("open_anim"), openingAnim,
                    { v -> settings.put(Prefs.openingAnim, v) },
                    subtitle = tr("open_anim_sub"),
                )
            }
        }
        SettingsNote(Icons.Rounded.Info, tx("ui_the_selected_tab_will_"), tone = 0)
    }
}
