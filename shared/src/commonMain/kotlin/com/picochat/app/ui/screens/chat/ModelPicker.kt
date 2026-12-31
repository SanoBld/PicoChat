// The AI picker of the top bar: the AIs on one side, what the pointed one can and cannot do on the other. On a
// phone it is a sheet, and each AI opens its own list.
package com.picochat.app.ui.screens.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.Abilities
import com.picochat.app.domain.Ability
import com.picochat.app.domain.Can
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.Skill
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.AbilityList
import com.picochat.app.ui.components.BrandIcon
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.icon
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.screens.settings.logo
import com.picochat.app.ui.theme.m3Clickable

/** One AI of the picker. */
private class Choice(
    val id: String,
    val name: String,
    val place: String,
    val logo: String?,
    val selected: Boolean,
    val abilities: List<Ability>,
    val pick: () -> Unit,
)

@Composable
private fun choices(): List<Choice> {
    val installed by ModelManager.installed.collectAsState()
    val accounts by CloudStore.accounts.collectAsState()
    val cloudOn = Prefs.cloudEnabled.value
    val active = CloudStore.active()?.id
    val here = tr("picker_device")
    val local = installed.map { m ->
        Choice(
            m.id, m.displayName, "$here · ${formatBytes(m.sizeBytes)}", makerLogo(m.displayName),
            active == null && m.id == Prefs.activeModelId.value, remember(m.id, installed) { Abilities.of(m) },
        ) {
            CloudStore.clearActive()
            ModelManager.setActive(m.id)
        }
    }
    val cloud = remember(accounts, cloudOn) { if (cloudOn) CloudStore.chatModels() else emptyList() }.map { m ->
        Choice(m.id, m.displayName, m.subtitle, makerLogo(m.info.id) ?: m.provider.logo, m.id == active, Abilities.of(m)) { CloudStore.select(m.id) }
    }
    return local + cloud
}

/** What tells two AIs apart at a glance. */
private val telling = listOf(Skill.SEE, Skill.DRAW, Skill.CODE, Skill.REASON, Skill.OFFLINE)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelPicker(onOpenModels: () -> Unit, onDismiss: () -> Unit) {
    val window = LocalWindowInfo.current.containerDpSize
    val all = choices()
    val store = {
        onDismiss()
        onOpenModels()
    }
    if (window.width < 600.dp) {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.heightIn(max = window.height * 0.8f).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                var open by remember { mutableStateOf<String?>(null) }
                Title()
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    all.forEach { c ->
                        ChoiceRow(c, onPick = { c.pick(); onDismiss() }) {
                            IconButton(onClick = { open = if (open == c.id) null else c.id }) {
                                Icon(if (open == c.id) Icons.Rounded.ExpandLess else Icons.Rounded.Info, tr("picker_details"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        AnimatedVisibility(open == c.id) { AbilityList(c.abilities, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) }
                    }
                    if (all.isEmpty()) Empty()
                }
                StoreButton(store)
            }
        }
    } else {
        val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
        Popup(remember(gap) { Below(gap) }, onDismiss, PopupProperties(focusable = true)) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 8.dp) {
                var pointed by remember { mutableStateOf<String?>(null) }
                val shown = all.firstOrNull { it.id == pointed } ?: all.firstOrNull { it.selected } ?: all.firstOrNull()
                val tall = minOf(520.dp, window.height * 0.8f)
                Row(Modifier.heightIn(max = tall).padding(10.dp)) {
                    Column(Modifier.width(300.dp)) {
                        Title()
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            all.forEach { c ->
                                val source = remember { MutableInteractionSource() }
                                val hovered by source.collectIsHoveredAsState()
                                LaunchedEffect(hovered) { if (hovered) pointed = c.id }
                                ChoiceRow(c, Modifier.hoverable(source), onPick = { c.pick(); onDismiss() }) {
                                    // A tablet has no pointer to hover with: this shows the list without picking.
                                    IconButton(onClick = { pointed = c.id }) {
                                        Icon(
                                            Icons.Rounded.Info, tr("picker_details"),
                                            tint = if (shown?.id == c.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        )
                                    }
                                }
                            }
                            if (all.isEmpty()) Empty()
                        }
                        StoreButton(store)
                    }
                    if (shown != null) {
                        Surface(Modifier.padding(start = 10.dp).width(280.dp), RoundedCornerShape(22.dp), MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                                Text(shown.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(shown.place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                AbilityList(shown.abilities, Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Under what opened it, or above when there is no room, and never out of the window. */
private class Below(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left.coerceAtMost(windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)
        val under = anchorBounds.bottom + gap
        val y = if (under + popupContentSize.height <= windowSize.height) under else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(gap)
        return IntOffset(x, y)
    }
}

@Composable
private fun Title() {
    Text(tr("picker_title"), Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
}

@Composable
private fun Empty() {
    Text(tr("picker_empty"), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun StoreButton(onClick: () -> Unit) {
    M3LabelButton(tr("see_more"), onClick, Modifier.fillMaxWidth().padding(top = 8.dp), M3ButtonKind.Tonal, Icons.Rounded.Storefront, expand = true, height = 48.dp)
}

@Composable
private fun ChoiceRow(c: Choice, modifier: Modifier = Modifier, onPick: () -> Unit, trailing: @Composable () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val shape = RoundedCornerShape(18.dp)
    Surface(modifier.fillMaxWidth().padding(vertical = 1.dp), shape, if (c.selected) s.secondaryContainer else s.surfaceContainerLow) {
        Row(Modifier.m3Clickable(onClick = onPick, shape = shape).padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (c.selected) Icon(Icons.Rounded.CheckCircle, null, Modifier.size(22.dp), tint = s.primary)
            else BrandIcon(c.logo, Icons.Rounded.Smartphone, size = 22.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(c.name, style = t.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(c.place, style = t.bodySmall, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    telling.mapNotNull { skill -> c.abilities.firstOrNull { it.skill == skill && it.can == Can.YES } }
                        .forEach { Icon(it.skill.icon, tr(it.skill.key), Modifier.size(14.dp), tint = s.primary) }
                }
            }
            trailing()
        }
    }
}
