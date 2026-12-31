package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.platform.AudioOut
import com.picochat.app.platform.SherpaSynth
import com.picochat.app.platform.SynthAudio
import com.picochat.app.platform.SystemTts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.math.abs

/** Reads answers out loud, with the natural offline voice when it is downloaded, else the system voice. */
object VoiceService {
    private val _speakingId = MutableStateFlow<String?>(null)
    /** Id given to [speak] for the text being read, or null. */
    val speakingId: StateFlow<String?> = _speakingId

    private val synthLock = Mutex()
    private var synth: SherpaSynth? = null
    private var synthKey = "" // the model in [synth]

    /** Counts the readings: an old one stops as soon as a new one starts. */
    @Volatile
    private var turn = 0

    /** Reads [text] and returns at the end. Called again with the same [id], it stops the reading. */
    suspend fun speak(id: String, text: String) {
        if (_speakingId.value == id) return stop()
        if (SpokenText.clean(text).isBlank()) return stop()
        speakParts(id, Channel<String>(1).apply { trySend(text); close() })
    }

    /**
     * Reads pieces of an answer while it is being written, without a silence between them: the next one is prepared while
     * the current one plays. Returns when [parts] is closed and everything was read, or after [stop].
     * [onPart] gets the number of each piece when it starts. False when this device has no voice at all.
     */
    suspend fun speakParts(id: String, parts: ReceiveChannel<String>, onPart: (Int) -> Unit = {}): Boolean {
        stop()
        val mine = ++turn
        _speakingId.value = id
        fun alive() = turn == mine
        try {
            val lang = Strings.lang
            val natural = Prefs.voiceNeural.value && openSynth(lang)
            return if (natural) speakNatural(parts, lang, ::alive, onPart) else speakSystem(parts, lang, ::alive, onPart)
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

    /** Loads the natural voice before it is needed: the first words come sooner. */
    suspend fun prepare() {
        if (Prefs.voiceNeural.value) openSynth(Strings.lang)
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

    private fun speed(): Float = when (Prefs.voiceSpeed.value) {
        "slow" -> 0.85f
        "fast" -> 1.2f
        else -> 1f
    }

    private suspend fun speakSystem(parts: ReceiveChannel<String>, lang: String, alive: () -> Boolean, onPart: (Int) -> Unit): Boolean {
        var spoke = true
        var at = 0
        for (part in parts) {
            if (!alive()) break
            onPart(at++)
            for (chunk in SpokenText.chunks(SpokenText.clean(part, lang), 400)) {
                if (!alive()) break
                spoke = SystemTts.speak(chunk, lang, speed())
            }
        }
        return spoke
    }

    private suspend fun speakNatural(parts: ReceiveChannel<String>, lang: String, alive: () -> Boolean, onPart: (Int) -> Unit) = coroutineScope {
        val ready = Channel<Pair<Int, SynthAudio>>(1)
        val maker = launch {
            var at = 0
            for (part in parts) {
                for (chunk in SpokenText.chunks(SpokenText.clean(part, lang), 180)) {
                    if (!alive()) break
                    make(chunk, lang)?.let { ready.send(at to it) } // a bad sentence is skipped
                }
                at++
            }
            ready.close()
        }
        var shown = -1
        for ((at, audio) in ready) {
            if (!alive()) break
            if (at != shown) onPart(at)
            shown = at
            AudioOut.play(audio.samples, audio.sampleRate)
            if (!alive()) break
        }
        maker.cancel()
        true
    }

    private suspend fun make(text: String, lang: String): SynthAudio? = withContext(Dispatchers.Default) {
        synthLock.withLock { synth?.generate(text, speed(), lang, voice())?.let(::tidy) }
    }

    /** The voice chosen in the settings. */
    internal fun voice(): Int = (Prefs.voiceName.value.toIntOrNull() ?: 0).coerceIn(0, SherpaModels.VOICES - 1)

    /**
     * Supertonic speaks low and leaves a long blank around each sentence: brought close to the level of the other sounds
     * of the device, with a short breath between two sentences.
     */
    internal fun tidy(audio: SynthAudio): SynthAudio {
        val samples = audio.samples
        val peak = samples.maxOfOrNull { abs(it) } ?: return audio
        if (peak < 0.05f) return audio // nearly silent: not a voice
        val floor = peak * SILENCE
        val from = (samples.indexOfFirst { abs(it) > floor } - audio.sampleRate * LEAD_MS / 1000).coerceAtLeast(0)
        val to = (samples.indexOfLast { abs(it) > floor } + audio.sampleRate * TAIL_MS / 1000).coerceAtMost(samples.size)
        val gain = (PEAK / peak).coerceIn(1f, MAX_GAIN)
        return SynthAudio(FloatArray(to - from) { samples[from + it] * gain }, audio.sampleRate)
    }

    private suspend fun openSynth(lang: String): Boolean = withContext(Dispatchers.Default) {
        synthLock.withLock {
            if (!SherpaModels.hasVoice(lang)) return@withLock false
            val key = if (SherpaModels.hasNaturalVoice()) "natural" else lang
            if (synth != null && synthKey == key) return@withLock true
            closeSynth()
            runCatching {
                synth = SherpaSynth(SherpaModels.voiceFiles(lang))
                synthKey = key
            }.isSuccess
        }
    }

    private fun closeSynth() {
        synth?.close()
        synth = null
        synthKey = ""
    }

    private const val PEAK = 0.9f
    private const val MAX_GAIN = 2.5f
    private const val SILENCE = 0.02f // below this share of the loudest sound
    private const val LEAD_MS = 60
    private const val TAIL_MS = 220
}

/** Turns a Markdown answer into text that sounds right. */
internal object SpokenText {
    private val codeBlock = Regex("```[\\s\\S]*?```")
    private val card = Regex("\\[\\[[^\\]]*\\]\\]")
    private val image = Regex("!\\[[^\\]]*\\]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]*)\\]\\([^)]*\\)")
    private val url = Regex("https?://\\S+")
    private val marks = Regex("[*#_`>~|]|(?<![=!<>\\s])==(?!=)|(?<!=)==(?![=\\s])")
    private val lineMark = Regex("^\\s*(?:#{1,6}|[-*+•]|>+)\\s+")
    private val tableRule = Regex("^[\\s|:-]*-{2,}[\\s|:-]*$")
    private val spaces = Regex("[ \\t]+")

    /** [lang]: language of the voice, to say the symbols ("25 °C", "80 km/h") with words. */
    fun clean(s: String, lang: String = ""): String {
        val text = withoutEmoji(
            Citations.remove(s).replace(codeBlock, " ").replace(card, " ").replace(image, " ").replace(link) { it.groupValues[1] }.replace(url, " "),
        )
        // The voice only pauses at an end mark: a title or a line of a list gets one.
        val lines = text.lines().filterNot(tableRule::matches)
            .map { it.replace(lineMark, "").trim().trim('|').replace(" | ", ", ").replace(marks, "").trim() }.filter { it.isNotEmpty() }
        val joined = lines.mapIndexed { i, line -> if (i < lines.lastIndex && line.last().isLetterOrDigit()) "$line." else line }.joinToString(" ")
        return SpokenUnits.say(joined, lang).replace(spaces, " ").trim()
    }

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

/** Symbols and units that the voices spell or skip, written with words. */
internal object SpokenUnits {
    private val fr = mapOf(
        "°C" to "degrés", "°F" to "degrés Fahrenheit", "°" to "degrés", "km/h" to "kilomètres heure", "m/s" to "mètres par seconde", "km²" to "kilomètres carrés",
        "m²" to "mètres carrés", "m³" to "mètres cubes", "km" to "kilomètres", "cm" to "centimètres", "mm" to "millimètres", "kg" to "kilos", "mg" to "milligrammes",
        "%" to "pour cent", "€" to "euros", "$" to "dollars", "£" to "livres", "=" to "égale", "×" to "fois", "÷" to "divisé par", "+" to "plus", "≈" to "environ",
    )
    private val en = mapOf(
        "°C" to "degrees", "°F" to "degrees Fahrenheit", "°" to "degrees", "km/h" to "kilometers per hour", "m/s" to "meters per second", "km²" to "square kilometers",
        "m²" to "square meters", "m³" to "cubic meters", "km" to "kilometers", "cm" to "centimeters", "mm" to "millimeters", "kg" to "kilograms", "mg" to "milligrams",
        "%" to "percent", "€" to "euros", "$" to "dollars", "£" to "pounds", "=" to "equals", "×" to "times", "÷" to "divided by", "+" to "plus", "≈" to "about",
    )
    private val es = mapOf(
        "°C" to "grados", "°F" to "grados Fahrenheit", "°" to "grados", "km/h" to "kilómetros por hora", "m/s" to "metros por segundo", "km²" to "kilómetros cuadrados",
        "m²" to "metros cuadrados", "m³" to "metros cúbicos", "km" to "kilómetros", "cm" to "centímetros", "mm" to "milímetros", "kg" to "kilos", "mg" to "miligramos",
        "%" to "por ciento", "€" to "euros", "$" to "dólares", "£" to "libras", "=" to "es igual a", "×" to "por", "÷" to "dividido por", "+" to "más", "≈" to "unos",
    )
    private val de = mapOf(
        "°C" to "Grad", "°F" to "Grad Fahrenheit", "°" to "Grad", "km/h" to "Kilometer pro Stunde", "m/s" to "Meter pro Sekunde", "km²" to "Quadratkilometer",
        "m²" to "Quadratmeter", "m³" to "Kubikmeter", "km" to "Kilometer", "cm" to "Zentimeter", "mm" to "Millimeter", "kg" to "Kilo", "mg" to "Milligramm",
        "%" to "Prozent", "€" to "Euro", "$" to "Dollar", "£" to "Pfund", "=" to "gleich", "×" to "mal", "÷" to "geteilt durch", "+" to "plus", "≈" to "etwa",
    )
    private val all = mapOf("fr" to fr, "en" to en, "es" to es, "de" to de)

    private val before = Regex("([€$£])\\s?(\\d+(?:[.,]\\d+)*)") // "$20" is said "20 dollars"
    // The longest first: "km/h" before "km". A unit only counts after a number.
    private val after = Regex("(\\d)[\\s\\u00A0\\u202F]?(°\\s?[CF]|°|km/h|m/s|km²|m²|m³|km|cm|mm|kg|mg|%|€|\\$|£)(?![\\p{L}\\d²³/])")
    private val signs = Regex("\\s([=×÷+≈])\\s?(?=\\d)")
    private val frenchTime = Regex("\\b(\\d{1,2})\\s?h\\s?(\\d{2})?\\b")

    fun say(s: String, lang: String): String {
        val words = all[lang] ?: return s
        var out = s.replace(before) { "${it.groupValues[2]} ${words.getValue(it.groupValues[1])}" }
            .replace(after) { "${it.groupValues[1]} ${words.getValue(it.groupValues[2].filterNot(Char::isWhitespace))}" }
            .replace(signs) { " ${words.getValue(it.groupValues[1])} " }
        if (lang == "fr") {
            out = out.replace(frenchTime) { m -> listOf(m.groupValues[1], "heures", m.groupValues[2].takeIf { it != "00" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" ") }
        }
        return out
    }
}
