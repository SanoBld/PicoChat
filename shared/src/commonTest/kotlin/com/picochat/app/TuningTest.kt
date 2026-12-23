package com.picochat.app

import com.picochat.app.data.gguf.GgufInfo
import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.DeviceMemory
import com.picochat.app.domain.Effort
import com.picochat.app.domain.Fit
import com.picochat.app.domain.TunedModel
import com.picochat.app.domain.Tuning
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TuningTest {
    private val phone = DeviceMemory(8.0, mobile = true)
    private val laptop = DeviceMemory(16.0, mobile = false)
    private fun model(name: String, gb: Double, experts: Int = 0, fit: Fit = Fit.GOOD, sampling: Map<String, Double> = emptyMap()) =
        TunedModel(name, (gb * DeviceMemory.GB).toLong(), GgufInfo("", experts = experts, sampling = sampling), fit, small = gb < 1.3)

    private val qwen = model("Qwen3 8B", 4.7)

    @Test
    fun effortFollowsTheDeviceAndTheQuestion() {
        fun effort(m: TunedModel, memory: DeviceMemory, saving: Boolean = false, hard: Boolean = false) = Tuning.recommend(m, memory, null, saving, hard).effort
        assertEquals(Effort.BALANCED, effort(qwen, laptop))
        assertEquals(Effort.MAX, effort(qwen, laptop, hard = true))
        assertEquals(Effort.ECO, effort(qwen, laptop, saving = true, hard = true))
        assertEquals(Effort.BALANCED, effort(qwen, phone, hard = true)) // minutes of thinking on a phone
        assertEquals(Effort.BALANCED, effort(model("Qwen3 0.6B", 0.4), laptop, hard = true))
        assertEquals(Effort.ECO, effort(model("Qwen3.8 27B", 15.0, fit = Fit.SLOW), laptop))
        // Big, but only a small part works for each word
        assertEquals(Effort.MAX, effort(model("gpt-oss 20B", 10.8, experts = 32), laptop, hard = true))
        assertEquals(Effort.BALANCED, effort(model("Gemma 3 12B", 10.8), laptop, hard = true))
        assertEquals(Effort.BALANCED, effort(TunedModel("Claude", cloud = true, cloudContext = 200_000), laptop, hard = true))
    }

    @Test
    fun aHardQuestionDoesNotReloadTheModel() {
        val usual = Tuning.recommend(qwen, laptop, null)
        for (other in listOf(Tuning.recommend(qwen, laptop, null, hard = true), Tuning.recommend(qwen, laptop, null, saving = true))) {
            assertEquals(usual.contextTokens, other.contextTokens)
            assertEquals(usual.memories, other.memories)
        }
    }

    @Test
    fun theChosenEffortWins() {
        val eco = Tuning.recommend(qwen, laptop, Effort.ECO, hard = true)
        val ultra = Tuning.recommend(qwen, laptop, Effort.ULTRA, saving = true)
        assertEquals(Effort.ECO, eco.effort)
        assertEquals(Effort.ULTRA, ultra.effort)
        assertTrue(eco.contextTokens < ultra.contextTokens && eco.maxTokens < ultra.maxTokens)
    }

    @Test
    fun wordsFollowTheMakers() {
        fun words(m: TunedModel) = Tuning.recommend(m, laptop, null).let { Triple(it.temperature, it.topK, it.topP) }
        assertEquals(Triple(0.7, 20, 0.8), words(qwen))
        assertEquals(Triple(1.0, 64, 0.95), words(model("Gemma 4 12B", 6.6)))
        assertEquals(0.7, words(model("Gemma 3 1B", 0.8)).first) // tiny: kept calm
        assertEquals(Triple(0.7, 40, 0.95), words(model("Something new", 5.0)))
        assertEquals(Triple(0.5, 10, 0.95), words(model("Something new", 5.0, sampling = mapOf("temp" to 0.5, "top_k" to 10.0)))) // the file says it
    }

    @Test
    fun oldPresetsBecomeAutomatic() {
        fun kept(json: String) = Prefs.withoutOldPresets(AppJson.decodeFromString<Map<String, JsonElement>>(json)).mapValues { "${it.value}".trim('"') }
        assertEquals(mapOf("effort" to "auto"), kept("""{"temperature":0.7,"maxTokens":1024,"contextSize":4096,"memoryLimit":30,"followUps":false}"""))
        assertEquals(mapOf("effort" to "max"), kept("""{"temperature":0.8,"maxTokens":3072,"contextSize":8192,"ultraMode":false,"topK":40}"""))
        assertEquals(mapOf("effort" to "ultra"), kept("""{"temperature":0.6,"maxTokens":4096,"contextSize":16384,"ultraMode":true,"unlimited":true}"""))
        // What the person chose stays
        assertEquals(
            mapOf("temperature" to "1.1", "userName" to "Ana", "effort" to "auto"),
            kept("""{"temperature":1.1,"maxTokens":1024,"userName":"Ana"}"""),
        )
        val again = kept("""{"effort":"eco","maxTokens":1024}""")
        assertEquals(mapOf("effort" to "eco", "maxTokens" to "1024"), again)
        assertFalse("ultraMode" in again)
    }

    @Test
    fun aPhoneFreesItsMemorySooner() {
        assertTrue(Tuning.recommendedIdleMinutes(DeviceMemory(6.0, true)) < Tuning.recommendedIdleMinutes(laptop))
    }
}
