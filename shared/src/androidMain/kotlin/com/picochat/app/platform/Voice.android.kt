package com.picochat.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.picochat.app.util.AndroidContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.concurrent.thread

private val regions = mapOf("en" to "US", "fr" to "FR", "es" to "ES", "de" to "DE")

/** The region of the device when it speaks [lang] ("fr-CA"), else the main one ("fr-FR"). */
internal fun localeFor(lang: String): Locale {
    val device = Locale.getDefault()
    return if (device.language == lang && device.country.isNotEmpty()) device else Locale(lang, regions[lang].orEmpty())
}

actual object SystemTts {
    private var tts: TextToSpeech? = null
    private var voiceLang = ""

    @Volatile
    private var ending: CompletableDeferred<Boolean>? = null

    private suspend fun open(): TextToSpeech? {
        tts?.let { return it }
        val ready = CompletableDeferred<Boolean>()
        val engine = withContext(Dispatchers.Main) { TextToSpeech(AndroidContext.app) { ready.complete(it == TextToSpeech.SUCCESS) } }
        if (withTimeoutOrNull(8_000) { ready.await() } != true) {
            engine.shutdown()
            return null
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = end(true)
            override fun onStop(id: String?, interrupted: Boolean) = end(true)
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = end(false)
            override fun onError(id: String?, code: Int) = end(false)
        })
        tts = engine
        return engine
    }

    private fun end(ok: Boolean) {
        ending?.complete(ok)
    }

    /** Best installed voice: the exact country and the highest quality first. */
    private fun pickVoice(t: TextToSpeech, lang: String) {
        if (voiceLang == lang) return
        val wanted = localeFor(lang)
        t.language = wanted
        fun score(v: Voice) = v.quality / 100 + (if (v.locale.country == wanted.country) 2 else 0) -
            (if (TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in v.features.orEmpty()) 20 else 0)
        runCatching { t.voices.filter { it.locale.language == wanted.language }.maxByOrNull(::score) }.getOrNull()?.let { t.voice = it }
        voiceLang = lang
    }

    actual suspend fun speak(text: String, lang: String, speed: Float): Boolean {
        val t = open() ?: return false
        pickVoice(t, lang)
        t.setSpeechRate(speed)
        val end = CompletableDeferred<Boolean>()
        ending = end
        if (t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pico") != TextToSpeech.SUCCESS) return false
        return end.await()
    }

    actual fun stop() {
        tts?.stop()
        end(true)
    }
}

actual object SystemStt {
    private val main = MainScope()
    private var recognizer: SpeechRecognizer? = null

    /**
     * When PicoChat is the assistant of the phone, Android's default recognizer is PicoChat's own empty
     * service: another one has to be named.
     */
    private fun otherService(): ComponentName? {
        val pm = AndroidContext.app.packageManager
        val all = pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).map { it.serviceInfo }
            .filter { it.packageName != AndroidContext.app.packageName }
        val best = all.firstOrNull { it.packageName.startsWith("com.google.android") } ?: all.firstOrNull() ?: return null
        return ComponentName(best.packageName, best.name)
    }

    actual suspend fun start(lang: String, listener: SystemSttListener): Boolean {
        val service = otherService() ?: return false
        if (!AndroidPlatform.request(Manifest.permission.RECORD_AUDIO)) return false
        return withContext(Dispatchers.Main) {
            recognizer?.destroy()
            val r = SpeechRecognizer.createSpeechRecognizer(AndroidContext.app, service)
            recognizer = r
            r.setRecognitionListener(Forward(listener))
            r.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeFor(lang).toLanguageTag())
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, AndroidContext.app.packageName),
            )
            true
        }
    }

    actual fun stop() {
        main.launch { recognizer?.stopListening() }
    }

    actual fun cancel() {
        main.launch {
            recognizer?.destroy()
            recognizer = null
        }
    }

    private class Forward(private val to: SystemSttListener) : RecognitionListener {
        private fun words(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

        override fun onPartialResults(partialResults: Bundle?) {
            words(partialResults).let { if (it.isNotBlank()) to.onPartial(it) }
        }

        override fun onResults(results: Bundle?) {
            to.onFinal(words(results))
            to.onEnd(canRestart = true)
        }

        override fun onError(error: Int) = to.onEnd(
            canRestart = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        )

        override fun onRmsChanged(rmsdB: Float) = to.onLevel(((rmsdB + 2) / 12).coerceIn(0f, 1f))
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

actual class MicRecorder {
    @Volatile
    private var running = false

    @SuppressLint("MissingPermission")
    actual suspend fun start(cancelEcho: Boolean, onAudio: (FloatArray) -> Unit): Boolean {
        if (!AndroidPlatform.request(Manifest.permission.RECORD_AUDIO)) return false
        val min = AudioRecord.getMinBufferSize(MIC_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val rec = AudioRecord(
            if (cancelEcho) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION, MIC_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, MIC_SAMPLE_RATE),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        val echo = if (cancelEcho && AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.also { it.enabled = true } else null
        rec.startRecording()
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { // taken by a call or another app
            echo?.release()
            rec.release()
            return false
        }
        running = true
        thread(name = "pico-mic") {
            val buf = ShortArray(MIC_SAMPLE_RATE / 16)
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) break
                if (n > 0) onAudio(FloatArray(n) { buf[it] / 32768f })
            }
            runCatching { rec.stop() }
            echo?.release()
            rec.release()
        }
        return true
    }

    actual fun stop() {
        running = false
    }
}

actual object AudioOut {
    @Volatile
    private var playing: AudioTrack? = null

    actual suspend fun play(samples: FloatArray, sampleRate: Int) = withContext(Dispatchers.IO) {
        if (samples.isEmpty()) return@withContext
        val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        try {
            track.write(pcm, 0, pcm.size)
            playing = track
            track.play()
            val limit = System.currentTimeMillis() + pcm.size * 1000L / sampleRate + 1500
            while (playing === track && track.playbackHeadPosition < pcm.size && System.currentTimeMillis() < limit) delay(30)
        } finally {
            if (playing === track) playing = null
            track.release()
        }
    }

    actual fun stop() {
        playing = null // [play] sees it within 30 ms and releases the track
    }
}
