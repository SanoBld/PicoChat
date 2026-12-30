package com.picochat.app.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.picochat.app.AppContainer
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.rememberHaptics
import com.picochat.app.core.tx
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.M3FadeThroughStack
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.m3Clickable

/** Width from which the side rail replaces the bottom bar when the layout is on "auto". */
private val WIDE_BREAKPOINT = 720.dp
private val RAIL_COLLAPSED_WIDTH = 80.dp
private val RAIL_EXPANDED_WIDTH = 240.dp
/** What is left of a hidden menu: a thin edge with the button that brings it back. */
private val RAIL_HIDDEN_WIDTH = 24.dp
private val CONTENT_MAX_WIDTH = 1400.dp

/** Width of the page from which the list of chats sits next to the open chat. */
private val TWO_PANE_WIDTH = 840.dp

/** True for the pages of a window wide enough to list the chats next to the open one. */
val LocalTwoPane = androidx.compose.runtime.compositionLocalOf { false }

/** True on phones: the chat takes the whole screen, without the tab bar, and opens its side menu instead. */
val LocalChatMenu = androidx.compose.runtime.compositionLocalOf { false }

/**
 * Chooses between the bottom bar (phone) and the side rail (tablet, desktop).
 *
 * Layout setting: "auto" is the rail from 720 dp, "on" is always the rail, "off" is always the bottom bar.
 *
 * [pageContent] draws one tab. Every visited tab stays composed so it keeps its scroll position.
 * [onTwoPane] tells whether the page is wide enough to list the chats next to the open one ([LocalTwoPane]):
 * their own tab is then left out.
 */
@Composable
fun AdaptiveScaffold(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
    onTwoPane: (Boolean) -> Unit = {},
    /** The width of the side rail, null with a bottom bar. */
    onRail: (Dp?) -> Unit = {},
    /** Applied to what a wide window shows beside the rail. */
    contentModifier: Modifier = Modifier,
    pageContent: @Composable (AppTab) -> Unit,
) {
    val settings = AppContainer.instance.settings
    val layoutMode by settings.collectAsState(Prefs.navLayout)
    val showLabels by settings.collectAsState(Prefs.navLabels)
    val savedStyle by settings.collectAsState(Prefs.navStyle)
    val barStyle = NavStyle.resolve(savedStyle)
    val collapsed by settings.collectAsState(Prefs.railCollapsed)
    val reducedRail by settings.collectAsState(Prefs.railReduced)
    val hideRail = collapsed && reducedRail == "hidden"
    val haptic = rememberHaptics()
    val focusManager = LocalFocusManager.current

    val select: (AppTab) -> Unit = { tab ->
        if (tab != selectedTab) haptic(M3Haptic.Selection)
        focusManager.clearFocus()
        onSelect(tab)
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = when (layoutMode) {
            "on" -> true
            "off" -> false
            else -> maxWidth >= WIDE_BREAKPOINT
        }
        val rail = if (!wide) 0.dp else if (hideRail) RAIL_HIDDEN_WIDTH else if (collapsed) RAIL_COLLAPSED_WIDTH else RAIL_EXPANDED_WIDTH
        val twoPane = maxWidth - rail >= TWO_PANE_WIDTH
        val tabs = AppTab.shown(twoPane)
        val shown = if (selectedTab in tabs) selectedTab else AppTab.Home
        androidx.compose.runtime.SideEffect {
            onTwoPane(twoPane)
            if (!wide) onRail(null)
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalTwoPane provides twoPane, LocalChatMenu provides (!wide && !twoPane)) {
        if (wide) {
            WideLayout(
                tabs = tabs,
                selectedTab = shown,
                collapsed = collapsed,
                hidden = hideRail,
                showLabels = showLabels,
                onToggleCollapsed = { settings.put(Prefs.railCollapsed, !collapsed) },
                onSelect = select,
                onRail = onRail,
                contentModifier = contentModifier,
                pageContent = pageContent,
            )
        } else {
            NarrowLayout(
                tabs = tabs,
                selectedTab = shown,
                showLabels = showLabels,
                style = barStyle,
                onSelect = select,
                pageContent = pageContent,
            )
        }
        }
    }
}

// ── Phone: bottom bar ────────────────────────────────────────────────────────

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NarrowLayout(
    tabs: List<AppTab>,
    selectedTab: AppTab,
    showLabels: Boolean,
    style: String,
    onSelect: (AppTab) -> Unit,
    pageContent: @Composable (AppTab) -> Unit,
) {
    val selectedIndex = tabs.indexOf(selectedTab)
    val onIndex: (Int) -> Unit = { onSelect(tabs[it]) }
    // The chat has the whole height: its message bar never sits on top of the tab bar. Its menu leads to the other tabs.
    val chatAlone = LocalChatMenu.current
    val shown by animateFloatAsState(
        if (chatAlone && selectedTab == AppTab.Home) 0f else 1f,
        if (com.picochat.app.ui.theme.LocalReducedMotion.current) snap() else tween(300, easing = M3Motion.Emphasized),
        label = "tabBar",
    )
    val gone by remember { derivedStateOf { shown == 0f } }
    var barHeight by remember { mutableIntStateOf(0) }
    val barSpace = with(LocalDensity.current) { barHeight.toDp() }
    val floating = NavStyle.floats(style)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        TabsStatusBar(selectedTab.ordinal) {
            M3FadeThroughStack(
                index = selectedTab.ordinal,
                count = AppTab.entries.size,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val tab = AppTab.entries[page]
                val under = if (chatAlone && tab == AppTab.Home) 0.dp else barSpace
                // Floating bar: the page goes on under the whole bar and fades out behind it; the pages add
                // the bar's height as space at their end (LocalBottomBarSpace), so nothing stays hidden
                val taken = if (floating) 0.dp else under
                // The bar already covers the system's own bar: the page must not leave room for it a second time
                Box(Modifier.fillMaxSize().padding(bottom = taken).consumeWindowInsets(PaddingValues(bottom = taken))) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalBottomBarSpace provides if (floating && under > 0.dp) under + 8.dp else 0.dp,
                    ) { pageContent(tab) }
                }
            }
        }
        if (!gone) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { barHeight = it.height }
                    .graphicsLayer { translationY = (1f - shown) * size.height },
            ) {
                // Style chosen in the Appearance settings (NavStyle)
                when (style) {
                    NavStyle.FLOATING -> ExpressiveTabToolbar(tabs, selectedIndex, showLabels, onIndex)
                    NavStyle.DOCKED -> DockedTabBar(tabs, selectedIndex, showLabels, onIndex)
                    NavStyle.PILL -> PillTabBar(tabs, selectedIndex, onIndex)
                    NavStyle.MINIMAL -> MinimalTabBar(tabs, selectedIndex, showLabels, onIndex)
                    else -> ClassicTabBar(tabs, selectedIndex, showLabels, onIndex)
                }
            }
        }
    }
}

/** Room taken by the floating bar at the bottom: tab pages add it at the end of their lists. */
val LocalBottomBarSpace = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * The original bottom bar (Material 3 Expressive short navigation bar), refreshed: tinted container
 * with a thin top divider, pill indicator in the secondary container colour, and the icon of the
 * selected tab pops a little when chosen.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ClassicTabBar(tabs: List<AppTab>, selectedIndex: Int, showLabels: Boolean, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column {
        androidx.compose.material3.HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant.copy(alpha = 0.35f))
        ShortNavigationBar(containerColor = scheme.surfaceContainer) {
            for (i in 0 until tabs.size) {
                val tab = tabs[i]
                val selected = i == selectedIndex
                val pop by androidx.compose.animation.core.animateFloatAsState(
                    if (selected) 1f else 0f,
                    MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "tabPop",
                )
                ShortNavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(i) },
                    icon = {
                        Icon(
                            imageVector = if (selected) tab.filled else tab.outlined,
                            contentDescription = tab.label,
                            modifier = Modifier.graphicsLayer {
                                val k = 1f + 0.12f * pop * (1f - pop) * 4f
                                scaleX = k
                                scaleY = k
                            },
                        )
                    },
                    label = if (showLabels) {
                        {
                            Text(
                                tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    } else {
                        null
                    },
                    colors = ShortNavigationBarItemDefaults.colors(
                        selectedIconColor = scheme.onSecondaryContainer,
                        selectedTextColorTopIconPosition = scheme.onSurface,
                        selectedTextColorStartIconPosition = scheme.onSurface,
                        selectedIndicatorColor = scheme.secondaryContainer,
                        unselectedIconColor = scheme.onSurfaceVariant,
                        unselectedTextColor = scheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

/**
 * Material 3 Expressive floating toolbar used as the tab bar (as in Tomato): a vibrant pill that
 * floats above the bottom edge, one round toggle button per tab. The selected tab grows into a
 * filled pill that shows its name (when labels are on), the others stay icon only.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveTabToolbar(tabs: List<AppTab>, selectedIndex: Int, showLabels: Boolean, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            // Soft fade under the bar (clear at the top, the page colour at the bottom edge)
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    // Only a fade: clear at the top, getting stronger down to the very bottom (no solid band)
                    0f to scheme.surface.copy(alpha = 0f), 0.5f to scheme.surface.copy(alpha = 0.3f),
                    0.8f to scheme.surface.copy(alpha = 0.6f), 1f to scheme.surface.copy(alpha = 0.85f),
                ),
            )
            .padding(top = 20.dp, bottom = bottomInset + 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Narrow phones: icons only, so the five tabs always fit.
        val roomForLabel = maxWidth >= 390.dp
        HorizontalFloatingToolbar(
            expanded = true,
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(
                toolbarContainerColor = scheme.primaryContainer,
                toolbarContentColor = scheme.onPrimaryContainer,
            ),
        ) {
            for (i in 0 until tabs.size) {
                val tab = tabs[i]
                val selected = i == selectedIndex
                AppTooltip(tab.label) {
                    ToggleButton(
                        checked = selected,
                        onCheckedChange = { onSelect(i) },
                        colors = ToggleButtonDefaults.colors(
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                            checkedContainerColor = scheme.primary,
                            checkedContentColor = scheme.onPrimary,
                        ),
                        shapes = ToggleButtonShapes(CircleShape, CircleShape, CircleShape),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(52.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (selected) tab.filled else tab.outlined,
                                contentDescription = tab.label,
                            )
                            AnimatedVisibility(
                                visible = selected && showLabels && roomForLabel,
                                enter = expandHorizontally(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
                                exit = shrinkHorizontally(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                            ) {
                                Text(
                                    text = tab.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Tablet and desktop: side rail ────────────────────────────────────────────

@Composable
private fun WideLayout(
    tabs: List<AppTab>,
    selectedTab: AppTab,
    collapsed: Boolean,
    hidden: Boolean,
    showLabels: Boolean,
    onToggleCollapsed: () -> Unit,
    onSelect: (AppTab) -> Unit,
    onRail: (Dp) -> Unit,
    contentModifier: Modifier,
    pageContent: @Composable (AppTab) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val railWidth by animateDpAsState(
        targetValue = if (hidden) RAIL_HIDDEN_WIDTH else if (collapsed) RAIL_COLLAPSED_WIDTH else RAIL_EXPANDED_WIDTH,
        animationSpec = tween(300, easing = M3Motion.Emphasized),
        label = "railWidth",
    )
    androidx.compose.runtime.SideEffect { onRail(railWidth) }
    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.surfaceContainer)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(Modifier.fillMaxSize()) {
            // Rail
            if (hidden) HiddenRail(railWidth, onToggleCollapsed)
            else Column(
                Modifier
                    .width(railWidth)
                    .fillMaxHeight(),
            ) {
                Spacer(Modifier.height(4.dp))
                // Destinations: centred in the free space, and scrollable on a very short window.
                Box(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    SideRail(
                        tabs = tabs,
                        selectedTab = selectedTab,
                        collapsed = collapsed,
                        showLabels = showLabels,
                        railWidth = railWidth,
                        onSelected = onSelect,
                    )
                }
                Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
                    val tip = if (collapsed) tx("rail_expand") else tx("rail_collapse")
                    AppTooltip(tip) {
                        IconButton(onClick = onToggleCollapsed) {
                            Icon(
                                imageVector = if (collapsed) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                                contentDescription = tip,
                            )
                        }
                    }
                }
            }

            // Content: a rounded panel, like the Material 3 tablet layout.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 0.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(scheme.surface)
                    .then(contentModifier),
            ) {
                TabsStatusBar(selectedTab.ordinal) {
                    M3FadeThroughStack(
                        index = selectedTab.ordinal,
                        count = AppTab.entries.size,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        val tab = AppTab.entries[page]
                        // The main page draws its own panels, side by side, over the whole width
                        val max = if (tab == AppTab.Home) Dp.Unspecified else CONTENT_MAX_WIDTH
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.widthIn(max = max).fillMaxSize()) { pageContent(tab) }
                        }
                    }
                }
            }
        }
    }
}

/** A hidden menu: the whole edge brings it back. */
@Composable
private fun HiddenRail(width: Dp, onShow: () -> Unit) {
    val tip = tx("rail_expand")
    Box(
        Modifier.width(width).fillMaxHeight().clickable(onClickLabel = tip, role = Role.Button, onClick = onShow),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.ChevronRight, contentDescription = tip, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Every entry is a full width pill: icon and label inside the same highlight, 52 dp high. */
@Composable
private fun SideRail(
    tabs: List<AppTab>,
    selectedTab: AppTab,
    collapsed: Boolean,
    showLabels: Boolean,
    railWidth: Dp,
    onSelected: (AppTab) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val labelAlpha by animateFloatAsState(
        targetValue = if (collapsed) 0f else 1f,
        animationSpec = tween(200),
        label = "railLabel",
    )
    Column(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (tab in tabs) {
            val selected = tab == selectedTab
            val container by animateColorAsState(
                targetValue = if (selected) scheme.secondaryContainer else scheme.surfaceContainer,
                animationSpec = tween(250, easing = M3Motion.EmphasizedDecelerate),
                label = "railPill",
            )
            val content = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
            val entry: @Composable () -> Unit = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .m3Clickable(
                            onClick = { onSelected(tab) },
                            shape = CircleShape,
                            role = Role.Tab,
                        )
                        .clip(CircleShape)
                        .background(container),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(16.dp))
                        Icon(
                            imageVector = if (selected) tab.filled else tab.outlined,
                            contentDescription = tab.label,
                            tint = content,
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = tab.label,
                            color = content,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier.width(maxOf(railWidth - 24.dp - 54.dp, 0.dp)).alpha(labelAlpha),
                        )
                    }
                }
            }
            if (!collapsed) entry()
            else if (!showLabels) AppTooltip(tab.label, content = entry)
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                entry()
                // The icons alone are not clear to everyone
                Text(
                    tab.label, Modifier.padding(top = 2.dp, bottom = 4.dp).clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                )
            }
        }
    }
}

/**
 * Solid bar under the system status bar once a tab is scrolled, as in the original app:
 * the content no longer runs under the clock.
 */
@Composable
private fun TabsStatusBar(selectedIndex: Int, content: @Composable () -> Unit) {
    com.picochat.app.ui.components.ScrollStatusBarHost(
        color = com.picochat.app.ui.theme.m3TopBarColor(MaterialTheme.colorScheme),
        resetToken = selectedIndex,
        content = content,
    )
}
