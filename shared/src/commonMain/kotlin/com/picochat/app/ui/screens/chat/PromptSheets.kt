package com.picochat.app.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.domain.PromptLibrary
import com.picochat.app.domain.SavedPrompt
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.components.staggerDelay
import com.picochat.app.ui.theme.m3Clickable

private val icons: Map<String, ImageVector> = mapOf(
    "summarize" to Icons.Rounded.Summarize,
    "translate" to Icons.Rounded.Translate,
    "fix" to Icons.Rounded.Spellcheck,
    "rewrite" to Icons.Rounded.AutoFixHigh,
    "explain" to Icons.Rounded.School,
    "mail" to Icons.Rounded.Mail,
    "ideas" to Icons.Rounded.Lightbulb,
    "plan" to Icons.Rounded.Checklist,
    "compare" to Icons.AutoMirrored.Rounded.CompareArrows,
    "quiz" to Icons.Rounded.Quiz,
    "code" to Icons.Rounded.Code,
)

private fun iconOf(p: SavedPrompt) = icons[p.id.removePrefix("builtin:")] ?: Icons.Rounded.Bookmark

/** Every ready-made prompt: a press puts it in the message field. The person's own can be changed and deleted. */
@Composable
internal fun PromptsSheet(onPick: (SavedPrompt) -> Unit, onDismiss: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var editing by remember { mutableStateOf<SavedPrompt?>(null) }
    val list = PromptLibrary.all()
    ChatSheet(onDismiss) {
        SheetTitle(tr("prompts_title")) {
            M3BarAction(Icons.Rounded.Add, tr("prompts_new"), onClick = { editing = SavedPrompt(title = "", text = "") }, index = 0, groupSize = 1)
        }
        Text(tr("prompts_sub"), Modifier.padding(start = 4.dp, bottom = 12.dp), style = t.bodySmall, color = s.onSurfaceVariant)
        LazyColumn {
            itemsIndexed(list, key = { _, p -> p.id }) { i, p ->
                FadeSlideIn(Modifier.animateItem(), delayMs = staggerDelay(i)) {
                    M3SegmentTile(i, list.size) {
                        Row(
                            Modifier.fillMaxWidth().m3Clickable(onClick = { onPick(p) }).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val own = PromptLibrary.isOwn(p)
                            M3CookieBadge(color = if (own) s.tertiaryContainer else s.secondaryContainer, size = 42.dp) {
                                Icon(iconOf(p), contentDescription = null, tint = if (own) s.onTertiaryContainer else s.onSecondaryContainer, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(p.title, style = t.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(p.text.trim(), style = t.bodySmall, color = s.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (own) IconButton(onClick = { editing = p }) { Icon(Icons.Rounded.Edit, contentDescription = tr("edit"), tint = s.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { PromptDialog(it) { editing = null } }
}

/** A new prompt, or one to change. */
@Composable
internal fun PromptDialog(prompt: SavedPrompt, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(prompt.title) }
    var text by remember { mutableStateOf(prompt.text) }
    val known = remember { PromptLibrary.own().any { it.id == prompt.id } }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Bookmark, contentDescription = null) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr(if (known) "edit" else "prompts_new"), Modifier.weight(1f))
                if (known) {
                    IconButton(onClick = {
                        PromptLibrary.delete(prompt.id)
                        onDismiss()
                    }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = tr("delete"), tint = MaterialTheme.colorScheme.error) }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    title, { title = it }, Modifier.fillMaxWidth(), label = { Text(tr("prompts_name")) },
                    singleLine = true, shape = RoundedCornerShape(20.dp),
                )
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), label = { Text(tr("prompts_text")) },
                    minLines = 3, maxLines = 8, shape = RoundedCornerShape(20.dp),
                )
            }
        },
        confirmButton = {
            M3DialogButtons(
                tr("cancel"), onDismiss,
                tr("save"), {
                    PromptLibrary.save(prompt.copy(title = title.trim(), text = text.trim()))
                    onDismiss()
                },
                confirmEnabled = title.isNotBlank() && text.isNotBlank(),
            )
        },
    )
}

/** What the AI must do in this chat only. */
@Composable
internal fun ChatInstructionsDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("chat_instructions")) },
        text = {
            Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("chat_instructions_sub"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text(tr("chat_instructions_hint")) },
                    minLines = 3, maxLines = 8, shape = RoundedCornerShape(20.dp),
                )
            }
        },
        confirmButton = {
            M3DialogButtons(tr("cancel"), onDismiss, tr("save"), {
                onSave(text.trim())
                onDismiss()
            })
        },
    )
}

/** The prompts that match what is typed after "/", above the message field. */
@Composable
internal fun PromptSuggestions(query: String, onPick: (SavedPrompt) -> Unit) {
    val s = MaterialTheme.colorScheme
    val found = PromptLibrary.search(query)
    if (found.isEmpty()) return
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 232.dp).padding(bottom = 4.dp).clip(RoundedCornerShape(20.dp)).background(s.surfaceContainerHighest)) {
        items(found, key = { it.id }) { p ->
            Row(
                Modifier.fillMaxWidth().animateItem().m3Clickable(onClick = { onPick(p) }).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(iconOf(p), contentDescription = null, tint = s.primary, modifier = Modifier.size(20.dp))
                Text(p.title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    p.text.trim(), Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
