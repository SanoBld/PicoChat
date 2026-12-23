package com.picochat.app

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import com.picochat.app.core.AppVisibility
import com.picochat.app.domain.AppServices
import com.picochat.app.domain.TurnEnd
import com.picochat.app.domain.VoiceInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Speech recognition for the other apps. The assistant of the phone has to provide it: without this, choosing PicoChat
 * would break the microphone button of the apps that use the default recognizer.
 */
class PicoRecognitionService : RecognitionService() {
    private val scope = MainScope()
    private var job: Job? = null

    @Volatile
    private var finish = false

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback) {
        if (job?.isActive == true || VoiceInput.listening.value) {
            runCatching { listener.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY) }
            return
        }
        finish = false
        job = scope.launch {
            // The app that asked can disappear at any time: its calls then fail.
            runCatching { listen(listener) }.onFailure { VoiceInput.cancel() }
        }
    }

    private suspend fun listen(to: Callback) {
        AppBootstrap.start()
        AppServices.load()
        if (!VoiceInput.start()) return to.error(SpeechRecognizer.ERROR_CLIENT)
        to.readyForSpeech(Bundle())
        var last = ""
        var waited = 0L
        while (true) {
            delay(STEP_MS)
            waited += STEP_MS
            to.rmsChanged(VoiceInput.levels.value.last() * 12 - 2)
            val now = VoiceInput.transcript.value.trim()
            if (now != last) {
                if (last.isEmpty()) to.beginningOfSpeech()
                last = now
                to.partialResults(words(now))
            }
            if (finish || (now.isNotEmpty() && VoiceInput.silenceMs() >= TurnEnd.wait(now))) break
            if (now.isEmpty() && waited > MAX_WAIT_MS) break
        }
        to.endOfSpeech()
        val text = VoiceInput.stop().trim()
        if (!AppVisibility.visible.value) VoiceInput.release() // the model does not stay in memory for another app
        if (text.isEmpty()) to.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) else to.results(words(text))
    }

    private fun words(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }

    override fun onStopListening(listener: Callback) {
        finish = true
    }

    override fun onCancel(listener: Callback) {
        if (job?.isActive != true) return // the microphone may be in use by PicoChat itself
        job?.cancel()
        scope.launch { VoiceInput.cancel() }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val STEP_MS = 100L
        const val MAX_WAIT_MS = 15_000L
    }
}
