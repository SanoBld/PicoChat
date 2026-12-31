package com.picochat.app.data.cloud

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.store.Prefs
import com.picochat.app.engine.GenerationOptions
import com.picochat.app.engine.InferenceEngine
import com.picochat.app.engine.TokenUsage
import com.picochat.app.l10n.tr
import com.picochat.app.util.Disk
import com.picochat.app.util.Http
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import okio.Path.Companion.toPath
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64

/** Streams an answer from a cloud service. Same interface as the local engine, so the chat pipeline does not change. */
class CloudEngine(private val model: CloudModel, private val client: HttpClient = Http.stream) : InferenceEngine {
    override val name: String get() = model.provider.label
    override val isPlaceholder = false
    override val loadedModelId: String get() = model.id
    override val supportsVision: Boolean get() = model.info.vision

    /** The last answer was cut by its length limit. */
    @Volatile
    override var cut = false
        private set

    @Volatile
    override var usage: TokenUsage? = null
        private set

    private var stopSignal = CompletableDeferred<Unit>()

    /** Nothing to load: the model lives on the provider's servers. */
    override suspend fun load(model: InstalledModel, contextSize: Int, projectorPath: String?) = Unit

    override suspend fun unload() = stop()

    override fun stop() {
        stopSignal.complete(Unit)
    }

    override fun generate(history: List<ChatMessage>, options: GenerationOptions): Flow<String> = channelFlow {
        val stopped = CompletableDeferred<Unit>()
        cut = false
        usage = null
        stopSignal = stopped
        // The stop button cancels the request in progress; the flow then ends normally.
        val request = launch { streamAnswer(history, options) { send(it) } }
        val watcher = launch {
            stopped.await()
            request.cancel()
        }
        request.join()
        watcher.cancel()
    }

    private suspend fun streamAnswer(history: List<ChatMessage>, options: GenerationOptions, emit: suspend (String) -> Unit) {
        val account = model.account
        val system = history.firstOrNull { it.role == ChatRole.SYSTEM }?.text.orEmpty()
        val turns = turnsOf(history, model.info.vision && Prefs.cloudCtxFiles.value)
        val maxOut = outputBudget(account.provider, model.info.id, options.maxTokens, model.info.maxOutput)

        suspend fun attempt(temperature: Double?) {
            val req = buildChatRequest(
                account.provider, account.effectiveBaseUrl, account.apiKey.trim(), model.info.id, system, turns, maxOut, temperature,
            )
            client.preparePost { apply(req) }.execute { resp -> readStream(resp, emit) }
        }

        try {
            try {
                attempt(options.temperature.toDouble())
            } catch (e: CloudException) {
                // Some models refuse the temperature parameter (OpenAI reasoning models, recent Claude models).
                if (e.kind != CloudErrorKind.BAD_REQUEST || !e.mentions("temperature")) throw e
                attempt(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw asCloudException(e)
        }
    }

    private suspend fun readStream(resp: HttpResponse, emit: suspend (String) -> Unit) {
        if (resp.status.value != 200) throw errorFromResponse(resp.status.value, resp.bodyAsText())
        val body = resp.bodyAsChannel()
        var gotText = false
        while (true) {
            val line = body.readUTF8Line() ?: break
            if (!line.startsWith("data:")) continue // "event:" lines, comments, blanks
            parseUsage(model.provider, line.substring(5))?.let { new ->
                val old = usage ?: TokenUsage()
                usage = TokenUsage(maxOf(old.input, new.input), maxOf(old.output, new.output), maxOf(old.reasoning, new.reasoning))
            }
            val piece = parseStreamData(model.provider, line.substring(5))
            piece.text?.let {
                gotText = true
                emit(it)
            }
            if (piece.cut) cut = true
            if (piece.done) break
        }
        if (!gotText) throw CloudException(CloudErrorKind.EMPTY)
    }

    private fun turnsOf(history: List<ChatMessage>, sendImages: Boolean): List<CloudTurn> {
        val lastUser = history.lastOrNull { it.role == ChatRole.USER }?.id
        val usable = history.filter { it.role != ChatRole.SYSTEM && it.text.isNotBlank() && !it.failed }
        val limit = Prefs.cloudHistory.value
        return (if (limit > 0) usable.takeLast(limit) else usable).map { m ->
            val isLast = m.id == lastUser
            CloudTurn(
                user = m.role == ChatRole.USER,
                text = if (isLast) m.textWithContext() else m.text,
                images = if (isLast && sendImages) m.images.mapNotNull(::readImage) else emptyList(),
            )
        }
    }

    private fun readImage(path: String): CloudImage? {
        val mime = when (path.substringAfterLast('.').lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> return null
        }
        // An unreadable image is skipped.
        return runCatching { CloudImage(mime, Base64.encode(Disk.fs.read(path.toPath()) { readByteArray() })) }.getOrNull()
    }
}

/** Hidden context (files, web results, phone data...) goes with the last message of the person only. */
internal fun ChatMessage.textWithContext(): String = if (context.isEmpty()) text else "$context\n\n$text"

private fun HttpRequestBuilder.apply(req: CloudRequest) {
    method = HttpMethod.parse(req.method)
    url(req.url)
    req.headers.forEach { (k, v) -> if (k != "content-type") header(k, v) }
    req.body?.let { setBody(TextContent(it, ContentType.Application.Json)) }
}

private fun asCloudException(e: Throwable): CloudException =
    e as? CloudException ?: CloudException(CloudErrorKind.NETWORK, e.message ?: e::class.simpleName.orEmpty())

/** Model list, connection test and pictures. */
object CloudApi {
    /** Asks the service which models the key can use. Also proves the key works. Throws [CloudException]. */
    suspend fun listModels(a: CloudAccount, client: HttpClient = Http.stream): List<CloudModelInfo> = guarded {
        val all = mutableListOf<CloudModelInfo>()
        var token: String? = null
        for (page in 0 until 8) {
            val json = AppJson.parseToJsonElement(
                call(client, buildListRequest(a.provider, a.effectiveBaseUrl, a.apiKey.trim(), token), 30_000),
            )
            all += parseModelList(a.provider, json)
            token = nextPageToken(a.provider, json) ?: break
        }
        all
    }

    /** Makes one picture with [m] (a model with info.image). Returns its type and bytes. */
    suspend fun generateImage(m: CloudModel, prompt: String, client: HttpClient = Http.stream): Pair<String, ByteArray> = guarded {
        val a = m.account
        val body = call(client, buildImageRequest(a.provider, a.effectiveBaseUrl, a.apiKey.trim(), m.info.id, prompt), 150_000)
        val pic = parseImageResponse(a.provider, AppJson.parseToJsonElement(body)) ?: throw CloudException(CloudErrorKind.EMPTY)
        val bytes = pic.base64?.let { Base64.decode(it) } ?: download(client, pic.url)
        pic.mime to bytes
    }

    private suspend fun download(client: HttpClient, link: String?): ByteArray {
        val resp = client.get(link ?: throw CloudException(CloudErrorKind.EMPTY)) { timeout { requestTimeoutMillis = 60_000 } }
        if (resp.status.value != 200) throw CloudException(CloudErrorKind.EMPTY)
        return resp.readRawBytes()
    }

    private suspend fun call(client: HttpClient, req: CloudRequest, timeoutMs: Long): String {
        val resp = client.request {
            apply(req)
            timeout { requestTimeoutMillis = timeoutMs }
        }
        val body = resp.bodyAsText()
        if (resp.status.value != 200) throw errorFromResponse(resp.status.value, body)
        return body
    }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: SerializationException) {
        throw CloudException(CloudErrorKind.NOT_FOUND, "not an AI server (unexpected answer)")
    } catch (e: Exception) {
        throw asCloudException(e)
    }
}

/** Kind of an error of the cloud engine, as in the err_t_* / err_b_* strings. */
fun cloudErrorKind(e: Throwable): String = asCloudException(e).kind.id

/** Raw detail of an error (shown under "Details"). */
fun cloudErrorDetail(e: Throwable): String = asCloudException(e).detail.trim()

/** Readable, translated message. */
fun cloudErrorText(e: Throwable): String {
    val c = asCloudException(e)
    return tr("cloud_err_${c.kind.id}", mapOf("detail" to c.detail.trim().ifEmpty { "—" }))
}
