package com.picochat.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.picochat.app.data.model.HfModelSummary
import com.picochat.app.ui.components.ImageTools
import com.picochat.app.ui.components.BrandPaths
import com.picochat.app.ui.components.brandVector
import com.picochat.app.ui.components.circledArea
import com.picochat.app.ui.components.factsOf
import com.picochat.app.ui.components.fitView
import com.picochat.app.ui.components.lineOf
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.components.marksOf
import com.picochat.app.ui.components.showsItsColors
import com.picochat.app.ui.components.turnedStops
import com.picochat.app.ui.components.withMarks
import com.picochat.app.ui.screens.models.compactCount
import com.picochat.app.ui.screens.models.shortName
import com.picochat.app.ui.screens.settings.maskToken
import com.picochat.app.ui.screens.settings.shortTokens
import com.picochat.app.domain.nextSentence
import com.picochat.app.domain.speakable
import com.picochat.app.util.localHourMinute
import com.picochat.app.util.weekdayOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenHelpersTest {
    private fun card(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun storeCoversShowTheMakerAndAShortName() {
        assertEquals("google", makerLogo("Gemma 3 1B"))
        assertEquals("mistral", makerLogo("Devstral-Small-GGUF"))
        assertEquals("qwen", makerLogo("Qwen3-8B"))
        assertEquals("deepseek", makerLogo("DeepSeek-R1-Distill-Qwen-8B"))
        assertEquals("nvidia", makerLogo("Llama-3.1-Nemotron-70B"))
        assertEquals("chatgpt", makerLogo("openai/o3"))
        assertEquals("microsoft", makerLogo("Phi-4-mini-instruct"))
        assertNull(makerLogo("gpt4all-falc"))
        assertNull(makerLogo("Dolphin 3"))
        fun shown(id: String) = HfModelSummary(id, 0, 0, "").shortName
        assertEquals("Qwen3-8B", shown("unsloth/Qwen3-8B-GGUF"))
        assertEquals("gguf-tools", shown("someone/gguf-tools"))
    }

    @Test
    fun everyLogoCanBeDrawnAndRead() {
        for (name in BrandPaths.all.keys) assertNotNull(brandVector(name), name)
        for (model in listOf("claude", "gemini", "mistral", "deepseek", "google", "huggingface")) {
            assertTrue(showsItsColors(model, Color.White), model)
            assertTrue(showsItsColors(model, Color(0xFF141218)), model)
        }
        // Lime on white and deep blue on black cannot be read: these take the colour of the text
        assertTrue(!showsItsColors("openrouter", Color.White) && showsItsColors("openrouter", Color(0xFF141218)))
        assertTrue(showsItsColors("qwen", Color.White) && !showsItsColors("qwen", Color(0xFF141218)))
        assertTrue(!showsItsColors("chatgpt", Color.White)) // black: always the colour of the text
    }

    @Test
    fun voiceSaysWholeSentencesOnly() {
        assertNull(nextSentence("Pi is about 3.14", finished = false))
        assertEquals("Hello there.", nextSentence("Hello there. How are", finished = false))
        assertEquals(" How are you?", nextSentence(" How are you? Fine", finished = false))
        assertEquals(" the end", nextSentence(" the end", finished = true))
        assertNull(nextSentence("  ", finished = true))
        assertNull(nextSentence("", finished = true))
    }

    @Test
    fun voiceNeverSaysThoughtsNorTags() {
        assertEquals("Yes.", speakable("<think>hmm</think>Yes."))
        assertEquals("", speakable("<think>still thinking"))
        assertEquals("Done. ", speakable("Done. [[remember: likes tea]]"))
        assertEquals("Done. ", speakable("Done. [[remem"))
    }

    @Test
    fun pastedMemoriesLoseTheirBullets() {
        assertEquals(listOf("Likes tea", "Lives in Lyon"), factsOf("- Likes tea\n\n* Lives in Lyon\nok"))
    }

    @Test
    fun mapShowsEveryPoint() {
        val route = card("""{"type":"map","from":"Paris","to":"Lyon","pts":[[48.85,2.35],[47.0,3.5],[45.76,4.83]]}""")
        assertEquals(listOf("Paris", "Lyon"), marksOf(route).map { it.label })
        val points = lineOf(route)
        val view = fitView(points, 400.0, 260.0)
        val scale = 256 * kotlin.math.exp(view.zoom * kotlin.math.ln(2.0))
        points.forEach {
            assertTrue(abs(it.x - view.x) * scale <= 200, "outside, x")
            assertTrue(abs(it.y - view.y) * scale <= 130, "outside, y")
        }
        // Moving a point drops the old way
        val moved = withMarks(route, marksOf(route))
        assertTrue(lineOf(moved).isEmpty())
        assertEquals(marksOf(route).map { it.label }, marksOf(moved).map { it.label })
    }

    @Test
    fun circleNeedsARealShape() {
        val box = Size(400f, 800f)
        assertNull(circledArea(List(20) { Offset(100f, 100f) }, box, 1f)) // a tap
        assertNull(circledArea(listOf(Offset(0f, 0f), Offset(90f, 90f)), box, 1f))
        val area = assertNotNull(circledArea(List(20) { Offset(it * 20f, 10f + it * 5f) }, box, 1f))
        assertTrue(area.left >= 0 && area.top >= 0 && area.right <= box.width && area.bottom <= box.height)
    }

    @Test
    fun gradientStaysInOrderWhileItTurns() {
        val stops = listOf(0f to Color.Red, 0.5f to Color.Blue, 1f to Color.Red)
        for (i in 0..20) {
            val s = turnedStops(stops, i / 7f)
            assertEquals(0f, s.first().first)
            assertEquals(1f, s.last().first)
            assertEquals(s.map { it.first }.sorted(), s.map { it.first })
            assertEquals(s.first().second, s.last().second) // no visible seam
        }
    }

    @Test
    fun datesOfTheCards() {
        assertEquals(2, weekdayOf("2026-12-22"))
        assertNull(weekdayOf("soon"))
        assertNotNull(localHourMinute("2026-12-22T20:00Z"))
        assertNull(localHourMinute("20:00"))
    }

    @Test
    fun smallLabels() {
        assertEquals("1M", shortTokens(1_000_000))
        assertEquals("1.5M", shortTokens(1_500_000))
        assertEquals("128K", shortTokens(128_000))
        assertEquals("512", shortTokens(512))
        assertEquals("example.com", ImageTools.host("https://www.example.com:8080/a.png"))
        assertEquals("png", ImageTools.extension(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
    }

    @Test
    fun storeLabels() {
        assertEquals("999", compactCount(999))
        assertEquals("1.2k", compactCount(1234))
        assertEquals("3.4M", compactCount(3_400_000))
    }

    @Test
    fun aTokenIsNeverShown() {
        assertEquals("", maskToken(""))
        assertEquals("••••••••", maskToken("abcd"))
        assertEquals("••••••••6789", maskToken("hf_123456789"))
    }
}
