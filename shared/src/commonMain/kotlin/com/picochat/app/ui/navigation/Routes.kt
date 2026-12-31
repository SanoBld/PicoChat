package com.picochat.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.l10n.tr
import com.picochat.app.ui.screens.home.HomeState
import com.picochat.app.ui.screens.projects.ProjectView

/**
 * Top level screens, in the order of the bottom bar and the side rail.
 *
 * [id] is what the "tab opened at launch" setting saves: it never changes, whatever the order of the tabs.
 */
enum class AppTab(val id: Int, val outlined: ImageVector, val filled: ImageVector, private val labelKey: String) {
    /** The main page: a new chat, ready to be typed in. */
    Home(0, Icons.Outlined.Home, Icons.Rounded.Home, "nav_home"),
    /** The list of chats. Hidden on wide windows, where the list is already next to the open chat. */
    Chats(3, Icons.Outlined.Forum, Icons.Rounded.Forum, "nav_chats"),
    Models(1, Icons.Outlined.Memory, Icons.Rounded.Memory, "nav_models"),
    Memory(4, Icons.Outlined.Psychology, Icons.Rounded.Psychology, "memory_title"),
    Settings(2, Icons.Outlined.Settings, Icons.Rounded.Settings, "nav_settings");

    val label: String get() = tr(labelKey)

    companion object {
        /** The tab saved under [id], the main page when there is none. */
        fun byId(id: Int): AppTab = entries.firstOrNull { it.id == id } ?: Home

        /** Tabs shown in the bar or the rail. [twoPane]: the chats are listed next to the open one. */
        fun shown(twoPane: Boolean): List<AppTab> = if (twoPane) entries - Chats else entries
    }
}

/** A page pushed over the tabs. [key] stops the same page from being pushed twice in a row. */
class PageRoute(
    val key: String,
    val content: @Composable (NavController) -> Unit,
)

/**
 * The navigation state: the selected tab, the chat open on the main page, and a stack of pages pushed above.
 * A popped page keeps its place until its exit animation ends, then [remove] drops it.
 */
@Stable
class NavController(
    tab: MutableState<AppTab> = mutableStateOf(AppTab.Home),
    val home: HomeState = HomeState(),
) {
    @Stable
    class Entry(val id: Long, val route: PageRoute) {
        var closing by mutableStateOf(false)

        /** True once the page has fully entered (opaque, covering everything below it). */
        var settled by mutableStateOf(false)

        /**
         * Android's predictive back: how far the back gesture has pulled this page (0 to 1), from which edge,
         * and whether a finger is on it right now. Released, the page closes from where the gesture left it;
         * abandoned, the page stack springs [back] to 0.
         */
        var back by mutableFloatStateOf(0f)
        var backFromLeft by mutableStateOf(true)
        var backDragging by mutableStateOf(false)

        /** True while the page below shows through: a back gesture is pulling this page, or closing it. */
        internal val peeking: Boolean get() = backDragging || back > 0f

        /** Linear progress of the page: 0 off screen, 1 fully open. Driven by the page stack. */
        internal val raw = androidx.compose.animation.core.Animatable(0f)

        /** Chats and other detail pages rise from the tapped item; the others slide in from the side. */
        internal val rise: Boolean = route.key.substringBefore(':').let { it in RISE_KEYS }

        /** The eased progress, as the original app curves it: emphasized in, ease in-out on the way back. */
        internal fun eased(): Float {
            val r = raw.value.coerceIn(0f, 1f)
            return if (closing) com.picochat.app.ui.theme.M3Motion.EaseInOutCubic.transform(r)
            else com.picochat.app.ui.theme.M3Motion.Emphasized.transform(r)
        }

        private companion object {
            val RISE_KEYS = setOf("chat", "model", "viewer")
        }
    }

    private val _stack = mutableStateListOf<Entry>()
    private var nextId = 0L

    /** Pages from the bottom to the top. A closing page is still listed until its animation ends. */
    val stack: List<Entry> get() = _stack

    private var chosenTab by tab

    /** The tab on screen. On wide windows the list of chats is part of the main page. */
    val selectedTab: AppTab get() = if (twoPane && chosenTab == AppTab.Chats) AppTab.Home else chosenTab

    /** Width of the side rail of a wide window, null when there is none (phones). */
    internal var railWidth by mutableStateOf<androidx.compose.ui.unit.Dp?>(null)

    /** True for a page that opens beside the side rail instead of over the whole window: every page, where there is a rail. */
    fun besideRail(entry: Entry?): Boolean = entry != null && railWidth != null

    /** What each open project shows beside its chats on a wide window; none = its overview. */
    internal val projectViews = mutableStateMapOf<String, ProjectView>()

    /** True when the page [key] is the one on screen. */
    fun isOnTop(key: String): Boolean = _stack.lastOrNull { !it.closing }?.route?.key == key

    /** True when the page [key] is somewhere in the stack. */
    fun isOpen(key: String): Boolean = _stack.any { !it.closing && it.route.key == key }

    /** The side menu of the chat on phones: the chats and the other tabs. */
    var menuOpen by mutableStateOf(false)

    /** True when at least one page sits above the tabs and is not already closing. */
    val canPop: Boolean get() = _stack.any { !it.closing }

    /** Index in [stack] of the highest page that fully covers what is below, or -1. */
    val coverIndex: Int get() = _stack.indexOfLast { it.settled && !it.closing && !it.peeking }

    fun push(key: String, content: @Composable (NavController) -> Unit) {
        val top = _stack.lastOrNull { !it.closing }
        if (top != null && top.route.key == key) return
        _stack.add(Entry(nextId++, PageRoute(key, content)))
    }

    /** Closes the top page. False when there is none. */
    fun pop(): Boolean {
        val top = _stack.lastOrNull { !it.closing } ?: return false
        top.closing = true
        top.backDragging = false
        return true
    }

    /** Closes the page [key], wherever it is in the stack. */
    fun close(key: String) {
        _stack.filter { it.route.key == key }.forEach { it.closing = true }
    }

    /** True when [back] has something to do. False on the main page with a new chat: the system then leaves the app. */
    val canGoBack: Boolean get() = canPop || menuOpen || selectedTab != AppTab.Home || home.chatId != null

    /**
     * One step back, the same for the button, the gesture, Escape and the mouse: the page on top closes, then the side menu, then the
     * chat open on the main page makes way for a new one, then any other tab goes back to the main page.
     */
    fun back(): Boolean = when {
        pop() -> true
        menuOpen -> {
            menuOpen = false
            true
        }
        selectedTab != AppTab.Home -> {
            chosenTab = AppTab.Home
            true
        }
        home.chatId != null -> {
            home.open(null)
            true
        }
        else -> false
    }

    /** The back gesture moves: the top page follows it. */
    fun backProgress(progress: Float, fromLeft: Boolean) {
        val top = _stack.lastOrNull { !it.closing } ?: return
        top.backDragging = true
        top.backFromLeft = fromLeft
        top.back = progress.coerceIn(0f, 1f)
    }

    /** The back gesture is abandoned: the top page goes back into place. */
    fun backCancelled() {
        _stack.lastOrNull { !it.closing }?.backDragging = false
    }

    fun popToRoot() {
        for (e in _stack) e.closing = true
    }

    internal fun remove(id: Long) {
        _stack.removeAll { it.id == id }
    }

    fun selectTab(tab: AppTab) {
        chosenTab = tab
        menuOpen = false
        popToRoot()
    }

    /** True while the chats are listed next to the open one. Null until the window has been measured. */
    internal var paneState by mutableStateOf<Boolean?>(null)
    val twoPane: Boolean get() = paneState == true
}

val LocalNavController = staticCompositionLocalOf<NavController> {
    error("NavController is not provided")
}

@Composable
fun currentNav(): NavController = LocalNavController.current
