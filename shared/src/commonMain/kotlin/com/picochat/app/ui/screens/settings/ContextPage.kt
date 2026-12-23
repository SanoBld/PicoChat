// Web search, voice engine and what the AI may know about the device.
// Ported from Flutter: lib/screens/settings/context_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.EditLocationAlt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.LocationService
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.launch

private val engines = listOf("duckduckgo" to "DuckDuckGo", "bing" to "Bing", "google" to "Google", "mojeek" to "Mojeek")

@Composable
fun ContextPage(nav: NavController) {
    val scope = rememberCoroutineScope()
    val voice = rememberVoiceModels()
    val place by LocationService.state.collectAsState()
    val busy = place.busy
    val label = place.label
    val located = Prefs.locationEnabled.value

    SettingsPageFrame(nav, tr("set_context")) {
        SettingsSection(tr("ctx_web")) {
            row {
                SettingChoiceRow(
                    Icons.Rounded.Search, tr("engine_title"),
                    options = engines.map { (id, name) -> ChoiceOption(id, name, logo = id) },
                    value = Prefs.searchEngine.value,
                    onChanged = { Prefs.searchEngine.set(it) },
                    description = tr("engine_sub"),
                )
            }
            row {
                SettingSwitchRow(
                    Icons.Rounded.TravelExplore, tr("ctx_web_auto"), Prefs.webAuto.value, { Prefs.webAuto.set(it) },
                    subtitle = tr("ctx_web_auto_sub"),
                )
            }
        }
        SettingsSection(tr("voice_section")) {
            row {
                SettingSwitchRow(
                    Icons.Rounded.GraphicEq, tr("voice_engine"), Prefs.voiceEngine.value == "whisper",
                    { Prefs.voiceEngine.set(if (it) "whisper" else "system") },
                    subtitle = tr("voice_engine_sub"),
                )
            }
            voiceModelsRows(voice)
        }
        SettingsSection(tr("ctx_auto")) {
            row {
                SettingSwitchRow(
                    Icons.Rounded.Bolt, tr("ctx_auto_cmd"), Prefs.autoCommands.value, { Prefs.autoCommands.set(it) },
                    subtitle = tr("ctx_auto_cmd_sub"),
                )
            }
        }
        SettingsSection(tr("ctx_device")) {
            row {
                SettingSwitchRow(
                    Icons.Rounded.LocationOn, tr("ctx_location"), located,
                    { on ->
                        Prefs.locationEnabled.set(on)
                        if (on) scope.launch { LocationService.refresh() } else LocationService.clear()
                    },
                    subtitle = tr("ctx_location_sub"),
                )
            }
            if (located) {
                row {
                    SettingTextRow(
                        Icons.Rounded.EditLocationAlt, tr("ctx_city"), tr("ctx_city_hint"), Prefs.cityManual.value,
                        onChanged = {
                            Prefs.cityManual.set(it.trim())
                            scope.launch { LocationService.refresh() }
                        },
                    )
                }
                row {
                    val place = label
                    SettingActionRow(
                        Icons.Rounded.MyLocation,
                        when {
                            busy -> "…"
                            place == null -> tr("ctx_location_none")
                            else -> tr("ctx_location_now", mapOf("place" to place))
                        },
                        subtitle = tr("ctx_refresh"),
                        onClick = { scope.launch { LocationService.refresh() } },
                    )
                }
            }
            row {
                SettingSwitchRow(
                    Icons.Rounded.Schedule, tr("ctx_time"), Prefs.contextTime.value, { Prefs.contextTime.set(it) },
                    subtitle = tr("ctx_time_sub"),
                )
            }
        }
    }
}
