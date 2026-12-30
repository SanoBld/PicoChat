package com.picochat.app

import com.picochat.app.domain.Calculator
import com.picochat.app.domain.CardService
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.MapService
import com.picochat.app.domain.Pictures
import com.picochat.app.domain.SelfSearch
import com.picochat.app.domain.WebSearch
import com.picochat.app.domain.withoutThoughts
import com.picochat.app.util.text
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToolsTest {
    private fun result(e: String) = Calculator.evaluate(e)?.get("result").text()

    @Test
    fun calculator() {
        assertEquals("501", result("456+45"))
        assertEquals("14", result("2+3*4"))
        assertEquals("20", result("(2+3)*4"))
        assertEquals("512", result("2^3^2"))
        assertEquals("0.3", result("0.1+0.2"))
        assertNull(result("1/0"))
        assertNull(result("hello"))
        assertNull(result("42"))
    }

    @Test
    fun calculationInASentence() {
        assertTrue(assertNotNull(Calculator.find("456+45")).only)
        assertEquals("501", Calculator.find("combien font 456+45 ?")?.card?.get("result").text())
        assertNull(Calculator.find("The meeting is on 2024-11-09"))
        assertNull(Calculator.find("call me at 06-12-34"))
    }

    @Test
    fun hiddenTags() {
        assertEquals(listOf("501"), Calculator.tags("ok [[calc: 456+45]] and [[calc: 456+45]]").map { it["result"].text() })
        assertTrue(SelfSearch.hasTag("[[search: iPhone price]]"))
        assertEquals(listOf("a b", "c d"), SelfSearch.queries("[[search: a b]]\n[[search: c d]]"))
        assertEquals(listOf("a red cat"), Pictures.prompts("[[imagine: a red cat]] [[imagine: a red cat]] [[imagine: x]]"))
        assertTrue(MapService.hasTags("[[map-point: Lyon]]"))
    }

    @Test
    fun thoughtsAreRemoved() {
        assertEquals("Hi", withoutThoughts("<think>a\nb</think>Hi"))
        assertEquals("Hi ", withoutThoughts("Hi <think>not finished"))
    }

    @Test
    fun titles() {
        assertEquals("Paris trip", ChatService.cleanTitle("Title: \"Paris trip\".\nmore"))
        assertNull(ChatService.cleanTitle("<think>only thoughts"))
        assertNull(ChatService.cleanTitle("Salut ! Oui, bien sûr, comment puis-je t'aider ?"))
        assertEquals("Coupe du monde 2026", ChatService.cleanTitle("Coupe du monde 2026 ?"))
    }

    @Test
    fun webResults() {
        val ddg = """<a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.a.org%2Fx&amp;rut=1">A &amp; B</a>
            <a class="result__snippet" href="#">Some <b>text</b></a>"""
        val r = WebSearch.parseDuckDuckGo(ddg).single()
        assertEquals(listOf("A & B", "Some text", "https://www.a.org/x", "a.org"), listOf(r.title, r.snippet, r.url, r.domain))
        val bing = """<li class="b_algo"><h2><a href="https://b.org/">Bee</a></h2><p>2 days ago &#0183;&#32;it&#x27;s</p></li>"""
        assertEquals("https://b.org/", WebSearch.parseBing(bing).single().url)
        assertEquals("2 days ago · it's", WebSearch.parseBing(bing).single().snippet)
        val lite = """<a rel="nofollow" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fc.org%2F" class='result-link'>Sea</a>
            <td class='result-snippet'>Deep <b>blue</b></td>"""
        assertEquals("Sea" to "Deep blue", WebSearch.parseDuckDuckGoLite(lite).single().let { it.title to it.snippet })
        assertEquals("[3] A & B (a.org)\nSome text", WebSearch.format(listOf(r), 500, first = 3))
    }

    @Test
    fun comingMatchHasNoScore() = runTest {
        fun team(side: String, name: String) = """{"homeAway":"$side","score":"0","team":{"displayName":"$name"}}"""
        val board = """{"events":[{"status":{"type":{"state":"pre","shortDetail":"7 PM"}},
            "competitions":[{"competitors":[${team("home", "Toronto Raptors")},${team("away", "Miami Heat")}]}]}]}"""
        val client = HttpClient(MockEngine { respond(board) })
        val summary = CardService.build("score Raptors", client)?.summary.orEmpty()
        assertTrue("has not started yet" in summary)
        assertFalse("0 - 0" in summary)
    }

    @Test
    fun generatedFiles() {
        val answer = "Here:\n```file:notes.md\n# Title\n```\nDone"
        assertEquals("notes.md", FileOutput.extract(answer).single().name)
        assertEquals("# Title\n", FileOutput.extract(answer).single().content)
        assertFalse("# Title" in FileOutput.hide(answer))
        assertTrue(FileOutput.requested("fais-moi un tableau de budget en Excel"))
        assertFalse(FileOutput.requested("bonjour"))
    }
}
