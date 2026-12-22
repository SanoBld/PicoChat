package com.picochat.app.ui.screens.about

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.picochat.app.core.L
import com.picochat.app.core.tx
import com.picochat.app.domain.ChatService
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.AppMark
import com.picochat.app.ui.components.BrandIcon
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3PressRow
import com.picochat.app.ui.components.m3GroupShape
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.screens.settings.SettingExpandable
import com.picochat.app.ui.screens.settings.SettingTile
import com.picochat.app.ui.screens.settings.SettingsPageFrame
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.MaterialShapes
import com.picochat.app.ui.theme.rememberLoop
import com.picochat.app.ui.theme.toShape
import com.picochat.app.util.AppInfo
import com.picochat.app.util.Disk
import com.picochat.app.util.nativeInfo
import kotlinx.coroutines.flow.map

/** One line of a link list. [asset] is a brand logo name, [icon] is its fallback. */
@Composable
private fun LinkRow(icon: ImageVector, title: String, url: String, subtitle: String? = null, asset: String? = null) {
    val scheme = MaterialTheme.colorScheme
    SettingTile(
        title = title,
        subtitle = subtitle,
        icon = if (asset == null) icon else null,
        leading = if (asset == null) null else ({
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                BrandIcon(asset, icon, size = 24.dp, color = scheme.primary)
            }
        }),
        trailing = {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        },
        onClick = { M3Overlay.openUrl(url) },
    )
}

/** A group of rows. More than four rows are folded behind a toggle. */
@Composable
private fun FoldSection(label: String, items: List<@Composable () -> Unit>) {
    var open by remember { mutableStateOf(false) }
    if (items.size <= 4) {
        SettingsSection(label) { items.forEach { row(it) } }
        return
    }
    Column(Modifier.animateContentSize()) {
        SettingsSection(label) {
            row {
                SettingTile(
                    title = if (open) tx("fold_hide") else tx("fold_show", mapOf("n" to items.size.toString())),
                    leading = {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.UnfoldMore, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    onClick = { open = !open },
                )
            }
            if (open) items.forEach { row(it) }
        }
    }
}

/** App info, links, credits and licences. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutPage(nav: NavController) {
    val scheme = MaterialTheme.colorScheme
    SettingsPageFrame(nav, tr("set_about")) {
        AboutHero()

        SettingsSection(tr("about_info")) {
            row {
                SettingTile(
                    title = tr("about_engine"),
                    subtitle = if (ChatService.isDemo()) tr("about_engine_demo") else ChatService.engineName(),
                    icon = Icons.Rounded.Memory,
                )
            }
            row {
                val info = remember { nativeInfo() }
                SettingTile(title = "llama.cpp", subtitle = info.take(140), icon = Icons.Rounded.Speed)
            }
            row {
                val dir = remember { Disk.dir("models") }
                SettingTile(
                    title = tr("about_models_dir"),
                    subtitle = dir,
                    icon = Icons.Rounded.Folder,
                    onClick = { M3Overlay.copy(dir, tr("copied")) },
                )
            }
        }

        FoldSection(
            tr("about_links"),
            items = listOf(
                { LinkRow(Icons.Rounded.Code, "GitHub", AppInfo.REPO_URL, asset = "github") },
                { LinkRow(Icons.Rounded.Memory, "Hugging Face", AppInfo.HF_URL, asset = "huggingface") },
                { LinkRow(Icons.Rounded.Speed, "llama.cpp", AppInfo.LLAMA_URL) },
            ),
        )

        // The style of the app comes from there, and their licence asks to say so
        FoldSection(tx("ui_sources"), items = OpenSourceCode.map { lib -> { LinkRow(Icons.Rounded.Palette, lib.name, lib.url, lib.license) } })

        SettingsSection(L.aboutOpenSourceLibs) {
            row {
                SettingExpandable(icon = Icons.Rounded.Inventory2, title = L.aboutOpenSourceLibsSub) {
                    LibraryChips(OpenSourceLibs)
                }
            }
            row {
                SettingExpandable(icon = Icons.Rounded.FontDownload, title = tx("txt_font")) {
                    LibraryChips(OpenSourceFonts)
                }
            }
        }

        SettingsSection(L.aboutLicenseSection) {
            row {
                Text(
                    L.aboutLicenseText,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            row { LinkRow(Icons.Rounded.Gavel, L.aboutLicenseLink, AppInfo.REPO_URL + "/blob/main/LICENSE", "GNU GPL v3") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryChips(libs: List<OpenSourceLib>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (lib in libs) {
            AssistChip(
                onClick = { M3Overlay.openUrl(lib.url) },
                label = { Text("${lib.name} · ${lib.license}") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(14.dp)) },
            )
        }
    }
}

/**
 * The top of About, like Metrolist's: the app mark on a slowly turning Material shape, the name, the version
 * in a pill, and the main links as one connected button group that widens on press.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AboutHero() {
    val scheme = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val turn = rememberLoop(24_000)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(scheme.primaryContainer)
            .padding(top = 28.dp, bottom = 20.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { rotationZ = if (reduced) 0f else turn.value * 360f }
                    .clip(remember { MaterialShapes.Cookie12.toShape() })
                    .background(scheme.primary.copy(alpha = 0.22f)),
            )
            AppMark(76.dp)
        }
        Spacer(Modifier.height(14.dp))
        Text("PicoChat", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = scheme.onPrimaryContainer)
        Spacer(Modifier.height(8.dp))
        Text(
            AppInfo.VERSION,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = scheme.onPrimary,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(scheme.primary).padding(horizontal = 14.dp, vertical = 5.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            tr("app_tagline"), style = MaterialTheme.typography.bodyMedium,
            color = scheme.onPrimaryContainer.copy(alpha = 0.85f), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text("© 2026 Sano Bld · GPL-3.0", style = MaterialTheme.typography.labelSmall, color = scheme.onPrimaryContainer.copy(alpha = 0.65f))
        Spacer(Modifier.height(18.dp))
        val links = listOf(
            Triple("github", "GitHub", AppInfo.REPO_URL),
            Triple("huggingface", "Hugging Face", AppInfo.HF_URL),
            Triple("", "llama.cpp", AppInfo.LLAMA_URL),
        )
        M3PressRow(Modifier.fillMaxWidth(), spacing = 3.dp, expandedRatio = 0.2f) {
            links.forEachIndexed { i, (asset, label, url) ->
                FilledTonalButton(
                    onClick = { M3Overlay.openUrl(url) },
                    modifier = Modifier.weight(1f).height(64.dp),
                    shape = m3GroupShape(i, links.size),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.surfaceContainerLowest, contentColor = scheme.primary),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BrandIcon(asset, Icons.Rounded.Speed, size = 22.dp, color = scheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, color = scheme.onSurface)
                    }
                }
            }
        }
    }
}
