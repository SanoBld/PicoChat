package com.picochat.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import androidx.compose.runtime.collectAsState as collectFlowAsState
import com.picochat.app.platform.LaunchAction
import com.picochat.app.platform.LaunchActions
import com.picochat.app.ui.screens.chat.ChatStart
import com.picochat.app.ui.screens.home.ChatListScreen
import com.picochat.app.ui.screens.home.HomeScreen
import com.picochat.app.ui.screens.home.HomeState
import com.picochat.app.ui.screens.home.newChat
import com.picochat.app.ui.screens.home.showChat
import com.picochat.app.ui.screens.intro.IntroScreen
import com.picochat.app.ui.screens.models.ModelsScreen
import com.picochat.app.ui.screens.settings.MemoryPage
import com.picochat.app.ui.screens.settings.SettingsPage
import kotlinx.coroutines.flow.first
import com.picochat.app.ui.theme.M3Origin
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.blockPointerInput
import com.picochat.app.ui.theme.LocalPageActive
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import com.picochat.app.ui.theme.softBlur

/**
 * Root of the screens: the first launch tour, then the tabs with a stack of pages above them.
 */
@Composable
fun AppNavigation() {
    val introDone by AppContainer.instance.settings.collectAsState(Prefs.introDone)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (introDone) MainHost() else IntroScreen(onDone = { Prefs.introDone.set(true) })
    }
}

@Composable
private fun MainHost() {
    val settings = AppContainer.instance.settings
    // Both survive a change of language and an app closed by Android
    val tab = rememberSaveable { mutableStateOf(AppTab.byId(settings.get(Prefs.startupTab))) }
    val openChat = rememberSaveable { mutableStateOf<String?>(null) }
    val nav = remember { NavController(tab, HomeState(openChat)) }

    // What a launcher shortcut, the "Share" menu or the assistant card asked for
    val asked by LaunchActions.pending.collectFlowAsState()
    LaunchedEffect(asked) {
        val action = asked ?: return@LaunchedEffect
        // Where a chat opens depends on the width of the window
        snapshotFlow { nav.paneState }.first { it != null }
        when (action) {
            LaunchAction.NewChat -> nav.newChat()
            LaunchAction.Voice -> nav.newChat(ChatStart(dictate = true))
            LaunchAction.Web -> {
                Prefs.webSearch.set(true)
                nav.newChat()
            }
            is LaunchAction.Draft -> nav.newChat(ChatStart(draft = action.text, files = action.files))
            is LaunchAction.OpenChat -> nav.showChat(action.chatId)
        }
        LaunchActions.consume()
    }

    CompositionLocalProvider(LocalNavController provides nav) {
        Box(Modifier.fillMaxSize().appShortcuts(nav).mouseBack { nav.dismiss() }) {
            // Under an opaque page the tabs are neither drawn nor animated (saves GPU and battery).
            // The pages of a wide window only cover what is beside the rail.
            val top = nav.stack.getOrNull(nav.coverIndex)
            val beside = nav.besideRail(top)
            val covered = top != null && !beside
            Box(Modifier.fillMaxSize().tabsMotion(nav, LocalReducedMotion.current).drawWithContent { if (!covered) drawContent() }) {
                CompositionLocalProvider(LocalPageActive provides (top == null)) {
                    AdaptiveScaffold(
                        selectedTab = nav.selectedTab,
                        onSelect = { picked ->
                            // The main page chosen again: back to a new chat
                            if (picked == AppTab.Home && nav.selectedTab == AppTab.Home) nav.newChat() else nav.selectTab(picked)
                        },
                        onTwoPane = { nav.paneState = it },
                        onRail = { nav.railWidth = it },
                        contentModifier = Modifier.underPanel(nav, hidden = beside),
                    ) { TabContent(it) }
                }
            }
            PageStack(nav)
        }
    }

    PlatformPredictiveBackHandler(
        enabled = nav.canGoBack,
        onProgress = { p, left -> nav.backProgress(p, left) },
        onCancel = { nav.backCancelled() },
        onBack = { nav.dismiss() },
    )
}

/**
 * Pages pushed above the tabs, with the motion of the original app:
 *  - rise (detail pages): grows from the tapped item, corners flatten, sharpens from a blur;
 *  - other pages: grow from where they were opened with a springy overshoot (Metrolist).
 * The page below drifts (slide) or shrinks a little (rise) and dims. A popped page plays its
 * exit and only then leaves the stack. Reduced motion: a plain fade.
 */
@Composable
private fun PageStack(nav: NavController) {
    val reduced = LocalReducedMotion.current
    val none = com.picochat.app.ui.theme.LocalNoAnimations.current
    val blurOn = com.picochat.app.ui.theme.LocalBlurEnabled.current && !reduced
    val density = androidx.compose.ui.platform.LocalDensity.current
    val cover = nav.coverIndex
    val stack = nav.stack
    // A page that opens or closes leaves the field below: its keyboard must not come back with it
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(nav.stack.count { !it.closing }) { focus.clearFocus() }
    for ((index, entry) in stack.withIndex()) {
        key(entry.id) {
            val hidden = index < cover
            // Where a rise grows from: the tap that opened it, fixed for the life of the page.
            val fromItem = remember { M3Origin.fresh() }
            val origin = remember { if (fromItem) M3Origin.transformOrigin() else TransformOrigin.Center }
            val startScale = if (fromItem) 0.84f else 0.93f
            val above = stack.getOrNull(index + 1)
            LaunchedEffect(entry.closing) {
                val linear = androidx.compose.animation.core.LinearEasing
                if (!entry.closing) {
                    val ms = if (none) 1 else if (reduced) 200 else if (entry.rise) 480 else 450
                    entry.raw.animateTo(1f, androidx.compose.animation.core.tween((ms * (1f - entry.raw.value)).toInt().coerceAtLeast(1), easing = linear))
                    entry.settled = true
                } else {
                    entry.settled = false
                    val ms = if (none) 1 else if (reduced) 150 else if (entry.rise) 380 else 350
                    entry.raw.animateTo(0f, androidx.compose.animation.core.tween((ms * entry.raw.value).toInt().coerceAtLeast(1), easing = linear))
                    nav.remove(entry.id)
                }
            }
            // An abandoned back gesture: the page springs back into place
            LaunchedEffect(entry.backDragging) {
                if (entry.backDragging || entry.closing || entry.back <= 0f) return@LaunchedEffect
                androidx.compose.animation.core.animate(entry.back, 0f, animationSpec = androidx.compose.animation.core.spring(stiffness = 600f)) { v, _ ->
                    if (!entry.closing) entry.back = v
                }
            }
            val panel = if (!nav.besideRail(entry)) Modifier else Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = nav.railWidth ?: 0.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)
                .clip(RoundedCornerShape(28.dp))
            Box(
                Modifier.fillMaxSize()
                    .then(panel)
                    .backPeek(entry, density.density)
                    .pageMotion(entry, above, reduced, blurOn, origin, startScale, density.density)
                    .drawWithContent { if (!hidden) drawContent() },
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    CompositionLocalProvider(
                        LocalPageActive provides (!hidden && !entry.closing),
                        com.picochat.app.ui.theme.LocalPageSettled provides entry.settled,
                    ) {
                        entry.route.content(nav)
                    }
                }
                // A closing page no longer takes taps (no double action while it leaves).
                if (entry.closing) Box(Modifier.fillMaxSize().blockPointerInput())
            }
        }
    }
}

/**
 * Transform of one page: [entry] coming in or going out, pushed back by [above] while that one
 * covers it. All values are read in the draw phase, so animating never recomposes the page.
 */
private fun Modifier.pageMotion(
    entry: NavController.Entry,
    above: NavController.Entry?,
    reduced: Boolean,
    blurOn: Boolean,
    origin: TransformOrigin,
    startScale: Float,
    density: Float,
): Modifier = this
    .graphicsLayer {
        val raw = entry.raw.value.coerceIn(0f, 1f)
        if (reduced) {
            alpha = raw
            return@graphicsLayer
        }
        val t = entry.eased()
        val u = above?.coverOf() ?: 0f
        // Material shared axis: the page that leaves fades out first, the new one fades in after,
        // so the two pages never show on top of each other (the rise keeps its container transform).
        alpha = if (entry.rise) {
            com.picochat.app.ui.theme.interval(raw, 0f, 0.4f)
        } else {
            com.picochat.app.ui.theme.interval(raw, 0.12f, 0.55f)
        }
        if (above != null && !above.rise && !above.peeking) {
            alpha *= 1f - com.picochat.app.ui.theme.interval(above.raw.value.coerceIn(0f, 1f), 0f, 0.35f)
        }
        if (entry.rise) {
            val sc = (startScale + (1f - startScale) * t) * (1f - 0.06f * u)
            scaleX = sc
            scaleY = sc
            transformOrigin = origin
            translationY = 0.08f * size.height * (1f - t)
            val r = maxOf(40f * (1f - t), 28f * u) * density
            if (r > 0.5f) {
                shape = androidx.compose.foundation.shape.RoundedCornerShape(r)
                clip = true
            }
        } else {
            // Metrolist's expressive navigation: the page grows from where it was opened (or the
            // centre) with a light springy overshoot, and shrinks back there when it closes.
            val k = if (entry.closing) t else ExpressiveOvershoot.transform(raw)
            val from = if (startScale < 0.9f) 0.8f else 0.9f
            val sc = (from + (1f - from) * k) * (1f - 0.04f * u)
            scaleX = sc
            scaleY = sc
            transformOrigin = origin
            val r = 28f * (1f - t).coerceIn(0f, 1f) * density
            if (r > 0.5f) {
                shape = androidx.compose.foundation.shape.RoundedCornerShape(r)
                clip = true
            }
        }
        // No blur on the rise: a full screen blur that changes at each frame made detail pages stutter
        if (blurOn && !entry.rise) softBlur(6f * density * (1f - t))
    }
    .drawWithContent {
        drawContent()
        val u = above?.coverOf() ?: 0f
        if (!reduced && u > 0.001f) {
            drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = (if (entry.rise) 0.26f else 0.16f) * u))
        }
    }

/** How much [this] page pushes back and dims the one below: less and less as a back gesture pulls it. */
private fun NavController.Entry.coverOf(): Float = eased() * (1f - back.coerceIn(0f, 1f))

/**
 * Android's predictive back, as Material 3 draws it: the page pulled by the gesture shrinks to 90 %, drifts
 * toward the edge the swipe started from and rounds its corners, showing the page below. Read in the draw
 * phase only, so following the finger never recomposes the page.
 */
private fun Modifier.backPeek(entry: NavController.Entry, density: Float): Modifier = this.graphicsLayer {
    val b = entry.back.coerceIn(0f, 1f)
    if (b <= 0f) return@graphicsLayer
    val sc = 1f - 0.1f * b
    scaleX = sc
    scaleY = sc
    translationX = (if (entry.backFromLeft) 1f else -1f) * b * (size.width / 20f - 8f * density).coerceAtLeast(0f)
    shape = androidx.compose.foundation.shape.RoundedCornerShape(28f * density * (b * 4f).coerceAtMost(1f))
    clip = true
}

/** Springy curve of Material 3 Expressive (a small overshoot, then it settles). */
private val ExpressiveOvershoot = androidx.compose.animation.core.CubicBezierEasing(0.3f, 1.3f, 0.5f, 1f)

/** The tabs under the first page: they drift to the left and dim while it opens (slide style). */
private fun Modifier.tabsMotion(nav: NavController, reduced: Boolean): Modifier = this
    .graphicsLayer {
        if (reduced) return@graphicsLayer
        val first = nav.stack.firstOrNull() ?: return@graphicsLayer
        if (nav.besideRail(first)) return@graphicsLayer
        // Metrolist style: the tabs shrink back a little instead of sliding away
        val sc = 1f - 0.04f * first.coverOf()
        scaleX = sc
        scaleY = sc
        // Shared axis: the tabs fade out while a sliding page comes in (no overlap).
        if (!first.rise && !first.peeking) alpha = 1f - com.picochat.app.ui.theme.interval(first.raw.value.coerceIn(0f, 1f), 0f, 0.35f)
    }
    .drawWithContent {
        drawContent()
        val first = nav.stack.firstOrNull()
        if (!reduced && first != null && !nav.besideRail(first)) {
            val u = first.coverOf()
            if (u > 0.001f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.16f * u))
        }
    }

/** What is beside the rail makes way for a page opening there; the rail itself stays. */
private fun Modifier.underPanel(nav: NavController, hidden: Boolean): Modifier = this
    .graphicsLayer {
        val first = nav.stack.firstOrNull() ?: return@graphicsLayer
        if (nav.besideRail(first) && !first.peeking) alpha = 1f - com.picochat.app.ui.theme.interval(first.raw.value.coerceIn(0f, 1f), 0f, 0.35f)
    }
    .drawWithContent { if (!hidden) drawContent() }

/** What each tab shows. Every tab screen is plugged in here as it is written. */
@Composable
internal fun TabContent(tab: AppTab) {
    when (tab) {
        AppTab.Home -> HomeScreen()
        AppTab.Chats -> ReadableWidth {
            val nav = currentNav()
            ChatListScreen(selectedId = null, onOpen = { nav.showChat(it) }, onNew = { nav.newChat() })
        }
        AppTab.Models -> ReadableWidth { ModelsScreen() }
        AppTab.Memory -> MemoryPage(currentNav(), onBack = null)
        AppTab.Settings -> SettingsPage()
    }
}

/** Keeps list tabs at a readable width on tablets and computers (centred), full width on phones. */
@Composable
private fun ReadableWidth(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize(),
        contentAlignment = androidx.compose.ui.Alignment.TopCenter,
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxHeight().widthIn(max = 960.dp).fillMaxWidth(),
        ) { content() }
    }
}

/** Opens the settings tab. */
fun NavController.openSettings() = selectTab(AppTab.Settings)
