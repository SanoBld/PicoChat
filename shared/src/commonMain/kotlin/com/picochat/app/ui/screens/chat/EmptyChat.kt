package com.picochat.app.ui.screens.chat

import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextAlign
import com.picochat.app.core.M3Haptic
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MorphSurface
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.Project
import com.picochat.app.data.sync.SyncService
import com.picochat.app.domain.LocationService
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.M3PressRow
import com.picochat.app.ui.components.PicoAvatar
import com.picochat.app.ui.components.clipboardText
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.screens.settings.CloudProviderLogo
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.util.nowMillis
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime

private const val MAX_IDEAS = 4
private const val MAX_CLIPBOARD = 1500

internal class Idea(val icon: ImageVector, val text: String)

/** Start of a chat: Pico, a greeting, a few ideas, and where the messages go. The chats to continue are in the list. */
@Composable
internal fun EmptyChat(
    canChat: Boolean,
    onSuggest: (String) -> Unit,
    onOpenModels: () -> Unit,
    project: Project? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val now = remember { localNow() }
    val name = Prefs.userName.value.trim()
    val chats by ChatStore.chats.collectFlowAsState()
    val memories by MemoryStore.items.collectFlowAsState()
    val place by LocationService.state.collectFlowAsState()
    val city = place.label?.takeIf { Prefs.locationEnabled.value }
    val web = Prefs.webSearch.value
    val facts = if (Prefs.memoryEnabled.value) memories.map { it.text } else emptyList()
    val usual = remember(chats, facts, city, web) { ideasFor(now, city, chats.filter { it.projectId.isEmpty() }, facts, web) }
    // In a project, the questions written for it
    val ideas = project?.prompts?.takeIf { it.isNotEmpty() }?.map { Idea(Icons.Rounded.Lightbulb, it) } ?: usual

    BoxWithConstraints(Modifier.fillMaxSize().rightClickOrHold { at -> openIdeasMenu(at, canChat, ideas, onSuggest, onOpenModels) }) {
        val wide = maxWidth >= 560.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PicoAvatar(size = 56.dp)
            Text(
                buildAnnotatedString {
                    if (!canChat) append(tr("no_model_title"))
                    else if (project != null) append("${project.icon} ${project.name}")
                    else {
                        append(tr(greetingKey(now.hour)))
                        if (name.isNotEmpty()) withStyle(SpanStyle(color = scheme.primary)) { append(", $name") }
                    }
                },
                Modifier.padding(top = 16.dp).widthIn(max = 480.dp),
                style = type.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            if (!canChat) {
                Text(tr("no_model_sub"), Modifier.padding(top = 8.dp).widthIn(max = 480.dp), style = type.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                M3LabelButton(tr("get_model"), onClick = onOpenModels, icon = Icons.Rounded.Download, modifier = Modifier.padding(top = 22.dp))
                return@Column
            }
            Column(Modifier.padding(top = 28.dp).widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ideas.take(if (wide) 4 else 3).chunked(if (wide) 2 else 1).forEach { pair ->
                    M3PressRow(Modifier.fillMaxWidth(), spacing = 8.dp, expandedRatio = 0.06f) {
                        for (idea in pair) IdeaCard(idea, Modifier.weight(1f)) { onSuggest(idea.text) }
                    }
                }
            }
            InUse(city, memories.size.takeIf { Prefs.memoryEnabled.value } ?: 0)
        }
    }
}

@Composable
private fun IdeaCard(idea: Idea, modifier: Modifier, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    M3MorphSurface(
        rest = M3Corners.all(24.dp),
        pressed = M3Corners.all(14.dp),
        color = s.surfaceContainer,
        padding = PaddingValues(horizontal = 16.dp),
        haptic = M3Haptic.Light,
        onClick = onClick,
        contentAlignment = Alignment.CenterStart,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(idea.icon, contentDescription = null, tint = s.primary, modifier = Modifier.size(20.dp))
            Text(
                idea.text, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Honest about where the messages go, on one line. A press unfolds the rest: the model, the web, the place, the memory
 * and the synced devices.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InUse(city: String?, memories: Int) {
    val s = MaterialTheme.colorScheme
    val cloud = CloudStore.active()
    val sync by SyncService.config.collectFlowAsState()
    val devices by SyncService.devices.collectFlowAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "inUse")
    Row(
        Modifier.padding(top = 16.dp).m3Clickable(onClick = { open = !open }, shape = CircleShape).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (cloud != null) Icons.Rounded.Cloud else Icons.Rounded.Lock, contentDescription = null, tint = s.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Text(
            tr(if (cloud != null) "home_hint_cloud" else if (Prefs.cloudEnabled.value) "home_hint_local_cloud" else "home_hint_local"),
            Modifier.padding(horizontal = 6.dp).weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
        )
        Icon(Icons.Rounded.ExpandMore, contentDescription = tr("see_more"), tint = s.onSurfaceVariant, modifier = Modifier.size(16.dp).rotate(turn))
    }
    AnimatedVisibility(open) {
        FlowRow(
            Modifier.padding(top = 4.dp).widthIn(max = 640.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (cloud != null) Pill(Icons.Rounded.Cloud, cloud.displayName) { CloudProviderLogo(cloud.provider, size = 15.dp) }
            else ModelManager.activeModel()?.let { Pill(Icons.Rounded.Smartphone, it.displayName) }
            if (Prefs.webSearch.value) Pill(Icons.Rounded.Public, tr("pill_web"))
            if (!city.isNullOrEmpty()) Pill(Icons.Rounded.Place, city)
            if (memories > 0) Pill(Icons.Rounded.Psychology, if (memories == 1) tr("pill_memory_one") else tr("pill_memories", mapOf("n" to "$memories")))
            if (sync.enabled) {
                val linked = devices.count { it.connected }
                if (linked > 0) Pill(Icons.Rounded.Sync, tr("sync_pill_n", mapOf("n" to "$linked")))
                else if (sync.open) Pill(Icons.Rounded.SyncDisabled, tr("sync_pill_wait"), Modifier.alpha(0.55f))
            }
        }
    }
}

@Composable
private fun Pill(icon: ImageVector, label: String, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null) {
    val s = MaterialTheme.colorScheme
    Row(
        modifier.clip(CircleShape).background(s.surfaceContainerHigh).padding(start = 9.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) leading() else Icon(icon, contentDescription = null, tint = s.primary, modifier = Modifier.size(15.dp))
        Text(
            label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = s.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** Right click on a computer, long press on a phone: the ideas and what can be done with the clipboard. */
private fun openIdeasMenu(at: Offset, canChat: Boolean, ideas: List<Idea>, onSuggest: (String) -> Unit, onOpenModels: () -> Unit) {
    val copied = clipboardText().trim().take(MAX_CLIPBOARD)
    fun onClipboard(icon: ImageVector, key: String) = M3MenuItem(tr(key), icon, onTap = { onSuggest("${tr("${key}_p")}\n\n$copied") })
    showM3Menu(
        listOf(
            if (canChat) ideas.map { M3MenuItem(it.text, it.icon, onTap = { onSuggest(it.text) }) } else emptyList(),
            if (canChat && copied.isNotEmpty()) {
                listOf(
                    onClipboard(Icons.Rounded.Summarize, "clip_summarize"),
                    onClipboard(Icons.Rounded.Translate, "clip_translate"),
                    onClipboard(Icons.Rounded.Lightbulb, "clip_explain"),
                )
            } else emptyList(),
            listOf(M3MenuItem(tr("get_model"), Icons.Rounded.Memory, onTap = onOpenModels)),
        ),
        at = at,
    )
}

/** Calls [onOpen] with the place in the window of a right click or a long press on an empty spot. */
@Composable
private fun Modifier.rightClickOrHold(onOpen: (Offset) -> Unit): Modifier {
    val open by rememberUpdatedState(onOpen)
    var origin by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { origin = it.positionInWindow() }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) open(origin + e.changes.first().position)
                }
            }
        }
        .pointerInput(Unit) { detectTapGestures(onLongPress = { open(origin + it) }) }
}

// ── What to show ─────────────────────────────────────────────────────────────

internal fun localNow(): LocalDateTime = local(nowMillis())

private fun local(ms: Long): LocalDateTime = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.currentSystemDefault())

internal fun greetingKey(hour: Int): String = when {
    hour >= 23 || hour < 5 -> "greet_night"
    hour < 12 -> "greet_morning"
    hour < 18 -> "greet_afternoon"
    else -> "greet_evening"
}

/**
 * Ideas from the time, the place, the memory, the last chats and the web search: at most three of them,
 * then the general ones, which turn every day.
 */
internal fun ideasFor(now: LocalDateTime, place: String?, chats: List<Conversation>, facts: List<String>, web: Boolean): List<Idea> {
    val weekend = now.date.dayOfWeek.isoDayNumber >= 6
    val day = now.dayOfYear
    val city = place?.substringBefore(',')?.trim().orEmpty()
    val first = when {
        now.hour >= 23 || now.hour < 5 -> Idea(Icons.Rounded.Bedtime, tr("s_night_story"))
        now.hour < 11 -> Idea(Icons.Rounded.WbSunny, tr("s_morning_plan"))
        now.hour < 18 && weekend -> Idea(Icons.Rounded.Hiking, tr("s_weekend"))
        now.hour < 18 -> Idea(Icons.Rounded.CenterFocusStrong, tr("s_afternoon_focus"))
        else -> Idea(Icons.Rounded.Spa, tr("s_evening_relax"))
    }
    val others = buildList {
        if (city.isNotEmpty()) {
            add(Idea(Icons.Rounded.Place, tr("s_place", mapOf("city" to city))))
            add(Idea(Icons.Rounded.WbCloudy, tr("s_weather", mapOf("city" to city))))
            add(Idea(Icons.Rounded.Image, tr("s_image", mapOf("city" to city))))
        }
        chats.firstOrNull { it.title.trim().length in 4..60 && it.messages.size >= 2 }?.let {
            add(Idea(Icons.Rounded.History, tr("s_topic", mapOf("topic" to it.title.trim()))))
        }
        if (web) add(Idea(Icons.Rounded.Newspaper, tr("s_news")))
        if (facts.isNotEmpty()) add(Idea(Icons.Rounded.Psychology, tr("s_memory")))
        facts.filter { it.length > 12 }.let { long ->
            if (long.isNotEmpty()) {
                val f = long[day % long.size]
                add(Idea(Icons.Rounded.Lightbulb, tr("s_fact", mapOf("fact" to if (f.length > 60) f.take(57) + "…" else f))))
            }
        }
    }.sortedBy { (it.text.hashCode() xor day).mod(97) }
    val general = listOf(
        Icons.Rounded.Science to "suggest_1",
        Icons.Rounded.AutoStories to "suggest_2",
        Icons.Rounded.Restaurant to "suggest_3",
        Icons.Rounded.Code to "suggest_4",
    )
    val rest = general.indices.map { general[(it + day) % general.size] }.map { (icon, key) -> Idea(icon, tr(key)) }
    return (listOf(first) + others.take(2) + rest).distinctBy { it.text }.take(MAX_IDEAS)
}
