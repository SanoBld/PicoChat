package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.picochat.app.AppContainer
import com.picochat.app.data.store.DEFAULT_HF_ENDPOINT
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController
import kotlinx.serialization.json.put

/** Hugging Face token and server. */
@Composable
fun HfPage(nav: NavController) {
    val settings = AppContainer.instance.settings
    val token by settings.collectAsState(Prefs.hfToken)
    val endpoint by settings.collectAsState(Prefs.hfEndpoint)
    SettingsPageFrame(nav, tr("set_hf")) {
        SettingsSection(tr("hf_token")) {
            row {
                // The token itself is never shown, only that there is one
                SettingActionRow(
                    icon = Icons.Rounded.Key,
                    title = tr("hf_token"),
                    subtitle = if (token.isEmpty()) tr("set_off") else tr("set_on"),
                )
            }
            row { SettingField(tr("hf_token"), token, secret = true) { settings.put(Prefs.hfToken, it.trim()) } }
            row {
                SettingActionRow(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    title = tr("hf_get_token"),
                    onClick = { M3Overlay.openUrl("https://huggingface.co/settings/tokens") },
                )
            }
            if (token.isNotEmpty()) {
                row {
                    SettingActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        title = tr("hf_remove_token"),
                        danger = true,
                        onClick = { settings.put(Prefs.hfToken, "") },
                    )
                }
            }
        }
        SettingsSection(tr("hf_endpoint")) {
            row { SettingField(tr("hf_endpoint"), endpoint) { settings.put(Prefs.hfEndpoint, it.trim()) } }
            row {
                SettingActionRow(
                    icon = Icons.Rounded.RestartAlt,
                    title = tr("inst_reset"),
                    onClick = { settings.put(Prefs.hfEndpoint, DEFAULT_HF_ENDPOINT) },
                )
            }
        }
    }
}
