package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TravelExplore
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.sync.SyncService
import com.picochat.app.domain.Updates
import com.picochat.app.util.platformName
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.core.L
import com.picochat.app.core.LocaleManager
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.PlatformCaps
import com.picochat.app.core.StringTable
import com.picochat.app.core.rememberHaptics
import com.picochat.app.core.supportedLocaleFor
import com.picochat.app.core.tx
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3SearchField
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.about.AboutPage
import com.picochat.app.ui.theme.accentFromString
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.util.AppInfo

/** True on a phone or tablet app. */
val isMobileApp: Boolean get() = PlatformCaps.name == "android" || PlatformCaps.name == "ios"

/** Opens one settings page above the tabs. */
object SettingsPages {
    /** The way to a page, in words: "Settings › Appearance › Interface". */
    fun path(id: String, tab: String? = null): String =
        listOfNotNull(tr("nav_settings"), buildCards().firstOrNull { it.id == id }?.title?.invoke(), tab?.let { tr("stab_$it") }).joinToString(" › ")

    /** [tab]: the sub-tab to show, for the pages of [SettingsTabs]. */
    fun open(nav: NavController, id: String, tab: String? = null) {
        // Kept with the page: coming back to it finds the same tab
        val shown = if (id in SettingsTabs.pages) SettingsTabs.start(id, tab) else null
        when (id) {
            "appearance" -> nav.push("settings_appearance") { AppearancePage(it, shown!!) }
            "startup" -> nav.push("settings_startup") { StartupPage(it) }
            "language" -> nav.push("settings_language") { LanguagePage(it) }
            "chat" -> nav.push("settings_chat") { ChatSettingsPage(it, shown!!) }
            "memory" -> nav.push("settings_memory") { MemoryPage(it) }
            "assistant" -> nav.push("settings_assistant") { AssistantPage(it, shown!!) }
            "context" -> nav.push("settings_context") { ContextPage(it) }
            "access" -> nav.push("settings_access") { AccessSettingsPage(it) }
            "notifications" -> nav.push("settings_notifications") { NotificationsSettingsPage(it) }
            "background" -> nav.push("settings_background") { BackgroundPage(it) }
            "cloud" -> nav.push("settings_cloud") { CloudPage(it, shown!!) }
            "sync" -> nav.push("settings_sync") { SyncPage(it, shown!!) }
            "backup" -> nav.push("settings_backup") { BackupPage(it) }
            "hf" -> nav.push("settings_hf") { HfPage(it) }
            "battery" -> nav.push("settings_battery") { BatterySaverPage(it, shown!!) }
            "storage" -> nav.push("settings_storage") { StoragePage(it, shown!!) }
            "privacy" -> nav.push("settings_privacy") { PrivacyPage(it) }
            "updates" -> nav.push("settings_updates") { UpdatesPage(it) }
            "about" -> nav.push("settings_about") { AboutPage(it) }
        }
    }
}

private class QuickToggle(
    val keywords: List<String>,
    val icon: ImageVector,
    val titleKey: String,
    val subKey: String,
    val pref: com.picochat.app.data.store.BoolPref,
    val available: Boolean = true,
)

private class QuickLink(
    val keywords: List<String>,
    val icon: ImageVector,
    val titleKey: String,
    val page: String,
    val tab: String? = null,
)

private class CardData(
    val id: String,
    val icon: ImageVector,
    val title: () -> String,
    val subtitle: () -> String,
    val keywords: List<String>,
    val group: SettingsGroup,
    /** Something new waits on that page. */
    val badge: () -> Boolean = { false },
)

/** Sections of the settings home, in order, as Metrolist's root groups. */
private enum class SettingsGroup(val title: () -> String) {
    Assistant({ tr("set_my_ai") }),
    Phone({ tr(if (isMobileApp) "set_phone" else "set_system") }),
    Interface({ tx("set_grp_interface") }),
    Data({ tx("set_grp_data") }),
    About({ tx("set_grp_about") }),
}

private fun quickToggles(): List<QuickToggle> = listOf(
    QuickToggle(SettingsKeywords.toggleOled, Icons.Rounded.Contrast, "qs_t1_t", "qs_t1_s", Prefs.pureBlack),
    QuickToggle(SettingsKeywords.toggleEco, Icons.Rounded.BatterySaver, "qs_t2_t", "qs_t2_s", Prefs.ecoMode, available = isMobileApp),
    QuickToggle(SettingsKeywords.toggleHaptic, Icons.Rounded.Vibration, "qs_t4_t", "qs_t4_s", Prefs.hapticFeedback, available = isMobileApp),
)

private fun quickLinks(): List<QuickLink> = listOf(
    QuickLink(SettingsKeywords.linkAccent, Icons.Rounded.Palette, "qs_l1_t", "appearance", "colors"),
    QuickLink(SettingsKeywords.linkTheme, Icons.Rounded.DarkMode, "qs_l2_t", "appearance", "colors"),
    QuickLink(SettingsKeywords.linkFont, Icons.Rounded.FontDownload, "qs_l8_t", "appearance", "text"),
    QuickLink(SettingsKeywords.linkLanguage, Icons.Rounded.Language, "qs_l3_t", "language"),
)

private fun buildCards(): List<CardData> = buildList {
    add(CardData("cloud", Icons.Rounded.Cloud, { tr("cloud_title") }, { cloudSummary() }, SettingsKeywords.cloud, SettingsGroup.Assistant))
    add(CardData("chat", Icons.Rounded.ChatBubble, { tr("set_chat") }, { tr("set_chat_sub") }, SettingsKeywords.chat, SettingsGroup.Assistant))
    add(CardData("memory", Icons.Rounded.Psychology, { tr("memory_title") }, { tr("memory_sub") }, SettingsKeywords.memory, SettingsGroup.Assistant))
    add(CardData("context", Icons.Rounded.TravelExplore, { tr("set_context") }, { tr("set_context_sub") }, SettingsKeywords.context, SettingsGroup.Assistant))
    add(CardData("hf", Icons.Rounded.CloudDownload, { tr("set_hf") }, { tr("set_hf_sub") }, SettingsKeywords.hf, SettingsGroup.Assistant))
    if (platformName == "android") {
        add(CardData("assistant", Icons.Rounded.Assistant, { tr("set_assistant") }, { tr("set_assistant_sub") }, SettingsKeywords.assistant, SettingsGroup.Phone))
        add(CardData("access", Icons.Rounded.PhonelinkLock, { tr("acc_title") }, { tr("acc_sub") }, SettingsKeywords.access, SettingsGroup.Phone))
    }
    add(CardData("notifications", Icons.Rounded.Notifications, { tr("n_title") }, { tr("n_sub") }, SettingsKeywords.notifications, SettingsGroup.Phone))
    add(CardData("background", Icons.Rounded.Layers, { tr("bg_title") }, { tr("bg_sub") }, SettingsKeywords.background, SettingsGroup.Phone))
    add(CardData("appearance", Icons.Rounded.Palette, { L.settingsAppearance }, { L.settingsCardAppearanceSub }, SettingsKeywords.appearance, SettingsGroup.Interface))
    add(CardData("startup", Icons.Rounded.RocketLaunch, { L.settingsStartupPage }, { tx("ui_choose_the_tab_display") }, SettingsKeywords.startup, SettingsGroup.Interface))
    add(CardData("language", Icons.Rounded.Translate, { L.settingsLanguage }, { supportedLocaleFor(LocaleManager.code.value).nativeName }, SettingsKeywords.language, SettingsGroup.Interface))
    add(CardData("battery", Icons.Rounded.BatterySaver, { tx("ui_battery_saver") }, { tx("ui_save_battery_fewer_eff") }, SettingsKeywords.battery, SettingsGroup.Interface))
    add(CardData("sync", Icons.Rounded.Sync, { tr("sync_title") }, { syncSummary() }, SettingsKeywords.sync, SettingsGroup.Data))
    add(CardData("backup", Icons.Rounded.SettingsBackupRestore, { tr("bk_title") }, { tr("bk_sub") }, SettingsKeywords.backup, SettingsGroup.Data))
    add(CardData("storage", Icons.Rounded.Storage, { tr("set_storage") }, { tr("set_storage_sub") }, SettingsKeywords.storage, SettingsGroup.Data))
    add(CardData("privacy", Icons.Rounded.Lock, { tr("set_privacy") }, { tr("set_privacy_sub") }, SettingsKeywords.privacy, SettingsGroup.Data))
    add(CardData("updates", Icons.Rounded.SystemUpdate, { tr("upd_title") }, { updatesSummary() }, SettingsKeywords.updates, SettingsGroup.About, badge = { Updates.available.value != null }))
    add(CardData("about", Icons.Rounded.Info, { tr("set_about") }, { tr("set_about_sub") }, SettingsKeywords.about, SettingsGroup.About))
}

private fun cloudSummary(): String =
    if (Prefs.cloudEnabled.value) tr("set_cloud_on", mapOf("n" to "${CloudStore.accounts.value.size}")) else tr("set_off")

private fun updatesSummary(): String =
    Updates.available.value?.let { tr("upd_available", mapOf("v" to it.version)) } ?: tr("upd_sub")

private fun syncSummary(): String = when {
    !SyncService.configured -> tr("sync_sub")
    SyncService.connectedCount > 0 -> tr("sync_status_on", mapOf("n" to "${SyncService.connectedCount}"))
    !SyncService.config.value.open -> tr("sync_status_closed")
    else -> tr("sync_status_wait")
}

/** The settings tab. */
@Composable
fun SettingsPage(onBack: (() -> Unit)? = null) {
    val nav = currentNav()
    val settings = AppContainer.instance.settings
    val scheme = MaterialTheme.colorScheme
    val haptic = rememberHaptics()
    val localeCode by LocaleManager.code.collectFlowAsState()
    val accent by settings.collectAsState(Prefs.accent)
    val theme by settings.collectAsState(Prefs.themeMode)
    val font by settings.collectAsState(Prefs.appFont)
    // A version found while this page is open shows at once
    val update by Updates.available.collectFlowAsState()
    var query by remember { mutableStateOf("") }

    val cards = remember(localeCode) { buildCards() }
    val q = query.trim().lowercase()
    val filtered = if (q.isEmpty()) cards else cards.filter { c ->
        SettingsLogic.matches(q, listOf(c.title(), c.subtitle()) + c.keywords)
    }
    // Every text of every settings page (index built at compile time), so a new setting is found too
    // Pages this device doesn't have (battery saver on a computer) are left out
    val deep = remember(q, localeCode) { deepSearch(q).filter { h -> cards.any { it.id == h.route } } }

    // Metrolist's settings home: a large collapsing title, the search field, then the pages in titled
    // groups of connected rows (plain icon, title, summary, chevron). Wide screens keep one centred column.
    // The app's own settings title (back button + bold title in the accent colour), as before
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        val pad = PaddingValues(0.dp)
        val groups = filtered.groupBy { it.group }
        // The field stays out of the list: a focused text field inside a lazy list whose items change
        // under it as you type is fragile on Android (keyboard + bring-into-view), and it stays in reach
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding() + 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.settingsColumn().padding(top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                com.picochat.app.ui.components.M3BackButton(onBack)
                Spacer(Modifier.width(12.dp))
            }
            Text(L.settingsTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = scheme.primary)
        }
        // Room under the field, then the list fades in under it instead of being cut flat against it
        Box(Modifier.settingsColumn().padding(bottom = 6.dp)) {
            M3SearchField(
                hint = tx("ui_search_settings"),
                onChanged = { query = it },
                padding = PaddingValues(0.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f)
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val fade = 20.dp.toPx()
                    drawRect(
                        androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = fade),
                        size = androidx.compose.ui.geometry.Size(size.width, fade),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                },
            contentPadding = PaddingValues(
                top = 12.dp,
                bottom = 24.dp + com.picochat.app.ui.navigation.LocalBottomBarSpace.current + pad.calculateBottomPadding(),
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "search") {
                Column(Modifier.settingsColumn()) {
                    if (q.isNotEmpty()) {
                        QuickResults(
                            q = q,
                            accent = accent,
                            theme = theme,
                            font = font,
                            locale = localeCode,
                            onOpen = { page, tab -> haptic(M3Haptic.Light); SettingsPages.open(nav, page, tab) },
                        )
                    }
                    if (deep.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        DeepResults(deep, cards) { page, tab -> haptic(M3Haptic.Light); SettingsPages.open(nav, page, tab) }
                    }
                }
            }
            if (filtered.isEmpty() && deep.isEmpty()) {
                item(key = "none") {
                    Text(
                        tx("ui_no_settings_found"),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            for (g in SettingsGroup.entries) {
                val rows = groups[g].orEmpty()
                if (rows.isEmpty()) continue
                item(key = "group_${g.name}") {
                    key(update?.version) {
                    SettingsRootGroup(g.title()) {
                        rows.forEachIndexed { i, c ->
                            SettingsNavigationRow(c, first = i == 0, last = i == rows.lastIndex) {
                                haptic(M3Haptic.Light); SettingsPages.open(nav, c.id)
                            }
                        }
                    }
                    }
                }
            }
            item(key = "foot") {
                Column(Modifier.settingsColumn(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "PicoChat ${AppInfo.VERSION}",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        }
    }
}

/** Readable width on big screens, 16 dp from the edges on phones (Metrolist's settings padding). */
private fun Modifier.settingsColumn(): Modifier = this.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp)

/** A titled group of the settings home. From Metrolist's SettingsRootGroup. */
@Composable
private fun SettingsRootGroup(title: String, rows: @Composable () -> Unit) {
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 12.dp)
                .semantics { heading() },
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { rows() }
    }
}

@Composable
private fun QuickResults(
    q: String,
    accent: String,
    theme: String,
    font: String,
    locale: String,
    onOpen: (String, String?) -> Unit,
) {
    val settings = AppContainer.instance.settings
    val scheme = MaterialTheme.colorScheme
    val haptic = rememberHaptics()
    var shown = 0
    for (t in quickToggles().filter { it.available }) {
        if (!SettingsLogic.matches(q, listOf(tx(t.titleKey), tx(t.subKey)) + t.keywords)) continue
        key(t.titleKey) {
            val value by settings.collectAsState(t.pref)
            QuickToggleTile(t.icon, tx(t.titleKey), tx(t.subKey), value) { v ->
                haptic(M3Haptic.Selection)
                settings.put(t.pref, v)
            }
        }
        shown++
    }
    if (shown > 0) Spacer(Modifier.height(8.dp))
    var links = 0
    for (l in quickLinks()) {
        if (!SettingsLogic.matches(q, listOf(tx(l.titleKey)) + l.keywords)) continue
        QuickLinkTile(l.icon, tx(l.titleKey), onClick = { onOpen(l.page, l.tab) }) {
            when (l.titleKey) {
                "qs_l1_t" -> Box(Modifier.size(22.dp).clip(CircleShape).background(accentFromString(accent)).border(1.dp, scheme.outlineVariant, CircleShape))
                "qs_l2_t" -> Text(
                    when (SettingsLogic.themeKey(theme)) {
                        "dark" -> tx("ui_dark")
                        "light" -> tx("ui_light")
                        else -> tx("ui_system")
                    },
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                )
                "qs_l8_t" -> Text(
                    if (font.isEmpty()) tx("txt_font_def") else font,
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                )
                "qs_l3_t" -> Text(locale.uppercase(), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                else -> Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant)
            }
        }
        links++
    }
    if (links > 0) Spacer(Modifier.height(8.dp))
}

@Composable
private fun QuickLinkTile(icon: ImageVector, title: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHighest)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
    ) {
        SettingTile(title = title, leading = {
            Icon(icon, null, tint = scheme.primary)
        }, trailing = trailing, onClick = onClick)
    }
}

@Composable
private fun QuickToggleTile(icon: ImageVector, title: String, subtitle: String, value: Boolean, onChanged: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHighest)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
    ) {
        SettingSwitchRow(icon = icon, title = title, subtitle = subtitle, value = value, onChanged = onChanged)
    }
}

/**
 * One page of the settings home: Metrolist's SettingsNavigationRow (plain icon, title, summary, chevron),
 * a row of a connected group whose corners round fully while pressed. Adapted from Metrolist (C) 2026 Metrolist Project, GPL-3.0.
 */
@Composable
private fun SettingsNavigationRow(data: CardData, first: Boolean, last: Boolean, onClick: () -> Unit) {
    NavigationRowFrame(first, last, onClick) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Icon(data.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(data.title(), style = MaterialTheme.typography.bodyLarge)
            Text(data.subtitle(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        if (data.badge()) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            Spacer(Modifier.width(8.dp))
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NavigationRowFrame(
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    minHeight: androidx.compose.ui.unit.Dp = 72.dp,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = com.picochat.app.ui.components.segmentedGroupShape(first, last, pressed)
    val container by androidx.compose.animation.animateColorAsState(
        if (pressed) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        label = "settingsRootRow",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(container)
            .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** One hit of the full search: the page it is on and the text found there. */
private class DeepHit(val route: String, val tab: String?, val text: String)

private fun deepSearch(q: String): List<DeepHit> {
    if (q.length < 2) return emptyList()
    val out = ArrayList<DeepHit>()
    val seen = HashSet<String>()
    // The entries with a tab first: a text shown twice on a page then opens on its tab
    for ((where, keys) in settingsSearchIndex.sortedByDescending { '#' in it.first }) {
        val route = where.substringBefore('#')
        val tab = where.substringAfter('#', "").ifEmpty { null }
        for (k in keys.split(' ')) {
            // "tr:" marks a text of l10n/Strings, the others are in the table shared with LastStats
            val raw = if (k.startsWith("tr:")) tr(k.removePrefix("tr:")) else StringTable.getOrNull(k) ?: continue
            val text = SettingsLogic.cleanLabel(raw)
            if (text.length < 3 || !SettingsLogic.matchesText(q, text)) continue
            if (seen.add(route + "|" + text.lowercase())) out.add(DeepHit(route, tab, text))
        }
    }
    // Short texts first: they are titles of settings, long ones are explanations
    return out.sortedBy { it.text.length }.take(20)
}

/** Settings found inside the pages, grouped under the name of their page. */
@Composable
private fun DeepResults(hits: List<DeepHit>, cards: List<CardData>, onOpen: (String, String?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainer),
    ) {
        for ((route, group) in hits.groupBy { it.route }) {
            val card = cards.firstOrNull { it.id == route } ?: continue
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(card.icon, null, tint = scheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(card.title(), style = MaterialTheme.typography.labelLarge, color = scheme.primary, fontWeight = FontWeight.Bold)
            }
            for (h in group.take(5)) {
                Row(
                    Modifier.fillMaxWidth().m3Clickable(onClick = { onOpen(route, h.tab) }).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(h.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        h.tab?.let { Text(tr("stab_$it"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}
