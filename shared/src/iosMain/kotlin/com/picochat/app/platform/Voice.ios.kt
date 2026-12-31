@file:OptIn(ExperimentalForeignApi::class)

package com.picochat.app.platform

import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIApplication
import platform.Foundation.NSURL
import platform.AVFAudio.AVAudioSessionRecordPermissionDenied
import com.picochat.app.util.Downsampler
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioPlayerNodeCompletionDataPlayedBack
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetooth
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.setActive
import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognitionTask
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.darwin.NSObject
import kotlin.concurrent.Volatile
import kotlin.math.sqrt

private val regions = mapOf("en" to "en-US", "fr" to "fr-FR", "es" to "es-ES", "de" to "de-DE")

/** The region of the phone when it speaks [lang] ("fr-CA"), else the main one ("fr-FR"). */
private fun localeTag(lang: String): String {
    val device = NSLocale.preferredLanguages.firstOrNull() as? String
    return if (device != null && device.startsWith("$lang-")) device else regions[lang] ?: "en-US"
}

/** One session for the microphone and the speaker, so that the voice mode can switch between them. */
private fun openAudioSession() {
    val s = AVAudioSession.sharedInstance()
    s.setCategory(
        AVAudioSessionCategoryPlayAndRecord,
        AVAudioSessionCategoryOptionDefaultToSpeaker or AVAudioSessionCategoryOptionAllowBluetooth,
        null,
    )
    s.setActive(true, null)
}

private suspend fun microphoneAllowed(): Boolean {
    val answer = CompletableDeferred<Boolean>()
    AVAudioSession.sharedInstance().requestRecordPermission { answer.complete(it) }
    return answer.await()
}

/** Samples of the first channel. */
private fun AVAudioPCMBuffer.samples(): FloatArray {
    val channel = floatChannelData?.get(0) ?: return FloatArray(0)
    return FloatArray(frameLength.toInt()) { channel[it] }
}

actual object SystemTts {
    private val synth by lazy { AVSpeechSynthesizer().also { it.delegate = delegate } }

    @Volatile
    private var ending: CompletableDeferred<Boolean>? = null

    private val delegate = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
            ending?.complete(true)
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) {
            ending?.complete(true)
        }
    }

    actual suspend fun speak(text: String, lang: String, speed: Float): Boolean {
        val end = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            openAudioSession()
            val u = AVSpeechUtterance(string = text)
            u.voice = bestVoice(lang)
            u.rate = AVSpeechUtteranceDefaultSpeechRate * (1 + (speed - 1) / 2) // the scale of iOS is twice as steep
            ending = end
            synth.speakUtterance(u)
        }
        return end.await()
    }

    /** The most natural installed voice: the region of the phone first. */
    private fun bestVoice(lang: String): AVSpeechSynthesisVoice? {
        val tag = localeTag(lang)
        return AVSpeechSynthesisVoice.speechVoices().filterIsInstance<AVSpeechSynthesisVoice>()
            .filter { it.language.startsWith(lang) }
            .maxByOrNull { it.quality * 2 + if (it.language == tag) 1 else 0 }
            ?: AVSpeechSynthesisVoice.voiceWithLanguage(tag)
    }

    actual fun stop() {
        val end = ending
        MainScope().launch {
            synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            end?.complete(true)
        }
    }
}

actual object MicAccess {
    actual fun denied() = AVAudioSession.sharedInstance().recordPermission() == AVAudioSessionRecordPermissionDenied

    actual fun openSettings() {
        NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let {
            UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any>(), null)
        }
    }
}

actual object SystemStt {
    private var engine: AVAudioEngine? = null
    private var request: SFSpeechAudioBufferRecognitionRequest? = null
    private var task: SFSpeechRecognitionTask? = null

    private suspend fun speechAllowed(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        SFSpeechRecognizer.requestAuthorization {
            answer.complete(it == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized)
        }
        return answer.await()
    }

    actual suspend fun start(lang: String, listener: SystemSttListener): Boolean {
        if (!speechAllowed() || !microphoneAllowed()) return false
        return withContext(Dispatchers.Main) { listen(lang, listener) }
    }

    private fun listen(lang: String, listener: SystemSttListener): Boolean {
        close()
        val recognizer = SFSpeechRecognizer(NSLocale(localeTag(lang)))
        if (!recognizer.isAvailable()) return false
        openAudioSession()
        val req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true
        if (recognizer.supportsOnDeviceRecognition) req.requiresOnDeviceRecognition = true // nothing leaves the phone
        val e = AVAudioEngine()
        val input = e.inputNode
        val format = input.outputFormatForBus(0u)
        if (format.sampleRate <= 0.0) return false
        input.installTapOnBus(0u, 1024u, format) { buffer, _ ->
            if (buffer != null) {
                req.appendAudioPCMBuffer(buffer)
                listener.onLevel(volume(buffer.samples()))
            }
        }
        e.prepare()
        if (!e.startAndReturnError(null)) return false
        engine = e
        request = req
        var over = false
        task = recognizer.recognitionTaskWithRequest(req) { result, error ->
            if (!over) {
                val words = result?.bestTranscription?.formattedString.orEmpty()
                val final = result?.isFinal() == true
                over = final || error != null
                if (final) listener.onFinal(words) else if (words.isNotEmpty()) listener.onPartial(words)
                if (over) {
                    if (request === req) close()
                    listener.onEnd(canRestart = true)
                }
            }
        }
        return true
    }

    private fun volume(s: FloatArray): Float {
        if (s.isEmpty()) return 0f
        var sum = 0.0
        for (v in s) sum += v * v
        return (sqrt(sum / s.size) * 7).toFloat().coerceIn(0f, 1f)
    }

    actual fun stop() {
        MainScope().launch {
            engine?.stop()
            engine?.inputNode?.removeTapOnBus(0u)
            request?.endAudio()
        }
    }

    actual fun cancel() {
        MainScope().launch { close() }
    }

    private fun close() {
        engine?.stop()
        engine?.inputNode?.removeTapOnBus(0u)
        task?.cancel()
        engine = null
        request = null
        task = null
    }
}

actual class MicRecorder {
    private var engine: AVAudioEngine? = null

    actual suspend fun start(cancelEcho: Boolean, onAudio: (FloatArray) -> Unit): Boolean {
        if (!microphoneAllowed()) return false
        openAudioSession()
        val e = AVAudioEngine()
        val input = e.inputNode
        val format = input.outputFormatForBus(0u)
        if (format.sampleRate < MIC_SAMPLE_RATE) return false // no microphone, or a very old headset
        val downsampler = Downsampler(format.sampleRate, MIC_SAMPLE_RATE.toDouble())
        input.installTapOnBus(0u, 4096u, format) { buffer, _ ->
            if (buffer != null) onAudio(downsampler.process(buffer.samples()))
        }
        e.prepare()
        if (!e.startAndReturnError(null)) {
            input.removeTapOnBus(0u)
            return false
        }
        engine = e
        return true
    }

    actual fun stop() {
        engine?.inputNode?.removeTapOnBus(0u)
        engine?.stop()
        engine = null
    }
}

actual object AudioOut {
    @Volatile
    private var player: AVAudioPlayerNode? = null

    actual suspend fun play(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        openAudioSession()
        val format = AVAudioFormat(standardFormatWithSampleRate = sampleRate.toDouble(), channels = 1u)
        val buffer = AVAudioPCMBuffer(format, samples.size.toUInt()) ?: return
        val channel = buffer.floatChannelData?.get(0) ?: return
        for (i in samples.indices) channel[i] = samples[i]
        buffer.frameLength = samples.size.toUInt()

        val engine = AVAudioEngine()
        val node = AVAudioPlayerNode()
        engine.attachNode(node)
        engine.connect(node, engine.mainMixerNode, format)
        if (!engine.startAndReturnError(null)) return
        val end = CompletableDeferred<Unit>()
        node.scheduleBuffer(buffer, AVAudioPlayerNodeCompletionDataPlayedBack) { end.complete(Unit) }
        player = node
        node.play()
        try {
            end.await()
        } finally {
            if (player === node) player = null
            node.stop()
            engine.stop()
        }
    }

    actual fun stop() {
        player?.stop() // calls the end of [play]
        player = null
    }
}
