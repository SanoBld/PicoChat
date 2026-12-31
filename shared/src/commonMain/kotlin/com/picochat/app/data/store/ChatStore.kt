package com.picochat.app.data.store

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.Conversation
import com.picochat.app.util.Disk
import com.picochat.app.util.isoToMillis
import com.picochat.app.util.nowIso
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** When the conversation last changed, in ms: the newest version wins between two devices. */
val Conversation.updatedMillis: Long get() = isoToMillis(updatedAt)

/** Conversations, newest first: kept in memory, saved to chats.json shortly after every change. */
object ChatStore {
    private val _chats = MutableStateFlow<List<Conversation>>(emptyList())
    val chats: StateFlow<List<Conversation>> = _chats

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var saveJob: Job? = null
    private val serializer = ListSerializer(Conversation.serializer())

    // Device sync listens here. They fire for changes made on this device only, so nothing bounces back.
    internal var onLocal: ((chat: Conversation, changed: ChatMessage?) -> Unit)? = null
    internal var onDeleted: ((chatId: String, atMillis: Long) -> Unit)? = null

    private fun file() = Disk.dir("data") + "/chats.json"

    private fun List<Conversation>.newestFirst() = sortedByDescending { it.updatedMillis }

    /** The changed chat goes first: the others keep their order, so their dates are not read again (several times a second). */
    private fun List<Conversation>.withFirst(chat: Conversation): List<Conversation> {
        if (firstOrNull()?.id == chat.id) return toMutableList().also { it[0] = chat }
        return buildList(size) {
            add(chat)
            for (c in this@withFirst) if (c.id != chat.id) add(c)
        }
    }

    fun load() {
        val txt = Disk.readText(file()) ?: return
        val list = runCatching { AppJson.decodeFromString(serializer, txt) }.getOrNull() ?: return
        _chats.value = list.map(::settle).newestFirst()
    }

    /** A picture or a sound that was still being made when the app closed will never arrive. */
    private fun settle(c: Conversation): Conversation {
        fun lost(card: JsonObject) = (card["type"] as? JsonPrimitive)?.contentOrNull in setOf("genimg", "photo", "audio") &&
            (card["state"] as? JsonPrimitive)?.contentOrNull == "loading"
        if (c.messages.none { m -> m.cards.any(::lost) }) return c
        return c.copy(
            messages = c.messages.map { m ->
                m.copy(cards = m.cards.map { if (lost(it)) JsonObject(it + ("state" to JsonPrimitive("error"))) else it })
            },
        )
    }

    fun get(id: String): Conversation? = _chats.value.firstOrNull { it.id == id }

    fun create(modelId: String = ""): Conversation {
        val c = Conversation(modelId = modelId)
        _chats.update { listOf(c) + it }
        scheduleSave()
        return c
    }

    fun update(id: String, touch: Boolean = true, change: (Conversation) -> Conversation) = change(id, touch, null, change)

    private fun change(id: String, touch: Boolean, messageId: String?, change: (Conversation) -> Conversation) {
        _chats.update { list ->
            val old = list.firstOrNull { it.id == id } ?: return@update list
            val new = change(old)
            if (touch) list.withFirst(new.copy(updatedAt = nowIso())) else list.map { if (it.id == id) new else it }
        }
        scheduleSave()
        get(id)?.let { c -> onLocal?.invoke(c, messageId?.let { m -> c.messages.firstOrNull { it.id == m } }) }
    }

    fun updateMessage(chatId: String, messageId: String, change: (ChatMessage) -> ChatMessage) =
        change(chatId, true, messageId) { c -> c.copy(messages = c.messages.map { if (it.id == messageId) change(it) else it }) }

    fun addMessages(chatId: String, vararg messages: ChatMessage) =
        change(chatId, true, messages.lastOrNull()?.id) { it.copy(messages = it.messages + messages) }

    fun rename(id: String, title: String) = update(id) { it.copy(title = title.trim(), autoTitle = false) }

    /** Keeps the chat at the top of the list, or lets it go back to its place. */
    fun setPinned(id: String, on: Boolean) = update(id, touch = false) { it.copy(pinned = on) }

    /** Title found by the app: ignored once the person has renamed the chat. */
    fun setAutoTitle(id: String, title: String) = update(id) { if (it.autoTitle) it.copy(title = title) else it }

    fun delete(id: String) {
        _chats.update { list -> list.filterNot { it.id == id } }
        scheduleSave()
        onDeleted?.invoke(id, nowMillis())
    }

    fun clearAll() {
        val ids = _chats.value.map { it.id }
        _chats.value = emptyList()
        scheduleSave()
        ids.forEach { onDeleted?.invoke(it, nowMillis()) }
    }

    /** Adds a chat read from a file. */
    fun importChat(c: Conversation) {
        _chats.update { (listOf(c) + it).newestFirst() }
        scheduleSave()
        onLocal?.invoke(c, null)
    }

    // ---- Changes that come from another device or a backup

    /** A whole chat: added, or replaces an older version. False when this device already has something newer. */
    fun applyRemoteChat(remote: Conversation): Boolean {
        if (remote.messages.isEmpty()) return false
        var applied = false
        _chats.update { list ->
            val mine = list.firstOrNull { it.id == remote.id }
            applied = mine == null || remote.updatedMillis > mine.updatedMillis
            when {
                !applied -> list
                mine == null -> (list + remote).newestFirst()
                else -> {
                    // Keep the pictures this device already has for its own messages.
                    val images = mine.messages.associate { it.id to it.images }
                    val merged = remote.copy(messages = remote.messages.map { it.copy(images = images[it.id].orEmpty()) })
                    list.map { if (it.id == remote.id) merged else it }.newestFirst()
                }
            }
        }
        if (applied) scheduleSave()
        return applied
    }

    /** Live update: one [message] of a chat that another device is writing. [meta] is the chat without its messages. */
    fun applyRemoteMessage(meta: Conversation, message: ChatMessage) {
        _chats.update { list ->
            val mine = list.firstOrNull { it.id == meta.id } ?: meta.copy(messages = emptyList())
            val old = mine.messages.firstOrNull { it.id == message.id }
            val messages = if (old == null) {
                mine.messages + message
            } else {
                mine.messages.map { if (it.id == message.id) message.copy(images = old.images) else it }
            }
            val newer = if (meta.updatedMillis > mine.updatedMillis) meta.updatedAt else mine.updatedAt
            (list.filterNot { it.id == meta.id } + mine.copy(title = meta.title, updatedAt = newer, messages = messages)).newestFirst()
        }
        scheduleSave()
    }

    /** Another device deleted this chat: followed only if the chat was not used since. */
    fun removeRemote(id: String, atMillis: Long): Boolean {
        val mine = get(id) ?: return false
        if (mine.updatedMillis > atMillis) return false
        _chats.update { list -> list.filterNot { it.id == id } }
        scheduleSave()
        return true
    }

    fun search(query: String): List<Conversation> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return _chats.value
        return _chats.value.filter { c -> c.title.lowercase().contains(q) || c.messages.any { it.text.lowercase().contains(q) } }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(500)
            flush()
        }
    }

    fun flush() {
        runCatching { Disk.writeAtomic(file(), AppJson.encodeToString(serializer, _chats.value)) }
    }
}
