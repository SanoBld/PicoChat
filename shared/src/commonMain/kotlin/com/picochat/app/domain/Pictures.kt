package com.picochat.app.domain

import com.picochat.app.data.cloud.CloudApi
import com.picochat.app.data.cloud.CloudErrorKind
import com.picochat.app.data.cloud.CloudException
import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.cloud.cloudErrorText
import com.picochat.app.data.store.ChatStore
import com.picochat.app.l10n.tr
import com.picochat.app.util.Disk
import com.picochat.app.util.newId
import com.picochat.app.util.text
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.Path.Companion.toPath

/** Pictures made by a cloud model: a card "genimg" goes from loading to done or error. */
object Pictures {
    const val TYPE = "genimg"
    const val MAX_PER_ANSWER = 2
    private const val MAX_MODELS = 3
    private val tag = Regex("\\[\\[imagine:\\s*([^\\]]+)\\]\\]", RegexOption.IGNORE_CASE)

    const val FOLDER = "generated"
    private fun dir() = Disk.dir(FOLDER)

    /** Name of the file of a card, or null. */
    fun nameOf(card: JsonObject): String? = card["path"].text()?.replace('\\', '/')?.substringAfterLast('/')

    internal fun prompts(raw: String): List<String> =
        tag.findAll(raw).map { it.groupValues[1].trim() }.filter { it.length >= 3 }.distinct().take(MAX_PER_ANSWER).toList()

    internal fun loadingCard(prompt: String): JsonObject = buildJsonObject {
        put("type", TYPE)
        put("prompt", prompt)
        put("state", "loading")
    }

    /** File of a finished picture, or null. Always use this: the folder of the app moves when iOS updates it. */
    fun pathOf(card: JsonObject): String? {
        val saved = card["path"].text() ?: return null
        return listOf(saved, dir() + "/" + saved.substringAfterLast('/')).firstOrNull(Disk::exists)
    }

    private fun setCard(chatId: String, messageId: String, prompt: String, state: String, extra: Pair<String, String>? = null) {
        ChatStore.updateMessage(chatId, messageId) { m ->
            m.copy(
                cards = m.cards.map { c ->
                    if (c.cardType != TYPE || c["prompt"].text() != prompt) return@map c
                    val kept = c - "error" + ("state" to JsonPrimitive(state))
                    JsonObject(if (extra == null) kept else kept + (extra.first to JsonPrimitive(extra.second)))
                },
            )
        }
    }

    /**
     * Tries the chosen picture model, then the other picture models of the connected accounts:
     * one provider refusing is not the end of the picture.
     */
    internal suspend fun paint(chatId: String, messageId: String, prompt: String, painter: CloudModel) {
        val candidates = (listOf(painter) + CloudStore.imageModels().filter { it.id != painter.id }).take(MAX_MODELS)
        var last: Exception = CloudException(CloudErrorKind.OTHER)
        var blocked = false
        for (m in candidates) {
            try {
                val (mime, bytes) = CloudApi.generateImage(m, prompt)
                setCard(chatId, messageId, prompt, "done", "path" to save(mime, bytes))
                return
            } catch (e: CancellationException) {
                setCard(chatId, messageId, prompt, "error")
                throw e
            } catch (e: Exception) {
                last = e
                blocked = blocked || regionBlocked(e)
            }
        }
        setCard(chatId, messageId, prompt, "error", "error" to if (blocked) tr("img_region") else cloudErrorText(last))
    }

    /** True when the provider refuses pictures because of where the person is. */
    private fun regionBlocked(e: Exception) =
        e is CloudException && listOf("country", "region", "location", "territor", "not available in").any(e::mentions)

    /** The button on a failed card: same prompt, one more try. */
    suspend fun retry(chatId: String, messageId: String, card: JsonObject) {
        val prompt = card["prompt"].text() ?: return
        val painter = CloudStore.active()?.let(CloudStore::painterFor) ?: CloudStore.imageModels().firstOrNull() ?: return
        setCard(chatId, messageId, prompt, "loading")
        paint(chatId, messageId, prompt, painter)
    }

    private fun save(mime: String, bytes: ByteArray): String {
        val ext = when {
            "jpeg" in mime -> "jpg"
            "webp" in mime -> "webp"
            else -> "png"
        }
        val path = dir() + "/${newId()}.$ext"
        Disk.fs.write(path.toPath()) { write(bytes) }
        return path
    }

    /** Deletes every picture (full reset). */
    fun clear() = Disk.listNames(dir()).forEach { Disk.delete(dir() + "/" + it) }
}
