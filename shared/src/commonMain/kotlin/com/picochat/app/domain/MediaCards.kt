package com.picochat.app.domain

import com.picochat.app.data.store.ChatStore
import com.picochat.app.l10n.Strings
import com.picochat.app.l10n.tr
import com.picochat.app.platform.SherpaRuntime
import com.picochat.app.platform.SherpaSynth
import com.picochat.app.util.Disk
import com.picochat.app.util.newId
import com.picochat.app.util.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.Path.Companion.toPath

private fun setCard(chatId: String, messageId: String, type: String, id: String, values: Map<String, String>) {
    ChatStore.updateMessage(chatId, messageId) { m ->
        m.copy(
            cards = m.cards.map { c ->
                if (c.cardType != type || c["id"].text() != id) c else JsonObject(c - "error" + values.mapValues { JsonPrimitive(it.value) })
            },
        )
    }
}

private fun addCard(chatId: String, messageId: String, card: JsonObject) =
    ChatStore.updateMessage(chatId, messageId) { it.copy(cards = it.cards + card) }

/** Real photos found on Wikipedia: a card "photo" goes from loading to done or error. */
internal object PhotoCards {
    const val TYPE = "photo"
    const val MAX_PER_ANSWER = 2
    private val tag = Regex("\\[\\[image:\\s*([^\\]]+)\\]\\]", RegexOption.IGNORE_CASE)

    fun queries(raw: String): List<String> =
        tag.findAll(raw).map { it.groupValues[1].trim() }.filter { it.length >= 2 }.distinct().take(MAX_PER_ANSWER).toList()

    fun add(chatId: String, messageId: String, query: String): String {
        val id = newId()
        addCard(chatId, messageId, buildJsonObject { put("type", TYPE); put("id", id); put("query", query); put("state", "loading") })
        return id
    }

    fun fail(chatId: String, messageId: String, id: String) = setCard(chatId, messageId, TYPE, id, mapOf("state" to "error"))

    /** Title of the page whose photo is shown, or null when none was found. */
    suspend fun fill(chatId: String, messageId: String, id: String, query: String): String? {
        val found = ImageLookup.find(query)
        if (found == null) {
            fail(chatId, messageId, id)
            return null
        }
        setCard(chatId, messageId, TYPE, id, mapOf("state" to "done", "url" to found.url, "title" to found.title, "page" to found.page))
        return found.title
    }

    suspend fun retry(chatId: String, messageId: String, card: JsonObject) {
        val id = card["id"].text() ?: return
        setCard(chatId, messageId, TYPE, id, mapOf("state" to "loading"))
        fill(chatId, messageId, id, card["query"].text() ?: return)
    }
}

/**
 * Sound files read by the offline voices: a card "audio" goes from loading to done or error.
 * The file is kept with the pictures, so it is deleted with its chat (see [DiskCleaner]).
 */
internal object AudioCards {
    const val TYPE = "audio"
    private const val MAX_TEXT = 12_000
    private val turn = Mutex() // one voice at a time: each takes much memory

    fun supported(): Boolean = SherpaRuntime.available

    private fun codeOf(text: String): String = when (TextLanguage.of(text)) {
        "French" -> "fr"
        "English" -> "en"
        "Spanish" -> "es"
        "German" -> "de"
        else -> Strings.lang
    }

    fun add(chatId: String, messageId: String, text: String): String {
        val id = newId()
        val spoken = SpokenText.clean(text, codeOf(text)).take(MAX_TEXT)
        addCard(chatId, messageId, buildJsonObject { put("type", TYPE); put("id", id); put("text", spoken); put("state", "loading") })
        return id
    }

    /**
     * Reads the text of the card into its file. With [download], a missing voice is downloaded first: only when the person
     * asked for it with the button of the card.
     */
    suspend fun fill(chatId: String, messageId: String, id: String, download: Boolean = false): Boolean {
        fun fail(reason: String) = setCard(chatId, messageId, TYPE, id, mapOf("state" to "error", "error" to reason)).let { false }
        val card = ChatStore.get(chatId)?.messages?.firstOrNull { it.id == messageId }?.cards
            ?.firstOrNull { it.cardType == TYPE && it["id"].text() == id } ?: return false
        val text = card["text"].text().orEmpty()
        if (!supported()) return fail("unsupported")
        if (text.isBlank()) return fail("empty")
        val lang = codeOf(text)
        return try {
            if (!SherpaModels.hasVoice(lang)) {
                if (!download) return fail("voice")
                VoiceDownloads.start(lang)
                VoiceDownloads.tasks.first { tasks -> tasks[lang].let { it == null || it.state == VoiceDownloads.State.FAILED } }
                if (!SherpaModels.hasVoice(lang)) return fail("voice")
            }
            val path = turn.withLock { withContext(Dispatchers.Default) { read(text, lang) } } ?: return fail("other")
            setCard(chatId, messageId, TYPE, id, mapOf("state" to "done", "path" to path))
            true
        } catch (e: CancellationException) {
            fail("other")
            throw e
        } catch (_: Exception) {
            fail("other")
        }
    }

    suspend fun retry(chatId: String, messageId: String, card: JsonObject) {
        val id = card["id"].text() ?: return
        setCard(chatId, messageId, TYPE, id, mapOf("state" to "loading"))
        fill(chatId, messageId, id, download = true)
    }

    private suspend fun read(text: String, lang: String): String? {
        val synth = SherpaSynth(SherpaModels.voiceFiles(lang))
        val parts = mutableListOf<FloatArray>()
        var rate = 0
        try {
            for (chunk in SpokenText.chunks(text, 180)) {
                currentCoroutineContext().ensureActive()
                val audio = synth.generate(chunk, lang = lang, voice = VoiceService.voice())?.let(VoiceService::tidy) ?: continue // a bad sentence is skipped
                rate = audio.sampleRate
                parts += audio.samples
            }
        } finally {
            synth.close()
        }
        if (parts.isEmpty()) return null
        val path = Disk.dir(Pictures.FOLDER) + "/${newId()}.wav"
        Disk.fs.write(path.toPath()) { write(Wav.encode(parts, rate)) }
        return path
    }
}

/** 16-bit mono WAV, the one format every device plays. */
internal object Wav {
    private const val HEADER = 44

    fun encode(parts: List<FloatArray>, sampleRate: Int): ByteArray {
        val size = parts.sumOf { it.size } * 2
        val out = ByteArray(HEADER + size)
        var at = 0
        fun text(s: String) = s.forEach { out[at++] = it.code.toByte() }
        fun number(v: Int, bytes: Int) = repeat(bytes) { out[at++] = (v shr (8 * it)).toByte() }
        text("RIFF"); number(36 + size, 4); text("WAVE")
        text("fmt "); number(16, 4); number(1, 2); number(1, 2); number(sampleRate, 4); number(sampleRate * 2, 4); number(2, 2); number(16, 2)
        text("data"); number(size, 4)
        for (part in parts) for (v in part) number((v.coerceIn(-1f, 1f) * 32767).toInt(), 2)
        return out
    }

    /** Samples and rate of a file made by [encode]. */
    fun decode(bytes: ByteArray): Pair<FloatArray, Int>? {
        if (bytes.size <= HEADER) return null
        fun byte(i: Int) = bytes[i].toInt() and 0xff
        val rate = byte(24) or (byte(25) shl 8) or (byte(26) shl 16) or (byte(27) shl 24)
        val samples = FloatArray((bytes.size - HEADER) / 2) { i ->
            val at = HEADER + i * 2
            (byte(at) or (bytes[at + 1].toInt() shl 8)) / 32768f
        }
        return samples to rate
    }

    /** "0:07" */
    fun length(samples: Int, rate: Int): String {
        val seconds = if (rate > 0) samples / rate else 0
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }
}

/** Sentence shown when a card of sound failed. */
internal fun audioError(reason: String): String = tr(
    when (reason) {
        "voice" -> "audio_no_voice"
        "unsupported" -> "audio_unsupported"
        else -> "audio_failed"
    },
)
