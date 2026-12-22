// Hugging Face: the token of the person and the server the models come from.
// Ported from Flutter: lib/screens/settings/hf_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.runtime.Composable
import com.picochat.app.data.store.DEFAULT_HF_ENDPOINT
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController

private const val DOTS = "••••••••"

/** Only the end of a token is ever shown. */
internal fun maskToken(token: String): String = if (token.isEmpty()) "" else DOTS + if (token.length > 4) token.takeLast(4) else ""

private val servers = listOf("Hugging Face" to DEFAULT_HF_ENDPOINT, "HF-Mirror" to "https://hf-mirror.com")

@Composable
fun HfPage(nav: NavController) {
    val token = Prefs.hfToken.value
    val endpoint = Prefs.hfEndpoint.value
    SettingsPageFrame(nav, tr("set_hf")) {
        SettingsNote(Icons.Rounded.Info, tr("hf_info"), tone = 1)
        SettingsSection(tr("hf_access")) {
            row {
                SettingTextRow(
                    Icons.Rounded.Key, tr("hf_token"), "hf_…", maskToken(token),
                    onChanged = { v -> if ('•' !in v) Prefs.hfToken.set(v.trim()) }, // dots: the masked token was left as it is
                )
            }
            row {
                SettingActionRow(
                    Icons.AutoMirrored.Rounded.OpenInNew, tr("hf_get_token"),
                    onClick = { M3Overlay.openUrl("https://huggingface.co/settings/tokens") },
                )
            }
            if (token.isNotEmpty()) {
                row { SettingActionRow(Icons.Rounded.DeleteOutline, tr("hf_remove_token"), danger = true, onClick = { Prefs.hfToken.set("") }) }
            }
        }
        SettingsSection(tr("hf_advanced")) {
            servers.forEach { (name, url) ->
                row {
                    SettingActionRow(
                        if (endpoint == url) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                        name, subtitle = url, onClick = { Prefs.hfEndpoint.set(url) }, trailing = {},
                    )
                }
            }
            row {
                SettingTextRow(
                    Icons.Rounded.Dns, tr("hf_endpoint"), DEFAULT_HF_ENDPOINT, endpoint,
                    onChanged = { Prefs.hfEndpoint.set(it.trim().ifEmpty { DEFAULT_HF_ENDPOINT }) },
                )
            }
        }
    }
}
