// Automatic settings: what the app recommends for the AI and the device in use, and the rows that offer it as a choice.
// settings-search: chat
// settings-tab: answers
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.core.M3Haptic
import com.picochat.app.AppContainer
import com.picochat.app.data.store.Pref
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.Effort
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.Recommendation
import com.picochat.app.domain.Tuned
import com.picochat.app.domain.Tuning
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Overlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

private const val AUTO = "auto"

/** The AI in use and its recommended settings. Null for a moment: the file of the AI has to be read. */
@Composable
internal fun rememberRecommended(): State<Recommendation?> {
    val installed by ModelManager.installed.collectAsState()
    val saving by (AppContainer.instanceOrNull?.state?.ecoModeActive ?: MutableStateFlow(false)).collectAsState()
    val inUse = listOf(Prefs.activeModelId.value, Prefs.cloudEnabled.value, Prefs.activeCloud.value, Prefs.effort.value, Prefs.engineKvCompress.value)
    return produceState<Recommendation?>(null, installed, saving, inUse) {
        value = withContext(Dispatchers.Default) { Tuning.recommended() }
    }
}

@Composable
internal fun effortName(effort: Effort): String = tr("power_${effort.id}")

/** "Auto · Medium", or only "Auto" while the value is not known. */
@Composable
private fun autoValue(value: String?): String = if (value.isNullOrEmpty()) tr("auto_short") else tr("auto_value", mapOf("v" to value))

/** The automatic choice of a list. [value]: what the app chooses, shown on the row. */
@Composable
internal fun autoOption(value: String? = null) = ChoiceOption(AUTO, tr("auto_recommended"), Icons.Rounded.AutoAwesome, pill = autoValue(value))

/** Top of the page: what was chosen for this AI, and the way back to it. */
@Composable
internal fun RecommendedSection(best: Recommendation?) {
    val untouched = Prefs.isAllAutomatic
    SettingsSection("") {
        row {
            val model = best?.model
            SettingTile(
                title = if (model == null) tr("rec_title") else tr("rec_title_for", mapOf("model" to model.name)),
                icon = Icons.Rounded.AutoAwesome,
                subtitle = best?.best?.let { summary(it) } ?: tr("rec_wait"),
                trailing = if (untouched) ({ Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) }) else null,
            )
        }
        if (!untouched) {
            row {
                SettingActionRow(Icons.Rounded.RestartAlt, tr("rec_apply"), subtitle = tr("rec_apply_sub"), onClick = {
                    Prefs.resetTuning()
                    M3Overlay.toast(tr("rec_applied"), M3Haptic.Success)
                })
            }
        }
    }
}

/** In words: a beginner does not know what a token is. One is about three quarters of a word. */
@Composable
private fun summary(t: Tuned): String = tr(
    "rec_summary",
    mapOf("effort" to effortName(t.effort).lowercase(), "memory" to "${words(t.contextTokens)}", "answer" to "${words(t.maxTokens)}"),
)

private fun words(tokens: Int): Int = (tokens * 3 / 4).let { if (it >= 10_000) it / 1000 * 1000 else it / 100 * 100 }

@Composable
internal fun EffortRow(best: Tuned?) = SettingChoiceRow(
    Icons.Rounded.Speed, tr("power_title"),
    listOf(autoOption(best?.effort?.takeIf { Prefs.effort.value == AUTO }?.let { effortName(it) })) + Effort.entries.map { ChoiceOption(it.id, effortName(it)) },
    Prefs.effort.value,
    onChanged = { id -> Effort.entries.firstOrNull { it.id == id }?.apply() ?: Effort.automatic() },
    description = tr("power_sub"),
)

/** When the AI may search the web. Saved in two switches that the first versions already had. */
internal enum class WebMode(val label: String) {
    AUTO("auto_recommended"), ALWAYS("web_always"), NEVER("web_never");

    fun apply() {
        Prefs.webSearch.set(this == ALWAYS)
        Prefs.webAuto.set(this != NEVER)
    }

    companion object {
        fun current() = if (Prefs.webSearch.value) ALWAYS else if (Prefs.webAuto.value) AUTO else NEVER
    }
}

// settings-tab: talk
@Composable
internal fun WebModeRow() = SettingChoiceRow(
    Icons.Rounded.Public, tr("web_mode"),
    WebMode.entries.map { if (it == WebMode.AUTO) autoOption().copy(id = it.name) else ChoiceOption(it.name, tr(it.label)) },
    WebMode.current().name,
    onChanged = { WebMode.valueOf(it).apply() },
    description = tr("web_mode_sub"),
)

// settings-tab: answers
/** A list of values with the automatic one first. [best]: what the app recommends. */
@Composable
internal fun <T> AutoChoiceRow(
    icon: ImageVector,
    title: String,
    pref: Pref<T>,
    values: List<T>,
    best: T?,
    description: String,
    label: @Composable (T) -> String = { "$it" },
) = SettingChoiceRow(
    icon, title,
    listOf(autoOption(best?.let { label(it) })) +
        // A value that came from an older version or another device is shown too.
        (if (pref.isAuto || pref.value in values) values else values + pref.value).map { ChoiceOption("$it", label(it)) },
    if (pref.isAuto) AUTO else "${pref.value}",
    onChanged = { id -> if (id == AUTO) pref.resetToDefault() else values.firstOrNull { "$it" == id }?.let(pref::set) },
    description = description,
)

/** A slider that starts at the recommended value, with a way back to it. */
@Composable
internal fun <T : Number> AutoSliderRow(
    icon: ImageVector,
    title: String,
    pref: Pref<T>,
    best: T?,
    range: ClosedFloatingPointRange<Float>,
    divisions: Int,
    description: String,
    toValue: (Float) -> T,
    label: @Composable (T) -> String,
) {
    val recommended = best ?: pref.default
    val value = if (pref.isAuto) recommended else pref.value
    SettingSliderRow(
        icon, title,
        valueLabel = if (pref.isAuto) autoValue(label(value)) else label(value),
        value = value.toFloat(), min = range.start, max = range.endInclusive, divisions = divisions,
        onChanged = { pref.set(toValue(it)) },
        onChangeEnd = {},
        description = description,
        resetLabel = if (pref.isAuto) null else tr("auto_back", mapOf("v" to label(recommended))),
        onReset = { pref.resetToDefault() },
    )
}
