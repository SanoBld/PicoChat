package com.picochat.app

import com.picochat.app.data.cloud.CloudErrorKind
import com.picochat.app.data.cloud.CloudException
import com.picochat.app.data.cloud.CloudImage
import com.picochat.app.data.cloud.CloudModelInfo
import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.data.cloud.CloudRequest
import com.picochat.app.data.cloud.CloudTurn
import com.picochat.app.data.cloud.buildChatRequest
import com.picochat.app.data.cloud.buildListRequest
import com.picochat.app.data.cloud.errorFromResponse
import com.picochat.app.data.cloud.nextPageToken
import com.picochat.app.data.cloud.normalizeTurns
import com.picochat.app.data.cloud.outputBudget
import com.picochat.app.data.cloud.parseModelList
import com.picochat.app.data.cloud.parseStreamData
import com.picochat.app.data.model.AppJson
import com.picochat.app.util.at
import com.picochat.app.util.list
import com.picochat.app.util.number
import com.picochat.app.util.text
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Requests, streams, errors and model lists of the cloud services (no network). */
class CloudProtocolTest {
    private val user = CloudTurn(true, "Hello")
    private val bot = CloudTurn(false, "Hi!")
    private val again = CloudTurn(true, "And?")

    private fun request(
        p: CloudProvider,
        base: String = p.defaultBaseUrl,
        key: String = "k",
        model: String = "m",
        system: String = "",
        turns: List<CloudTurn> = listOf(user),
        max: Int = 10,
        temperature: Double? = null,
    ) = buildChatRequest(p, base, key, model, system, turns, max, temperature)

    private fun json(s: String): JsonElement = AppJson.parseToJsonElement(s)
    private val CloudRequest.json: JsonElement get() = json(body!!)

    @Test
    fun turnsAreNormalized() {
        val out = normalizeTurns(
            listOf(CloudTurn(false, "welcome"), CloudTurn(true, "a"), CloudTurn(true, "b"), CloudTurn(false, "  "), CloudTurn(false, "c")),
        )
        assertEquals(listOf("a\n\nb", "c"), out.map { it.text })
    }

    @Test
    fun anthropicRequest() {
        val r = request(
            CloudProvider.ANTHROPIC, key = "sk-ant-x", model = "claude-sonnet-5-5", system = "Be brief.",
            turns = listOf(user, bot, again), max = 500, temperature = 0.7,
        )
        assertEquals("https://api.anthropic.com/v1/messages", r.url)
        assertEquals("sk-ant-x", r.headers["x-api-key"])
        assertEquals("2023-06-01", r.headers["anthropic-version"])
        assertEquals("Be brief.", r.json.at("system").text())
        assertEquals("true", r.json.at("stream").text())
        assertEquals(500, r.json.at("max_tokens").number()?.toInt())
        assertEquals(0.7, r.json.at("temperature").number()?.toDouble())
        assertEquals(3, r.json.at("messages").list().size)
    }

    @Test
    fun anthropicTemperatureAndImages() {
        assertEquals(1.0, request(CloudProvider.ANTHROPIC, temperature = 1.8).json.at("temperature").number()?.toDouble())
        val none = request(CloudProvider.ANTHROPIC).json
        assertNull(none.at("temperature"))
        assertNull(none.at("system"))
        val content = request(CloudProvider.ANTHROPIC, turns = listOf(CloudTurn(true, "what is it?", listOf(CloudImage("image/png", "AAA")))))
            .json.at("messages").list().single().at("content").list()
        assertEquals("image", content[0].at("type").text())
        assertEquals("image/png", content[0].at("source").at("media_type").text())
        assertEquals("what is it?", content[1].at("text").text())
    }

    @Test
    fun geminiRequest() {
        val r = request(
            CloudProvider.GEMINI, key = "AIza-secret", model = "models/gemini-2.5-flash", system = "Be brief.",
            turns = listOf(user, bot, again), max = 800, temperature = 0.5,
        )
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse", r.url)
        assertEquals("AIza-secret", r.headers["x-goog-api-key"])
        assertEquals("Be brief.", r.json.at("systemInstruction").at("parts").list().single().at("text").text())
        assertEquals(listOf("user", "model", "user"), r.json.at("contents").list().map { it.at("role").text() })
        assertEquals(800, r.json.at("generationConfig").at("maxOutputTokens").number()?.toInt())
        assertEquals(0.5, r.json.at("generationConfig").at("temperature").number()?.toDouble())
    }

    @Test
    fun openAiRequest() {
        val r = request(CloudProvider.OPENAI, key = "sk-x", model = "gpt-5", system = "Be brief.", max = 300, temperature = 1.0)
        assertEquals("https://api.openai.com/v1/chat/completions", r.url)
        assertEquals("Bearer sk-x", r.headers["authorization"])
        assertEquals(300, r.json.at("max_completion_tokens").number()?.toInt())
        assertNull(r.json.at("max_tokens"))
        assertEquals(listOf("system", "user"), r.json.at("messages").list().map { it.at("role").text() })
        val image = request(CloudProvider.OPENAI, turns = listOf(CloudTurn(true, "see", listOf(CloudImage("image/jpeg", "QQ==")))))
            .json.at("messages").list().single().at("content").list()[1]
        assertEquals("data:image/jpeg;base64,QQ==", image.at("image_url").at("url").text())
    }

    @Test
    fun customServer() {
        val r = request(CloudProvider.CUSTOM, base = "http://localhost:11434/v1/", key = "", model = "llama3", max = 300)
        assertEquals("http://localhost:11434/v1/chat/completions", r.url)
        assertFalse("authorization" in r.headers)
        assertEquals(300, r.json.at("max_tokens").number()?.toInt())
        assertNull(r.json.at("max_completion_tokens"))
        assertEquals(1, r.json.at("messages").list().size)
    }

    @Test
    fun anthropicStream() {
        fun parse(s: String) = parseStreamData(CloudProvider.ANTHROPIC, s)
        assertEquals("Hel", parse("""{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hel"}}""").text)
        assertNull(parse("""{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"hmm"}}""").text)
        assertNull(parse("""{"type":"ping"}""").text)
        assertTrue(parse("""{"type":"message_stop"}""").done)
        assertFailsWith<CloudException> { parse("""{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""") }
    }

    @Test
    fun geminiStream() {
        val parts = """{"text":"secret plan","thought":true},{"text":"Bon"},{"text":"jour"}"""
        assertEquals("Bonjour", parseStreamData(CloudProvider.GEMINI, """{"candidates":[{"content":{"role":"model","parts":[$parts]}}]}""").text)
        assertFailsWith<CloudException> { parseStreamData(CloudProvider.GEMINI, """{"promptFeedback":{"blockReason":"SAFETY"}}""") }
    }

    @Test
    fun openAiStream() {
        fun parse(s: String) = parseStreamData(CloudProvider.OPENAI, s)
        assertEquals("Hi", parse("""{"choices":[{"delta":{"content":"Hi"}}]}""").text)
        assertNull(parse("""{"choices":[{"delta":{"role":"assistant","content":null}}]}""").text)
        assertNull(parse("""{"choices":[],"usage":{"total_tokens":3}}""").text)
        assertTrue(parse(" [DONE]").done)
        assertNull(parseStreamData(CloudProvider.CUSTOM, "not json").text)
    }

    @Test
    fun errors() {
        val e = errorFromResponse(401, """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""")
        assertEquals(CloudErrorKind.AUTH to "invalid x-api-key", e.kind to e.detail)
        assertEquals(CloudErrorKind.RATE_LIMIT, errorFromResponse(429, """{"error":{"message":"Quota exceeded"}}""").kind)
        assertEquals(CloudErrorKind.NOT_FOUND, errorFromResponse(404, "x").kind)
        assertEquals(CloudErrorKind.SERVER, errorFromResponse(503, "<html>").kind)
        val t = errorFromResponse(400, """{"error":{"message":"Unsupported value: 'temperature' does not support 0.7"}}""")
        assertEquals(CloudErrorKind.BAD_REQUEST, t.kind)
        assertTrue(t.mentions("temperature"))
    }

    @Test
    fun anthropicAndGeminiModels() {
        val claude = parseModelList(
            CloudProvider.ANTHROPIC,
            json(
                """{"data":[{"id":"claude-opus-5-5","display_name":"Claude Opus 5.5","max_input_tokens":1000000,"max_tokens":64000,
                "capabilities":{"image_input":{"supported":true}}}]}""",
            ),
        ).single()
        assertEquals(CloudModelInfo("claude-opus-5-5", "Claude Opus 5.5", 1_000_000, 64_000, vision = true), claude)
        val gemini = parseModelList(
            CloudProvider.GEMINI,
            json(
                """{"models":[{"name":"models/gemini-2.5-pro","displayName":"Gemini 2.5 Pro","inputTokenLimit":1048576,
                "outputTokenLimit":65536,"supportedGenerationMethods":["generateContent","countTokens"]},
                {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]}]}""",
            ),
        ).single()
        assertEquals("gemini-2.5-pro" to 65_536, gemini.id to gemini.maxOutput)
    }

    @Test
    fun openAiModels() {
        val list = """{"data":[{"id":"text-embedding-3-small","created":5},{"id":"gpt-4o","created":10},{"id":"whisper-1","created":1},
            {"id":"gpt-5","created":20},{"id":"gpt-4o-realtime-preview","created":30}]}"""
        assertEquals(listOf("gpt-5", "gpt-4o"), parseModelList(CloudProvider.OPENAI, json(list)).map { it.id })
        val custom = parseModelList(CloudProvider.CUSTOM, json("""{"data":[{"id":"llama3","context_length":8192},{"id":"qwen2.5-vl"}]}"""))
        assertEquals(8192, custom.first().contextTokens)
        assertTrue(custom.last().vision)
    }

    @Test
    fun groqAndOpenRouterLists() {
        val groq = """{"data":[{"id":"whisper-large-v3"},{"id":"llama-guard-3-8b"},{"id":"llama-3.1-8b-instant","context_window":131072}]}"""
        val model = parseModelList(CloudProvider.GROQ, json(groq)).single()
        assertEquals("llama-3.1-8b-instant" to 131072, model.id to model.contextTokens)
        // The public list accepts any key: the one of the account proves that the key works.
        val list = buildListRequest(CloudProvider.OPENROUTER, "", "sk-or-x")
        assertEquals("https://openrouter.ai/api/v1/models/user", list.url)
        assertEquals("Bearer sk-or-x", list.headers["authorization"])
    }

    @Test
    fun paging() {
        assertEquals("abc", nextPageToken(CloudProvider.GEMINI, json("""{"nextPageToken":"abc"}""")))
        assertEquals("z", nextPageToken(CloudProvider.ANTHROPIC, json("""{"has_more":true,"last_id":"z"}""")))
        assertNull(nextPageToken(CloudProvider.OPENAI, json("""{"nextPageToken":"abc"}""")))
    }

    @Test
    fun outputBudgetLeavesRoomForHiddenReasoning() {
        assertEquals(1024, outputBudget(CloudProvider.ANTHROPIC, "claude-sonnet-5-5", 1024, 64_000))
        assertEquals(3072, outputBudget(CloudProvider.GEMINI, "gemini-2.5-flash", 1024, 65_536))
        assertEquals(1024, outputBudget(CloudProvider.GEMINI, "gemini-2.0-flash", 1024, 8192))
        assertEquals(5120, outputBudget(CloudProvider.OPENAI, "gpt-5", 1024, 0))
        assertEquals(1024, outputBudget(CloudProvider.OPENAI, "gpt-4o", 1024, 16_384))
        assertEquals(8000, outputBudget(CloudProvider.OPENAI, "o3", 20_000, 8000))
    }
}
