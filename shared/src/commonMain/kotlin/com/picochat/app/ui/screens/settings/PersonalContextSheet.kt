// The person's name and how they want to be answered, with what the AI receives.
package com.picochat.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.DEFAULT_SYSTEM_PROMPT
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.PersonalContext
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.theme.leaveOnOutsideTouch

/** The row that opens [PersonalContextSheet], with what is set now. */
@Composable
fun PersonalContextRow(onClick: () -> Unit) {
    val set = listOf(Prefs.userName.value.trim(), PersonalContext.ownInstructions().replace('\n', ' '))
        .filter { it.isNotEmpty() }.joinToString(" · ")
    SettingActionRow(
        Icons.Rounded.Badge, tr("pc_title"),
        subtitle = set.ifEmpty { tr("pc_sub") }.let { if (it.length > 90) it.take(90).trimEnd() + "…" else it },
        onClick = onClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalContextSheet(onDismiss: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var name by rememberSaveable { mutableStateOf(Prefs.userName.value) }
    var text by rememberSaveable { mutableStateOf(PersonalContext.ownInstructions()) }
    var shown by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = s.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
            // Only the fields scroll: Save stays in sight.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(tr("pc_title"), style = t.titleLarge, fontWeight = FontWeight.ExtraBold)
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth().leaveOnOutsideTouch(),
                    label = { Text(tr("ap_name")) }, singleLine = true, shape = RoundedCornerShape(20.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("pc_how"), style = t.titleMedium, fontWeight = FontWeight.Bold)
                        Text(tr("inst_sub"), style = t.bodySmall, color = s.onSurfaceVariant)
                    }
                    if (text.isNotEmpty()) M3Chip(tr("inst_reset"), selected = false, onSelected = { text = "" })
                }
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().leaveOnOutsideTouch(),
                    placeholder = { Text(tr("cs_system_prompt_hint")) },
                    minLines = 3, maxLines = 8, shape = RoundedCornerShape(24.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).map { tr("inst_s$it") }.forEach { line ->
                        M3Chip(line, selected = line in text, onSelected = { add ->
                            text = if (add) (text.trim() + "\n" + line).trim() else text.replace(line, "").replace("\n\n", "\n").trim()
                        })
                    }
                }
                M3Chip(tr("pc_preview"), selected = shown, onSelected = { shown = it })
                AnimatedVisibility(shown) { Received(name.trim(), text.trim()) }
            }
            M3DialogButtons(
                tr("cancel"), onDismiss,
                tr("save"), {
                    PersonalContext.rename(name)
                    Prefs.systemPrompt.set(text.trim().ifEmpty { DEFAULT_SYSTEM_PROMPT })
                    onDismiss()
                },
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/** What goes to the AI with every question, with the name and instructions being written. */
@Composable
private fun Received(name: String, instructions: String) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val items by MemoryStore.items.collectAsState()
    val limit = rememberRecommended().value?.forEffort?.memories
    // Read so the preview follows a change of the list.
    val facts = if (items.isEmpty()) emptyList() else PersonalContext.of(if (Prefs.memoryLimit.isAuto) limit ?: 0 else Prefs.memoryLimit.value).facts
    val on = Prefs.memoryEnabled.value
    val lines = buildList {
        if (on && name.isNotEmpty()) add("${tr("ap_name")} : $name")
        if (on && facts.isNotEmpty()) {
            add(tr("pc_preview_memories", mapOf("n" to "${facts.size}")))
            facts.forEach { add("• $it") }
        }
        if (instructions.isNotEmpty()) {
            add(tr("pc_how") + " :")
            add(instructions)
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(s.surfaceContainerHigh).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SelectionContainer { Text(lines.joinToString("\n").ifEmpty { tr("pc_preview_none") }, style = t.bodySmall) }
        if (!on) Text(tr("pc_preview_off"), style = t.bodySmall, color = s.error)
    }
}
