package com.picochat.app.ui.screens.chat

import androidx.compose.foundation.clickable
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.files.openFile
import com.picochat.app.domain.DocStore
import com.picochat.app.domain.PromptLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.InputChip
import com.picochat.app.util.platformName
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.Attachment
import com.picochat.app.domain.Attachments
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.LocationService
import com.picochat.app.domain.VoiceInput
import com.picochat.app.domain.VoiceProblem
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.ChatToolsSheet
import com.picochat.app.ui.components.EffortPicker
import com.picochat.app.ui.screens.settings.SettingActionRow
import com.picochat.app.ui.screens.settings.SettingSwitchRow
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.leaveOnOutsideTouch
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.util.LocalFile
import com.picochat.app.util.clipboardFiles
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The message bar. On one line: "+" (files, web search, prompts, options), the text, the dictation, then the voice mode,
 * which makes way for send or stop. The text takes the whole width as soon as it needs a second line.
 */
@Composable
internal fun ChatComposer(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    files: List<Attachment>,
    onFilesChange: (List<Attachment>) -> Unit,
    onPasteFiles: (List<LocalFile>) -> Unit,
    enabled: Boolean,
    generating: Boolean,
    canSend: Boolean,
    /** Starts the dictation as soon as the screen opens (launcher shortcut). */
    dictateNow: Boolean,
    /** A question already sent is being changed. */
    editing: Boolean,
    onCancelEdit: () -> Unit,
    onPrompts: () -> Unit,
    onInstructions: () -> Unit,
    /** This chat has its own instructions. */
    instructed: Boolean,
    onSend: () -> Unit,
    onVoiceMode: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val dictating by VoiceInput.listening.collectFlowAsState()
    var mine by remember { mutableStateOf(false) } // the microphone was opened from here, not from the assistant
    var adding by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    var tools by remember { mutableStateOf(false) }
    var tall by remember { mutableStateOf(false) }
    if (value.text.isEmpty()) tall = false
    val write by rememberUpdatedState(onValueChange)
    val send by rememberUpdatedState(onSend)

    fun dictate() {
        scope.launch {
            mine = true
            val ok = VoiceInput.start(value.text) { write(TextFieldValue(it, TextRange(it.length))) }
            if (!ok) M3Overlay.toast(VoiceProblem.ofFailure().message)
        }
    }
    LaunchedEffect(dictateNow) { if (dictateNow && !VoiceInput.listening.value) dictate() }

    Box(Modifier.navigationBarsPadding().imePadding().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
        Column(
            Modifier.fillMaxWidth().leaveOnOutsideTouch().clip(RoundedCornerShape(28.dp)).background(scheme.surfaceContainerHigh)
                .animateContentSize().padding(6.dp),
        ) {
            if (dictating && mine) {
                DictationPanel(
                    onCancel = { scope.launch { VoiceInput.cancel() } },
                    onKeep = { scope.launch { VoiceInput.stop() } },
                    onSend = {
                        scope.launch {
                            VoiceInput.stop() // the last words arrive while it closes
                            send()
                        }
                    },
                )
                return@Column
            }
            PlaceChip()
            AnimatedVisibility(editing) { EditBanner(onCancelEdit) }
            PromptLibrary.command(value.text)?.takeIf { enabled && !editing }?.let { typed ->
                PromptSuggestions(typed) { onValueChange(TextFieldValue(it.text.withRoom(), TextRange(it.text.withRoom().length))) }
            }
            if (files.isNotEmpty()) AttachedFiles(files, onFilesChange)
            AnimatedVisibility(Prefs.webSearch.value) { WebChip() }
            MessageRow(
                tall = tall,
                start = { ToolButton(Icons.Rounded.Add, tr("composer_more"), enabled = enabled) {
                    focus.clearFocus()
                    adding = true
                } },
                field = { MessageField(value, onValueChange, enabled, onPasteFiles, onSend, onWrap = { tall = true }) },
                end = {
                    ToolButton(Icons.Rounded.MicNone, tr("voice_input"), enabled = enabled) { dictate() }
                    if (generating || value.text.isNotBlank()) SendButton(generating, canSend, onSend)
                    else VoiceButton(enabled) {
                        focus.clearFocus()
                        onVoiceMode()
                    }
                },
            )
        }
    }
    if (adding) {
        ComposerSheet(
            instructed = instructed,
            onDismiss = { adding = false },
            onFiles = { scope.launch { onFilesChange(files + Attachments.pick()) } },
            onPrompts = onPrompts,
            onInstructions = onInstructions,
            onAll = { tools = true },
        )
    }
    if (tools) {
        ChatToolsSheet(
            onDismiss = { tools = false },
            onLocation = { on -> if (on) scope.launch { LocationService.refresh() } else LocationService.clear() },
        )
    }
}

/** A prompt ends with a colon or a new line: what the person adds comes on its own line. */
internal fun String.withRoom(): String = if (isEmpty() || last().isWhitespace()) this else if (last() == ':') "$this\n\n" else "$this "

/** Tells that the question will be replaced, and lets the person give up. */
@Composable
private fun EditBanner(onCancel: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Edit, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
        Text(tr("edit_banner"), Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        ToolButton(Icons.Rounded.Close, tr("cancel"), onClick = onCancel)
    }
}

/** The text between the buttons, or above them when it is [tall]. The field stays the same one: it keeps the focus. */
@Composable
private fun MessageRow(tall: Boolean, start: @Composable () -> Unit, field: @Composable () -> Unit, end: @Composable () -> Unit) {
    Layout(listOf(start, field, { Row(verticalAlignment = Alignment.CenterVertically) { end() } }), Modifier.fillMaxWidth()) { (starts, fields, ends), c ->
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val left = starts.map { it.measure(loose) }.first()
        val right = ends.map { it.measure(loose) }.first()
        val side = 8.dp.roundToPx()
        val room = (if (tall) c.maxWidth - 2 * side else c.maxWidth - left.width - right.width).coerceAtLeast(0)
        val text = fields.first().measure(Constraints(minWidth = room, maxWidth = room))
        val buttons = maxOf(left.height, right.height)
        val height = if (tall) text.height + buttons else maxOf(text.height, buttons)
        layout(c.maxWidth, height) {
            if (tall) text.placeRelative(side, 0) else text.placeRelative(left.width, (height - text.height) / 2)
            left.placeRelative(0, height - (buttons + left.height) / 2)
            right.placeRelative(c.maxWidth - right.width, height - (buttons + right.height) / 2)
        }
    }
}

@Composable
private fun MessageField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    enabled: Boolean,
    onPasteFiles: (List<LocalFile>) -> Unit,
    onSend: () -> Unit,
    /** The text needs a second line. */
    onWrap: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        textStyle = style.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        maxLines = 6,
        onTextLayout = { if (it.lineCount > 1) onWrap() },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { inner ->
            Box(Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) {
                if (value.text.isEmpty()) {
                    Text(tr(if (enabled) "chat_hint" else "no_model_hint"), style = style, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                inner()
            }
        },
        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            when {
                e.type != KeyEventType.KeyDown -> false
                // Files copied in the file manager are attached, text is pasted as usual
                e.key == Key.V && (e.isCtrlPressed || e.isMetaPressed) -> {
                    val copied = clipboardFiles()
                    if (copied.isNotEmpty()) onPasteFiles(copied)
                    copied.isNotEmpty()
                }
                // Computers: Enter sends, Shift+Enter adds a line. Phones keep the new line key.
                e.key == Key.Enter && !e.isShiftPressed && platformName == "desktop" && Prefs.sendOnEnter.value -> {
                    onSend()
                    true
                }
                else -> false
            }
        },
    )
}

/** Says that the next answers search the web. A press stops that. */
@Composable
private fun WebChip() {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.padding(start = 6.dp, top = 4.dp, bottom = 2.dp).m3Clickable(onClick = { Prefs.webSearch.set(false) }, shape = CircleShape)
            .background(scheme.secondaryContainer).padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Public, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
        Text(tr("web_search"), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer)
        Icon(Icons.Rounded.Close, contentDescription = tr("web_off"), tint = scheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
    }
}

/** Behind "+": what can be added to a question, how much power it gets, and the way to every other setting. */
@Composable
private fun ComposerSheet(
    instructed: Boolean,
    onDismiss: () -> Unit,
    onFiles: () -> Unit,
    onPrompts: () -> Unit,
    onInstructions: () -> Unit,
    onAll: () -> Unit,
) {
    fun then(action: () -> Unit) = {
        onDismiss()
        action()
    }
    ChatSheet(onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SettingsSection("") {
                row { SettingActionRow(Icons.Rounded.AttachFile, tr("attach_file"), onClick = then(onFiles)) }
                row {
                    SettingSwitchRow(Icons.Rounded.Public, tr("web_search"), Prefs.webSearch.value, { Prefs.webSearch.set(it) }, subtitle = tr("composer_web_sub"))
                }
                row { SettingActionRow(Icons.Rounded.Bookmarks, tr("prompts_title"), onClick = then(onPrompts)) }
                row {
                    SettingActionRow(
                        Icons.Rounded.EditNote, tr("chat_instructions"), onClick = then(onInstructions),
                        trailing = if (instructed) ({ Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }) else null,
                    )
                }
            }
            Column {
                Text(
                    tr("power_title"), Modifier.padding(start = 16.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                )
                EffortPicker()
            }
            SettingsSection("") { row { SettingActionRow(Icons.Rounded.Tune, tr("composer_all"), onClick = then(onAll)) } }
        }
    }
}

/** A quiet icon button: no background until it is pressed. */
@Composable
internal fun ToolButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AppTooltip(label) {
        M3MorphSurface(
            rest = M3Corners.all(22.dp),
            pressed = M3Corners.all(10.dp),
            color = Color.Transparent,
            enabled = enabled,
            height = 44.dp,
            onClick = onClick,
            modifier = modifier.width(44.dp),
        ) {
            Icon(icon, contentDescription = label, tint = scheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f))
        }
    }
}

/** Talk with the voice: in the place of the send button while nothing is written. */
@Composable
private fun VoiceButton(enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AppTooltip(tr("vm_title")) {
        M3MorphSurface(
            rest = M3Corners.all(22.dp),
            pressed = M3Corners.all(10.dp),
            color = if (enabled) scheme.primary else scheme.surfaceContainerHighest,
            enabled = enabled,
            haptic = M3Haptic.Light,
            height = 44.dp,
            onClick = onClick,
            modifier = Modifier.width(44.dp),
        ) { Icon(Icons.Rounded.GraphicEq, contentDescription = tr("vm_title"), tint = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant) }
    }
}

/** Round to send, a squarer block to stop: the corners, the colour and the icon all morph. */
@Composable
private fun SendButton(generating: Boolean, canSend: Boolean, onSend: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    M3MorphSurface(
        rest = M3Corners.all(if (generating) 14.dp else 22.dp),
        pressed = M3Corners.all(10.dp),
        color = if (generating) scheme.tertiary else if (canSend) scheme.primary else scheme.surfaceContainerHighest,
        enabled = generating || canSend,
        haptic = M3Haptic.Light,
        height = 44.dp,
        onClick = { if (generating) ChatService.stop() else onSend() },
        modifier = Modifier.width(44.dp),
    ) {
        AnimatedContent(generating, transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) }, label = "send") { stopping ->
            Icon(
                if (stopping) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                contentDescription = tr(if (stopping) "stop" else "send"),
                tint = if (stopping) scheme.onTertiary else if (canSend) scheme.onPrimary else scheme.onSurfaceVariant,
            )
        }
    }
}

/** The place in use: it shows for a few seconds when it is found or changes, then folds away. */
@Composable
private fun PlaceChip() {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val state by LocationService.state.collectFlowAsState()
    val label = state.label.takeIf { Prefs.locationEnabled.value }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(label) {
        visible = label != null
        delay(PLACE_MS)
        visible = false
    }
    AnimatedVisibility(visible && label != null) {
        Row(
            Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                .m3Clickable(onClick = { scope.launch { LocationService.refresh() } }, shape = CircleShape)
                .clip(CircleShape).background(scheme.secondaryContainer).padding(start = 5.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            M3CookieBadge(color = scheme.secondary, size = 22.dp) {
                Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = scheme.onSecondary, modifier = Modifier.size(12.dp))
            }
            Text(
                label.orEmpty(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                color = scheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 7.dp).widthIn(max = 240.dp),
            )
        }
    }
}

private const val PLACE_MS = 4000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttachedFiles(files: List<Attachment>, onChange: (List<Attachment>) -> Unit) {
    val nav = currentNav()
    FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (f in files) {
            InputChip(
                selected = false,
                // A press opens the file, the cross removes it.
                onClick = { (f.imagePath ?: f.path)?.let(DocStore::bytes)?.let { nav.openFile(f.name, it) } },
                label = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) },
                leadingIcon = { Icon(if (f.isImage) Icons.Rounded.Image else Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp)) },
                trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = tr("delete"), modifier = Modifier.size(20.dp).clip(CircleShape).clickable { onChange(files - f) }) },
                shape = RoundedCornerShape(14.dp),
            )
        }
    }
}

/** What is heard, the sound level, then cancel, keep the text, or send it. */
@Composable
private fun DictationPanel(onCancel: () -> Unit, onKeep: () -> Unit, onSend: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val heard by VoiceInput.transcript.collectFlowAsState()
    val loading by VoiceInput.loading.collectFlowAsState()
    val levels by VoiceInput.levels.collectFlowAsState()
    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            heard.ifEmpty { tr(if (loading) "voice_loading" else "voice_listening") },
            style = MaterialTheme.typography.bodyLarge,
            fontStyle = if (heard.isEmpty()) FontStyle.Italic else FontStyle.Normal,
            color = scheme.onSurfaceVariant,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth().height(36.dp), Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            for (level in levels) {
                val h by animateDpAsState((4 + level * 30).dp, tween(90), label = "level")
                Box(Modifier.width(4.dp).height(h).clip(CircleShape).background(scheme.primary.copy(alpha = 0.4f + level.coerceIn(0f, 1f) * 0.6f)))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, contentDescription = tr("cancel")) }
            Spacer(Modifier.weight(1f))
            FilledTonalIconButton(onClick = onKeep) { Icon(Icons.Rounded.Check, contentDescription = tr("voice_validate")) }
            FilledIconButton(onClick = onSend) { Icon(Icons.Rounded.ArrowUpward, contentDescription = tr("send")) }
        }
    }
}
