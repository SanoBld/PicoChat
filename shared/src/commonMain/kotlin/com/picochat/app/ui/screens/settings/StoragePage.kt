// What PicoChat keeps on the device: total, models, chats, memory, the biggest items, and how to free space.
// Ported from Flutter: lib/screens/settings/storage_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.runtime.MutableState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.ResetManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.LogoBadge
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3LinearProgress
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.M3Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A question before something is deleted. [word] must be typed first for the ones that erase everything. */
private class Confirm(val title: String, val body: String, val word: String? = null, val action: () -> Unit)

@Composable
fun StoragePage(nav: NavController, tab: MutableState<String> = remember { SettingsTabs.start("storage") }) {
    val s = MaterialTheme.colorScheme
    val installed by ModelManager.installed.collectAsState()
    val chats by ChatStore.chats.collectAsState()
    val memories by MemoryStore.items.collectAsState()
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    // Size of each chat, counted away from the screen: a long history takes a moment.
    val chatSizes by produceState(emptyMap<String, Long>(), chats) {
        value = withContext(Dispatchers.Default) {
            chats.associate { it.id to AppJson.encodeToString(Conversation.serializer(), it).encodeToByteArray().size.toLong() }
        }
    }
    val models = installed.sortedByDescending { it.sizeBytes }
    val topChats = chats.sortedByDescending { chatSizes[it.id] ?: 0 }.take(8)
    val parts = listOf(
        Part(tr("nav_models"), installed.sumOf { it.sizeBytes }, s.primary),
        Part(tr("st_chats"), chatSizes.values.sum(), s.tertiary),
        Part(tr("st_memory"), memories.sumOf { it.text.encodeToByteArray().size + 1L }, s.outline),
    )

    SettingsPageFrame(nav, tr("set_storage"), tabs = "storage", tab = tab) {
        // settings-tab: contents
        if (tab.value == "contents") {
            TotalCard(parts)
            if (models.isNotEmpty()) SettingsSection("${tr("st_models_list")} · ${models.size}") {
                models.forEach { m ->
                    row {
                        StorageRow(
                            title = m.displayName,
                            subtitle = if (m.quant.isEmpty()) m.fileName else "${m.quant} · ${m.fileName}",
                            bytes = m.sizeBytes, biggest = models.first().sizeBytes, color = s.primary,
                            badge = {
                                val logo = makerLogo(m.displayName)
                                if (logo != null) LogoBadge(logo, Icons.Rounded.Memory, 40.dp)
                                else M3CookieBadge(s.primaryContainer, size = 40.dp) { Icon(Icons.Rounded.Memory, null, Modifier.size(20.dp), tint = s.onPrimaryContainer) }
                            },
                            onDelete = { confirm = Confirm(m.displayName, tr("st_delete_model_q")) { ModelManager.delete(m) } },
                        )
                    }
                }
            }
            if (topChats.isNotEmpty()) SettingsSection("${tr("st_top_chats")} · ${chats.size}") {
                topChats.forEach { c ->
                    row {
                        val title = c.title.ifEmpty { "PicoChat" }
                        StorageRow(
                            title = title,
                            subtitle = "${c.messages.size}",
                            bytes = chatSizes[c.id] ?: 0, biggest = chatSizes[topChats.first().id] ?: 0, color = s.tertiary,
                            badge = {
                                M3CookieBadge(s.tertiaryContainer, size = 40.dp) { Icon(Icons.Rounded.ChatBubble, null, Modifier.size(18.dp), tint = s.onTertiaryContainer) }
                            },
                            onDelete = { confirm = Confirm(title, tr("delete_chat_body")) { ChatStore.delete(c.id) } },
                        )
                    }
                }
            }
        }
        // settings-tab: clean
        if (tab.value == "clean") {
            SettingsSection(tr("st_clean")) {
                row {
                    SettingActionRow(
                        Icons.Rounded.CleaningServices, tr("st_clear_partials"), subtitle = tr("st_clear_partials_sub"),
                        onClick = {
                            ModelManager.clearPartials()
                            M3Overlay.toast(tr("st_cleaned"), M3Haptic.Success)
                        },
                    )
                }
                row {
                    SettingActionRow(
                        Icons.Rounded.DeleteSweep, tr("st_clear_chats"), subtitle = tr("st_clear_chats_sub"),
                        danger = true, enabled = chats.isNotEmpty(),
                        onClick = { confirm = Confirm(tr("st_clear_chats"), tr("st_clear_chats_q")) { ResetManager.eraseChats() } },
                    )
                }
            }
            SettingsSection(tr("set_danger")) {
                row {
                    SettingActionRow(
                        Icons.Rounded.FormatPaint, tr("reset_appearance"), subtitle = tr("reset_appearance_sub"),
                        onClick = { confirm = Confirm(tr("reset_appearance"), tr("reset_settings_body")) { Prefs.resetAppearance() } },
                    )
                }
                row {
                    SettingActionRow(
                        Icons.Rounded.DeleteForever, tr("reset_all"), subtitle = tr("reset_all_sub"), danger = true,
                        onClick = {
                            val body = listOf("reset_all_1", "reset_all_2", "reset_all_3").joinToString("\n\n") { tr(it) }
                            confirm = Confirm(tr("reset_all"), body, word = "RESET") { ResetManager.resetAll() }
                        },
                    )
                }
            }
        }
    }

    confirm?.let { c ->
        var typed by remember(c) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirm = null },
            icon = { Icon(Icons.Rounded.WarningAmber, null) },
            title = { Text(c.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(c.body)
                    if (c.word != null) {
                        OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), placeholder = { Text(c.word) }, singleLine = true, shape = RoundedCornerShape(20.dp))
                    }
                }
            },
            confirmButton = {
                M3DialogButtons(
                    tr("cancel"), { confirm = null },
                    tr("delete"), {
                        c.action()
                        confirm = null
                    },
                    confirmEnabled = c.word == null || typed == c.word,
                    destructive = true,
                )
            },
        )
    }
}

private class Part(val label: String, val bytes: Long, val color: Color)

/** Total that counts up, with a bar cut in one colour per kind of data. */
@Composable
private fun TotalCard(parts: List<Part>) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val total = parts.sumOf { it.bytes }
    val still = LocalReducedMotion.current
    val grow = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(800, easing = M3Motion.EaseOutCubic)) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(s.primaryContainer).padding(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            M3CookieBadge(s.primary) { Icon(Icons.Rounded.Storage, null, tint = s.onPrimary) }
            Text(tr("st_total"), style = t.titleSmall, fontWeight = FontWeight.ExtraBold, color = s.onPrimaryContainer)
        }
        Text(
            formatBytes((total * grow.value.toDouble()).toLong()), Modifier.padding(top = 12.dp, bottom = 14.dp),
            style = t.displaySmall, fontWeight = FontWeight.ExtraBold, color = s.onPrimaryContainer,
        )
        Row(
            Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).background(s.surface.copy(alpha = 0.5f)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // A chat history beside models of several GB would be thinner than a pixel: keep it visible.
            parts.filter { it.bytes > 0 }.forEach { p ->
                Box(Modifier.weight((p.bytes.toFloat() / total).coerceAtLeast(0.015f)).fillMaxHeight().background(p.color))
            }
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            parts.forEach { p ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(p.color, CircleShape))
                    Text("${p.label} · ${formatBytes(p.bytes)}", style = t.labelMedium, color = s.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
private fun StorageRow(
    title: String,
    subtitle: String,
    bytes: Long,
    biggest: Long,
    color: Color,
    badge: @Composable () -> Unit,
    onDelete: () -> Unit,
) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        badge()
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.titleSmall, fontWeight = FontWeight.ExtraBold)
                Text(formatBytes(bytes), style = t.labelLarge, fontWeight = FontWeight.ExtraBold, color = color)
            }
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.bodySmall, color = s.onSurfaceVariant)
            M3LinearProgress(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                value = if (biggest > 0) (bytes.toFloat() / biggest).coerceIn(0.02f, 1f) else 0f, minHeight = 8.dp, color = color,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.DeleteOutline, tr("delete"), tint = s.onSurfaceVariant) }
    }
}
