package com.picochat.app.ui.screens.intro

import com.picochat.app.data.model.recommendedModels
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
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
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.PlatformCaps
import com.picochat.app.core.rememberHaptics
import com.picochat.app.core.tx
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.ExpressiveSwitch
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LinearProgress
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.navigation.PlatformBackHandler
import com.picochat.app.ui.screens.settings.SettingField
import com.picochat.app.ui.screens.settings.SettingTile
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.ui.theme.AccentSwatches
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

private const val PAGES = 5

/**
 * First launch, five steps: welcome, privacy, style, first model, name. Every choice is saved at once.
 * Skip and Finish only close the tour, after a short welcome.
 */
@Composable
fun IntroScreen(onDone: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    var page by rememberSaveable { mutableStateOf(0) }
    var welcoming by remember { mutableStateOf(false) }

    fun finish() {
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
                value = (page + 1).toFloat() / PAGES,
                minHeight = 6.dp,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp),
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${page + 1}/$PAGES", color = scheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                if (page < PAGES - 1) {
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
                when (index) {
                    0 -> WelcomeStep()
                    1 -> PrivacyStep()
                    2 -> StyleStep()
                    3 -> ModelStep()
                    else -> NameStep()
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
                val last = page == PAGES - 1
                M3LabelButton(
                    label = if (last) tr("intro_start") else tr("intro_next"),
                    onClick = { if (last) finish() else page += 1 },
                    icon = if (last) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                )
            }
        }
    }
}

@Composable
private fun WelcomeStep() {
    Step(Icons.Rounded.Forum, tr("intro1_t"), tr("intro1_s")) {
        SettingsSection("") {
            row { SettingTile(title = tr("intro4_a_t"), subtitle = tr("intro4_a_s"), icon = Icons.Rounded.ChatBubble) }
            row { SettingTile(title = tr("intro4_b_t"), subtitle = tr("intro4_b_s"), icon = Icons.Rounded.Palette) }
        }
    }
}

@Composable
private fun PrivacyStep() {
    Step(Icons.Rounded.Lock, tr("intro2_t"), tr("intro2_s")) {
        SettingsSection("") {
            row { SettingTile(title = tr("priv_local"), icon = Icons.Rounded.PhoneAndroid) }
            row { SettingTile(title = tr("priv_net"), icon = Icons.Rounded.Public) }
        }
    }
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

/** Offers the smallest recommended model so a first chat works right away. */
@Composable
private fun ModelStep() {
    val installed by ModelManager.installed.collectFlowAsState()
    val tasks by ModelManager.tasks.collectFlowAsState()
    val scope = rememberCoroutineScope()
    val model = remember { recommendedModels.minBy { it.approxMb } }
    val task = tasks.values.firstOrNull { it.repo == model.repo }
    val done = installed.any { it.repo == model.repo }
    var failed by remember { mutableStateOf(false) }
    Step(Icons.Rounded.CloudDownload, tr("intro3_t"), tr("intro3_s")) {
        M3PressCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(model.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${model.maker} · ${model.params} · ~${formatBytes(model.approxMb * 1024L * 1024L)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    done -> M3Chip(tr("intro3_done"), selected = true, onSelected = null, icon = Icons.Rounded.Check)
                    task != null -> M3LinearProgress(value = task.progress, modifier = Modifier.fillMaxWidth())
                    else -> M3LabelButton(
                        tr("intro3_download"),
                        kind = M3ButtonKind.Tonal,
                        icon = Icons.Rounded.Download,
                        expand = true,
                        onClick = {
                            failed = false
                            scope.launch {
                                try {
                                    ModelManager.downloadDefault(model.repo)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    failed = true
                                }
                            }
                        },
                    )
                }
                if (failed) Text(tr("err_t_other"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(tr("intro3_later"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NameStep() {
    val settings = AppContainer.instance.settings
    val name by settings.collectAsState(Prefs.userName)
    Step(Icons.Rounded.CheckCircle, tr("intro4_t"), tr("intro4_s")) {
        SettingsSection(tr("onb_q_name")) {
            row { SettingField(tr("ap_name"), name, hint = tr("ap_name_hint")) { settings.put(Prefs.userName, it) } }
        }
    }
}

/** Fade and slide-up entrance. */
@Composable
private fun OnbReveal(delayMs: Int = 0, content: @Composable () -> Unit) {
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
private fun Step(icon: ImageVector, title: String, subtitle: String, content: @Composable () -> Unit) {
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
                    Icon(icon, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(28.dp))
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
private fun Label(text: String) {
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
private fun OnbSwitch(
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
