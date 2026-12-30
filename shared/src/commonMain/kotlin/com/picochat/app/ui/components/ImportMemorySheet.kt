// Copy a prompt to another AI, paste its answer, and save each line as a memory.
// Ported from Flutter: lib/widgets/import_memory_sheet.dart
package com.picochat.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.l10n.tr

private val bullet = Regex("""^\s*([-*•]|\d+[.)])\s*""")

/** One fact per line, without bullets or numbers. */
internal fun factsOf(text: String): List<String> =
    text.lines().map { it.replaceFirst(bullet, "").trim() }.filter { it.length >= 3 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportMemorySheet(onDismiss: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var text by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = s.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
        ) {
            Text(tr("im_title"), style = t.titleLarge, fontWeight = FontWeight.ExtraBold)
            Text("1. ${tr("im_step1")}", Modifier.padding(top = 14.dp, bottom = 8.dp), style = t.titleSmall)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(s.surfaceContainerHigh).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(tr("im_prompt"), maxLines = 4, overflow = TextOverflow.Ellipsis, style = t.bodySmall)
                M3LabelButton(
                    tr("im_copy"),
                    onClick = { M3Overlay.copy(tr("im_prompt"), tr("im_copied")) },
                    modifier = Modifier.align(Alignment.End),
                    kind = M3ButtonKind.Tonal,
                    icon = Icons.Rounded.ContentCopy,
                    height = 40.dp,
                )
            }
            Text("2. ${tr("im_step2")}", Modifier.padding(top = 16.dp, bottom = 8.dp), style = t.titleSmall)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(tr("im_hint")) },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            M3DialogButtons(
                dismissLabel = tr("cancel"),
                onDismiss = onDismiss,
                confirmLabel = tr("im_add"),
                onConfirm = {
                    val added = factsOf(text).count { MemoryStore.add(it) }
                    onDismiss()
                    M3Overlay.toast(tr("im_done", mapOf("n" to "$added")), M3Haptic.Success)
                },
                modifier = Modifier.padding(top = 12.dp),
                confirmEnabled = text.isNotBlank(),
            )
        }
    }
}
