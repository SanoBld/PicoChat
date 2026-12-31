// Ported from LastStats: ui/screens/settings/UpdatesPage.kt, with the installation on the page itself
package com.picochat.app.ui.screens.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.update.Releases
import com.picochat.app.data.update.UpdateInfo
import com.picochat.app.domain.UpdateCheck
import com.picochat.app.domain.UpdateStep
import com.picochat.app.domain.Updates
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.AppMark
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.components.MarkdownParser
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.theme.M3PopIn
import com.picochat.app.ui.theme.rememberLoop
import com.picochat.app.util.AppInfo
import com.picochat.app.util.platformName
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

/** "5 mars 2026" from epoch milliseconds. */
internal fun releaseDate(ms: Long): String {
    val d = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.currentSystemDefault()).date
    return SettingsLogic.longDate(d.year, d.month.number, d.day, listOf("") + tr("upd_months").split('|'))
}

/** The installed version, the new one when there is one, and how to look for it. */
@Composable
fun UpdatesPage(nav: NavController) {
    val check by Updates.check.collectAsState()
    val available by Updates.available.collectAsState()
    val visible by AppVisibility.visible.collectAsState()

    LaunchedEffect(Unit) {
        if (Prefs.autoUpdateCheck.value && check in setOf(UpdateCheck.Never, UpdateCheck.Failed)) Updates.checkNow()
    }
    LaunchedEffect(visible) { if (visible) Updates.permissionMayHaveChanged() }

    SettingsPageFrame(nav, tr("upd_title")) {
        VersionCard(check)
        available?.let { NewVersionCard(it) }
        SettingsSection("") {
            row {
                SettingSwitchRow(
                    icon = Icons.Rounded.NotificationsNone,
                    title = tr("upd_auto"),
                    subtitle = tr("upd_auto_sub"),
                    value = Prefs.autoUpdateCheck.value,
                    onChanged = {
                        Prefs.autoUpdateCheck.set(it)
                        if (it) Updates.checkNow()
                    },
                )
            }
            if (platformName != "ios") row { AutoInstallRow() }
            row {
                SettingSwitchRow(
                    icon = Icons.Rounded.Science,
                    title = tr("upd_betas"),
                    subtitle = tr("upd_betas_sub"),
                    value = Prefs.betaUpdates.value,
                    onChanged = {
                        Prefs.betaUpdates.set(it)
                        Updates.checkNow()
                    },
                )
            }
            row {
                SettingTile(
                    title = tr("upd_history"),
                    subtitle = tr("upd_history_sub"),
                    icon = Icons.Rounded.History,
                    trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { nav.push("settings_update_history") { UpdateHistoryPage(it) } },
                )
            }
        }
    }
}

/** Also offered by the sheet that proposes an update. */
@Composable
internal fun AutoInstallRow() = SettingSwitchRow(
    icon = Icons.Rounded.Autorenew,
    title = tr("upd_autoinstall"),
    subtitle = tr(if (platformName == "android") "upd_autoinstall_android" else "upd_autoinstall_sub"),
    value = Prefs.autoInstallUpdates.value && Prefs.autoUpdateCheck.value,
    onChanged = {
        Prefs.autoInstallUpdates.set(it)
        if (it) {
            Prefs.autoUpdateCheck.set(true)
            Prefs.updateTried.set("")
            val info = Updates.available.value
            if (info != null) Updates.install(info) else Updates.checkNow()
        }
    },
)

/** The installed version and where the check stands: never "up to date" without a check. */
@Composable
private fun VersionCard(check: UpdateCheck) {
    val s = MaterialTheme.colorScheme
    val last = Prefs.lastUpdateCheck.value
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(s.primaryContainer).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppMark(56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("PicoChat", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = s.onPrimaryContainer)
                Text(
                    if (Releases.isDevBuild) tr("upd_dev") else "v${AppInfo.VERSION}",
                    style = MaterialTheme.typography.labelLarge, color = s.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        val (icon, line) = when (check) {
            UpdateCheck.Never -> Icons.Rounded.Info to tr("upd_never")
            UpdateCheck.Running -> Icons.Rounded.Refresh to tr("upd_checking")
            UpdateCheck.Failed -> Icons.Rounded.ErrorOutline to tr("upd_failed")
            UpdateCheck.NothingPublished -> Icons.Rounded.Schedule to tr("upd_none")
            UpdateCheck.UpToDate -> Icons.Rounded.CheckCircle to tr("upd_current")
            UpdateCheck.Available -> Icons.Rounded.SystemUpdate to tr("upd_available", mapOf("v" to Updates.available.value?.version.orEmpty()))
        }
        val detail = when {
            check == UpdateCheck.NothingPublished -> tr("upd_none_sub")
            last > 0 -> tr("upd_last", mapOf("d" to releaseDate(last)))
            else -> null
        }
        val tint = if (check == UpdateCheck.Failed) s.error else s.onPrimaryContainer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(line, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = tint)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = s.onPrimaryContainer.copy(alpha = 0.75f))
            }
        }
        Spacer(Modifier.height(16.dp))
        M3LabelButton(
            tr("upd_check"), onClick = Updates::checkNow, expand = true, loading = check == UpdateCheck.Running,
            // With a new version on the page, updating is the main button
            kind = if (check == UpdateCheck.Available) M3ButtonKind.Outlined else M3ButtonKind.Filled, height = 48.dp,
        )
    }
}

/** The new version: what it brings and one button to install it. */
@Composable
internal fun NewVersionCard(info: UpdateInfo) {
    val s = MaterialTheme.colorScheme
    var whole by remember(info.version) { mutableStateOf(false) }
    M3PopIn(key = info.version) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(s.tertiaryContainer).padding(20.dp).animateContentSize(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val spin = rememberLoop(12000)
                M3CookieBadge(color = s.tertiary, size = 48.dp, modifier = Modifier.graphicsLayer { rotationZ = spin.value * 360f }) {
                    Icon(Icons.Rounded.SystemUpdate, null, tint = s.onTertiary, modifier = Modifier.graphicsLayer { rotationZ = -spin.value * 360f })
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "PicoChat ${info.version}", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = s.onTertiaryContainer,
                    )
                    info.publishedAt?.let {
                        Text(
                            tr("upd_published", mapOf("d" to releaseDate(it))),
                            style = MaterialTheme.typography.bodySmall, color = s.onTertiaryContainer.copy(alpha = 0.75f),
                        )
                    }
                }
                if (info.isBeta) ReleaseTag(tr("upd_beta"), s.onTertiaryContainer)
            }
            if (info.notes.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                val short = remember(info.notes) { MarkdownParser.preview(info.notes, 280) }
                MarkdownLite(
                    text = if (whole) info.notes else short,
                    style = MaterialTheme.typography.bodyMedium.copy(color = s.onTertiaryContainer),
                    linkColor = s.onTertiaryContainer,
                )
                if (!whole && short.length < info.notes.length) {
                    M3LabelButton(tr("see_more"), onClick = { whole = true }, kind = M3ButtonKind.Text, height = 40.dp)
                }
            }
            Spacer(Modifier.height(16.dp))
            InstallArea(info)
        }
    }
}

/** The buttons under a version that can be installed, and how far the installation is. */
@Composable
private fun InstallArea(info: UpdateInfo) {
    val step by Updates.step.collectAsState()
    val file = info.file
    if (file == null || !file.installer) {
        // Nothing the app can install by itself here (iPhone, portable version)
        M3LabelButton(
            tr(if (file == null) "upd_page" else "upd_download"), expand = true, height = 48.dp,
            icon = if (file == null) Icons.Rounded.OpenInNew else Icons.Rounded.Download,
            onClick = { M3Overlay.openUrl(file?.url ?: info.pageUrl) },
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (val now = step) {
            UpdateStep.Idle -> M3LabelButton(
                tr("upd_update"), onClick = { Updates.install(info) }, icon = Icons.Rounded.Download, expand = true, height = 48.dp,
            )
            UpdateStep.NeedsPermission -> {
                StepText(tr("upd_perm"))
                M3LabelButton(tr("upd_allow"), onClick = Updates::askPermission, expand = true, height = 48.dp)
            }
            is UpdateStep.Downloading -> {
                val percent = now.progress?.let { (it * 100).roundToInt() }
                StepText(if (percent == null) tr("upd_loading") else tr("upd_loading_p", mapOf("p" to "$percent")))
                M3WavyProgress(now.progress, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiary)
                M3LabelButton(
                    tr("cancel"), onClick = Updates::cancel, icon = Icons.Rounded.Close, kind = M3ButtonKind.Text, expand = true, height = 40.dp,
                )
            }
            is UpdateStep.Ready -> {
                StepText(tr("upd_ready"))
                M3LabelButton(
                    tr("upd_install"), onClick = { Updates.installNow(now.path) },
                    icon = Icons.Rounded.InstallMobile, expand = true, height = 48.dp,
                )
            }
            UpdateStep.Installing -> StepText(tr("upd_installing"))
            UpdateStep.Failed -> {
                StepText(tr("upd_install_failed"))
                M3LabelButton(tr("retry"), onClick = { Updates.install(info) }, icon = Icons.Rounded.Refresh, expand = true, height = 48.dp)
                M3LabelButton(
                    tr("upd_browser"), onClick = { M3Overlay.openUrl(info.pageUrl) },
                    icon = Icons.Rounded.OpenInNew, kind = M3ButtonKind.Text, expand = true, height = 40.dp,
                )
            }
        }
    }
}

@Composable
private fun StepText(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onTertiaryContainer)
