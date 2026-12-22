package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.domain.SherpaModels
import com.picochat.app.engine.GenerationOptions
import com.picochat.app.engine.createEngine
import com.picochat.app.platform.MIC_SAMPLE_RATE
import com.picochat.app.platform.SherpaRecognizer
import com.picochat.app.platform.SherpaSynth
import com.picochat.app.util.Downsampler
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Slow checks with real models and native libraries. Skipped unless the environment variables are set. */
class RealModelsTest {
    /** PICO_TEST_VOICE=1: downloads the voice models (about 200 MB), reads a sentence, then listens to it. */
    @Test
    fun voiceIsUnderstood() = runBlocking {
        if (System.getenv("PICO_TEST_VOICE") == null) return@runBlocking
        assertTrue(SherpaModels.supported)
        SherpaModels.ensureAsr()
        for ((lang, sentence, word) in listOf(
            Triple("en", "Hello, the weather is beautiful today.", "weather"),
            Triple("fr", "Bonjour, il fait très beau aujourd'hui.", "beau"),
        )) {
            SherpaModels.ensureVoice(lang)
            val v = SherpaModels.voiceFiles(lang)
            val synth = SherpaSynth(v.model, v.tokens, v.dataDir)
            val audio = checkNotNull(synth.generate(sentence))
            synth.close()
            val samples = Downsampler(audio.sampleRate.toDouble(), MIC_SAMPLE_RATE.toDouble()).process(audio.samples)
            val rec = SherpaRecognizer(SherpaModels.asrFiles(), lang)
            repeat(2) { // the second dictation reuses the model
                val heard = samples.toList().chunked(1000).flatMap { rec.accept(it.toFloatArray()) } + rec.flush()
                println("$lang heard: $heard")
                assertTrue(heard.joinToString(" ").contains(word, ignoreCase = true), heard.toString())
                rec.reset()
            }
            rec.close()
        }
    }

    /** PICO_TEST_GGUF=<model.gguf>, with the native library on java.library.path or in desktopApp/native-libs. */
    @Test
    fun localModelAnswers() = runBlocking {
        val path = System.getenv("PICO_TEST_GGUF") ?: return@runBlocking
        val engine = createEngine()
        val model = InstalledModel(id = "test", path = path, fileName = File(path).name, sizeBytes = File(path).length())
        assertFailsWith<IllegalStateException> { engine.load(model.copy(path = "$path.missing"), 512) }
        assertNull(engine.loadedModelId)
        engine.load(model, 512)
        assertEquals("test", engine.loadedModelId)
        val history = listOf(
            ChatMessage(role = ChatRole.SYSTEM, text = "You are Pico."),
            ChatMessage(role = ChatRole.USER, text = "Écris un mot 😀"),
        )
        val pieces = engine.generate(history, GenerationOptions(maxTokens = 24)).toList()
        println("pieces: ${pieces.size} $pieces")
        assertTrue(pieces.isNotEmpty())
        // leaving in the middle must stop the native loop, and the next answer must work
        engine.generate(history, GenerationOptions(maxTokens = 400)).take(2).toList()
        assertTrue(engine.generate(history, GenerationOptions(maxTokens = 8)).toList().isNotEmpty())
        engine.unload()
        assertNull(engine.loadedModelId)
    }
}
