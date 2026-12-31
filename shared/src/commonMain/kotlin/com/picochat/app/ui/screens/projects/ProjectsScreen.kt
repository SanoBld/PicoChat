// The projects: a list, then one page per project with everything its chats share.
package com.picochat.app.ui.screens.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.ImeAction
import com.picochat.app.ui.components.M3EmptyState
import com.picochat.app.ui.components.M3FilterGroup
import com.picochat.app.ui.components.M3MenuAnchor
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.MarkdownParser
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.screens.home.rememberChatActions
import com.picochat.app.ui.theme.leaveOnOutsideTouch
import com.picochat.app.ui.theme.m3Clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Project
import com.picochat.app.data.store.ProjectFile
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.domain.Attachment
import com.picochat.app.domain.Attachments
import com.picochat.app.domain.ProjectKnowledge
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.screens.chat.ChatStart
import com.picochat.app.ui.screens.home.showChat
import com.picochat.app.ui.screens.settings.SettingActionRow
import com.picochat.app.ui.screens.settings.SettingSwitchRow
import com.picochat.app.ui.screens.settings.SettingTile
import com.picochat.app.ui.screens.settings.SettingsPageFrame
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.util.FilePick
import com.picochat.app.util.droppedFiles
import kotlinx.coroutines.launch

/** Ready-made starts: an icon, and the keys of a name and of instructions. */
private val TEMPLATES = listOf("📚" to "study", "💻" to "code", "✍️" to "writing", "💼" to "work", "✈️" to "travel")

fun NavController.openProjects() {
    menuOpen = false
    push("projects") { ProjectsPage(it) }
}

@Composable
private fun ProjectsPage(nav: NavController) {
    val scope = rememberCoroutineScope()
    val projects by ProjectStore.projects.collectAsState()
    val chats by ChatStore.chats.collectAsState()
    var creating by remember { mutableStateOf(false) }
    val (archived, active) = projects.partition { it.archived }

    var editing by remember { mutableStateOf<Project?>(null) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    fun row(p: Project): @Composable () -> Unit = {
        val count = chats.count { it.projectId == p.id && it.messages.isNotEmpty() }
        val anchor = remember { M3MenuAnchor() }
        fun menu() = showM3Menu(
            listOf(
                listOf(
                    pinItem(p),
                    M3MenuItem(tr("proj_edit"), Icons.Rounded.Edit, onTap = { editing = p }),
                    M3MenuItem(tr(if (p.archived) "proj_unarchive" else "proj_archive"), Icons.Rounded.Archive, onTap = { ProjectStore.update(p.id) { it.copy(archived = !it.archived) } }),
                    M3MenuItem(tr("export"), Icons.Rounded.IosShare, onTap = { scope.launch { exportProject(p) } }),
                ),
                listOf(M3MenuItem(tr("delete"), Icons.Rounded.DeleteOutline, destructive = true, onTap = { deleting = p })),
            ),
            anchor = anchor.rect,
        )
        SettingTile(
            title = p.name,
            subtitle = p.description.ifBlank { tr("proj_counts", mapOf("chats" to "$count", "files" to "${p.files.size}")) },
            leading = { ProjectBadge(p, 44.dp) },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (p.pinned) Icon(Icons.Rounded.PushPin, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    IconButton(onClick = { menu() }, modifier = Modifier.m3MenuAnchor(anchor)) { Icon(Icons.Rounded.MoreVert, tr("more")) }
                }
            },
            onClick = { nav.openProject(p.id) },
            onLongClick = { menu() },
        )
    }

    SettingsPageFrame(nav, tr("proj_title")) {
        if (projects.isEmpty()) Text(tr("proj_intro"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingsSection("") {
            row { SettingActionRow(Icons.Rounded.Add, tr("proj_new"), onClick = { creating = true }) }
            row {
                SettingActionRow(Icons.Rounded.Download, tr("proj_import"), onClick = {
                    scope.launch {
                        val file = FilePick.open(listOf("zip")).firstOrNull() ?: return@launch
                        val added = runCatching { ProjectStore.import(file.bytes()) }.getOrNull()
                        if (added == null) M3Overlay.toast(tr("import_failed"), M3Haptic.Error) else nav.openProject(added.id)
                    }
                })
            }
        }
        if (active.isNotEmpty()) {
            SettingsSection(tr("proj_title")) { active.sortedByDescending { it.pinned }.forEach { row(row(it)) } }
        }
        if (archived.isNotEmpty()) SettingsSection(tr("proj_archived")) { archived.forEach { row(row(it)) } }
    }
    if (creating) {
        ProjectDialog(null, onDismiss = { creating = false }) { name, description, icon, color, instructions ->
            val p = ProjectStore.create(name, description, icon, color)
            if (instructions.isNotEmpty()) ProjectStore.update(p.id) { it.copy(instructions = instructions) }
            creating = false
            nav.openProject(p.id)
        }
    }
    editing?.let { p -> EditDialog(p) { editing = null } }
    deleting?.let { p -> DeleteDialog(p) { deleting = null } }
}

private fun pinItem(p: Project) = M3MenuItem(tr(if (p.pinned) "chat_unpin" else "chat_pin"), Icons.Rounded.PushPin, onTap = { togglePin(p.id) })

internal fun togglePin(id: String) = ProjectStore.update(id) { it.copy(pinned = !it.pinned) }

private suspend fun exportProject(project: Project) {
    val bytes = ProjectStore.export(project.id) ?: return
    val safe = project.name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(60)
    if (FilePick.save("picochat_project_$safe.zip", bytes)) M3Overlay.toast(tr("file_saved"), M3Haptic.Success)
}

@Composable
private fun EditDialog(project: Project, onDismiss: () -> Unit) {
    ProjectDialog(project, onDismiss) { name, description, icon, color, _ ->
        ProjectStore.update(project.id) { it.copy(name = name, description = description, icon = icon, color = color) }
        onDismiss()
    }
}

@Composable
private fun DeleteDialog(project: Project, onDismiss: () -> Unit) {
    fun delete(withChats: Boolean) {
        ChatStore.chats.value.filter { it.projectId == project.id }.forEach { c ->
            if (withChats) ChatStore.delete(c.id) else ChatStore.update(c.id) { it.copy(projectId = "") }
        }
        onDismiss()
        ProjectStore.delete(project.id)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("proj_delete_q")) },
        text = { Text(tr("proj_delete_body")) },
        confirmButton = {
            M3DialogButtons(
                tr("cancel"), onDismiss,
                tr("proj_delete_all"), { delete(true) },
                destructive = true,
                middleLabel = tr("proj_delete_keep"), onMiddle = { delete(false) },
            )
        },
    )
}

/** Name, description and icon. A new project can start from a model that also gives its instructions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProjectDialog(project: Project?, onDismiss: () -> Unit, onSave: (String, String, String, Int, String) -> Unit) {
    var name by remember { mutableStateOf(project?.name.orEmpty()) }
    var description by remember { mutableStateOf(project?.description.orEmpty()) }
    var icon by remember { mutableStateOf(project?.icon ?: "📁") }
    var color by remember { mutableStateOf(project?.color ?: 0) }
    var instructions by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(if (project == null) "proj_new" else "proj_edit")) },
        text = {
            Column(Modifier.imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (project == null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((emoji, key) in TEMPLATES) {
                            val label = tr("proj_tpl_$key")
                            M3Chip("$emoji $label", selected = name == label, compact = true, onSelected = {
                                name = label
                                icon = emoji
                                instructions = tr("proj_tpl_${key}_inst")
                            })
                        }
                    }
                }
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(tr("proj_name")) }, singleLine = true, shape = RoundedCornerShape(20.dp))
                OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text(tr("proj_description")) }, maxLines = 3, shape = RoundedCornerShape(20.dp))
                LookPicker(icon, color, onIcon = { icon = it }, onColor = { color = it })
            }
        },
        confirmButton = {
            M3DialogButtons(tr("cancel"), onDismiss, tr("save"), { onSave(name.trim(), description.trim(), icon, color, instructions) }, confirmEnabled = name.isNotBlank())
        },
    )
}

private enum class Ask { Edit, Instructions, Note, Fact, Prompt, Delete }

private enum class Tab(val label: String) { Chats("nav_chats"), Files("proj_files"), Custom("proj_tab_custom") }

/** Everything a project holds. [wide]: its chats are already listed on the left. */
@Composable
internal fun ProjectOverview(nav: NavController, project: Project, wide: Boolean) {
    val id = project.id
    val scope = rememberCoroutineScope()
    val chats by ChatStore.chats.collectAsState()
    val actions = rememberChatActions()
    var ask by remember(id) { mutableStateOf<Ask?>(null) }
    var reading by remember(id) { mutableStateOf<ProjectFile?>(null) }
    val tabs = if (wide) listOf(Tab.Files, Tab.Custom) else Tab.entries
    var chosen by rememberSaveable(id) { mutableStateOf(Tab.Chats) }
    val tab = if (chosen in tabs) chosen else tabs.first()
    var question by rememberSaveable(id) { mutableStateOf("") }

    fun add(files: List<Attachment>) {
        val read = files.filterNot { it.isImage }
        read.forEach { ProjectStore.addText(id, it.name, it.text) }
        if (read.size < files.size) M3Overlay.toast(tr("proj_no_images"))
    }

    val drop = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val dropped = event.droppedFiles()
                val read = dropped.mapNotNull { Attachments.fromBytes(it.name, it.bytes) }
                add(read)
                if (read.size < dropped.size) M3Overlay.toast(tr("file_unsupported"))
                return dropped.isNotEmpty()
            }
        }
    }
    fun start(with: ChatStart) = nav.startProjectChat(with)

    fun send() {
        if (question.isBlank()) return
        start(ChatStart(draft = question.trim(), projectId = id, send = true))
        question = ""
    }

    val own = chats.filter { it.projectId == id && it.messages.isNotEmpty() }.sortedByDescending { it.pinned }
    Column(Modifier.dragAndDropTarget(shouldStartDragAndDrop = { true }, target = drop)) {
        SettingsPageFrame(nav, project.name, onBack = if (wide) null else ({ nav.pop() })) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ProjectBadge(project, 64.dp, Modifier.m3Clickable(onClick = { ask = Ask.Edit }, shape = RoundedCornerShape(22.dp)))
                Text(
                    project.description.ifBlank { tr("proj_counts", mapOf("chats" to "${own.size}", "files" to "${project.files.size}")) },
                    Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { togglePin(id) }) {
                    Icon(
                        if (project.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, tr(if (project.pinned) "chat_unpin" else "chat_pin"),
                        tint = if (project.pinned) projectColor(project.color) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { ask = Ask.Edit }) { Icon(Icons.Rounded.Edit, tr("proj_edit")) }
            }
            OutlinedTextField(
                question, { question = it }, Modifier.fillMaxWidth().leaveOnOutsideTouch(),
                placeholder = { Text(tr("proj_ask")) },
                trailingIcon = { IconButton(onClick = { send() }, enabled = question.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, tr("send")) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                maxLines = 4, shape = RoundedCornerShape(28.dp),
            )
            M3FilterGroup(options = tabs, selected = tab, onSelected = { chosen = it }, label = { tr(it.label) })
            if (tab == Tab.Chats) {
                if (own.isEmpty()) {
                    M3EmptyState(Icons.Rounded.ChatBubbleOutline, tr("proj_no_chat"))
                } else {
                    SettingsSection("") {
                        own.forEach { c ->
                            row {
                                key(c.id) {
                                    val anchor = remember { M3MenuAnchor() }
                                    fun menu() = showM3Menu(listOf(actions.keep(c), actions.files(c), actions.remove(c)), anchor = anchor.rect)
                                    SettingTile(
                                        title = c.title.ifBlank { tr("new_chat") },
                                        subtitle = c.messages.lastOrNull { it.text.isNotBlank() }?.text?.take(160)?.let { MarkdownParser.plain(it).replace('\n', ' ') },
                                        icon = if (c.pinned) Icons.Rounded.PushPin else Icons.Rounded.ChatBubbleOutline,
                                        onClick = { nav.showChat(c.id) },
                                        onLongClick = { menu() },
                                        trailing = { IconButton(onClick = { menu() }, modifier = Modifier.m3MenuAnchor(anchor)) { Icon(Icons.Rounded.MoreVert, tr("more")) } },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (tab == Tab.Custom) {
                SettingsSection(tr("proj_instructions")) {
                    row {
                        SettingActionRow(Icons.Rounded.Tune, tr("proj_instructions"), subtitle = project.instructions.ifBlank { tr("proj_instructions_sub") }.take(240), onClick = { ask = Ask.Instructions })
                    }
                }
            }
            if (tab == Tab.Files) {
            val size = ProjectKnowledge.size(project)
            SettingsSection(
                "${tr("proj_files")} · ${project.files.size}",
                footer = if (size == 0) tr("proj_files_sub") else tr("proj_size", mapOf("words" to "${size / 6}")),
            ) {
                row {
                    SettingActionRow(Icons.Rounded.AttachFile, tr("proj_add_files"), onClick = { scope.launch { add(Attachments.pick()) } })
                }
                row { SettingActionRow(Icons.Rounded.NoteAdd, tr("proj_add_note"), onClick = { ask = Ask.Note }) }
                project.files.forEach { f ->
                    row {
                        SettingTile(
                            title = f.name,
                            subtitle = tr("proj_words", mapOf("words" to "${f.chars / 6}")),
                            icon = Icons.Rounded.Description,
                            onClick = { reading = f },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(f.enabled, { on -> ProjectStore.update(id) { p -> p.copy(files = p.files.map { if (it.id == f.id) it.copy(enabled = on) else it }) } })
                                    IconButton(onClick = { ProjectStore.removeFile(id, f.id) }) { Icon(Icons.Rounded.Close, tr("delete")) }
                                }
                            },
                        )
                    }
                }
            }
            }
            if (tab == Tab.Custom) {
            SettingsSection("${tr("memory_title")} · ${project.memory.size}", footer = tr("proj_memory_sub")) {
                row { SettingActionRow(Icons.Rounded.Add, tr("memory_add"), onClick = { ask = Ask.Fact }) }
                project.memory.forEach { fact ->
                    row {
                        SettingTile(
                            title = fact, icon = Icons.Rounded.Psychology,
                            trailing = { IconButton(onClick = { ProjectStore.removeFact(id, fact) }) { Icon(Icons.Rounded.Close, tr("delete")) } },
                        )
                    }
                }
                row { SettingSwitchRow(Icons.Rounded.Psychology, tr("proj_share_memory"), project.shareMemory, { on -> ProjectStore.update(id) { it.copy(shareMemory = on) } }) }
            }
            SettingsSection(tr("proj_prompts"), footer = tr("proj_prompts_sub")) {
                row { SettingActionRow(Icons.Rounded.Add, tr("proj_add_prompt"), onClick = { ask = Ask.Prompt }) }
                project.prompts.forEach { prompt ->
                    row {
                        SettingTile(
                            title = prompt, icon = Icons.Rounded.Lightbulb, onClick = { start(ChatStart(draft = prompt, projectId = id)) },
                            trailing = { IconButton(onClick = { ProjectStore.setPrompts(id, project.prompts - prompt) }) { Icon(Icons.Rounded.Close, tr("delete")) } },
                        )
                    }
                }
            }
            SettingsSection(tr("nav_settings")) {
                row { SettingSwitchRow(Icons.Rounded.Public, tr("proj_web"), project.web, { on -> ProjectStore.update(id) { it.copy(web = on) } }, subtitle = tr("proj_web_sub")) }
                row { SettingActionRow(Icons.Rounded.Archive, tr(if (project.archived) "proj_unarchive" else "proj_archive"), onClick = { ProjectStore.update(id) { it.copy(archived = !it.archived) } }) }
                row { SettingActionRow(Icons.Rounded.IosShare, tr("export"), subtitle = tr("proj_export_sub"), onClick = { scope.launch { exportProject(project) } }) }
                row { SettingActionRow(Icons.Rounded.DeleteOutline, tr("delete"), danger = true, onClick = { ask = Ask.Delete }) }
            }
            }
        }
    }
    actions.Dialogs()

    val close = { ask = null }
    when (ask) {
        Ask.Edit -> EditDialog(project, close)
        Ask.Instructions -> TextDialog(tr("proj_instructions"), tr("proj_instructions_sub"), project.instructions, lines = 6, empty = true, onDismiss = close) { text ->
            ProjectStore.update(id) { it.copy(instructions = text) }
        }
        Ask.Note -> NoteDialog(close) { title, text -> ProjectStore.addText(id, title.ifBlank { tr("proj_note") }, text) }
        Ask.Fact -> TextDialog(tr("memory_add"), null, "", lines = 2, onDismiss = close) { ProjectStore.addFact(id, it) }
        Ask.Prompt -> TextDialog(tr("proj_add_prompt"), null, "", lines = 2, onDismiss = close) { ProjectStore.setPrompts(id, project.prompts + it) }
        Ask.Delete -> DeleteDialog(project, close)
        null -> Unit
    }
    reading?.let { f ->
        AlertDialog(
            onDismissRequest = { reading = null },
            title = { Text(f.name) },
            text = {
                val start = remember(f.id) { ProjectStore.text(id, f.id).take(20_000) }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(start, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { M3DialogButtons(null, {}, tr("close"), { reading = null }) },
        )
    }
}

@Composable
private fun TextDialog(title: String, sub: String?, current: String, lines: Int, empty: Boolean = false, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = lines, maxLines = lines + 4, shape = RoundedCornerShape(20.dp))
            }
        },
        confirmButton = {
            M3DialogButtons(tr("cancel"), onDismiss, tr("save"), {
                onSave(text.trim())
                onDismiss()
            }, confirmEnabled = empty || text.isNotBlank())
        },
    )
}

/** A text written or pasted by hand, kept like a document. */
@Composable
private fun NoteDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("proj_add_note")) },
        text = {
            Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(tr("proj_note_title")) }, singleLine = true, shape = RoundedCornerShape(20.dp))
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(tr("proj_note_text")) }, minLines = 5, maxLines = 10, shape = RoundedCornerShape(20.dp))
            }
        },
        confirmButton = {
            M3DialogButtons(tr("cancel"), onDismiss, tr("save"), {
                onSave(title.trim(), text)
                onDismiss()
            }, confirmEnabled = text.isNotBlank())
        },
    )
}
