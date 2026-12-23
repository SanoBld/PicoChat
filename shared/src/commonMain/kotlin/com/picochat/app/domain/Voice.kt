package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.platform.AudioOut
import com.picochat.app.platform.SherpaSynth
import com.picochat.app.platform.SynthAudio
import com.picochat.app.platform.SystemTts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/** Reads answers out loud, with the natural offline voice when it is downloaded, else the system voice. */
object VoiceService {
    private val _speakingId = MutableStateFlow<String?>(null)
    /** Id given to [speak] for the text being read, or null. */
    val speakingId: StateFlow<String?> = _speakingId

    private val synthLock = Mutex()
    private var synth: SherpaSynth? = null
    private var synthLang = ""

    /** Counts the readings: an old one stops as soon as a new one starts. */
    @Volatile
    private var turn = 0

    /** Reads [text] and returns at the end. Called again with the same [id], it stops the reading. */
    suspend fun speak(id: String, text: String) {
        if (_speakingId.value == id) return stop()
        stop()
        val chunks = SpokenText.clean(text)
        if (chunks.isBlank()) return
        val mine = ++turn
        _speakingId.value = id
        fun alive() = turn == mine
        try {
            val lang = Strings.lang
            val natural = Prefs.voiceNeural.value && openSynth(lang)
            if (natural) speakNatural(SpokenText.chunks(chunks, 180), ::alive) else speakSystem(chunks, lang, ::alive)
        } catch (e: CancellationException) {
            if (alive()) {
                AudioOut.stop()
                SystemTts.stop()
            }
            throw e
        } finally {
            if (alive()) _speakingId.value = null
        }
    }

    fun stop() {
        turn++ // first: the reading loop must not start the next sentence
        _speakingId.value = null
        AudioOut.stop()
        SystemTts.stop()
    }

    /** Frees the memory of the natural voice. */
    suspend fun release() {
        stop()
        synthLock.withLock { closeSynth() }
    }

    private suspend fun speakSystem(text: String, lang: String, alive: () -> Boolean) {
        for (part in SpokenText.chunks(text, 400)) {
            if (!alive() || !SystemTts.speak(part, lang)) return
        }
    }

    /** The next sentence is prepared while the current one plays. */
    private suspend fun speakNatural(parts: List<String>, alive: () -> Boolean) = coroutineScope {
        var next = async { make(parts.first()) }
        for (i in parts.indices) {
            val audio = next.await()
            if (!alive()) return@coroutineScope
            if (i < parts.lastIndex) next = async { if (alive()) make(parts[i + 1]) else null }
            if (audio != null) AudioOut.play(audio.samples, audio.sampleRate) // a bad sentence is skipped
        }
    }

    private suspend fun make(text: String): SynthAudio? = withContext(Dispatchers.Default) {
        synthLock.withLock { synth?.generate(text) }
    }

    private suspend fun openSynth(lang: String): Boolean = withContext(Dispatchers.Default) {
        synthLock.withLock {
            if (!SherpaModels.hasVoice(lang)) return@withLock false
            if (synth != null && synthLang == lang) return@withLock true
            closeSynth()
            runCatching {
                val f = SherpaModels.voiceFiles(lang)
                synth = SherpaSynth(f.model, f.tokens, f.dataDir)
                synthLang = lang
            }.isSuccess
        }
    }

    private fun closeSynth() {
        synth?.close()
        synth = null
        synthLang = ""
    }
}

/** Turns a Markdown answer into text that sounds right. */
internal object SpokenText {
    private val codeBlock = Regex("```[\\s\\S]*?```")
    private val card = Regex("\\[\\[[^\\]]*\\]\\]")
    private val image = Regex("!\\[[^\\]]*\\]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]*)\\]\\([^)]*\\)")
    private val url = Regex("https?://\\S+")
    private val marks = Regex("[*#_`>~|]")
    private val paragraphs = Regex("\\n{2,}")

    fun clean(s: String): String = withoutEmoji(
        Citations.remove(s).replace(codeBlock, " ").replace(card, " ").replace(image, " ").replace(link) { it.groupValues[1] }.replace(url, " "),
    ).replace(marks, "").replace(paragraphs, ". ").trim()

    private fun withoutEmoji(s: String) = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                val code = 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
                if (code !in 0x1F1E6..0x1FAFF) append(c).append(s[i + 1])
                i += 2
                continue
            }
            if (c.code !in 0x2600..0x27BF && c.code != 0xFE0F && c.code != 0x200D) append(c)
            i++
        }
    }

    /** Groups of whole sentences of about [max] characters: natural pauses, and under the limit of the system voices. */
    fun chunks(s: String, max: Int): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (sentence in sentences(s)) {
            if (cur.isNotEmpty() && cur.length + sentence.length > max) {
                out += cur.toString().trim()
                cur.clear()
            }
            cur.append(sentence).append(' ')
        }
        if (cur.isNotBlank()) out += cur.toString().trim()
        return out
    }

    /** Cuts after an end mark followed by a space ("3.5" stays whole). */
    private fun sentences(s: String): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        for (i in 1 until s.length) {
            if (s[i].isWhitespace() && s[i - 1] in ".!?…") {
                out += s.substring(start, i).trim()
                start = i
            }
        }
        out += s.substring(start).trim()
        return out.filter { it.isNotEmpty() }
    }
}
