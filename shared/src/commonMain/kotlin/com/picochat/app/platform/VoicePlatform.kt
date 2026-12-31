package com.picochat.app.platform

/** The voice of the system (Android TTS, Apple speech, Windows SAPI, Linux speech-dispatcher). */
expect object SystemTts {
    /** Reads [text] and returns at the end. [speed]: 1 = normal. False when this device has no system voice. */
    suspend fun speak(text: String, lang: String, speed: Float = 1f): Boolean
    fun stop()
}

interface SystemSttListener {
    /** Words of the current phrase, still changing. */
    fun onPartial(text: String)
    /** The phrase is over: [text] will not change any more. */
    fun onFinal(text: String)
    /** Volume of the voice, 0 to 1. */
    fun onLevel(level: Float)
    /** The recognizer stopped. When [canRestart] is true, listening again makes sense. [error]: code of the system. */
    fun onEnd(canRestart: Boolean, error: Int = 0)
}

/** The speech recognizer of the system (Android and iOS). Used when the offline model is missing. */
expect object SystemStt {
    /** Asks the permissions and starts. False when there is no recognizer or no permission. */
    suspend fun start(lang: String, listener: SystemSttListener): Boolean
    /** Ends the phrase: the last words still arrive in [SystemSttListener.onFinal]. */
    fun stop()
    fun cancel()
}

/** What the person decided about the microphone. */
expect object MicAccess {
    /** True when the app is not allowed to listen. */
    fun denied(): Boolean
    /** The system page where the person allows it. */
    fun openSettings()
}

/** Microphone, as 16 kHz mono samples between -1 and 1. */
expect class MicRecorder() {
    /**
     * Asks the permission and starts. [onAudio] is called on a background thread. [cancelEcho]: the app is speaking at the
     * same time, the system removes its voice from the sound when it can.
     */
    suspend fun start(cancelEcho: Boolean = false, onAudio: (FloatArray) -> Unit): Boolean
    fun stop()
}

const val MIC_SAMPLE_RATE = 16_000

/** Plays sound samples, one at a time. */
expect object AudioOut {
    /** Returns when the sound is over, or was stopped. */
    suspend fun play(samples: FloatArray, sampleRate: Int)
    fun stop()
}

/** Files of the offline speech recognition. [canary]: NVIDIA Canary instead of Whisper. */
data class SttFiles(val vad: String, val encoder: String, val decoder: String, val tokens: String, val canary: Boolean = false)

/** sherpa-onnx (offline voice models). */
expect object SherpaRuntime {
    /** False when the native library is missing on this device. */
    val available: Boolean
}

/** Voice detector + Whisper or Canary. Not thread safe: always call it from the same coroutine. */
expect class SherpaRecognizer(files: SttFiles, lang: String) {
    /** Someone is speaking at the end of the audio given so far. */
    val speaking: Boolean
    /** Gives audio, returns the phrases that just ended. */
    fun accept(samples: FloatArray): List<String>
    /** Decodes what is left. */
    fun flush(): List<String>
    fun reset()
    fun close()
}

class SynthAudio(val samples: FloatArray, val sampleRate: Int)

/** Files of a neural voice. */
sealed interface TtsFiles {
    /** One voice of one language (the first versions of PicoChat). */
    class Piper(val model: String, val tokens: String, val dataDir: String) : TtsFiles

    /** Supertonic: ten voices that speak every language of the app, in the folder [dir]. */
    class Supertonic(dir: String) : TtsFiles {
        val durationPredictor = "$dir/duration_predictor.int8.onnx"
        val textEncoder = "$dir/text_encoder.int8.onnx"
        val vectorEstimator = "$dir/vector_estimator.int8.onnx"
        val vocoder = "$dir/vocoder.int8.onnx"
        val ttsJson = "$dir/tts.json"
        val unicodeIndexer = "$dir/unicode_indexer.bin"
        val voiceStyle = "$dir/voice.bin"
    }
}

/** Steps of Supertonic: more costs more time for no clear gain. */
internal const val SUPERTONIC_STEPS = 8

/** Neural voice. Not thread safe. */
expect class SherpaSynth(files: TtsFiles) {
    /**
     * Null when the sentence could not be read. [speed]: 1 = normal, 2 = twice as fast. [lang] and [voice] only count
     * for Supertonic.
     */
    fun generate(text: String, speed: Float = 1f, lang: String = "en", voice: Int = 0): SynthAudio?
    fun close()
}

/** Settings of the voice detector, the same on every platform. */
internal object VadSettings {
    const val THRESHOLD = 0.5f
    const val MIN_SILENCE = 0.4f
    const val MIN_SPEECH = 0.2f
    const val MAX_SPEECH = 20f
    const val WINDOW = 512
    const val BUFFER_SECONDS = 30f
    const val TAIL_PADDINGS = 300
}
