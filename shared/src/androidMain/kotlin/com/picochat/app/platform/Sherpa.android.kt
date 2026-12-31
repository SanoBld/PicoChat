package com.picochat.app.platform

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

actual object SherpaRuntime {
    actual val available: Boolean by lazy { runCatching { System.loadLibrary("sherpa-onnx-jni") }.isSuccess }
}

actual class SherpaRecognizer actual constructor(files: SttFiles, lang: String) {
    private val vad = Vad(
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = files.vad,
                threshold = VadSettings.THRESHOLD,
                minSilenceDuration = VadSettings.MIN_SILENCE,
                minSpeechDuration = VadSettings.MIN_SPEECH,
                windowSize = VadSettings.WINDOW,
                maxSpeechDuration = VadSettings.MAX_SPEECH,
            ),
            sampleRate = MIC_SAMPLE_RATE,
            numThreads = 1,
        ),
    )
    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            modelConfig = if (files.canary) OfflineModelConfig(
                canary = OfflineCanaryModelConfig(encoder = files.encoder, decoder = files.decoder, srcLang = lang, tgtLang = lang, usePnc = true),
                tokens = files.tokens,
                numThreads = 2,
            ) else OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = files.encoder,
                    decoder = files.decoder,
                    language = lang,
                    task = "transcribe",
                    tailPaddings = VadSettings.TAIL_PADDINGS,
                ),
                tokens = files.tokens,
                modelType = "whisper",
                numThreads = 2,
            ),
        ),
    )

    private val frame = SpeechFrame(whisper = !files.canary)

    actual val speaking: Boolean get() = vad.isSpeechDetected()

    actual fun accept(samples: FloatArray): List<String> {
        frame.add(samples)
        vad.acceptWaveform(samples)
        return drain()
    }

    actual fun flush(): List<String> {
        vad.flush()
        return drain()
    }

    private fun drain(): List<String> {
        val out = mutableListOf<String>()
        while (!vad.empty()) {
            val speech = vad.front()
            vad.pop()
            val stream = recognizer.createStream()
            stream.acceptWaveform(frame.around(speech.start, speech.samples), MIC_SAMPLE_RATE)
            recognizer.decode(stream)
            out += recognizer.getResult(stream).text.trim()
            stream.release()
        }
        return out.filter { it.isNotEmpty() }
    }

    actual fun reset() {
        frame.reset()
        vad.reset()
        vad.clear()
    }

    actual fun close() {
        vad.release()
        recognizer.release()
    }
}

actual class SherpaSynth actual constructor(files: TtsFiles) {
    private val supertonic = files is TtsFiles.Supertonic
    private val tts = OfflineTts(
        config = OfflineTtsConfig(
            model = when (files) {
                is TtsFiles.Piper -> OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(model = files.model, tokens = files.tokens, dataDir = files.dataDir, lengthScale = 1f),
                    numThreads = 2,
                )
                is TtsFiles.Supertonic -> OfflineTtsModelConfig(
                    supertonic = OfflineTtsSupertonicModelConfig(
                        durationPredictor = files.durationPredictor, textEncoder = files.textEncoder,
                        vectorEstimator = files.vectorEstimator, vocoder = files.vocoder, ttsJson = files.ttsJson,
                        unicodeIndexer = files.unicodeIndexer, voiceStyle = files.voiceStyle,
                    ),
                    numThreads = 2,
                )
            },
        ),
    )

    actual fun generate(text: String, speed: Float, lang: String, voice: Int): SynthAudio? {
        val a = if (supertonic) {
            tts.generateWithConfig(text, GenerationConfig(sid = voice, speed = speed, numSteps = SUPERTONIC_STEPS, extra = mapOf("lang" to lang)))
        } else {
            tts.generate(text = text, sid = 0, speed = speed)
        }
        return if (a.samples.isEmpty()) null else SynthAudio(a.samples, a.sampleRate)
    }

    actual fun close() = tts.release()
}
