package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.platform.MIC_SAMPLE_RATE
import com.picochat.app.platform.MicRecorder
import com.picochat.app.platform.SherpaRecognizer
import com.picochat.app.platform.SttFiles
import com.picochat.app.platform.SystemStt
import com.picochat.app.platform.SystemSttListener
import com.picochat.app.platform.VadSettings
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.math.sqrt

/**
 * Live dictation. Default engine: voice detector + Whisper, offline (sherpa-onnx).
 * Without its model, or when the person prefers it: the recognizer of the system.
 */
object VoiceInput {
    const val LEVEL_COUNT = 28
    private val flat = List(LEVEL_COUNT) { 0f }

    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening

    private val _loading = MutableStateFlow(false)
    /** The model is being prepared, or the last words are being decoded. */
    val loading: StateFlow<Boolean> = _loading

    private val _transcript = MutableStateFlow("")
    /** Words heard in this dictation. */
    val transcript: StateFlow<String> = _transcript

    private val _levels = MutableStateFlow(flat)
    /** The last volumes of the voice (0 to 1), newest at the end. */
    val levels: StateFlow<List<Float>> = _levels

    /** Code of the system recognizer when it gave up, 0 otherwise. Shown to the person, to find the cause. */
    var lastError = 0
        private set

    private var turnSilence: () -> Long = { 0L }

    /** How long the person has been silent, in ms. 0 while they speak. */
    fun silenceMs(): Long = turnSilence()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex() // start, stop and cancel never overlap
    private var engine: Engine? = null

    private var original = "" // text of the field before the dictation
    private var onText: ((String) -> Unit)? = null

    /**
     * Starts listening. [onText] gets the full text of the message field ([original] + the words heard) at
     * each change, on a background thread. Returns false when this device has no speech engine or the
     * microphone is refused.
     * [spokenByApp]: what the app is saying out loud during the dictation. Its own words, heard through the microphone,
     * are left out. Only the offline engine can do that: it is then the only one tried.
     */
    suspend fun start(original: String = "", spokenByApp: (() -> String)? = null, onText: (String) -> Unit = {}): Boolean = lock.withLock {
        withContext(Dispatchers.Default) {
            engine?.end(keepLastWords = false)
            engine = null
            this@VoiceInput.original = original
            this@VoiceInput.onText = onText
            _transcript.value = ""
            _levels.value = flat
            lastError = 0
            val offline = if (Prefs.voiceEngine.value == "whisper" && SherpaModels.hasAsr()) WhisperEngine(spokenByApp) else null
            for (e in listOfNotNull(offline, SystemEngine().takeIf { spokenByApp == null })) {
                _listening.value = true
                val ok = runCatching { e.begin() }.getOrDefault(false)
                _loading.value = false
                if (ok) {
                    engine = e
                    turnSilence = e::silence
                    return@withContext true
                }
                e.end(keepLastWords = false)
            }
            finish()
            false
        }
    }

    /** Ends the dictation, waits for the last words and returns the full text of the field. */
    suspend fun stop(): String = lock.withLock {
        withContext(Dispatchers.Default) {
            val e = engine
            if (e != null) {
                _loading.value = true
                e.end(keepLastWords = true)
            }
            val text = fullText()
            finish()
            text
        }
    }

    /** Ends the dictation and puts the field back as it was. */
    suspend fun cancel() = lock.withLock {
        withContext(Dispatchers.Default) {
            val e = engine
            if (e != null) {
                e.end(keepLastWords = false)
                onText?.invoke(original)
            }
            finish()
        }
    }

    /** Frees the memory of the offline model. */
    suspend fun release() {
        cancel()
        lock.withLock { WhisperEngine.closeModel() }
    }

    // After this, a late result cannot write in the field any more.
    private fun finish() {
        engine = null
        turnSilence = { 0L }
        onText = null
        _transcript.value = ""
        _levels.value = flat
        _loading.value = false
        _listening.value = false
    }

    private fun fullText(): String {
        val spoken = _transcript.value
        return if (original.isBlank()) spoken else if (spoken.isEmpty()) original else original.trimEnd() + " " + spoken
    }

    private fun heard(words: String) {
        _transcript.value = words.trim()
        onText?.invoke(fullText())
    }

    private fun level(v: Float) {
        _levels.value = _levels.value.drop(1) + v.coerceIn(0f, 1f)
    }

    private interface Engine {
        suspend fun begin(): Boolean
        suspend fun end(keepLastWords: Boolean)
        fun silence(): Long
    }

    // ── Offline engine ──────────────────────────────────────────────────────
    private class WhisperEngine(private val spokenByApp: (() -> String)?) : Engine {
        private val mic = MicRecorder()
        private val audio = Channel<FloatArray>(Channel.UNLIMITED)
        private var worker: Job? = null
        @Volatile
        private var keep = true
        private var words = ""

        // Counted in the sound itself: the words of a sentence are found after it, while the silence already runs.
        @Volatile
        private var quiet = 0L

        override fun silence() = quiet

        override suspend fun begin(): Boolean {
            _loading.value = true
            // The microphone first: what is said while the model loads (1 or 2 s) waits in [audio] instead of being lost.
            val ok = mic.start(cancelEcho = spokenByApp != null) { samples ->
                level(rms(samples) * 7)
                audio.trySend(samples)
            }
            if (!ok) return false
            val rec = openModel()
            worker = scope.launch {
                for (samples in audio) if (keep) {
                    add(rec.accept(samples))
                    quiet = if (rec.speaking) 0 else maxOf(quiet + samples.size * 1000L / MIC_SAMPLE_RATE, SILENCE_SEEN_MS)
                }
                if (keep) add(rec.flush())
            }
            return true
        }

        private fun add(raw: List<String>) {
            val phrases = raw.map(SpeechFilter::clean).filter { it.isNotEmpty() && (spokenByApp == null || !SpeechFilter.isEcho(it, spokenByApp.invoke())) }
            if (!keep || phrases.isEmpty()) return
            words = (listOf(words) + phrases).filter { it.isNotBlank() }.joinToString(" ")
            heard(words)
        }

        override suspend fun end(keepLastWords: Boolean) {
            if (!keepLastWords) keep = false
            mic.stop()
            audio.close()
            val w = worker ?: return
            if (keepLastWords && withTimeoutOrNull(8_000) { w.join() } == null) keep = false
            w.join() // the model is shared: the next dictation must not start before this one is out of it
        }

        private fun rms(s: FloatArray): Float {
            if (s.isEmpty()) return 0f
            var sum = 0.0
            for (v in s) sum += v * v
            return sqrt(sum / s.size).toFloat()
        }

        companion object {
            private var model: SherpaRecognizer? = null
            private var lang = ""
            private var files: SttFiles? = null

            /** The detector only says that a sentence is over after this silence. */
            const val SILENCE_SEEN_MS = (VadSettings.MIN_SILENCE * 1000).toLong()

            fun openModel(): SherpaRecognizer {
                val wanted = Strings.lang
                val best = SherpaModels.asrFiles()
                model?.let {
                    if (lang == wanted && files == best) return it.apply { reset() }
                }
                closeModel()
                return SherpaRecognizer(best, wanted).also {
                    model = it
                    files = best
                    lang = wanted
                }
            }

            fun closeModel() {
                model?.close()
                model = null
            }
        }
    }

    // ── System engine ───────────────────────────────────────────────────────
    private class SystemEngine : Engine, SystemSttListener {
        @Volatile
        private var wanted = true

        @Volatile
        private var stopping = false
        private var done = ""
        private var live = ""
        private var quickEnds = 0

        @Volatile
        private var changed = nowMillis()

        @Volatile
        private var ended = false

        /** The system says itself when a sentence is over. */
        override fun silence() = nowMillis() - changed + if (ended) SYSTEM_PAUSE_MS else 0

        override suspend fun begin(): Boolean = SystemStt.start(Strings.lang, this)

        override fun onPartial(text: String) {
            if (!wanted) return
            if (text != live) changed = nowMillis()
            ended = false
            live = text
            quickEnds = 0
            heard("$done $live")
        }

        override fun onFinal(text: String) {
            if (!wanted) return
            // some recognizers end with an empty result: the last partial words are kept
            done = "$done ${text.ifBlank { live }}".trim()
            live = ""
            if (text.isNotBlank()) ended = true
            heard(done)
        }

        override fun onLevel(level: Float) {
            if (wanted) level(level)
        }

        // The system stops after each silence: listen again until the person ends the dictation.
        override fun onEnd(canRestart: Boolean, error: Int) {
            if (!wanted || stopping) return
            if (!canRestart) lastError = error
            if (live.isNotBlank()) onFinal(live)
            if (!canRestart || ++quickEnds > MAX_SILENT_ENDS) {
                _listening.value = false
                return
            }
            scope.launch {
                delay(250)
                if (wanted && !stopping && !SystemStt.start(Strings.lang, this@SystemEngine)) _listening.value = false
            }
        }

        override suspend fun end(keepLastWords: Boolean) {
            stopping = true
            if (keepLastWords) {
                SystemStt.stop()
                delay(400) // the last words arrive just after
                if (live.isNotBlank()) onFinal(live)
            }
            wanted = false
            SystemStt.cancel()
        }

        private companion object {
            const val MAX_SILENT_ENDS = 40
            const val SYSTEM_PAUSE_MS = 800L
        }
    }
}
