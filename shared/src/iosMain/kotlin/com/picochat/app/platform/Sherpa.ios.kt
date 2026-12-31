@file:OptIn(ExperimentalForeignApi::class)

package com.picochat.app.platform

import com.picochat.cinterop.pico_free
import com.picochat.cinterop.pico_stt_accept
import com.picochat.cinterop.pico_stt_close
import com.picochat.cinterop.pico_stt_config
import com.picochat.cinterop.pico_stt_decode
import com.picochat.cinterop.pico_stt_flush
import com.picochat.cinterop.pico_stt_next
import com.picochat.cinterop.pico_stt_open
import com.picochat.cinterop.pico_stt_reset
import com.picochat.cinterop.pico_stt_speaking
import com.picochat.cinterop.pico_tts_close
import com.picochat.cinterop.pico_tts_generate
import com.picochat.cinterop.pico_tts_open
import com.picochat.cinterop.pico_tts_open_supertonic
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value

/** Linked in the app itself (native/ios). */
actual object SherpaRuntime {
    actual val available = true
}

actual class SherpaRecognizer actual constructor(files: SttFiles, lang: String) {
    private val handle = memScoped {
        val c = alloc<pico_stt_config>()
        c.vad = files.vad.cstr.ptr
        c.encoder = files.encoder.cstr.ptr
        c.decoder = files.decoder.cstr.ptr
        c.tokens = files.tokens.cstr.ptr
        c.lang = lang.cstr.ptr
        c.threshold = VadSettings.THRESHOLD
        c.min_silence = VadSettings.MIN_SILENCE
        c.min_speech = VadSettings.MIN_SPEECH
        c.max_speech = VadSettings.MAX_SPEECH
        c.buffer_seconds = VadSettings.BUFFER_SECONDS
        c.window = VadSettings.WINDOW
        c.tail_paddings = VadSettings.TAIL_PADDINGS
        c.sample_rate = MIC_SAMPLE_RATE
        c.canary = if (files.canary) 1 else 0
        checkNotNull(pico_stt_open(c.ptr)) { "The speech model could not be loaded" }
    }

    private val frame = SpeechFrame(whisper = !files.canary)

    actual val speaking: Boolean get() = pico_stt_speaking(handle) != 0

    actual fun accept(samples: FloatArray): List<String> {
        frame.add(samples)
        if (samples.isNotEmpty()) pico_stt_accept(handle, samples.refTo(0), samples.size)
        return drain()
    }

    actual fun flush(): List<String> {
        pico_stt_flush(handle)
        return drain()
    }

    private fun drain(): List<String> {
        val out = mutableListOf<String>()
        while (true) {
            val (start, speech) = next() ?: break
            val sound = frame.around(start, speech)
            val text = pico_stt_decode(handle, sound.refTo(0), sound.size) ?: continue
            out += text.toKString().trim()
            pico_free(text)
        }
        return out.filter { it.isNotEmpty() }
    }

    private fun next(): Pair<Int, FloatArray>? = memScoped {
        val start = alloc<IntVar>()
        val count = alloc<IntVar>()
        val samples = pico_stt_next(handle, start.ptr, count.ptr) ?: return@memScoped null
        val speech = FloatArray(count.value) { samples[it] }
        pico_free(samples)
        start.value to speech
    }

    actual fun reset() {
        frame.reset()
        pico_stt_reset(handle)
    }

    actual fun close() = pico_stt_close(handle)
}

actual class SherpaSynth actual constructor(files: TtsFiles) {
    private val handle = checkNotNull(
        when (files) {
            is TtsFiles.Piper -> pico_tts_open(files.model, files.tokens, files.dataDir)
            is TtsFiles.Supertonic -> pico_tts_open_supertonic(
                files.durationPredictor, files.textEncoder, files.vectorEstimator, files.vocoder, files.ttsJson,
                files.unicodeIndexer, files.voiceStyle,
            )
        },
    ) { "The voice could not be loaded" }

    actual fun generate(text: String, speed: Float, lang: String, voice: Int): SynthAudio? = memScoped {
        val count = alloc<IntVar>()
        val rate = alloc<IntVar>()
        val samples = pico_tts_generate(handle, text, speed, lang, voice, SUPERTONIC_STEPS, count.ptr, rate.ptr) ?: return@memScoped null
        val audio = SynthAudio(FloatArray(count.value) { samples[it] }, rate.value)
        pico_free(samples)
        audio
    }

    actual fun close() = pico_tts_close(handle)
}
