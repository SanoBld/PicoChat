package com.picochat.app

import com.picochat.app.data.gguf.GgufReader
import com.picochat.app.data.model.HfFileInfo
import com.picochat.app.data.model.recommendedModels
import com.picochat.app.domain.DeviceMemory
import com.picochat.app.domain.DeviceSpecs
import com.picochat.app.domain.Fit
import com.picochat.app.domain.ModelFit
import com.picochat.app.domain.ModelFit.weights
import okio.Buffer
import okio.BufferedSink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelFitTest {
    private val gb = DeviceMemory.GB
    private fun phone(ram: Int) = DeviceMemory(ram.toDouble(), mobile = true)
    private fun computer(ram: Int) = DeviceMemory(ram.toDouble(), mobile = false)
    private fun model(title: String) = recommendedModels.first { it.title == title }

    @Test
    fun aModelIsJudgedOnTheMemory() {
        assertEquals(Fit.GOOD, ModelFit.judge(5 * gb, computer(16)))
        assertEquals(Fit.TIGHT, ModelFit.judge(11 * gb, computer(16)))
        assertEquals(Fit.SLOW, ModelFit.judge(20 * gb, computer(16)))
        assertEquals(Fit.TOO_BIG, ModelFit.judge(60 * gb, computer(16)))
        // a phone closes an app that takes too much, it never gets slow
        assertEquals(Fit.TOO_BIG, ModelFit.judge(8 * gb, phone(8)))
        // a long conversation counts too
        assertEquals(Fit.TIGHT, ModelFit.judge(8 * gb, computer(16), context = 32768))
    }

    @Test
    fun theSuggestionSuitsTheDevice() {
        assertEquals("Qwen3 1.7B", DeviceSpecs.bestFor(phone(4))?.title)
        assertEquals("Gemma 4 E2B", DeviceSpecs.bestFor(phone(8))?.title)
        assertEquals("Qwen3.5 9B", DeviceSpecs.bestFor(computer(16))?.title) // a 14B would fit, but answers slowly without a graphics card
        assertEquals("gpt-oss 20B", DeviceSpecs.bestFor(computer(20))?.title)
        assertEquals("Gemma 4 26B", DeviceSpecs.bestFor(computer(32))?.title)
        assertEquals("Gemma 4 26B", DeviceSpecs.bestFor(computer(128))?.title) // the giants are not a first download
        // part of the file stays on the disk
        assertEquals(Fit.GOOD, ModelFit.judge(model("Qwen4 35B").weights, computer(36)))
    }

    @Test
    fun aLighterFileIsPickedWhenTheUsualOneDoesNotFit() {
        val files = listOf("Q8_0" to 27, "Q4_K_M" to 17, "Q3_K_M" to 13, "Q2_K" to 10, "IQ1_M" to 7).map { (q, size) -> HfFileInfo("m-$q.gguf", size * gb) }
        fun pick(memory: DeviceMemory?) = ModelFit.pick("a/b", files, memory)?.quant
        assertEquals("Q4_K_M", pick(null))
        assertEquals("Q4_K_M", pick(computer(32)))
        assertEquals("Q3_K_M", pick(computer(24)))
        assertEquals("Q2_K", pick(computer(16).copy(ramGb = 18.0)))
        assertEquals("Q4_K_M", pick(computer(8))) // nothing fits: the screen warns, the choice stays the usual one
        assertTrue(ModelFit.hasLighterFit(model("Gemma 4 26B"), computer(18)))
    }

    private fun BufferedSink.text(s: String) = writeLongLe(s.encodeToByteArray().size.toLong()).writeUtf8(s)
    private fun BufferedSink.number(key: String, value: Int) = text(key).writeIntLe(4).writeIntLe(value)

    @Test
    fun theHeaderOfAFileIsRead() {
        val file = Buffer()
        file.writeUtf8("GGUF").writeIntLe(3).writeLongLe(3).writeLongLe(9)
        file.text("general.architecture").writeIntLe(8).text("qwen3")
        file.number("qwen3.block_count", 36).number("qwen3.context_length", 40960).number("qwen3.embedding_length", 2560)
        file.number("qwen3.attention.head_count", 32).number("qwen3.attention.head_count_kv", 8)
        file.number("qwen3.attention.key_length", 128).number("qwen3.attention.value_length", 128)
        file.text("tokenizer.ggml.tokens").writeIntLe(9).writeIntLe(8).writeLongLe(2).text("a").text("é")
        for ((name, offset) in listOf("token_embd.weight" to 0L, "per_layer_token_embd.weight" to 100L, "output.weight" to 900L)) {
            file.text(name).writeIntLe(2).writeLongLe(4).writeLongLe(5).writeIntLe(0).writeLongLe(offset)
        }
        val info = assertNotNull(GgufReader.read(file, 5000))
        assertEquals("qwen3", info.architecture)
        assertEquals(40960, info.contextLength)
        assertEquals(36L * 8 * 256 * 2, info.cacheBytesPerToken)
        assertEquals(800, info.lazyBytes)
        assertNull(GgufReader.read(Buffer().writeUtf8("GGML").writeIntLe(3), 8))
    }
}
