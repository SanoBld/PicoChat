package com.picochat.app.data.store

import com.picochat.app.data.model.AppJson
import com.picochat.app.util.Disk
import com.picochat.app.util.newId
import com.picochat.app.util.nowIso
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.math.ceil

@Serializable
data class MemoryItem(
    val id: String = newId(),
    val text: String,
    val createdAt: String = nowIso(),
)

/** Long-term facts the assistant remembers about the user (memory.json). */
object MemoryStore {
    private const val MAX_ITEMS = 300
    private val _items = MutableStateFlow<List<MemoryItem>>(emptyList())
    /** Newest first. */
    val items: StateFlow<List<MemoryItem>> = _items
    private val serializer = ListSerializer(MemoryItem.serializer())

    /** When the list last changed on any device (ms, 0 = never). */
    val modifiedAt: Long get() = Prefs.memoryModifiedAt.value
    /** Fires for changes made on this device only (device sync listens here). */
    internal var onLocalChange: (() -> Unit)? = null

    private fun file() = Disk.dir("data") + "/memory.json"

    fun load() {
        val txt = Disk.readText(file()) ?: return
        _items.value = runCatching { AppJson.decodeFromString(serializer, txt) }.getOrNull().orEmpty()
    }

    /** Returns false when the fact is empty or already known. */
    fun add(text: String): Boolean {
        val t = text.trim().trimEnd('.').trim()
        if (t.length < 3 || _items.value.any { it.text.equals(t, ignoreCase = true) }) return false
        _items.value = (listOf(MemoryItem(text = t)) + _items.value).take(MAX_ITEMS)
        saveLocal()
        return true
    }

    fun remove(id: String) {
        _items.value = _items.value.filterNot { it.id == id }
        saveLocal()
    }

    /** New text for one fact. False when it is empty, too short or already said by another one. */
    fun edit(id: String, text: String): Boolean {
        val t = text.trim().trimEnd('.').trim()
        if (t.length < 3 || _items.value.any { it.id != id && it.text.equals(t, ignoreCase = true) }) return false
        _items.value = _items.value.map { if (it.id == id) it.copy(text = t) else it }
        saveLocal()
        return true
    }

    /** Puts back a fact that was just removed, where it was. */
    fun restore(item: MemoryItem, index: Int) {
        if (_items.value.any { it.id == item.id || it.text.equals(item.text, ignoreCase = true) }) return
        _items.value = _items.value.toMutableList().apply { add(index.coerceIn(0, size), item) }
        saveLocal()
    }

    fun clear() {
        _items.value = emptyList()
        saveLocal()
    }

    /** Deletes the facts that match [query] (same text, or most of its words). Returns the removed facts. */
    fun forget(query: String): List<String> {
        val hit = match(query)
        if (hit.isEmpty()) return emptyList()
        _items.value = _items.value - hit.toSet()
        saveLocal()
        return hit.map { it.text }
    }

    /** Replaces the fact that matches [oldFact]. False if none matches. */
    fun replace(oldFact: String, newFact: String): Boolean {
        val hit = match(oldFact).firstOrNull() ?: return false
        val text = newFact.trim()
        if (text.isEmpty()) return false
        _items.value = _items.value.map { if (it.id == hit.id) it.copy(text = text) else it }
        saveLocal()
        return true
    }

    private fun match(query: String): List<MemoryItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val words = words(q)
        return _items.value.filter { item ->
            val t = item.text.lowercase()
            t.contains(q) || (words.isNotEmpty() && words.count { it in t } >= ceil(words.size * 0.6).toInt())
        }
    }

    /** The memories sent to the model, most recent first. [limit] 0 = all. */
    fun recent(limit: Int): List<String> = _items.value.let { if (limit > 0) it.take(limit) else it }.map { it.text }

    /** Oldest first, as written in backups and sent to the other devices. */
    fun facts(): List<String> = _items.value.asReversed().map { it.text }

    /** A list that comes from another device or a backup, oldest first. */
    fun applyRemote(facts: List<String>, modifiedAt: Long) {
        val known = _items.value.associateBy { it.text }
        _items.value = facts.asReversed().map { known[it] ?: MemoryItem(text = it) }
        Prefs.memoryModifiedAt.set(modifiedAt)
        save()
    }

    /** The facts of this device plus the ones of [facts] it does not know. */
    fun unionWith(facts: List<String>): List<String> {
        val out = facts().toMutableList()
        for (f in facts) if (out.none { it.equals(f, ignoreCase = true) }) out += f
        return out
    }

    private fun saveLocal() {
        Prefs.memoryModifiedAt.set(nowMillis())
        save()
        onLocalChange?.invoke()
    }

    private fun save() {
        runCatching { Disk.writeAtomic(file(), AppJson.encodeToString(serializer, _items.value)) }
    }

    /** Words of at least 4 letters, lower case. */
    internal fun words(s: String): List<String> = s.lowercase().split(wordBreak).filter { it.length >= 4 }

    private val wordBreak = Regex("[^\\p{L}\\p{N}]+")
}
