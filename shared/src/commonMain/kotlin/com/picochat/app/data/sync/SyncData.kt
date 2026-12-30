package com.picochat.app.data.sync

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.l10n.Strings
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectBundle
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.util.at
import com.picochat.app.util.list
import com.picochat.app.util.nowMillis
import com.picochat.app.util.obj
import com.picochat.app.util.systemLanguage
import com.picochat.app.util.text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Reads and writes the data of each category. Shared by the backup file and the device sync: both move the same things. */
object SyncData {
    private const val PROJECTS = "projects"

    /** Defaults are written: the other side (maybe the Flutter app) must not have to guess them. */
    internal val wire = Json(AppJson) { encodeDefaults = true }

    fun encodeChat(c: Conversation): JsonElement = wire.encodeToJsonElement(Conversation.serializer(), c)
    fun decodeChat(e: JsonElement): Conversation? = runCatching { AppJson.decodeFromJsonElement(Conversation.serializer(), e) }.getOrNull()
    internal fun encodeMessage(m: ChatMessage): JsonElement = wire.encodeToJsonElement(ChatMessage.serializer(), m)
    internal fun decodeMessage(e: JsonElement): ChatMessage? =
        runCatching { AppJson.decodeFromJsonElement(ChatMessage.serializer(), e) }.getOrNull()

    internal fun encodeProject(p: ProjectBundle): JsonElement = wire.encodeToJsonElement(ProjectBundle.serializer(), p)
    internal fun decodeProject(e: JsonElement): ProjectBundle? =
        runCatching { AppJson.decodeFromJsonElement(ProjectBundle.serializer(), e) }.getOrNull()

    internal fun memory(): JsonObject = buildJsonObject {
        put("facts", JsonArray(MemoryStore.facts().map(::JsonPrimitive)))
        put("ts", MemoryStore.modifiedAt)
    }

    internal fun facts(memory: JsonElement?): List<String> = memory.at("facts").list().mapNotNull { it.text() }

    /** Everything of the chosen categories. */
    fun collect(categories: Set<String>): JsonObject = buildJsonObject {
        if (SyncCategory.CHATS in categories) {
            put(SyncCategory.CHATS, JsonArray(ChatStore.chats.value.filter { it.messages.isNotEmpty() }.map(::encodeChat)))
            // Projects go with the chats: a chat of a project needs it.
            put(PROJECTS, JsonArray(ProjectStore.projects.value.mapNotNull { ProjectStore.bundle(it.id) }.map(::encodeProject)))
        }
        if (SyncCategory.MEMORY in categories) put(SyncCategory.MEMORY, memory())
        val prefs = SyncPrefs.all.filter { it.category in categories }
        if (prefs.isNotEmpty()) putJsonObject("prefs") { prefs.forEach { put(it.key, it.read()) } }
    }

    /** What a backup holds: category to number of items (settings count one by one). */
    fun peek(data: JsonObject): Map<String, Int> = buildMap {
        (data[SyncCategory.CHATS] as? JsonArray)?.let { put(SyncCategory.CHATS, it.size) }
        (data[SyncCategory.MEMORY].at("facts") as? JsonArray)?.let { put(SyncCategory.MEMORY, it.size) }
        data["prefs"].obj()?.keys.orEmpty().mapNotNull(SyncPrefs::byKey).forEach { put(it.category, (get(it.category) ?: 0) + 1) }
    }

    /**
     * Restores the chosen categories of a backup. Chats and memory are merged: nothing already on this device
     * is deleted. Settings are overwritten.
     */
    fun restore(data: JsonObject, categories: Set<String>) {
        if (SyncCategory.CHATS in categories) {
            data[PROJECTS].list().mapNotNull(::decodeProject).forEach(ProjectStore::applyRemote)
            data[SyncCategory.CHATS].list().mapNotNull(::decodeChat).forEach(ChatStore::applyRemoteChat)
        }
        if (SyncCategory.MEMORY in categories && data[SyncCategory.MEMORY] != null) {
            MemoryStore.applyRemote(MemoryStore.unionWith(facts(data[SyncCategory.MEMORY])), nowMillis())
        }
        data["prefs"].obj()?.forEach { (key, value) ->
            SyncPrefs.byKey(key)?.takeIf { it.category in categories }?.let { apply(it, value) }
        }
    }

    internal fun apply(p: SyncPref, value: JsonElement) {
        p.write(value)
        if (p.localKey == Prefs.locale.key) Strings.setLanguage(Prefs.locale.value.ifEmpty { systemLanguage() })
    }
}
