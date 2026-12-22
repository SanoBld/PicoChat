package com.picochat.app.data.backup

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.sync.SyncCategory
import com.picochat.app.data.sync.SyncData
import com.picochat.app.data.sync.SyncService
import com.picochat.app.util.FilePick
import com.picochat.app.util.list
import com.picochat.app.util.newId
import com.picochat.app.util.nowIso
import com.picochat.app.util.obj
import com.picochat.app.util.text
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

enum class ImportedKind { CHAT, MEMORY }

/** Export and import of one chat, of the memory, or of everything (JSON files, same format as the Flutter app). */
object BackupManager {
    private val pretty = Json { prettyPrint = true }

    private fun encode(o: JsonObject): ByteArray = pretty.encodeToString(JsonObject.serializer(), o).encodeToByteArray()

    /** One chat. False when cancelled, as for every export below. */
    suspend fun exportChat(c: Conversation): Boolean {
        val safe = c.title.ifBlank { "chat" }.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(60)
        return FilePick.save("picochat_$safe.json", encode(chatFile(c)))
    }

    private fun chatFile(c: Conversation) = buildJsonObject {
        put("type", "picochat-chat")
        put("chat", SyncData.encodeChat(c))
    }

    /** Backup file with the chosen categories (see SyncCategory). It never holds API keys. */
    suspend fun exportSelected(categories: Set<String>): Boolean =
        FilePick.save("picochat_backup_${nowIso().take(10)}.json", encode(backupFile(categories)))

    internal fun backupFile(categories: Set<String>) = buildJsonObject {
        put("type", "picochat-backup")
        put("version", 1)
        put("createdAt", nowIso())
        put("data", SyncData.collect(categories))
    }

    suspend fun exportMemory(): Boolean = FilePick.save("picochat_memory.json", encode(memoryFile()))

    private fun memoryFile() = buildJsonObject {
        put("type", "picochat-memory")
        put("name", Prefs.userName.value)
        put("instructions", Prefs.systemPrompt.value)
        put("facts", JsonArray(MemoryStore.facts().map(::JsonPrimitive)))
    }

    private suspend fun pickJson(): JsonObject? {
        val file = FilePick.open(listOf("json")).firstOrNull() ?: return null
        return try {
            parse(file.bytes().decodeToString()) ?: throw InvalidFile()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw InvalidFile()
        }
    }

    private fun parse(text: String): JsonObject? = runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull()

    /** The chosen file is not a PicoChat file. */
    class InvalidFile : Exception("not a PicoChat file")

    /** Opens a backup and returns its content for [SyncData.peek] and [restoreSelected]. Null = cancelled. Throws [InvalidFile]. */
    suspend fun pickBackup(): JsonObject? = pickJson()?.let { readBackup(it) ?: throw InvalidFile() }

    /** Files with one chat or the memory only are accepted too. */
    internal fun readBackup(file: JsonObject): JsonObject? = when (file["type"].text()) {
        "picochat-backup" -> file["data"].obj()
        "picochat-chat" -> buildJsonObject { put(SyncCategory.CHATS, JsonArray(listOfNotNull(file["chat"]))) }
        "picochat-memory" -> buildJsonObject {
            putJsonObject(SyncCategory.MEMORY) { put("facts", JsonArray(file["facts"].list())) }
            putJsonObject("prefs") {
                file["name"].text()?.takeIf { it.isNotEmpty() }?.let { put("pc_display_name", it) }
                file["instructions"].text()?.takeIf { it.isNotEmpty() }?.let { put("pc_system_prompt", it) }
            }
        }
        else -> null
    }

    fun restoreSelected(data: JsonObject, categories: Set<String>) {
        SyncData.restore(data, categories)
        SyncService.resync() // devices that are connected now get the restored data
    }

    /** Imports one chat (as a copy) or a memory file. Null = cancelled. Throws [InvalidFile]. */
    suspend fun importFile(): ImportedKind? = pickJson()?.let { importJson(it) ?: throw InvalidFile() }

    internal fun importJson(file: JsonObject): ImportedKind? = when (file["type"].text()) {
        "picochat-chat" -> file["chat"]?.let(SyncData::decodeChat)?.let {
            ChatStore.importChat(it.copy(id = newId()))
            ImportedKind.CHAT
        }
        "picochat-memory" -> {
            file["facts"].list().mapNotNull { it.text() }.forEach { MemoryStore.add(it) }
            file["instructions"].text()?.takeIf { it.isNotEmpty() }?.let(Prefs.systemPrompt::set)
            val name = file["name"].text().orEmpty()
            if (name.isNotEmpty() && Prefs.userName.value.isEmpty()) Prefs.userName.set(name)
            ImportedKind.MEMORY
        }
        else -> null
    }
}
