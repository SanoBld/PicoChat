package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.model.splitFiles
import com.picochat.app.domain.ModelFit
import com.picochat.app.domain.CorePrompt
import com.picochat.app.domain.SherpaModels
import com.picochat.app.domain.WebPages
import com.picochat.app.domain.WebResult
import com.picochat.app.domain.WebSearch
import com.picochat.app.engine.GenerationOptions
import com.picochat.app.engine.LlamaEngine
import com.picochat.app.engine.Sampling
import com.picochat.app.engine.createEngine
import com.picochat.app.platform.MIC_SAMPLE_RATE
import com.picochat.app.platform.SherpaRecognizer
import com.picochat.app.platform.SherpaSynth
import com.picochat.app.util.Downsampler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Slow checks with real models and native libraries. Skipped unless the environment variables are set. */
class RealModelsTest {
    /** PICO_TEST_VOICE=1: downloads the voice models (about 290 MB), reads a sentence, then listens to it. */
    @Test
    fun voiceIsUnderstood() = runBlocking {
        if (System.getenv("PICO_TEST_VOICE") == null) return@runBlocking
        assertTrue(SherpaModels.supported)
        SherpaModels.ensureAsr()
        for ((lang, sentence, word) in listOf(
            Triple("en", "Hello, the weather is beautiful today.", "weather"),
            Triple("fr", "Bonjour, il fait très beau aujourd'hui.", "beau"),
            Triple("es", "Hola, la capital de Italia es Roma.", "Roma"),
            Triple("de", "Die Hauptstadt von Italien ist Rom.", "Italien"),
        )) {
            SherpaModels.ensureVoice(lang)
            val synth = SherpaSynth(SherpaModels.voiceFiles(lang))
            val audio = checkNotNull(synth.generate(sentence, lang = lang, voice = if (lang == "en" || lang == "es") 7 else 0))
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

    /** The advanced settings reach the engine, and the header of the file is understood. */
    @Test
    fun localModelFollowsTheSettings() = runBlocking {
        val path = System.getenv("PICO_TEST_GGUF") ?: return@runBlocking
        val model = InstalledModel(id = "test", path = path, fileName = File(path).name, sizeBytes = splitFiles(path).sumOf { File(it).length() })
        val info = assertNotNull(ModelFit.info(model))
        println("header: $info, needs ${ModelFit.need(model, 4096) / 1_000_000} MB, context ${ModelFit.context(model, 1 shl 20)}")
        assertTrue(info.layers > 0 && info.contextLength > 0 && info.cacheBytesPerToken > 0)
        assertTrue(ModelFit.context(model, 1 shl 20) <= info.contextLength)
        val engine = createEngine()
        engine.load(model, 1024)
        val history = listOf(ChatMessage(role = ChatRole.USER, text = "Invent a name for a blue cat."))
        suspend fun answer(sampling: Sampling) =
            engine.generate(history, GenerationOptions(temperature = 1.5f, maxTokens = 40, sampling = sampling)).toList().joinToString("")
        val first = answer(Sampling(seed = 7))
        assertEquals(first, answer(Sampling(seed = 7)))
        assertTrue((1..4).any { answer(Sampling(seed = 7 + it)) != first })
        // only one word to choose from: the seed no longer matters
        assertEquals(answer(Sampling(topK = 1, seed = 1)), answer(Sampling(topK = 1, seed = 2)))
        assertTrue(answer(Sampling(topK = 0, topP = 1f, minP = 0.1f, repeatPenalty = 1.2f)).isNotEmpty())
        engine.unload()
    }

    /** Same model: the second question only reads what is new, even after a side question. */
    @Test
    fun localModelKeepsThePrompt() = runBlocking {
        val path = System.getenv("PICO_TEST_GGUF") ?: return@runBlocking
        val engine = createEngine() as LlamaEngine
        engine.load(InstalledModel(id = "test", path = path, fileName = File(path).name, sizeBytes = File(path).length()), 4096)
        println("engine: ${engine.summary}")
        suspend fun firstWord(history: List<ChatMessage>, options: GenerationOptions): Pair<Double, String> {
            val start = System.nanoTime()
            var first = 0.0
            val text = engine.generate(history, options).text { if (first == 0.0) first = (System.nanoTime() - start) / 1e9 }
            return first to text
        }
        val history = mutableListOf(
            ChatMessage(role = ChatRole.SYSTEM, text = CorePrompt.build()),
            ChatMessage(role = ChatRole.USER, text = "Name three fruits."),
        )
        val options = GenerationOptions(temperature = 0f, maxTokens = 40)
        val (cold, answer) = firstWord(history, options)
        firstWord(listOf(ChatMessage(role = ChatRole.USER, text = "Write a title about fruits.")), options.copy(side = true))
        history += ChatMessage(role = ChatRole.ASSISTANT, text = answer)
        history += ChatMessage(role = ChatRole.USER, text = "Which one is yellow?")
        val (warm, second) = firstWord(history, options)
        println("first word: $cold s, then $warm s. $answer / $second")
        engine.unload()
        assertTrue(warm < cold / 2, "$cold s then $warm s")
    }

    private suspend fun Flow<String>.text(onEach: () -> Unit): String {
        val out = StringBuilder()
        collect { onEach(); out.append(it) }
        return out.toString()
    }

    /** Same model: the answer must come from the web page, not from what the model believes. */
    @Test
    fun localModelReadsWebResults() = runBlocking {
        val path = System.getenv("PICO_TEST_GGUF") ?: return@runBlocking
        val engine = createEngine()
        engine.load(InstalledModel(id = "test", path = path, fileName = File(path).name, sizeBytes = File(path).length()), 2048)
        val question = "How tall is the Brenn tower?"
        val lines = listOf("The Brenn tower is in the town of Brenn and was opened in 1987 by the mayor.", "The tower is 347 metres tall.")
        val page = WebResult("Brenn tower", "", "https://brenn.org/", passages = WebPages.passages(lines, question, 500, "Brenn tower"))
        val history = listOf(
            ChatMessage(role = ChatRole.SYSTEM, text = CorePrompt.build(compact = true, small = true, hasResults = true)),
            ChatMessage(role = ChatRole.USER, text = question, context = WebSearch.format(listOf(page), 800) + "\n\n" + CorePrompt.webRules(small = true)),
        )
        val answer = engine.generate(history, GenerationOptions(temperature = 0f, maxTokens = 200)).toList().joinToString("")
        engine.unload()
        assertTrue("347" in answer, answer)
    }
}
