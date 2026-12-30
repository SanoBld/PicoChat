// settings-tab: interface
package com.picochat.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import com.picochat.app.ui.theme.m3Clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallToAction
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.LensBlur
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.mutableFloatStateOf
import com.picochat.app.l10n.tr
import com.picochat.app.ui.screens.home.CHAT_LIST_MAX_WIDTH
import com.picochat.app.ui.screens.home.CHAT_LIST_MIN_WIDTH
import kotlin.math.roundToInt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.core.L
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.rememberPlatformHaptics
import com.picochat.app.core.tx
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.ui.theme.ImageShapeCount
import com.picochat.app.ui.theme.resolveImageShape
import kotlinx.coroutines.launch

/** Shape of the pictures: a mix, or one single shape. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceShapeSections() {
    val settings = AppContainer.instance.settings
    val scheme = MaterialTheme.colorScheme
    val shape by settings.collectAsState(Prefs.imageShape)

    SettingsSection(tx("shape_title")) {
        row {
            // Off means one single shape, picked below. Square and circle are part of the list.
            SettingSwitchRow(
                Icons.Rounded.AutoAwesome, tx("shape_mix"), shape == "mix",
                { v -> settings.put(Prefs.imageShape, if (v) "mix" else "shape:0") },
                subtitle = tx("shape_covers"),
            )
        }
        if (shape != "mix") {
            row {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 14.dp)) {
                    Text(tx("shape_pick_one"), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (i in 0 until ImageShapeCount) {
                            val on = shape == "shape:$i"
                            val size by animateDpAsState(if (on) 56.dp else 48.dp, label = "shapeSize")
                            Box(
                                Modifier
                                    .size(size)
                                    .m3Clickable(onClick = { settings.put(Prefs.imageShape, "shape:$i") })
                                    .clip(resolveImageShape("shape:$i", i))
                                    .background(if (on) scheme.primary else scheme.secondaryContainer),
                            )
                        }
                    }
                }
            }
        }
    }
}

// settings-tab: interface
/** Navigation bar, layout on large screens, vibration and motion blur. */
@Composable
internal fun AppearanceInterfaceSections() {
    val settings = AppContainer.instance.settings
    val buzz = rememberPlatformHaptics()

    val labels by settings.collectAsState(Prefs.navLabels)
    val savedStyle by settings.collectAsState(Prefs.navStyle)
    val style = com.picochat.app.ui.navigation.NavStyle.resolve(savedStyle)
    val layout by settings.collectAsState(Prefs.navLayout)
    val haptic by settings.collectAsState(Prefs.hapticFeedback)
    val blur by settings.collectAsState(Prefs.motionBlur)

    SettingsSection(L.apNavBarSection) {
        row {
            SettingSwitchRow(
                Icons.Rounded.Label, L.apShowTabLabels, labels,
                { settings.put(Prefs.navLabels, it) },
                subtitle = L.apShowTabLabelsSub,
            )
        }
        row { NavStylePicker(style) { v -> buzz(M3Haptic.Selection); settings.put(Prefs.navStyle, v) } }
    }

    SettingsSection(L.pcModeLayout) {
        row {
            SettingChoiceRow(
                icon = Icons.Rounded.DesktopWindows,
                title = L.pcModeNavLayout,
                description = when (layout) {
                    "on" -> L.pcModeHintOn
                    "off" -> L.pcModeHintOff
                    else -> L.pcModeHintAuto
                },
                options = listOf(
                    ChoiceOption("auto", L.pcModeAuto),
                    ChoiceOption("on", L.pcModeSideRail),
                    ChoiceOption("off", L.pcModeBottomBar),
                ),
                value = layout,
                onChanged = { settings.put(Prefs.navLayout, it) },
            )
        }
    }

    PanelSections()

    SettingsSection(L.apInteractionsSection) {
        row {
            SettingSwitchRow(
                Icons.Rounded.Vibration, L.onboardHapticTitle, haptic,
                { v ->
                    settings.put(Prefs.hapticFeedback, v)
                    // Confirm that it works. The platform buzz ignores the setting, which is not saved yet.
                    if (v) buzz(M3Haptic.Medium)
                },
                subtitle = L.apHapticFeedbackSub,
            )
        }
        row {
            SettingSwitchRow(
                Icons.Rounded.LensBlur, tx("set_mblur_t"), blur,
                { settings.put(Prefs.motionBlur, it) },
                subtitle = tx("set_mblur_s"),
            )
        }
    }
}

/** The panels of wide screens: reduced or not, and what each becomes then. */
@Composable
private fun PanelSections() {
    val settings = AppContainer.instance.settings
    val listCollapsed by settings.collectAsState(Prefs.chatListCollapsed)
    val listReduced by settings.collectAsState(Prefs.chatListReduced)
    val listWidth by settings.collectAsState(Prefs.chatListWidth)
    val railCollapsed by settings.collectAsState(Prefs.railCollapsed)
    val railReduced by settings.collectAsState(Prefs.railReduced)
    var width by remember(listWidth) { mutableFloatStateOf(listWidth.toFloat()) }

    SettingsSection(tr("panel_list")) {
        row {
            SettingSwitchRow(
                Icons.Rounded.Forum, tr("panel_list_reduced"), listCollapsed,
                { settings.put(Prefs.chatListCollapsed, it) },
                subtitle = tr("panel_list_reduced_s"),
            )
        }
        row {
            SettingChoiceRow(
                icon = Icons.Rounded.ViewSidebar,
                title = tr("panel_when_reduced"),
                options = listOf(ChoiceOption("strip", tr("panel_strip")), ChoiceOption("hidden", tr("panel_hidden"))),
                value = listReduced,
                onChanged = { settings.put(Prefs.chatListReduced, it) },
            )
        }
        row {
            SettingSliderRow(
                icon = Icons.Rounded.SwapHoriz,
                title = tr("panel_width"),
                valueLabel = "${width.roundToInt()}",
                value = width,
                min = CHAT_LIST_MIN_WIDTH.toFloat(),
                max = CHAT_LIST_MAX_WIDTH.toFloat(),
                divisions = (CHAT_LIST_MAX_WIDTH - CHAT_LIST_MIN_WIDTH) / 10,
                onChanged = { width = it },
                onChangeEnd = { settings.put(Prefs.chatListWidth, it.roundToInt()) },
            )
        }
    }

    SettingsSection(tr("panel_menu")) {
        row {
            SettingSwitchRow(
                Icons.Rounded.Menu, tr("panel_menu_reduced"), railCollapsed,
                { settings.put(Prefs.railCollapsed, it) },
                subtitle = tr("panel_menu_reduced_s"),
            )
        }
        row {
            SettingChoiceRow(
                icon = Icons.Rounded.ViewSidebar,
                title = tr("panel_when_reduced"),
                options = listOf(ChoiceOption("icons", tr("panel_icons")), ChoiceOption("hidden", tr("panel_hidden"))),
                value = railReduced,
                onChanged = { settings.put(Prefs.railReduced, it) },
            )
        }
    }
}

/** Tab bar style: one small drawing per style, in a row that scrolls sideways. */
@Composable
private fun NavStylePicker(value: String, onPick: (String) -> Unit) {
    val s = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CallToAction, null, tint = s.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(tx("ap_nav_style"), style = MaterialTheme.typography.bodyLarge, color = s.onSurface)
                Text(tx("ap_nav_style_sub"), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (id in com.picochat.app.ui.navigation.NavStyle.all) {
                val on = id == value
                Column(
                    Modifier.width(96.dp).clip(RoundedCornerShape(18.dp)).m3Clickable(onClick = { onPick(id) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    com.picochat.app.ui.navigation.NavStylePreview(id, on, Modifier.fillMaxWidth().height(112.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        tx("ap_nav_style_$id"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        color = if (on) s.primary else s.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
