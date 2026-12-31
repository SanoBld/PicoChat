package com.picochat.app.data.store

import com.picochat.app.data.model.AppJson
import com.picochat.app.util.Disk
import com.picochat.app.util.Zip
import com.picochat.app.util.isoToMillis
import com.picochat.app.util.newId
import com.picochat.app.util.nowIso
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** A document of a project: only its text is kept, in its own file. */
@Serializable
data class ProjectFile(
    val id: String = newId(),
    val name: String,
    val chars: Int = 0,
    val addedAt: String = nowIso(),
    /** Off: kept in the project but not read by the AI. */
    val enabled: Boolean = true,
)

/** A space for one subject: its instructions, documents and facts apply to every chat started in it. */
@Serializable
data class Project(
    val id: String = newId(),
    val name: String = "",
    val description: String = "",
    val icon: String = "📁",
    /** Its colour: 0 = the theme's, then one of the choices of the app. */
    val color: Int = 0,
    val instructions: String = "",
    val files: List<ProjectFile> = emptyList(),
    /** Facts remembered in the chats of this project, newest first. */
    val memory: List<String> = emptyList(),
    /** Questions offered when a chat of the project starts. */
    val prompts: List<String> = emptyList(),
    /** The general memory is also given to the chats of this project. */
    val shareMemory: Boolean = true,
    /** The app may search the internet by itself in this project. */
    val web: Boolean = true,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val createdAt: String = nowIso(),
    val updatedAt: String = nowIso(),
)

val Project.updatedMillis: Long get() = isoToMillis(updatedAt)

/** A project with the text of its documents, by file id: what is exported, saved in a backup or sent to another device. */
@Serializable
data class ProjectBundle(val project: Project, val texts: Map<String, String> = emptyMap())

/** The projects (projects.json), and the text of their documents (projects/<project>/<file>.txt). */
object ProjectStore {
    /** Longest text kept for one document: about a 600 page book. */
    const val MAX_FILE_CHARS = 2_000_000
    private const val MAX_FACTS = 100
    private const val MAX_PROMPTS = 12
    private const val ENTRY = "project.json"

    private val _projects = MutableStateFlow<List<Project>>(emptyList())
    val projects: StateFlow<List<Project>> = _projects
    private val serializer = ListSerializer(Project.serializer())

    // Device sync listens here, for changes made on this device only.
    internal var onLocal: ((projectId: String) -> Unit)? = null
    internal var onDeleted: ((projectId: String, atMillis: Long) -> Unit)? = null

    /** Ids name folders and files: one that comes from another device or a file must not leave them. */
    private val safeId = Regex("[A-Za-z0-9_-]{1,64}")

    private fun index() = Disk.dir("data") + "/projects.json"
    private fun folder(projectId: String) = Disk.dir("projects/$projectId")
    private fun path(projectId: String, fileId: String) = folder(projectId) + "/$fileId.txt"

    fun load() {
        val txt = Disk.readText(index()) ?: return
        val list = runCatching { AppJson.decodeFromString(serializer, txt) }.getOrNull() ?: return
        _projects.value = list.filter { safeId.matches(it.id) }
    }

    fun get(id: String): Project? = if (id.isEmpty()) null else _projects.value.firstOrNull { it.id == id }

    fun create(name: String, description: String = "", icon: String = "📁", color: Int = 0): Project {
        val p = Project(name = name.trim(), description = description.trim(), icon = icon, color = color)
        _projects.update { listOf(p) + it }
        changed(p.id)
        return p
    }

    fun update(id: String, change: (Project) -> Project) {
        if (get(id) == null) return
        _projects.update { list -> list.map { if (it.id == id) change(it).copy(id = id, updatedAt = nowIso()) else it } }
        changed(id)
    }

    fun addText(projectId: String, name: String, text: String): Boolean {
        if (get(projectId) == null || text.isBlank()) return false
        val kept = text.take(MAX_FILE_CHARS)
        val file = ProjectFile(name = cleanName(name), chars = kept.length)
        Disk.writeAtomic(path(projectId, file.id), kept)
        update(projectId) { it.copy(files = it.files + file) }
        return true
    }

    /** A name is written in the prompt on one line, between marks. */
    private fun cleanName(name: String) = name.replace(Regex("[\\r\\n]+"), " ").replace("---", "-").trim().take(80).ifEmpty { "note" }

    fun text(projectId: String, fileId: String): String =
        if (safeId.matches(projectId) && safeId.matches(fileId)) Disk.readText(path(projectId, fileId)).orEmpty() else ""

    fun removeFile(projectId: String, fileId: String) {
        update(projectId) { p -> p.copy(files = p.files.filterNot { it.id == fileId }) }
        if (safeId.matches(fileId)) Disk.delete(path(projectId, fileId))
    }

    fun addFact(projectId: String, fact: String): Boolean {
        val t = fact.trim().trimEnd('.').trim()
        val p = get(projectId) ?: return false
        if (t.length < 3 || p.memory.any { it.equals(t, ignoreCase = true) }) return false
        update(projectId) { it.copy(memory = (listOf(t) + it.memory).take(MAX_FACTS)) }
        return true
    }

    /** Removes the facts that hold most of the words of [query]. Returns them. */
    fun forgetFacts(projectId: String, query: String): List<String> {
        val p = get(projectId) ?: return emptyList()
        val words = MemoryStore.words(query)
        val hit = p.memory.filter { f -> f.contains(query.trim(), ignoreCase = true) || (words.isNotEmpty() && words.count { it in f.lowercase() } * 5 >= words.size * 3) }
        if (hit.isNotEmpty()) update(projectId) { it.copy(memory = it.memory - hit.toSet()) }
        return hit
    }

    fun removeFact(projectId: String, fact: String) = update(projectId) { it.copy(memory = it.memory - fact) }

    fun setPrompts(projectId: String, prompts: List<String>) =
        update(projectId) { p -> p.copy(prompts = prompts.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_PROMPTS)) }

    /** Removes the project and its documents. Its chats are dealt with by the caller. */
    fun delete(id: String) {
        if (get(id) == null) return
        drop(id)
        onDeleted?.invoke(id, nowMillis())
    }

    private fun drop(id: String) {
        _projects.update { list -> list.filterNot { it.id == id } }
        deleteFolder(id)
        save()
    }

    private fun deleteFolder(id: String) {
        if (!safeId.matches(id)) return
        val dir = folder(id)
        Disk.listNames(dir).forEach { Disk.delete("$dir/$it") }
        Disk.delete(dir)
    }

    fun clear() {
        _projects.value.map { it.id }.forEach(::delete)
    }

    // ---- Export, backup and other devices

    fun bundle(id: String): ProjectBundle? = get(id)?.let { p -> ProjectBundle(p, p.files.associate { it.id to text(id, it.id) }) }

    /** A project that comes from a backup or another device. False when this device already has something newer. */
    fun applyRemote(bundle: ProjectBundle): Boolean {
        val remote = bundle.project
        if (!safeId.matches(remote.id) || remote.files.any { !safeId.matches(it.id) }) return false
        val mine = get(remote.id)
        if (mine != null && remote.updatedMillis <= mine.updatedMillis) return false
        mine?.files.orEmpty().filter { old -> remote.files.none { it.id == old.id } }.forEach { Disk.delete(path(remote.id, it.id)) }
        write(remote.id, bundle)
        _projects.update { list -> if (mine == null) listOf(remote) + list else list.map { if (it.id == remote.id) remote else it } }
        save()
        return true
    }

    private fun write(projectId: String, bundle: ProjectBundle) {
        for (f in bundle.project.files) {
            bundle.texts[f.id]?.let { Disk.writeAtomic(path(projectId, f.id), it.take(MAX_FILE_CHARS)) }
        }
    }

    /** Another device deleted this project: followed only if it was not changed since. */
    fun removeRemote(id: String, atMillis: Long): Boolean {
        val mine = get(id) ?: return false
        if (mine.updatedMillis > atMillis) return false
        drop(id)
        return true
    }

    /** The project as one file to share: a zip holding its settings and documents. */
    fun export(id: String): ByteArray? = bundle(id)?.let { b ->
        Zip.build(mapOf(ENTRY to AppJson.encodeToString(ProjectBundle.serializer(), b)))
    }

    /** Adds a project read from such a file, as a new one. Null when the file is not a project. */
    fun import(bytes: ByteArray): Project? {
        val bundle = runCatching {
            Zip.read(bytes) { _, text -> text(ENTRY)?.let { AppJson.decodeFromString(ProjectBundle.serializer(), it) } }
        }.getOrNull() ?: return null
        val texts = mutableMapOf<String, String>()
        val files = bundle.project.files.map { old ->
            val new = old.copy(id = newId(), name = cleanName(old.name))
            texts[new.id] = bundle.texts[old.id].orEmpty()
            new
        }
        val project = bundle.project.copy(id = newId(), files = files, updatedAt = nowIso(), pinned = false, archived = false)
        write(project.id, ProjectBundle(project, texts))
        _projects.update { listOf(project) + it }
        changed(project.id)
        return project
    }

    private fun changed(id: String) {
        save()
        onLocal?.invoke(id)
    }

    private fun save() {
        runCatching { Disk.writeAtomic(index(), AppJson.encodeToString(serializer, _projects.value)) }
    }
}
