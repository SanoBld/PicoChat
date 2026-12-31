package com.picochat.app.data.cloud

import com.picochat.app.data.model.AppJson
import com.picochat.app.engine.TokenUsage
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/*
 * Builds the HTTP requests of the optional cloud AI and parses the answers. No network here.
 *   anthropic : POST {base}/v1/messages
 *   gemini    : POST {base}/models/{id}:streamGenerateContent?alt=sse
 *   openai    : POST {base}/chat/completions (ChatGPT and every compatible server: Mistral, Ollama, LM Studio...)
 */

@Serializable
enum class CloudProvider(
    val id: String,
    val shortName: String,
    val label: String,
    val defaultBaseUrl: String,
    /** Page where the person creates an API key ("" = none). */
    val keyUrl: String,
) {
    @SerialName("anthropic")
    ANTHROPIC("anthropic", "Claude", "Claude (Anthropic)", "https://api.anthropic.com", "https://platform.claude.com/settings/keys"),

    @SerialName("gemini")
    GEMINI("gemini", "Gemini", "Gemini (Google)", "https://generativelanguage.googleapis.com/v1beta", "https://aistudio.google.com/apikey"),

    @SerialName("openai")
    OPENAI("openai", "ChatGPT", "ChatGPT (OpenAI)", "https://api.openai.com/v1", "https://platform.openai.com/api-keys"),

    @SerialName("mistral")
    MISTRAL("mistral", "Mistral", "Mistral AI", "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys"),

    @SerialName("deepseek")
    DEEPSEEK("deepseek", "DeepSeek", "DeepSeek", "https://api.deepseek.com/v1", "https://platform.deepseek.com/api_keys"),

    @SerialName("xai")
    XAI("xai", "Grok", "Grok (xAI)", "https://api.x.ai/v1", "https://console.x.ai"),

    @SerialName("groq")
    GROQ("groq", "Groq", "Groq", "https://api.groq.com/openai/v1", "https://console.groq.com/keys"),

    @SerialName("openrouter")
    OPENROUTER("openrouter", "OpenRouter", "OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/keys"),

    @SerialName("custom")
    CUSTOM("custom", "Compatible", "OpenAI-compatible", "", "");

    /** Local servers (Ollama, LM Studio) work without a key. */
    val keyRequired: Boolean get() = this != CUSTOM

    companion object {
        fun fromId(id: String?): CloudProvider = entries.firstOrNull { it.id == id } ?: CUSTOM
    }
}

// ---- Data

/** [data] is base64. */
data class CloudImage(val mime: String, val data: String)

/** One message of the conversation, already holding its hidden context. */
data class CloudTurn(val user: Boolean, val text: String, val images: List<CloudImage> = emptyList())

/** Header names are lower case. */
data class CloudRequest(val method: String, val url: String, val headers: Map<String, String>, val body: String? = null)

@Serializable
data class CloudModelInfo(
    val id: String,
    val name: String = id,
    @SerialName("ctx") val contextTokens: Int = 128_000,
    /** 0 = unknown. */
    @SerialName("out") val maxOutput: Int = 0,
    val vision: Boolean = false,
    /** 0 = text only, 1 = chats and makes pictures, 2 = only makes pictures. */
    @SerialName("img") val imageKind: Int = 0,
) {
    val image: Boolean get() = imageKind > 0
    val imageOnly: Boolean get() = imageKind == 2
}

enum class CloudErrorKind(val id: String) {
    AUTH("auth"),
    RATE_LIMIT("rateLimit"),
    NOT_FOUND("notFound"),
    BAD_REQUEST("badRequest"),
    SERVER("server"),
    NETWORK("network"),
    BLOCKED("blocked"),
    EMPTY("empty"),
    OTHER("other"),
}

class CloudException(val kind: CloudErrorKind, val detail: String = "") : Exception("${kind.id}: $detail") {
    fun mentions(word: String): Boolean = detail.contains(word, ignoreCase = true)
}

/** What one streamed line brings: some text, the end, or nothing. */
data class StreamPiece(val text: String? = null, val done: Boolean = false, /** The answer stops at the length limit. */ val cut: Boolean = false)

// ---- Tolerant JSON access

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
private fun JsonElement?.raw(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonElement?.int(): Int = (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.toInt() ?: 0
private fun JsonElement?.isTrue(): Boolean = (this as? JsonPrimitive)?.booleanOrNull == true

// ---- Turns

/**
 * Removes empty turns and a leading assistant turn, and merges consecutive turns of the same role
 * (all three APIs want user / assistant alternation).
 */
fun normalizeTurns(turns: List<CloudTurn>): List<CloudTurn> {
    val out = mutableListOf<CloudTurn>()
    for (t in turns) {
        if (t.text.isBlank() && t.images.isEmpty()) continue
        val last = out.lastOrNull()
        when {
            last == null && !t.user -> continue
            last != null && last.user == t.user -> {
                val text = listOf(last.text, t.text).filter { it.isNotBlank() }.joinToString("\n\n")
                out[out.lastIndex] = CloudTurn(last.user, text, last.images + t.images)
            }
            else -> out += t
        }
    }
    return out
}

private fun base(baseUrl: String, p: CloudProvider): String = baseUrl.trim().ifEmpty { p.defaultBaseUrl }.trimEnd('/')

private fun modelPath(id: String): String = id.removePrefix("models/")

private const val JSON_TYPE = "application/json"

private fun authHeaders(provider: CloudProvider, apiKey: String): Map<String, String> = when (provider) {
    CloudProvider.ANTHROPIC -> mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01")
    // The key goes in a header, never in the URL (URLs end up in logs).
    CloudProvider.GEMINI -> mapOf("x-goog-api-key" to apiKey)
    else -> if (apiKey.isEmpty()) emptyMap() else mapOf("authorization" to "Bearer $apiKey")
}

private fun post(url: String, provider: CloudProvider, apiKey: String, body: JsonObjectBuilder.() -> Unit) =
    CloudRequest("POST", url, mapOf("content-type" to JSON_TYPE) + authHeaders(provider, apiKey), buildJsonObject(body).toString())

// ---- Chat request

/** Request that streams one answer. [temperature] null = left to the service. */
fun buildChatRequest(
    provider: CloudProvider,
    baseUrl: String,
    apiKey: String,
    modelId: String,
    system: String,
    turns: List<CloudTurn>,
    maxTokens: Int,
    temperature: Double? = null,
): CloudRequest {
    val base = base(baseUrl, provider)
    val list = normalizeTurns(turns)
    val sys = system.trim()
    return when (provider) {
        CloudProvider.ANTHROPIC -> post("$base/v1/messages", provider, apiKey) {
            put("model", modelId)
            put("max_tokens", maxTokens)
            put("stream", true)
            if (sys.isNotEmpty()) put("system", sys)
            temperature?.let { put("temperature", it.coerceIn(0.0, 1.0)) }
            putJsonArray("messages") { list.forEach { add(anthropicTurn(it)) } }
        }
        CloudProvider.GEMINI -> post("$base/models/${modelPath(modelId)}:streamGenerateContent?alt=sse", provider, apiKey) {
            if (sys.isNotEmpty()) putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", sys) } } }
            putJsonArray("contents") { list.forEach { add(geminiTurn(it)) } }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", maxTokens)
                temperature?.let { put("temperature", it.coerceIn(0.0, 2.0)) }
            }
        }
        else -> post("$base/chat/completions", provider, apiKey) {
            put("model", modelId)
            put("stream", true)
            // The other services either send the counts by themselves, or may refuse an unknown field.
            if (provider == CloudProvider.OPENAI || provider == CloudProvider.DEEPSEEK || provider == CloudProvider.GROQ) {
                putJsonObject("stream_options") { put("include_usage", true) }
            }
            // Official API: max_tokens is deprecated and refused by recent models. Other servers only know max_tokens.
            put(if (provider == CloudProvider.OPENAI) "max_completion_tokens" else "max_tokens", maxTokens)
            temperature?.let { put("temperature", it.coerceIn(0.0, 2.0)) }
            putJsonArray("messages") {
                if (sys.isNotEmpty()) {
                    addJsonObject {
                        put("role", "system")
                        put("content", sys)
                    }
                }
                list.forEach { add(openAiTurn(it)) }
            }
        }
    }
}

private fun role(t: CloudTurn) = if (t.user) "user" else "assistant"

private fun anthropicTurn(t: CloudTurn) = buildJsonObject {
    put("role", role(t))
    if (t.images.isEmpty()) {
        put("content", t.text)
    } else {
        putJsonArray("content") {
            for (i in t.images) {
                addJsonObject {
                    put("type", "image")
                    putJsonObject("source") {
                        put("type", "base64")
                        put("media_type", i.mime)
                        put("data", i.data)
                    }
                }
            }
            addJsonObject {
                put("type", "text")
                put("text", t.text.ifBlank { "." })
            }
        }
    }
}

private fun geminiTurn(t: CloudTurn) = buildJsonObject {
    put("role", if (t.user) "user" else "model")
    putJsonArray("parts") {
        addJsonObject { put("text", t.text.ifBlank { "." }) }
        for (i in t.images) {
            addJsonObject {
                putJsonObject("inline_data") {
                    put("mime_type", i.mime)
                    put("data", i.data)
                }
            }
        }
    }
}

private fun openAiTurn(t: CloudTurn) = buildJsonObject {
    put("role", role(t))
    if (t.images.isEmpty()) {
        put("content", t.text)
    } else {
        putJsonArray("content") {
            addJsonObject {
                put("type", "text")
                put("text", t.text.ifBlank { "." })
            }
            for (i in t.images) {
                addJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") { put("url", "data:${i.mime};base64,${i.data}") }
                }
            }
        }
    }
}

// ---- Stream parsing

private fun kindOfType(t: String): CloudErrorKind {
    val s = t.lowercase()
    fun has(vararg words: String) = words.any { it in s }
    return when {
        has("auth", "permission", "api_key", "unauthenticated") -> CloudErrorKind.AUTH
        has("rate", "quota", "exhausted", "billing") -> CloudErrorKind.RATE_LIMIT
        has("not_found", "not found") -> CloudErrorKind.NOT_FOUND
        has("overload", "unavailable", "internal", "api_error") -> CloudErrorKind.SERVER
        has("invalid") -> CloudErrorKind.BAD_REQUEST
        else -> CloudErrorKind.OTHER
    }
}

private fun errorMessage(j: JsonElement?): String {
    val o = j.obj() ?: return ""
    return o["error"].obj()?.get("message").str()?.takeIf { it.isNotEmpty() }
        ?: o["error"].str()?.takeIf { it.isNotEmpty() }
        ?: o["message"].str().orEmpty()
}

private val geminiBlocked = setOf("SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "IMAGE_SAFETY")

/**
 * Parses the payload of one "data:" line of the stream. Throws a [CloudException] when the line carries
 * an error or a blocked answer.
 */
fun parseStreamData(provider: CloudProvider, data: String): StreamPiece {
    val raw = data.trim()
    if (raw.isEmpty()) return StreamPiece()
    if (raw == "[DONE]") return StreamPiece(done = true)
    // Keep-alive or a format we do not know: skipped.
    val j = runCatching { AppJson.parseToJsonElement(raw) }.getOrNull().obj() ?: return StreamPiece()
    return when (provider) {
        CloudProvider.ANTHROPIC -> parseAnthropic(j)
        CloudProvider.GEMINI -> parseGemini(j)
        else -> parseOpenAi(j)
    }
}

/**
 * The token counts of one "data:" line, null when it has none. A service gives them in several lines, or again in each
 * one: the largest value of each count is the right one.
 */
fun parseUsage(provider: CloudProvider, data: String): TokenUsage? {
    if ("usage" !in data) return null
    val j = runCatching { AppJson.parseToJsonElement(data.trim()) }.getOrNull().obj() ?: return null
    val usage = when (provider) {
        CloudProvider.ANTHROPIC -> (j["usage"].obj() ?: j["message"].obj()?.get("usage").obj())?.let { u ->
            val input = u["input_tokens"].int() + u["cache_creation_input_tokens"].int() + u["cache_read_input_tokens"].int()
            TokenUsage(input, u["output_tokens"].int())
        }
        CloudProvider.GEMINI -> j["usageMetadata"].obj()?.let { u ->
            val thoughts = u["thoughtsTokenCount"].int()
            TokenUsage(u["promptTokenCount"].int(), u["candidatesTokenCount"].int() + thoughts, thoughts)
        }
        else -> j["usage"].obj()?.let { u ->
            TokenUsage(u["prompt_tokens"].int(), u["completion_tokens"].int(), u["completion_tokens_details"].obj()?.get("reasoning_tokens").int())
        }
    }
    return usage?.takeIf { it.input > 0 || it.output > 0 }
}

private fun parseAnthropic(j: JsonObject): StreamPiece {
    val delta = j["delta"].obj()
    when (j["type"].str()) {
        "error" -> throw CloudException(kindOfType(j["error"].obj()?.get("type").raw()), errorMessage(j))
        // thinking_delta, input_json_delta... are ignored
        "content_block_delta" -> if (delta?.get("type").str() == "text_delta") return StreamPiece(text = delta?.get("text").str())
        "message_delta" -> when (delta?.get("stop_reason").str()) {
            "refusal" -> throw CloudException(CloudErrorKind.BLOCKED, "refusal")
            "max_tokens" -> return StreamPiece(cut = true)
        }
        "message_stop" -> return StreamPiece(done = true)
    }
    return StreamPiece()
}

private fun parseGemini(j: JsonObject): StreamPiece {
    j["error"].obj()?.let { throw CloudException(kindOfType(it["status"].raw()), errorMessage(j)) }
    j["promptFeedback"].obj()?.get("blockReason").str()?.let { throw CloudException(CloudErrorKind.BLOCKED, it) }
    val cand = j["candidates"].arr()?.firstOrNull().obj() ?: return StreamPiece()
    val text = cand["content"].obj()?.get("parts").arr().orEmpty()
        .mapNotNull { p -> p.obj()?.takeIf { !it["thought"].isTrue() }?.get("text").str() }
        .joinToString("")
    val finish = cand["finishReason"].raw()
    val cut = finish == "MAX_TOKENS"
    if (text.isNotEmpty() || cut) return StreamPiece(text = text.ifEmpty { null }, cut = cut)
    if (finish in geminiBlocked) throw CloudException(CloudErrorKind.BLOCKED, finish)
    return StreamPiece()
}

private fun parseOpenAi(j: JsonObject): StreamPiece {
    val err = j["error"]
    if (err is JsonObject || err.str() != null) {
        throw CloudException(kindOfType("${err.obj()?.get("type").raw()} ${err.obj()?.get("code").raw()}"), errorMessage(j))
    }
    val choice = j["choices"].arr()?.firstOrNull().obj()
    return StreamPiece(
        text = choice?.get("delta").obj()?.get("content").str()?.takeIf { it.isNotEmpty() },
        cut = choice?.get("finish_reason").str() == "length",
    )
}

// ---- HTTP errors

fun errorFromResponse(status: Int, body: String): CloudException {
    val message = errorMessage(runCatching { AppJson.parseToJsonElement(body) }.getOrNull()).ifEmpty {
        val t = body.trim().replace(Regex("\\s+"), " ")
        if (t.length > 140) t.take(140) + "…" else t
    }
    val kind = when (status) {
        401, 403 -> CloudErrorKind.AUTH
        402, 429 -> CloudErrorKind.RATE_LIMIT
        404 -> CloudErrorKind.NOT_FOUND
        400, 413, 422 -> CloudErrorKind.BAD_REQUEST
        in 500..599 -> CloudErrorKind.SERVER
        else -> CloudErrorKind.OTHER
    }
    return CloudException(kind, message.ifEmpty { "HTTP $status" })
}

// ---- Model list

fun buildListRequest(provider: CloudProvider, baseUrl: String, apiKey: String, pageToken: String? = null): CloudRequest {
    val base = base(baseUrl, provider)
    val page = pageToken?.encodeURLParameter()
    val url = when (provider) {
        CloudProvider.ANTHROPIC -> "$base/v1/models?limit=1000" + (page?.let { "&after_id=$it" } ?: "")
        CloudProvider.GEMINI -> "$base/models?pageSize=1000" + (page?.let { "&pageToken=$it" } ?: "")
        CloudProvider.OPENROUTER -> "$base/models/user" // "/models" is public: a wrong key would look fine
        else -> "$base/models"
    }
    return CloudRequest("GET", url, authHeaders(provider, apiKey))
}

fun nextPageToken(provider: CloudProvider, json: JsonElement?): String? {
    val o = json.obj() ?: return null
    val token = when {
        provider == CloudProvider.GEMINI -> o["nextPageToken"].str()
        provider == CloudProvider.ANTHROPIC && o["has_more"].isTrue() -> o["last_id"].str()
        else -> null
    }
    return token?.takeIf { it.isNotEmpty() }
}

private val openAiChat = Regex("^(gpt-|o\\d|chatgpt-)")
private val openAiImage = Regex("^(gpt-image|dall-e)")
private val openAiNot = Regex(
    "embedding|whisper|tts|dall-e|realtime|audio|transcribe|image|moderation|instruct|codex|davinci|babbage|search|computer-use|sora",
)
private val openAiVision = Regex("^(gpt-4o|gpt-4\\.1|gpt-4\\.5|gpt-4-turbo|gpt-5|o3|o4|chatgpt-4o)")
private val customVision = Regex("vision|-vl|vl-|llava|gpt-4o|gemma-3|pixtral|multimodal|minicpm-v")
private val customImage = Regex("\\bsd|sdxl|stable-diffusion|flux|dall-e|imagen|image-gen|imagine-image|-2-image")
private val groqNot = Regex("whisper|guard|tts|orpheus") // speech and moderation, not chats
private val geminiNot = listOf("tts", "imagen", "veo", "live", "native-audio", "embedding", "aqa")

/** Chat models of one "list models" answer, most useful first. */
fun parseModelList(provider: CloudProvider, json: JsonElement?): List<CloudModelInfo> {
    val o = json.obj() ?: return emptyList()
    val rows = o[if (provider == CloudProvider.GEMINI) "models" else "data"].arr().orEmpty().mapNotNull { it.obj() }
    return when (provider) {
        CloudProvider.ANTHROPIC -> rows.mapNotNull(::anthropicModel)
        CloudProvider.GEMINI -> rows.mapNotNull(::geminiModel)
        CloudProvider.OPENAI -> rows.sortedByDescending { it["created"].int() }.mapNotNull(::openAiModel)
        CloudProvider.GROQ -> rows.mapNotNull(::compatibleModel).filterNot { groqNot.containsMatchIn(it.id.lowercase()) }
        else -> rows.mapNotNull(::compatibleModel)
    }
}

private fun anthropicModel(m: JsonObject): CloudModelInfo? {
    val id = m["id"].str() ?: return null
    return CloudModelInfo(
        id = id,
        name = m["display_name"].str() ?: id,
        contextTokens = m["max_input_tokens"].int().takeIf { it > 0 } ?: 200_000,
        maxOutput = m["max_tokens"].int(),
        vision = m["capabilities"].obj()?.get("image_input").obj()?.get("supported").isTrue(),
    )
}

private fun geminiModel(m: JsonObject): CloudModelInfo? {
    val id = modelPath(m["name"].str() ?: return null)
    if (m["supportedGenerationMethods"].arr().orEmpty().none { it.str() == "generateContent" }) return null
    if (geminiNot.any { it in id }) return null
    return CloudModelInfo(
        id = id,
        name = m["displayName"].str() ?: id,
        contextTokens = m["inputTokenLimit"].int().takeIf { it > 0 } ?: 128_000,
        maxOutput = m["outputTokenLimit"].int(),
        vision = id.startsWith("gemini"),
        imageKind = if ("image" in id) 1 else 0, // gemini-2.5-flash-image: chats and draws
    )
}

private fun openAiModel(m: JsonObject): CloudModelInfo? {
    val id = m["id"].str() ?: return null
    if (openAiImage.containsMatchIn(id)) return CloudModelInfo(id = id, imageKind = 2)
    if (!openAiChat.containsMatchIn(id) || openAiNot.containsMatchIn(id)) return null
    return CloudModelInfo(id = id, vision = openAiVision.containsMatchIn(id))
}

private fun compatibleModel(m: JsonObject): CloudModelInfo? {
    val id = m["id"].str() ?: return null
    val low = id.lowercase()
    val inputs = m["architecture"].obj()?.get("input_modalities").arr().orEmpty().mapNotNull { it.str() }
    val outputs = m["architecture"].obj()?.get("output_modalities").arr().orEmpty().mapNotNull { it.str() }
    return CloudModelInfo(
        id = id,
        name = m["name"].str() ?: id,
        contextTokens = listOf("context_length", "max_context_length", "context_window", "max_model_len")
            .map { m[it].int() }.firstOrNull { it > 0 } ?: 32_000,
        vision = "image" in inputs || customVision.containsMatchIn(low),
        imageKind = when {
            "image" in outputs -> if ("text" in outputs) 1 else 2
            "imagine-image" in low || "-2-image" in low -> 2
            customImage.containsMatchIn(low) -> 1
            else -> 0
        },
    )
}

// ---- Output budget

private val geminiThinks = Regex("gemini-(2\\.5|[3-9])")
private val openAiThinks = Regex("^(gpt-5|o\\d)")

/**
 * Number of tokens to ask for. "Thinking" models count their hidden reasoning inside the limit,
 * so a small limit can leave no room for the visible answer.
 */
fun outputBudget(provider: CloudProvider, modelId: String, wanted: Int, modelMax: Int): Int {
    val id = modelId.lowercase()
    val n = when {
        provider == CloudProvider.GEMINI && geminiThinks.containsMatchIn(id) -> wanted * 3
        provider == CloudProvider.OPENAI && openAiThinks.containsMatchIn(id) -> wanted + 4096
        else -> wanted
    }
    return (if (modelMax > 0) minOf(n, modelMax) else n).coerceAtLeast(1)
}

// ---- Picture generation

/** A picture made by a cloud model: base64 data, or a link to download. */
data class GeneratedPicture(val mime: String, val base64: String? = null, val url: String? = null)

/** Request that makes one picture. Claude has no picture model. */
fun buildImageRequest(provider: CloudProvider, baseUrl: String, apiKey: String, modelId: String, prompt: String): CloudRequest {
    val base = base(baseUrl, provider)
    return when (provider) {
        CloudProvider.ANTHROPIC -> throw CloudException(CloudErrorKind.BAD_REQUEST, "This service cannot make pictures")
        CloudProvider.GEMINI -> post("$base/models/${modelPath(modelId)}:generateContent", provider, apiKey) {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { addJsonObject { put("text", prompt) } }
                }
            }
            putJsonObject("generationConfig") {
                put("responseModalities", buildJsonArray { listOf("TEXT", "IMAGE").forEach { add(JsonPrimitive(it)) } })
            }
        }
        else -> post("$base/images/generations", provider, apiKey) {
            put("model", modelId)
            put("prompt", prompt)
            put("n", 1)
            // Grok refuses a size.
            if (provider != CloudProvider.XAI) put("size", "1024x1024")
            if (modelId.startsWith("dall-e")) put("response_format", "b64_json")
        }
    }
}

fun parseImageResponse(provider: CloudProvider, json: JsonElement?): GeneratedPicture? {
    val o = json.obj() ?: return null
    if (provider == CloudProvider.GEMINI) {
        for (c in o["candidates"].arr().orEmpty()) {
            for (part in c.obj()?.get("content").obj()?.get("parts").arr().orEmpty()) {
                val inline = part.obj()?.let { it["inlineData"] ?: it["inline_data"] }.obj() ?: continue
                val data = inline["data"].str() ?: continue
                return GeneratedPicture((inline["mimeType"] ?: inline["mime_type"]).str() ?: "image/png", base64 = data)
            }
        }
        return null
    }
    val d = o["data"].arr()?.firstOrNull().obj() ?: return null
    d["b64_json"].str()?.let { return GeneratedPicture(d["media_type"].str() ?: "image/png", base64 = it) }
    return d["url"].str()?.let { GeneratedPicture(d["media_type"].str() ?: "image/png", url = it) }
}
