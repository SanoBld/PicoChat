// First launch.
// Ported from Flutter: lib/screens/intro_screen.dart, in the look of LastStats' onboarding
package com.picochat.app.ui.screens.intro

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.picochat.app.AppContainer
import com.picochat.app.core.L
import com.picochat.app.core.LocaleManager
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.PlatformCaps
import com.picochat.app.core.SupportedLocales
import com.picochat.app.core.rememberHaptics
import com.picochat.app.core.tx
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.data.sync.SyncCategory
import com.picochat.app.data.sync.SyncService
import com.picochat.app.domain.DeviceData
import com.picochat.app.domain.LocationService
import com.picochat.app.domain.NotifService
import com.picochat.app.domain.SherpaModels
import com.picochat.app.domain.WebSearch
import com.picochat.app.l10n.tr
import com.picochat.app.platform.PhoneSource
import com.picochat.app.ui.components.ExpressiveSwitch
import com.picochat.app.ui.components.ImportMemorySheet
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LinearProgress
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.PicoFace
import com.picochat.app.ui.navigation.PlatformBackHandler
import com.picochat.app.ui.screens.settings.SettingField
import com.picochat.app.ui.screens.settings.SettingTile
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.ui.screens.settings.SettingsSectionScope
import com.picochat.app.ui.screens.settings.SyncPairPanel
import com.picochat.app.ui.screens.settings.categoryRows
import com.picochat.app.ui.theme.AccentSwatches
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

private enum class IntroStep { Welcome, Features, Privacy, Style, About, Web, Access, Model, Voice, Sync, Ready }

/**
 * First launch: welcome and language, what the app does, privacy, style, about you, Internet, access to the
 * phone, first model, voices, sync, ready. Every download is optional and goes on behind the tour.
 * Choices are saved at once. What the person wrote about themselves is saved when the tour closes, skipped or not.
 */
@Composable
fun IntroScreen(onDone: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val steps = remember {
        IntroStep.entries.filter {
            when (it) {
                IntroStep.Access -> DeviceData.supported // only a phone has contacts, messages and a calendar to share
                IntroStep.Voice -> SherpaModels.supported
                else -> true
            }
        }
    }
    var page by rememberSaveable { mutableStateOf(0) }
    var name by rememberSaveable { mutableStateOf(Prefs.userName.value) }
    var work by rememberSaveable { mutableStateOf("") }
    var likes by rememberSaveable { mutableStateOf("") }
    var instructions by rememberSaveable { mutableStateOf("") }
    var welcoming by remember { mutableStateOf(false) }

    fun finish() {
        saveAbout(name, work, likes, instructions)
        if (reduced) onDone() else welcoming = true
    }

    PlatformBackHandler(enabled = page > 0 && !welcoming) { page -= 1 }

    if (welcoming) {
        WelcomeSplash(onDone)
        return
    }

    Box(
        Modifier.fillMaxSize().background(scheme.surface).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            M3LinearProgress(
                value = (page + 1).toFloat() / steps.size,
                minHeight = 6.dp,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp),
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${page + 1}/${steps.size}", color = scheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) { DownloadsPill() }
                if (page < steps.lastIndex) {
                    M3LabelButton(label = tr("intro_skip"), onClick = { finish() }, kind = M3ButtonKind.Text, height = 40.dp)
                }
            }

            AnimatedContent(
                targetState = page,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    if (reduced) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 8 * dir } + fadeIn(tween(260, delayMillis = 60))) togetherWith
                            (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 8 * dir } + fadeOut(tween(140)))
                    }
                },
                label = "onboardingPage",
            ) { index ->
                when (steps[index]) {
                    IntroStep.Welcome -> WelcomeStep(onLocal = { page = steps.indexOf(IntroStep.Model) })
                    IntroStep.Features -> FeaturesStep()
                    IntroStep.Privacy -> PrivacyStep()
                    IntroStep.Style -> StyleStep()
                    IntroStep.About -> AboutStep(name, { name = it }, work, { work = it }, likes, { likes = it }, instructions, { instructions = it })
                    IntroStep.Web -> WebStep()
                    IntroStep.Access -> AccessStep()
                    IntroStep.Model -> ModelStep()
                    IntroStep.Voice -> VoiceStep()
                    IntroStep.Sync -> SyncStep()
                    IntroStep.Ready -> ReadyStep()
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (page > 0) {
                    M3LabelButton(
                        label = tr("intro_back"),
                        onClick = { page -= 1 },
                        kind = M3ButtonKind.Tonal,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    )
                }
                Spacer(Modifier.weight(1f))
                val last = page == steps.lastIndex
                M3LabelButton(
                    label = if (last) tr("intro_start") else tr("intro_next"),
                    onClick = { if (last) finish() else page += 1 },
                    icon = if (last) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                )
            }
        }
    }
}

/** Saves the answers of the "about you" step. The ones left empty change nothing. */
internal fun saveAbout(name: String, work: String, likes: String, instructions: String) {
    name.trim().takeIf { it.isNotEmpty() }?.let {
        Prefs.userName.set(it)
        MemoryStore.add("Name: $it")
    }
    work.trim().takeIf { it.isNotEmpty() }?.let { MemoryStore.add("Work/studies: $it") }
    likes.trim().takeIf { it.isNotEmpty() }?.let { MemoryStore.add("Interests: $it") }
    instructions.trim().takeIf { it.isNotEmpty() }?.let { Prefs.systemPrompt.set(it) }
}

@Composable
private fun WelcomeStep(onLocal: () -> Unit) {
    val code by LocaleManager.code.collectFlowAsState()
    Step(Icons.Rounded.Forum, tr("intro1_t"), tr("intro1_s"), badge = { PicoFace(34.dp, it) }) {
        Label(tr("set_language"))
        Chips(SupportedLocales.map { it.code to "${it.flag} ${it.nativeName}" }, code) { LocaleManager.apply(it) }
        Spacer(Modifier.height(24.dp))
        Label(tr("intro_ai_first"))
        ProviderPills(onLocal)
        Hint(tr("intro_ai_first_s"))
    }
}

/** What the app can do, before any choice. */
@Composable
private fun FeaturesStep() {
    Step(Icons.Rounded.AutoAwesome, tr("intro_f_t"), tr("intro_f_s")) {
        SettingsSection("") {
            point(Icons.Rounded.AirplanemodeActive, "intro_f_chat_t", "intro_f_chat_s")
            point(Icons.Rounded.Mic, "intro_f_voice_t", "intro_f_voice_s")
            point(Icons.Rounded.AttachFile, "intro_f_files_t", "intro_f_files_s")
            point(Icons.Rounded.TravelExplore, "intro_f_web_t", "intro_f_web_s")
            point(Icons.Rounded.Psychology, "intro_f_mem_t", "intro_f_mem_s")
        }
    }
}

@Composable
private fun PrivacyStep() {
    Step(Icons.Rounded.Lock, tr("intro2_t"), tr("intro2_s")) {
        SettingsSection("") {
            point(Icons.Rounded.PhoneAndroid, "pv_1_t", "pv_1_s")
            point(Icons.Rounded.CloudOff, "pv_2_t", "pv_2_s")
            point(Icons.Rounded.PersonOff, "pv_4_t", "pv_4_s")
        }
    }
}

internal fun SettingsSectionScope.point(icon: ImageVector, title: String, text: String) = row {
    SettingTile(title = tr(title), subtitle = tr(text), icon = icon)
}

/** Chips on as many lines as needed, one selected. */
@Composable
private fun Chips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((id, label) in options) M3Chip(label, selected = id == selected, onSelected = { onSelect(id) })
    }
}

/** Optional answers that go to the memory, and the length of the answers. */
@Composable
private fun AboutStep(
    name: String, onName: (String) -> Unit,
    work: String, onWork: (String) -> Unit,
    likes: String, onLikes: (String) -> Unit,
    instructions: String, onInstructions: (String) -> Unit,
) {
    var importing by remember { mutableStateOf(false) }
    Step(Icons.Rounded.Badge, tr("onb_title"), tr("onb_sub")) {
        SettingsSection("") {
            row { SettingField(tr("onb_q_name"), name, hint = tr("ap_name_hint"), onChange = onName) }
            row { SettingField(tr("onb_q_work"), work, onChange = onWork) }
            row { SettingField(tr("onb_q_likes"), likes, onChange = onLikes) }
            row { SettingField(tr("onb_q_ai"), instructions, hint = tr("cs_system_prompt_hint"), minLines = 2, onChange = onInstructions) }
        }
        Spacer(Modifier.height(12.dp))
        M3LabelButton(tr("im_btn"), { importing = true }, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.AutoAwesome, height = 48.dp)
        Spacer(Modifier.height(20.dp))
        Label(tr("answer_len"))
        Chips(listOf("auto", "short", "medium", "long").map { it to tr("len_$it") }, Prefs.answerLength.value) { Prefs.answerLength.set(it) }
    }
    if (importing) ImportMemorySheet { importing = false }
}

/** When the assistant may go online, with which search engine, and whether it knows where the person is. */
@Composable
private fun WebStep() {
    val scope = rememberCoroutineScope()
    Step(Icons.Rounded.TravelExplore, tr("intro_web_t"), tr("intro_web_s")) {
        OnbSwitch(tr("ctx_web_auto"), Prefs.webAuto.value, { Prefs.webAuto.set(it) }, icon = Icons.Rounded.Search, sub = tr("ctx_web_auto_sub"))
        OnbSwitch(tr("cs_web_ask"), Prefs.webAsk.value, { Prefs.webAsk.set(it) }, icon = Icons.Rounded.Public, sub = tr("cs_web_ask_sub"))
        OnbSwitch(
            tr("ctx_location"), Prefs.locationEnabled.value,
            { on ->
                Prefs.locationEnabled.set(on)
                if (on) scope.launch { LocationService.refresh() } else LocationService.clear()
            },
            icon = Icons.Rounded.LocationOn, sub = tr("ctx_location_sub"),
        )
        Spacer(Modifier.height(20.dp))
        Label(tr("engine_title"))
        Chips(WebSearch.engines.toList(), Prefs.searchEngine.value) { Prefs.searchEngine.set(it) }
    }
}

/** What the assistant may read on the phone. Everything starts off. */
@Composable
private fun AccessStep() {
    val scope = rememberCoroutineScope()
    Step(Icons.Rounded.PhonelinkLock, tr("intro_acc_t"), tr("intro_acc_s")) {
        for ((icon, key, source) in phoneSources) {
            val pref = DeviceData.pref(source)
            OnbSwitch(
                tr("acc_$key"), pref.value,
                { on ->
                    if (!on) pref.set(false) else scope.launch {
                        val granted = DeviceData.enable(source)
                        // Notifications are granted on a screen of Android, the answer comes later.
                        if (granted || source == PhoneSource.NOTIFICATIONS) pref.set(true) else M3Overlay.toast(tr("acc_denied"))
                    }
                },
                icon = icon, sub = tr("acc_${key}_sub"),
            )
        }
        OnbSwitch(
            tr("n_progress"), Prefs.notifProgress.value,
            { on ->
                Prefs.notifProgress.set(on)
                if (on) scope.launch { NotifService.requestPermission() }
            },
            icon = Icons.Rounded.Downloading, sub = tr("n_progress_sub"),
        )
        Hint(tr("acc_note"))
    }
}

private val phoneSources = listOf(
    Triple(Icons.Rounded.Contacts, "contacts", PhoneSource.CONTACTS),
    Triple(Icons.Rounded.Sms, "sms", PhoneSource.SMS),
    Triple(Icons.Rounded.NotificationsActive, "notif", PhoneSource.NOTIFICATIONS),
    Triple(Icons.Rounded.Event, "cal", PhoneSource.CALENDAR),
)

/** Pairs this device with another one, then what they share. */
@Composable
private fun SyncStep() {
    val sync by SyncService.config.collectFlowAsState()
    Step(Icons.Rounded.Sync, tr("intro_sync_t"), tr("intro_sync_s")) {
        SyncPairPanel()
        if (sync.secret.isEmpty()) {
            Hint(tr("intro_sync_later"))
        } else {
            SettingsSection(tr("intro_sync_note"), Modifier.padding(top = 16.dp)) {
                categoryRows(sync.categories) { next ->
                    for (c in SyncCategory.all) if ((c in next) != (c in sync.categories)) SyncService.setCategory(c, c in next)
                }
            }
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Theme and accent colour, as in the first steps of LastStats. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleStep() {
    val settings = AppContainer.instance.settings
    val scheme = MaterialTheme.colorScheme
    val haptic = rememberHaptics()
    val theme by settings.collectAsState(Prefs.themeMode)
    val accent by settings.collectAsState(Prefs.accent)
    val oled by settings.collectAsState(Prefs.pureBlack)
    val dynamic by settings.collectAsState(Prefs.dynamicColor)

    Step(Icons.Rounded.Palette, tx("onb_style_t"), tr("intro4_b_s")) {
        Label(L.settingsTheme)
        Segmented(
            listOf(
                Triple("system", Icons.Rounded.BrightnessAuto, L.settingsThemeAuto),
                Triple("light", Icons.Rounded.LightMode, L.settingsThemeLight),
                Triple("dark", Icons.Rounded.DarkMode, L.settingsThemeDark),
            ),
            selected = theme,
        ) { settings.put(Prefs.themeMode, it) }
        if (theme != "light") {
            Spacer(Modifier.height(10.dp))
            OnbSwitch(L.onboardOledTitle, oled, { settings.put(Prefs.pureBlack, it) }, icon = Icons.Rounded.Contrast, sub = L.onboardOledSub)
        }
        Spacer(Modifier.height(20.dp))
        Label(L.settingsAccentColor)
        if (PlatformCaps.dynamicColor) {
            OnbSwitch(
                title = L.settingsDynamicColor,
                sub = L.onboardDynamicColorSub,
                value = dynamic,
                onChange = { settings.put(Prefs.dynamicColor, it) },
                icon = Icons.Rounded.AutoAwesome,
            )
        }
        if (!(PlatformCaps.dynamicColor && dynamic)) {
            FlowRow(
                Modifier.padding(start = 4.dp, top = 10.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for ((key, color) in AccentSwatches) {
                    val selected = accent == key
                    Box(
                        Modifier
                            .size(40.dp)
                            .m3Clickable(onClick = {
                                haptic(M3Haptic.Selection)
                                settings.put(Prefs.accent, key)
                            })
                            .clip(CircleShape)
                            .background(color)
                            .border(if (selected) 3.dp else 0.dp, scheme.onSurface, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** Fade and slide-up entrance. */
@Composable
internal fun OnbReveal(delayMs: Int = 0, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(delayMs.toLong())
            progress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        }
    }
    Box(
        Modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 18.dp.toPx()
        },
    ) {
        content()
    }
}

/** Scaffold of one step: a header card, then the content. */
@Composable
internal fun Step(
    icon: ImageVector,
    title: String,
    subtitle: String,
    /** Drawn in place of the icon, in the colour it gets. */
    badge: (@Composable (Color) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
    ) {
        OnbReveal {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(scheme.primaryContainer)
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                M3CookieBadge(color = scheme.primary, size = 56.dp) {
                    if (badge != null) badge(scheme.onPrimary)
                    else Icon(icon, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.size(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = scheme.onPrimaryContainer,
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        OnbReveal(delayMs = 90) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
internal fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
    )
}

/** Switch tile used by every step. */
@Composable
internal fun OnbSwitch(
    title: String,
    value: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    sub: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = rememberHaptics()
    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (value) scheme.secondaryContainer.copy(alpha = 0.55f) else scheme.surfaceContainerLow)
            .toggleable(
                value = value,
                role = Role.Switch,
                onValueChange = {
                    haptic(M3Haptic.Selection)
                    onChange(it)
                },
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = scheme.primary)
            Spacer(Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            if (!sub.isNullOrEmpty()) {
                Text(sub, fontSize = 12.sp, color = scheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.size(12.dp))
        ExpressiveSwitch(checked = value, onCheckedChange = null)
    }
}

/** Equal-width segmented control. */
@Composable
private fun Segmented(options: List<Triple<String, ImageVector, String>>, selected: String, onSelect: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptic = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).border(1.dp, scheme.outline, RoundedCornerShape(50)),
    ) {
        for ((value, icon, label) in options) {
            val on = value == selected
            Row(
                Modifier
                    .weight(1f)
                    .m3Clickable(onClick = {
                        haptic(M3Haptic.Selection)
                        onSelect(value)
                    })
                    .background(if (on) scheme.secondaryContainer else Color.Transparent)
                    .padding(vertical = 12.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (on) Icons.Rounded.Check else icon,
                    contentDescription = null,
                    tint = if (on) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (on) scheme.onSecondaryContainer else scheme.onSurface,
                )
            }
        }
    }
}
