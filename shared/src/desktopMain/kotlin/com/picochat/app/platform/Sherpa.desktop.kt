package com.picochat.app.platform

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.LibraryUtils
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsCallback
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

actual object SherpaRuntime {
    /** The library of this system is in the app (there is none for Windows on ARM). */
    actual val available: Boolean by lazy {
        val arch = if (System.getProperty("os.arch").orEmpty().lowercase() in setOf("aarch64", "arm64")) "aarch64" else "x64"
        val os = when (desktopOs) {
            DesktopOs.WINDOWS -> "win"
            DesktopOs.MAC -> "osx"
            DesktopOs.LINUX -> "linux"
        }
        LibraryUtils::class.java.classLoader.getResource("sherpa-onnx/native/$os-$arch/${System.mapLibraryName("sherpa-onnx-jni")}") != null
    }
}

actual class SherpaRecognizer actual constructor(files: SttFiles, lang: String) {
    private val vad = Vad(
        VadModelConfig.builder()
            .setSileroVadModelConfig(
                SileroVadModelConfig.builder()
                    .setModel(files.vad)
                    .setThreshold(VadSettings.THRESHOLD)
                    .setMinSilenceDuration(VadSettings.MIN_SILENCE)
                    .setMinSpeechDuration(VadSettings.MIN_SPEECH)
                    .setMaxSpeechDuration(VadSettings.MAX_SPEECH)
                    .setWindowSize(VadSettings.WINDOW)
                    .build(),
            )
            .setSampleRate(MIC_SAMPLE_RATE)
            .setNumThreads(1)
            .build(),
    )
    private val recognizer = OfflineRecognizer(
        OfflineRecognizerConfig.builder()
            .setOfflineModelConfig(
                modelConfig(files, lang),
            )
            .build(),
    )

    private val frame = SpeechFrame(whisper = !files.canary)

    actual val speaking: Boolean get() = vad.isSpeechDetected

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

private fun modelConfig(files: SttFiles, lang: String): OfflineModelConfig {
    val config = OfflineModelConfig.builder().setTokens(files.tokens).setNumThreads(2)
    if (files.canary) {
        config.setCanary(
            OfflineCanaryModelConfig.builder().setEncoder(files.encoder).setDecoder(files.decoder).setSrcLang(lang).setTgtLang(lang).setUsePnc(true).build(),
        )
    } else {
        config.setModelType("whisper").setWhisper(
            OfflineWhisperModelConfig.builder().setEncoder(files.encoder).setDecoder(files.decoder).setLanguage(lang)
                .setTask("transcribe").setTailPaddings(VadSettings.TAIL_PADDINGS).build(),
        )
    }
    return config.build()
}

actual class SherpaSynth actual constructor(files: TtsFiles) {
    private val supertonic = files is TtsFiles.Supertonic
    private val tts = OfflineTts(OfflineTtsConfig.builder().setModel(voiceConfig(files)).build())

    actual fun generate(text: String, speed: Float, lang: String, voice: Int): SynthAudio? {
        val a = if (supertonic) {
            val config = GenerationConfig().apply {
                sid = voice
                this.speed = speed
                numSteps = SUPERTONIC_STEPS
                extra = mapOf("lang" to lang)
            }
            tts.generateWithConfigAndCallback(text, config, OfflineTtsCallback { 1 })
        } else {
            tts.generate(text, 0, speed)
        }
        return if (a.samples.isEmpty()) null else SynthAudio(a.samples, a.sampleRate)
    }

    actual fun close() = tts.release()
}

private fun voiceConfig(files: TtsFiles): OfflineTtsModelConfig {
    val config = OfflineTtsModelConfig.builder().setNumThreads(2)
    when (files) {
        is TtsFiles.Piper -> config.setVits(
            OfflineTtsVitsModelConfig.builder().setModel(files.model).setTokens(files.tokens).setDataDir(files.dataDir).setLengthScale(1f).build(),
        )
        is TtsFiles.Supertonic -> config.setSupertonic(
            OfflineTtsSupertonicModelConfig.builder().setDurationPredictor(files.durationPredictor).setTextEncoder(files.textEncoder)
                .setVectorEstimator(files.vectorEstimator).setVocoder(files.vocoder).setTtsJson(files.ttsJson)
                .setUnicodeIndexer(files.unicodeIndexer).setVoiceStyle(files.voiceStyle).build(),
        )
    }
    return config.build()
}
