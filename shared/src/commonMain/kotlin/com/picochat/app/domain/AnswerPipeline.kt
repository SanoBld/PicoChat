package com.picochat.app.domain

import com.picochat.app.data.cloud.CloudEngine
import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.cloud.cloudErrorDetail
import com.picochat.app.data.cloud.cloudErrorKind
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.engine.GenerationOptions
import com.picochat.app.engine.TokenUsage
import com.picochat.app.engine.InferenceEngine
import com.picochat.app.l10n.tr
import com.picochat.app.util.localDateTimeString
import com.picochat.app.util.nowMillis
import com.picochat.app.util.text
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The model that writes an answer: one of the device, or a cloud one. */
internal sealed interface AnswerModel {
    val id: String

    /** So small (about 2 billion parameters or less) that it needs short instructions and gets facts wrong. */
    val isSmall: Boolean get() = this is Local && model.sizeBytes in 1..SMALL_BYTES

    /**
     * Models of phones and ordinary computers (about 8 billion parameters or less). They get lost in a list of tools: the app
     * decides when a tool is useful, and explains only that one, next to the question.
     */
    val isGuided: Boolean get() = this is Local && model.sizeBytes in 1..GUIDED_BYTES

    data class Local(val model: InstalledModel) : AnswerModel {
        override val id get() = model.id
    }

    data class Cloud(val model: CloudModel) : AnswerModel {
        override val id get() = model.id
    }

    private companion object {
        const val SMALL_BYTES = 1_400_000_000L
        const val GUIDED_BYTES = 6_000_000_000L
    }
}

/** What the person sent, and what the app already did about it. */
internal class AnswerRequest(
    /** "" when an answer is written again: files, web results and cards are not fetched twice. */
    val query: String = "",
    val files: List<Attachment> = emptyList(),
    val web: Boolean = false,
    /** Setting changed by the app because the message asked for it. */
    val command: String? = null,
    /** What the app answered or did about its own settings. */
    val settings: SettingsCommands.Result? = null,
    /** Memory changes made by the app for this message. */
    val memories: List<String> = emptyList(),
    /** Web pages of the answer being written again: their text is still with the question. */
    val sources: List<JsonObject> = emptyList(),
    /** How to write the answer again ("much shorter"), "" = as usual. [previous]: the answer to rework. */
    val style: String = "",
    val previous: String = "",
    /** The other answers to this question, kept with the new one. */
    val versions: List<ChatMessage> = emptyList(),
    /** Goes on with this answer instead of writing a new one. */
    val continued: ChatMessage? = null,
    /** Said in a voice conversation: the answer is read out loud while it is written. */
    val spoken: Boolean = false,
)

/** A calculation answered by its card alone has no text: without the result, the model answers it again at the next message. */
private fun withCard(m: ChatMessage): ChatMessage {
    val card = m.cards.firstOrNull { it.cardType == "calc" }
    return if (m.text.isNotBlank() || card == null) m else m.copy(text = "${card["expr"].text()} = ${card["result"].text()}")
}

private val thinkBlock = Regex("<think>.*?</think>|<\\|channel>.*?<channel\\|>", RegexOption.DOT_MATCHES_ALL)

/** Thoughts whose first mark was not written: everything before the end mark. */
private const val THOUGHT_END = "<channel|>"

/** Removes the private thoughts of reasoning models, also while they are being written. */
internal fun withoutThoughts(text: String): String =
    text.replace(thinkBlock, "").substringAfterLast(THOUGHT_END).substringBefore("<think>").substringBefore("<|channel>")

/**
 * Writes one answer: files, exact data, device data, web, reasoning, then the text. Everything shown goes through
 * [ChatStore.updateMessage]. A cloud answer uses the same steps: only the engine changes.
 * Cancelling the coroutine stops it and keeps what is already written.
 */
internal class AnswerPipeline(
    private val chatId: String,
    private val answerId: String,
    /** Ends with the message of the person. */
    history: List<ChatMessage>,
    private val model: AnswerModel,
    private val engine: InferenceEngine,
    private val request: AnswerRequest,
    private val onSearching: (Boolean) -> Unit,
    private val onLoading: (Boolean) -> Unit,
) {
    private val cloud = (model as? AnswerModel.Cloud)?.model
    private val painter = cloud?.let(CloudStore::painterFor)
    /** Every message: one answered by a card alone has no text, and still says what was done. */
    private val done = history
    private var history = history.map(::withCard).filterNot { it.role == ChatRole.SYSTEM || it.failed || (it.text.isBlank() && it.images.isEmpty()) }
    private val userMessage = history.last { it.role == ChatRole.USER }
    private val question = userMessage.text

    /** Files of an earlier question: "and the second paragraph?" is about them too. */
    private val earlier = history.lastOrNull { it.role == ChatRole.USER && FileContext.read(it.context).isNotEmpty() }
        ?.takeIf { it.id != userMessage.id && request.files.isEmpty() && (cloud == null || Prefs.cloudCtxFiles.value) }
    private val base = request.continued?.let { Continuation.base(it.text, unfinished = it.cut || it.stopped) }

    private val before = history.takeWhile { it.id != userMessage.id }
    private val tuned = Tuning.of(model, hard = AutoChoice.isHard(question, before))
    private val ultra = tuned.effort == Effort.ULTRA
    private val unlimited = ultra || Prefs.unlimited.value
    private val contextTokens = tuned.contextTokens
    private val answerTokens = tuned.maxTokens.coerceAtMost((contextTokens / 2).coerceAtLeast(256))
    private val compact = cloud == null && (model.isSmall || contextTokens - answerTokens < COMPACT_BELOW)
    /** Documents the conversation already has, that the message may ask to change: the newest first. */
    private val documents: List<String> = (
        request.files.filterNot { it.isImage }.map { it.name } +
            history.asReversed().flatMap { m ->
                if (m.role == ChatRole.ASSISTANT) FileOutput.extract(m.text).map { it.name } else FileContext.read(m.context).map { it.name }
            }
        ).distinct()
    private val wantsFile = FileOutput.requested(
        question,
        previousHadFile = history.lastOrNull { it.role == ChatRole.ASSISTANT }?.text.orEmpty().contains("```file:") ||
            request.files.any { !it.isImage } || (earlier != null),
    )

    /** What the message does in the conversation: a check of the last answer, a correction... */
    private val kind = ChatTopic.kind(question, before)

    /** The last answer was no answer: it is written again, without the conversation that misled the model. */
    private var retrying = false

    private val project = ProjectStore.get(ChatStore.get(chatId)?.projectId.orEmpty())

    /** Characters the project's documents may take: half of what the model can read besides its answer. */
    private val projectRoom = ((contextTokens - answerTokens - 700) * 3 / 2).coerceIn(0, if (cloud != null) 200_000 else 40_000)
    private val shareProjectFiles = cloud == null || Prefs.cloudCtxFiles.value

    /**
     * Documents that fit whole go in the system prompt, read once for the whole chat. Small and medium models follow what
     * is next to the question much better: they get passages there (see [addProject]).
     */
    private val projectWhole = project != null && shareProjectFiles && !model.isGuided && ProjectKnowledge.size(project) in 1..projectRoom
    private val projectDocuments by lazy { if (projectWhole && project != null) ProjectKnowledge.whole(project) else "" }

    /** A setting the message wants switched, that the app did not understand: nothing was changed. */
    private val nearMiss = if (base != null || request.command != null || !request.settings?.changes.isNullOrEmpty()) {
        null
    } else {
        SettingsCommands.nearMiss(question)
    }

    private val context = StringBuilder()
    private val raw = StringBuilder()
    private val consents = mutableMapOf<String, Boolean>()
    private var hasCard = false

    init {
        // A question asked again in full gets new data.
        if (request.query.isNotEmpty()) setContext("")
    }

    /** Web pages given to the model, in the order of their numbers. */
    private var sources = request.sources.map { WebResult(it["title"].text().orEmpty(), "", it["url"].text().orEmpty()) }

    private fun edit(change: (ChatMessage) -> ChatMessage) = ChatStore.updateMessage(chatId, answerId, change)
    private fun answer(): ChatMessage? = ChatStore.get(chatId)?.messages?.firstOrNull { it.id == answerId }

    // ---- Steps shown above the answer

    private fun JsonObject.with(key: String, value: String) = JsonObject(this + (key to JsonPrimitive(value)))

    private fun step(title: String, detail: String = "") = edit { m ->
        val now = buildJsonObject {
            put("title", title)
            put("detail", detail)
            put("state", "run")
        }
        m.copy(steps = m.steps.map { it.with("state", "done") } + now)
    }

    private fun stepDetail(detail: String) = edit { m -> m.copy(steps = m.steps.dropLast(1) + listOfNotNull(m.steps.lastOrNull()?.with("detail", detail))) }

    private fun note(title: String, body: String) {
        context.append("--- ").append(title).append(" ---\n").append(body).append("\n\n")
    }

    /** Asks the person before using the internet, once per kind of request. */
    private suspend fun allowed(kind: String, what: String): Boolean =
        !Prefs.webAsk.value || consents.getOrPut(kind) { NetGate.ask(what) }

    private suspend fun <T> searching(block: suspend () -> T): T {
        onSearching(true)
        try {
            return block()
        } finally {
            onSearching(false)
        }
    }

    // ---- Room in the context window

    private fun systemPrompt(canSearch: Boolean) = CorePrompt.build(
        canSearch = canSearch,
        hasResults = sources.isNotEmpty(),
        cloud = cloud,
        canImage = painter != null,
        compact = compact,
        small = model.isSmall,
        guided = model.isGuided,
        chatInstructions = ChatStore.get(chatId)?.instructions.orEmpty(),
        memories = tuned.memories,
        project = project,
        projectDocuments = projectDocuments,
    )

    private fun tokens(text: String) = text.length / 3 + 8

    /** Characters available for files and web results. */
    private fun dataBudget(): Int {
        val free = contextTokens - answerTokens - systemPrompt(true).length / 4 - tokens(question) - 100
        return (free * 3).coerceIn(1200, if (cloud != null) 240_000 else 60_000)
    }

    /** What is said to the model next to the question, for this answer only. */
    private fun turnNote(): String = listOf(
        if (request.style.isEmpty()) "" else "Your previous answer:\n${request.previous.take(dataBudget() / 2)}\n\nWrite this answer again, with this change: ${request.style}",
        // "un vrai tableau": with the answer far above, a small model writes another one with invented facts.
        before.lastOrNull()?.takeIf { kind == MessageKind.REWORK && model.isGuided }?.let { "Your last answer:\n${Citations.remove(withoutThoughts(it.text)).take(dataBudget() / 2)}\n" }.orEmpty(),
        CorePrompt.turnNote(
            question, model.isSmall, wantsFile, sources.isNotEmpty(), cloud, request.spoken, model.isGuided, kind,
            if (sources.isEmpty()) "" else ChatTopic.subject(before), documents.firstOrNull().orEmpty(),
        ),
        // A tiny model only needs the question alone (see [again]): more orders make it worse.
        if (retrying && !model.isSmall) "Write the complete result now, not only its announcement.${if (WeakAnswer.canChoose(question)) " Choose one yourself and ask no question." else ""}" else "",
    ).filter { it.isNotEmpty() }.joinToString("\n")

    /**
     * System message + the most recent messages that fit. The last one is always there, its data cut if needed, and so are
     * the files of an earlier question.
     */
    private fun prompt(system: String, messages: List<ChatMessage>, maxTokens: Int, note: String = ""): List<ChatMessage> {
        var room = contextTokens - maxTokens - system.length / 4 - note.length / 3 - 100
        val last = messages.last().let { m ->
            val space = (room - tokens(m.text)) * 3
            val data = if (m.context.length > space) m.context.take(space.coerceAtLeast(0)) else m.context
            // "I cannot make Word files", says a tiny model: it writes the text, the app makes the file.
            val said = if (model.isSmall && wantsFile && documents.isEmpty() && base == null) FileOutput.withoutFormat(m.text) else m.text
            m.copy(text = said, context = listOf(data, note).filter { it.isNotEmpty() }.joinToString("\n\n"))
        }
        room -= tokens(last.text) + (last.context.length - note.length) / 3
        val files = earlier?.let { FileContext.write(FileContext.read(it.context), room / 2 * 3) }.orEmpty()
        room -= files.length / 3
        fun withFiles(m: ChatMessage, text: String) = m.copy(text = if (m.id == earlier?.id && files.isNotEmpty()) "$files\n\n$text" else text)
        // The numbers of old sources would be mixed up with the new ones.
        val older = messages.dropLast(1).map { if (it.role == ChatRole.ASSISTANT) it.copy(text = Citations.remove(withoutThoughts(it.text))) else it }
            .let(WeakAnswer::withoutRepeats)
        val dropped = messagesToDrop(older.map { tokens(it.text) }, room)
        val kept = older.drop(dropped).dropWhile { it.role == ChatRole.ASSISTANT }.map { withFiles(it, it.text) }.toMutableList()
        if (files.isNotEmpty() && kept.none { it.id == earlier?.id }) earlier?.let { kept.add(0, withFiles(it, it.text.take(300))) }
        return listOf(ChatMessage(role = ChatRole.SYSTEM, text = system)) + alternate(kept + last)
    }

    /** Questions without an answer (error, stopped at once) join the next one: many models only accept question, answer, question... */
    private fun alternate(messages: List<ChatMessage>): List<ChatMessage> {
        val out = mutableListOf<ChatMessage>()
        for (m in messages) {
            val before = out.lastOrNull()
            if (before?.role != ChatRole.USER || m.role != ChatRole.USER) {
                out += m
            } else {
                out[out.lastIndex] = if (before.text.trim() == m.text.trim()) m else m.copy(text = "${before.text}\n\n${m.text}")
            }
        }
        return out
    }

    /** The conversation as the model reads it. To go on with an answer, the start of that answer and the request to continue. */
    private fun turns(): List<ChatMessage> {
        // A tiny model mixes up the subjects: to check an answer, it sees only that one.
        val done = base ?: return when {
            model.isGuided && request.files.isEmpty() && WebIntent.standsAlone(question) -> history.takeLast(1)
            model.isSmall && kind == MessageKind.UNCLEAR -> history.takeLast(1)
            model.isSmall && sources.isNotEmpty() && kind == MessageKind.CHECK -> history.takeLast(3)
            // "raconte une blague" after ten messages about plants: a tiny one makes it about plants.
            model.isSmall && request.files.isEmpty() && kind == MessageKind.OTHER && WebIntent.isNewText(question) -> history.takeLast(1)
            else -> history
        }
        return history + ChatMessage(role = ChatRole.ASSISTANT, text = done) +
            ChatMessage(role = ChatRole.USER, text = Continuation.request(done), context = history.first { it.id == userMessage.id }.context)
    }

    private fun setContext(text: String) {
        history = history.map { if (it.id == userMessage.id) it.copy(context = text) else it }
    }

    /** Gives the data found to the model, and keeps it with the message for when the answer is written again. */
    private fun publishContext() {
        val text = context.toString()
        if (text.isEmpty()) return
        setContext(text)
        // Only the last question can be answered again: the web pages of the older ones would stay on the disk for nothing.
        ChatStore.update(chatId) { c ->
            c.copy(
                messages = c.messages.map {
                    when {
                        it.id == userMessage.id -> it.copy(context = text)
                        it.context.isEmpty() || "--- File: " in it.context -> it
                        else -> it.copy(context = "")
                    }
                },
            )
        }
    }

    // ---- Run

    suspend fun run() {
        try {
            coroutineScope { write(this) }
        } catch (e: CancellationException) {
            finish()
            edit { it.copy(stopped = true) }
            throw e
        } catch (e: Exception) {
            finish()
            edit {
                if (cloud != null) {
                    // The card shows a translated title and sentence, the raw message on demand.
                    it.copy(failed = true, errorKind = cloudErrorKind(e), error = cloudErrorDetail(e))
                } else {
                    it.copy(failed = true, errorKind = "local", error = (e.message ?: e.toString()).trim().take(400))
                }
            }
        } finally {
            onSearching(false)
            onLoading(false)
            edit { m ->
                m.copy(
                    steps = m.steps.map { it.with("state", "done") },
                    cards = m.cards.map { if (it.cardType in MEDIA && it["state"].text() == "loading") it.with("state", "error") else it },
                    versions = if (request.continued != null) m.versions else request.versions,
                    versionAt = if (request.continued != null) m.versionAt else request.versions.size,
                )
            }
            ChatStore.flush()
        }
    }

    private suspend fun write(scope: CoroutineScope) {
        if (base != null) {
            loadModel()
            step("step_write")
            return stream(scope, webUsed = true).also { finish() }
        }
        request.settings?.let { done ->
            edit { it.copy(cards = it.cards + done.cards) }
            // Nothing else is asked: the app answers alone, at once, without loading the model.
            if (!done.rest) return edit { it.copy(text = done.text, memories = request.memories) }
        }
        if (mediaAlone(scope)) return
        step("step_analyze", if (question.length > 120) question.take(120) + "…" else question)
        listOfNotNull(request.command, request.settings?.changes?.ifEmpty { null }).joinToString(" · ").ifEmpty { null }?.let {
            step("step_command", it)
            note(
                "App action",
                "The app just did this because the user asked: $it. " +
                    if (Prefs.sayActions.value) {
                        "Confirm it in one short sentence, then answer the rest of the request if there is one."
                    } else {
                        "Do not mention it, only answer the rest of the request."
                    },
            )
        }
        addActions()
        // Not for the tiny ones, which answer the note instead of the question: their false "done" is replaced at the end.
        if (nearMiss != null && !model.isSmall) {
            note("Note", "No setting of this app was changed by this message. Never say that you changed, enabled or disabled one.")
        }
        if (audioAsked) note("Note", "The app turns your answer into a sound file. Write only the words to be heard, with no introduction.")
        addFiles()
        addProject()
        if (addCard() && !request.spoken) return // a single calculation is answered by the calculator only
        addDeviceData()
        loadModel()
        if (userMessage.images.isNotEmpty() && !engine.supportsVision) {
            note(
                "Note",
                "The user attached an image, but the current model cannot see images. " +
                    "Say it in one short sentence and suggest installing a model with the Vision tag from the Models store.",
            )
        }
        val webUsed = addWeb()
        publishContext()
        reason()
        step("step_write")
        stream(scope, webUsed)
        finish()
        mediaAfter()
        if (MapService.hasTags(raw.toString()) && allowed("maptags", tr("net_what_map"))) {
            val cards = MapService.applyTags(answer()?.cards.orEmpty().filter { it.cardType !in MEDIA }, raw.toString())
            edit { m -> m.copy(cards = cards + m.cards.filter { it.cardType in MEDIA }) }
        }
        answer()?.let { m ->
            if (m.text.isBlank() && m.cards.isEmpty() && m.memories.isEmpty()) {
                edit { it.copy(failed = true, errorKind = "empty") }
            } else if (Prefs.autoSpeak.value && !request.spoken && m.text.isNotBlank()) {
                ChatHooks.speak(answerId, m.text)
            }
        }
    }

    // ---- Pictures and sounds

    /** Only a plain new message: not one with files, spoken, rewritten or continued. */
    private val plain = base == null && !request.spoken && request.files.isEmpty() && userMessage.images.isEmpty() &&
        request.command == null && request.settings == null && request.style.isEmpty()
    private val audioAsked = plain && MediaRequests.audio(question)

    private fun say(text: String) = edit { it.copy(text = text, memories = request.memories) }

    /** The messages the app answers by itself, without the model. True when it did. */
    private suspend fun mediaAlone(scope: CoroutineScope): Boolean {
        if (!plain) return false
        if (MediaRequests.music(question)) {
            say(tr("sound_no_music"))
            return true
        }
        val photo = MediaRequests.photo(question)
        if (photo != null) {
            // Nobody to name "him": the model asks who is meant.
            val subject = photo.ifEmpty { MediaRequests.subjectOf(before) } ?: return false
            showPhoto(subject)
            return true
        }
        if (painter == null && MediaRequests.drawing(question)) {
            drawWithAnother()
            return true
        }
        if (MediaRequests.audioOfLast(question)) {
            val last = before.lastOrNull { it.role == ChatRole.ASSISTANT }?.text?.takeIf { it.isNotBlank() } ?: return false
            val id = AudioCards.add(chatId, answerId, Citations.remove(withoutThoughts(last)))
            say(tr(if (AudioCards.fill(chatId, answerId, id)) "audio_here" else "audio_not_made"))
            return true
        }
        return false
    }

    private suspend fun showPhoto(subject: String) {
        if (!allowed("photo", tr("net_what_photo") + "\n• " + subject)) return say(tr("photo_refused"))
        val id = PhotoCards.add(chatId, answerId, subject)
        val title = searching { PhotoCards.fill(chatId, answerId, id, subject) }
        say(if (title != null) tr("photo_here", mapOf("name" to title)) else tr("photo_none", mapOf("name" to subject)))
    }

    /** What to paint: the request, with the name of "him" or "it" when the conversation tells it. */
    private fun paintingPrompt(): String {
        val refers = Regex("\\b(?:lui|elle|eux|ca|cela|him|her|them|it)\\b").containsMatchIn(WebWords.fold(question))
        val subject = if (refers) MediaRequests.subjectOf(before) else null
        return if (subject == null) question else "$question ($subject)"
    }

    /** The model in use cannot paint. A connected service can, if the person agrees to send it the request. */
    private suspend fun drawWithAnother() {
        val other = CloudStore.imageModels().firstOrNull() ?: return say(tr("img_no_painter"))
        if (!NetGate.ask(tr("img_send_cloud", mapOf("name" to other.provider.shortName)) + "\n• " + question)) return say(tr("img_refused"))
        val prompt = paintingPrompt()
        say(tr("img_here"))
        edit { it.copy(cards = it.cards + Pictures.loadingCard(prompt)) }
        Pictures.paint(chatId, answerId, prompt, other)
    }

    /** What was asked and the model did not do with its tags. */
    private suspend fun mediaAfter() {
        if (!plain) return
        if (painter != null && MediaRequests.drawing(question) && answer()?.cards.orEmpty().none { it.cardType == Pictures.TYPE }) {
            val prompt = paintingPrompt()
            edit { it.copy(cards = it.cards + Pictures.loadingCard(prompt)) }
            Pictures.paint(chatId, answerId, prompt, painter)
        }
        if (audioAsked) {
            val text = answer()?.text.orEmpty().ifBlank { return }
            AudioCards.fill(chatId, answerId, AudioCards.add(chatId, answerId, Citations.remove(text)))
        }
    }

    // ---- What the model gets

    private fun addActions() {
        if (request.query.isEmpty() || !ActionLog.isAsked(question)) return
        val log = ActionLog.of(done.takeWhile { it.id != userMessage.id })
        note(
            "What the app did earlier in this chat",
            log.ifEmpty { "Nothing besides writing answers: no search, no setting changed." } +
                "\nAnswer from this list only, and give the request as the reason.",
        )
    }

    private fun addFiles() {
        if (request.files.isEmpty()) return
        if (cloud != null && !Prefs.cloudCtxFiles.value) {
            note(
                "Note",
                "The user attached files, but chose not to share them with this cloud AI. " +
                    "Say it in one short sentence; do not guess their content.",
            )
            return
        }
        val share = dataBudget() / request.files.size
        request.files.filterNot { it.isImage }.forEach { note("File: ${it.name}", it.text.take(share)) }
        step("step_files", request.files.joinToString { it.name })
        // Kept at once: the files are still there if the rest fails and the person tries again.
        publishContext()
    }

    private fun addProject() {
        val p = project ?: return
        if (request.query.isEmpty() || projectWhole || ProjectKnowledge.size(p) == 0) return
        if (!shareProjectFiles) {
            note("Note", "The project has documents, but the user chose not to share files with this cloud AI. Do not guess their content.")
            return
        }
        val budget = when {
            model.isSmall -> minOf(projectRoom, SMALL_PROJECT)
            model.isGuided -> minOf(projectRoom, GUIDED_PROJECT)
            else -> projectRoom
        }
        val previous = before.lastOrNull { it.role == ChatRole.USER }?.text.orEmpty()
        val found = ProjectKnowledge.excerpts(p, question, budget, previous)
        if (found.isEmpty()) return
        step("step_project", p.name)
        note("Project documents", found + "\n\n" + CorePrompt.projectRules(model.isSmall))
    }

    /** Calculator, weather, scores, map. True when the card is the whole answer. */
    private suspend fun addCard(): Boolean {
        val q = request.query.ifEmpty { return false }
        val map = MapService.needsNetwork(q)
        val data = CardService.needsNetwork(q)
        if ((map || data) && !allowed("cards", if (map) tr("net_what_map") else "${tr("net_what_data")}\n“$q”")) {
            note(
                "Note",
                "The user refused internet access for this request. Say it in one short sentence and " +
                    "answer only with what you already know, stating that it may be outdated.",
            )
            return false
        }
        val found = searching { MapService.build(q) ?: CardService.build(q) }
        if (MapService.mapIntent(q)) note("Map control", MapService.HINT)
        if (found == null) return false
        hasCard = true
        step(found.step, found.detail)
        edit { it.copy(cards = it.cards + found.card) }
        note("Verified data", found.summary)
        return found.only && found.card.cardType == "calc" && request.files.isEmpty()
    }

    /** Contacts, messages, calendar...: only if asked and allowed. */
    private suspend fun addDeviceData() {
        if (request.query.isEmpty() || (cloud != null && !Prefs.cloudCtxDevice.value)) return
        val found = ChatHooks.deviceData(request.query) ?: return
        step(found.step, found.detail)
        note("Phone data (read from the user's device)", found.text)
    }

    private suspend fun loadModel() {
        val local = (model as? AnswerModel.Local)?.model ?: return
        if (engine.loadedModelId != local.id) step("step_load", local.displayName)
        onLoading(true)
        try {
            // Does nothing when the same model is already loaded with the same settings.
            engine.load(local, contextTokens, ModelManager.projectorFor(local))
        } finally {
            onLoading(false)
        }
    }

    // ---- Web

    private val webAllowed = cloud == null || Prefs.cloudCtxWeb.value

    private fun webQuestion(queries: List<String>) = tr("net_what_web") + "\n" + queries.joinToString("\n") { "• $it" }

    /** Search asked by the person, or found necessary before writing. True when it was tried. */
    private suspend fun addWeb(): Boolean {
        val q = request.query
        if (q.isEmpty() || !webAllowed || !((ultra && project?.web != false) || (request.web && !hasCard))) return false
        var queries = listOf(webQuery(q))
        if (ultra) {
            step("step_plan")
            queries = (queries + planQueries(q)).distinct()
            stepDetail(queries.joinToString("\n"))
        }
        if (!allowed("web", webQuestion(queries))) noteWebRefused() else if (!search(queries)) noteNothingFound()
        return true
    }

    /** What to search for [q]. The model only writes it when the message is long or incomplete, and never a small one. */
    private suspend fun webQuery(q: String): String {
        val own = WebIntent.query(q, history.dropLast(1))
        if (model.isSmall || ultra || !WebIntent.isHard(q, history.dropLast(1))) return own
        val said = history.dropLast(1).takeLast(2).joinToString("\n") {
            "${if (it.role == ChatRole.USER) "User" else "Assistant"}: ${Citations.remove(withoutThoughts(it.text)).take(300)}"
        }
        val written = try {
            ask(
                "You only write web search queries.",
                "Write ONE web search query (max 10 words, keywords, in the language of the message) that finds what the last message " +
                    "asks. Replace words like \"it\" or \"there\" with the real names. Today is ${localDateTimeString().take(10)}. " +
                    "Answer with the query only.\n$said\nLast message: ${q.take(1500)}",
                GenerationOptions(temperature = 0f, maxTokens = if (cloud != null) 400 else 40, side = true),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "" // the real answer will show the error, if it lasts
        }
        return written.lineSequence().map { it.replace(listMark, "").replace("\"", "").trim() }.firstOrNull { it.length in 3..100 } ?: own
    }

    private fun noteNothingFound() = note(
        "Note",
        "The web search found nothing usable. Say it in one short sentence. Then give only what you are sure of: no date, price, number or name that you would have to guess.",
    )

    private fun noteWebRefused() =
        note("Note", "The user refused web search. Say in one short sentence that you could not check online, then give only what you are sure of: no date, price or number that you would have to guess.")

    /** Runs the searches, keeps the sources and adds the results to the context. */
    private suspend fun search(queries: List<String>): Boolean {
        step("step_search", queries.joinToString("\n"))
        val per = if (ultra) 8 else if (unlimited) 0 else tuned.webSources
        val found = searching {
            coroutineScope { queries.map { async { WebSearch.run(it, per) } }.awaitAll() }.flatten().distinctBy { it.url }
        }.filter { r -> sources.none { it.url == r.url } }.take(if (ultra) 20 else if (per == 0) 40 else per)
        if (found.isEmpty()) return false
        // The question too: the query of a follow-up holds the subject, the question holds the details.
        val about = (if (kind == MessageKind.CHECK) queries else queries + question.take(300)).joinToString(" ")
        val room = webRoom()
        val pages = if (ultra) 6 else if (cloud != null) 4 else if (room < 3000) 2 else 3
        step("step_read", found.map { it.domain }.distinct().take(6).joinToString())
        val read = searching { WebPages.read(found, about, pages, room * 2 / 3) }
        val opened = read.filter { it.passages.isNotEmpty() }
        stepDetail("${opened.size.takeIf { it > 0 } ?: read.size} · ${opened.ifEmpty { read }.map { it.domain }.distinct().take(6).joinToString()}")
        val first = sources.size + 1
        sources = sources + read
        val shownSources = sources.map {
            buildJsonObject {
                put("title", it.title)
                put("url", it.url)
                put("domain", it.domain)
            }
        }
        edit { it.copy(sources = shownSources) }
        // A small model is lost in ten sources: the first ones hold the answer.
        val given = if (model.isSmall) read.take(SMALL_SOURCES) else read
        note("Web results for \"${queries.joinToString("\", \"")}\"", WebSearch.format(given, room, first, numbered = !model.isSmall) + "\n\n" + CorePrompt.webRules(model.isSmall))
        return true
    }

    /** Characters for the results of one search. Files and other data already have their part. */
    private fun webRoom(): Int {
        val free = dataBudget() - context.length
        val part = if (cloud == null) free * 2 / 3 else free / 2
        return part.coerceIn(1000, if (model.isSmall) 2600 else if (cloud == null) 14_000 else 24_000)
    }

    /** Three short queries written by the model (Ultra mode). */
    private suspend fun planQueries(q: String): List<String> {
        val text = ask(
            "You only write web search queries.",
            "Write 3 different short web search queries (max 8 words each) that together best answer this request. " +
                "One per line, no numbering, no quotes, no comments.\nRequest: $q",
            GenerationOptions(temperature = 0.2f, maxTokens = 90, side = true),
        )
        return text.lines().map { it.replace(listMark, "").replace("\"", "").trim() }.filter { it.length in 3..90 }.take(3)
    }

    private suspend fun ask(system: String, text: String, options: GenerationOptions): String {
        val messages = listOf(ChatMessage(role = ChatRole.SYSTEM, text = system), ChatMessage(role = ChatRole.USER, text = text))
        return collect(messages, options)
    }

    private suspend fun collect(messages: List<ChatMessage>, options: GenerationOptions): String {
        val out = StringBuilder()
        engine.generate(messages, options).collect { out.append(it) }
        count(engine.usage)
        return withoutThoughts(out.toString()).trim()
    }

    // ---- Tokens

    /** Tokens counted by the service for every request made for this answer: the search words and the analysis too. */
    private var spent = TokenUsage()
    private var requests = 0

    private fun count(usage: TokenUsage?) {
        if (usage == null) return
        requests++
        spent = TokenUsage(spent.input + usage.input, spent.output + usage.output, spent.reasoning + usage.reasoning)
    }

    // ---- Reasoning

    /** A first private pass that analyses the request and the data. */
    private suspend fun reason() {
        val mode = Prefs.reasoningMode.value
        if (request.spoken) return // nobody waits that long in a conversation
        if (!(unlimited || mode == "on" || (mode == "auto" && tuned.effort >= Effort.MAX))) return
        step("step_reason")
        val task = "$question\n\n[Task] Do NOT answer yet. Think step by step: 1) what exactly is asked and every constraint, " +
            "2) the key facts you can rely on (only from the provided data), 3) contradictions or missing information, " +
            "4) the structure of the best answer. Be concise (max 200 words)."
        val max = if (unlimited) 1500 else minOf(answerTokens, if (ultra) 700 else 350)
        val messages = history.map { if (it.id == userMessage.id) it.copy(text = task) else it }
        val analysis = collect(prompt(systemPrompt(false), messages, max), GenerationOptions(temperature = 0.3f, maxTokens = max))
        stepDetail(analysis)
        if (analysis.isEmpty()) return
        setContext(
            history.first { it.id == userMessage.id }.context +
                "\n--- Your private analysis (verify it, then write the final answer: complete, precise, well structured) ---\n$analysis\n",
        )
    }

    // ---- The answer

    private fun options(): GenerationOptions = GenerationOptions(
        // Facts are copied from the pages: a small model that is free to invent changes the figures.
        temperature = tuned.temperature.toFloat().let { if (model.isSmall && sources.isNotEmpty()) minOf(it, 0.2f) else it },
        maxTokens = when {
            unlimited -> maxOf(answerTokens, (contextTokens - 800).coerceIn(1024, 32_768).coerceAtMost(contextTokens / 2))
            Prefs.answerLength.value == "short" -> minOf(answerTokens, 400)
            Prefs.answerLength.value == "medium" -> minOf(answerTokens, 900)
            else -> answerTokens
        },
        sampling = tuned.sampling,
    )

    private fun shown(): String {
        val written = Citations.link(MemoryTags.hide(withoutThoughts(raw.toString())), sources.map { it.url to it.domain })
        val text = when {
            base == null -> written
            written.isBlank() -> request.continued?.text.orEmpty()
            else -> Continuation.join(base, written)
        }
        return if (wantsFile) text else FileOutput.strip(text)
    }

    private suspend fun stream(scope: CoroutineScope, webUsed: Boolean) {
        val started = nowMillis()
        var firstMs = -1L
        var pieces = 0
        var sent = 0
        var usage: TokenUsage? = null
        var options = options()
        // The model may decide by itself to search the web ("[[search: ...]]"), once. After a first search only a model
        // big enough to judge the results may ask for another one.
        // A tiny one never knows the tag: the app decides for it, before.
        val canSearch = (Prefs.webAuto.value || Prefs.webSearch.value) && webAllowed && project?.web != false && !hasCard && question.isNotBlank() &&
            !model.isSmall && base == null && (!webUsed || sources.isNotEmpty())
        var searched = false
        while (true) {
            val searchNow = !searched && !retrying && canSearch
            options = options()
            val messages = prompt(systemPrompt(searchNow), if (retrying) again() else turns(), options.maxTokens, turnNote())
            val dumped = dump(messages)
            sent = dumped.length
            if (Prefs.devMode.value) edit { it.copy(prompt = dumped) }
            var asked = false
            var looping = false
            var passPieces = 0
            var lastPush = 0L
            var pushCost = 0L
            engine.generate(messages, options).takeWhile { !asked && !looping }.collect { piece ->
                passPieces++
                pieces++
                if (firstMs < 0) firstMs = nowMillis() - started
                raw.append(piece)
                // Not in the thoughts: a tag there is only an idea.
                if (']' in piece) runTags(scope)
                // The rest is not needed: the tag is the whole answer.
                if (searchNow && ']' in piece && SelfSearch.hasTag(withoutThoughts(raw.toString()))) asked = true
                if (passPieces % LOOP_CHECK == 0) {
                    Repetition.cut(raw)?.let {
                        raw.setLength(it)
                        looping = true
                    }
                }
                val now = nowMillis()
                if (!asked && (Prefs.streamResponses.value || request.spoken) && now - lastPush > maxOf(50, pushCost * 5)) {
                    lastPush = now
                    val text = shown()
                    edit { it.copy(text = text) }
                    // A long answer takes longer to prepare: it is shown less often instead of slowing the model down.
                    pushCost = nowMillis() - now
                }
            }
            // A request stopped on purpose never reaches the line that counts its tokens.
            usage = engine.usage
            count(usage)
            if (!asked) {
                if (isWeak()) {
                    retrying = true
                    raw.clear()
                    edit { it.copy(text = "") }
                    continue
                }
                // One streamed piece of the local engine is about one token.
                val cut = !looping && (engine.cut ?: (passPieces >= options.maxTokens * 97 / 100))
                edit { it.copy(cut = cut) }
                break
            }
            searched = true
            val queries = SelfSearch.queries(withoutThoughts(raw.toString()))
            raw.clear()
            edit { it.copy(text = "") }
            if (queries.isNotEmpty()) {
                if (!allowed("web", webQuestion(queries))) {
                    noteWebRefused()
                } else if (!search(queries)) {
                    noteNothingFound()
                }
            }
            publishContext()
            step("step_write")
        }
        val stats = stats(pieces, firstMs, nowMillis() - started, sent, usage, options)
        edit { it.copy(stats = stats) }
        runTags(scope)
    }

    /** The conversation without the answer that keeps coming back. A text to write needs only its question. */
    private fun again(): List<ChatMessage> {
        if (WeakAnswer.asksText(question)) return turns().takeLast(1)
        val repeated = history.lastOrNull { it.role == ChatRole.ASSISTANT }?.text
        return turns().filterNot { it.role == ChatRole.ASSISTANT && it.text == repeated }
    }

    /** Only once, and never for a voice: it is already heard. */
    private fun isWeak(): Boolean = model.isGuided && !retrying && base == null && !request.spoken && request.style.isEmpty() &&
        WeakAnswer.isWeak(question, shown(), before)

    /** Cards asked by the model: calculator at once, pictures with an animation until they are ready. */
    private fun runTags(scope: CoroutineScope) {
        val text = withoutThoughts(raw.toString())
        if ("[[calc" in text) {
            val known = answer()?.cards.orEmpty().filter { it.cardType == "calc" }.map { it["expr"].text() }
            val new = Calculator.tags(text).filter { it["expr"].text() !in known }.distinctBy { it["expr"].text() }
            if (new.isNotEmpty()) edit { it.copy(cards = it.cards + new) }
        }
        if ("[[image:" in text) {
            val known = answer()?.cards.orEmpty().filter { it.cardType == PhotoCards.TYPE }.map { it["query"].text() }
            for (said in PhotoCards.queries(text)) {
                val query = if (WebWords.fold(said) in POINTING) MediaRequests.subjectOf(before) ?: continue else said
                if (query in known || known.size >= PhotoCards.MAX_PER_ANSWER) continue
                val id = PhotoCards.add(chatId, answerId, query)
                scope.launch {
                    if (allowed("photo", tr("net_what_photo") + "\n• " + query)) PhotoCards.fill(chatId, answerId, id, query)
                    else PhotoCards.fail(chatId, answerId, id)
                }
            }
        }
        if (painter != null && "[[imagine" in text) {
            val known = answer()?.cards.orEmpty().filter { it.cardType == Pictures.TYPE }.map { it["prompt"].text() }
            for (p in Pictures.prompts(text).filter { it !in known }.take(Pictures.MAX_PER_ANSWER - known.size)) {
                edit { it.copy(cards = it.cards + Pictures.loadingCard(p)) }
                scope.launch { Pictures.paint(chatId, answerId, p, painter) }
            }
        }
    }

    /** Final text and memories, also after a stop or an error. */
    private fun finish() {
        var text = changeFiles(shown().let { if (wantsFile) FileOutput.adopt(it, question, whole = model.isSmall && answer()?.stopped != true) else if (CorePrompt.asksHighlight(question)) CorePrompt.highlighted(it) else it })
        nearMiss?.takeIf { SettingsCommands.claimsChange(text) }?.let {
            val (honest, card) = SettingsCommands.notDone(it)
            text = honest
            edit { m -> m.copy(cards = m.cards + card) }
        }
        val harvested = if (Prefs.memoryEnabled.value) {
            val answered = withoutThoughts(raw.toString())
            val id = project?.id
            if (id == null) MemoryTags.harvest(answered, question, request.files.isNotEmpty())
            else MemoryTags.harvest(answered, question, request.files.isNotEmpty()) { ProjectStore.addFact(id, it) }
        } else {
            emptyList()
        }
        edit { it.copy(text = text, memories = request.memories + harvested) }
    }

    // ---- Changes to an existing file

    /** Each ```edit:name block becomes the changed file. */
    private fun changeFiles(text: String): String {
        var out = text
        for (edit in FileOutput.edits(text).asReversed()) out = out.replaceRange(edit.range, changed(edit))
        return out
    }

    /** A version of a document: who holds it, its text and its own file when there is one. */
    private class Version(val name: String, val text: String, val path: String?)

    private fun versions(): Sequence<Version> = sequence {
        request.files.filterNot { it.isImage }.forEach { yield(Version(it.name, it.text, it.path)) }
        for (m in done.asReversed()) {
            if (m.id == answerId) continue
            if (m.role == ChatRole.ASSISTANT) {
                FileOutput.extract(m.text).asReversed().forEach { yield(Version(it.name, it.content, DocStore.find(m, it.name))) }
            } else {
                val texts = FileContext.read(m.context)
                m.files.forEach { name ->
                    yield(Version(name, texts.firstOrNull { it.name == name }?.text.orEmpty(), DocStore.find(m, name)))
                }
            }
        }
    }

    private fun changed(edit: EditBlock): String {
        fun extension(name: String) = name.substringAfterLast('.', "").lowercase()
        // The model sometimes renames the file: then the newest one of the same kind.
        val target = versions().firstOrNull { it.name.equals(edit.name, ignoreCase = true) }
            ?: versions().firstOrNull { extension(it.name) == extension(edit.name) }
        val hunks = DocEdit.hunks(edit.body)
        if (target == null || hunks.isEmpty()) return "_${tr("file_edit_failed")}_"
        val ext = extension(target.name)
        // Inside the file itself, so that its layout and pictures stay.
        val bytes = target.path?.takeIf { ext in DocEdit.patched }?.let(DocStore::bytes)
        val patched = bytes?.let { DocEdit.patch(ext, it, hunks) }
        val content = if (patched != null) {
            Attachments.read(target.name, patched)
        } else {
            val (changed, count) = DocEdit.apply(target.text.ifEmpty { bytes?.let { Attachments.read(target.name, it) }.orEmpty() }, hunks)
            changed.takeIf { count > 0 }
        } ?: return "_${tr("file_edit_failed")}_"
        if (patched != null) answer()?.let { DocStore.put(it, target.name, patched) }
        return "```file:${target.name}\n${content.trimEnd()}\n```"
    }

    // ---- Developer mode

    /** Shown by "advanced information". A count the service did not give is estimated, and marked as such. */
    private fun stats(pieces: Int, firstMs: Long, totalMs: Long, sent: Int, usage: TokenUsage?, options: GenerationOptions): JsonObject = buildJsonObject {
        put("pieces", pieces)
        put("ms", totalMs)
        if (pieces == 0) return@buildJsonObject
        val exact = usage != null && usage.output > 0
        // One streamed piece of the local engine is about one token. A cloud service sends several at once.
        val tokens = if (exact) usage.output else if (cloud != null) (raw.length / 3.5).toInt() else pieces
        val reasoning = usage?.reasoning ?: 0
        // The hidden reasoning is mostly over before the first word: it does not count in the speed.
        val written = (tokens - reasoning).coerceAtLeast(0)
        val writing = (totalMs - firstMs).coerceAtLeast(1)
        put("tps", if (pieces > 1 && written > 1) (written - 1) * 1000.0 / writing else 0.0)
        put("tokens", tokens)
        put("exact", exact)
        put("promptTok", if (usage != null && usage.input > 0) usage.input else (sent / 3.5).toInt())
        put("promptExact", usage != null && usage.input > 0)
        if (reasoning > 0) put("reasoningTok", reasoning)
        if (requests > 1) {
            put("requests", requests)
            put("spentIn", spent.input)
            put("spentOut", spent.output)
        }
        put("firstMs", firstMs)
        put("totalMs", totalMs)
        put("model", if (cloud != null) "${cloud.provider.shortName}: ${cloud.info.id}" else (model as AnswerModel.Local).model.fileName)
        put("cloud", cloud != null)
        put("ctx", contextTokens)
        put("maxTok", options.maxTokens)
        put("temperature", (options.temperature * 100).roundToInt() / 100.0)
        if (cloud == null) {
            put("topP", (options.sampling.topP * 100).roundToInt() / 100.0)
            put("topK", options.sampling.topK)
        }
    }

    /** Everything sent to the model. */
    private fun dump(messages: List<ChatMessage>): String = messages.joinToString("\n\n") { m ->
        buildString {
            append("### ").append(m.role.name).append('\n')
            if (m.context.isNotEmpty()) append(m.context).append('\n')
            append(m.text)
            if (m.images.isNotEmpty()) append("\n[${m.images.size} image(s)]")
        }
    }

    private companion object {
        /** Tokens left for the prompt under which the short instructions are used. */
        const val COMPACT_BELOW = 2560
        const val SMALL_SOURCES = 4
        /** Characters of project passages given to a tiny model, and to a medium one. */
        const val SMALL_PROJECT = 2200
        const val GUIDED_PROJECT = 9000
        const val LOOP_CHECK = 16
        val MEDIA = setOf(Pictures.TYPE, PhotoCards.TYPE, AudioCards.TYPE)
        /** Words a model writes in a photo tag instead of the name. */
        val POINTING = setOf("lui", "elle", "eux", "ca", "him", "her", "them", "it")
        val listMark = Regex("^[\\s\\-*\\d.)]+")
    }
}

/**
 * How many of the oldest messages do not fit in [room] ([sizes] in tokens, oldest first). They go by blocks of a third of
 * the room: dropping one more at each turn would change the start of the prompt every time, and the engine would have to
 * read all of it again.
 */
internal fun messagesToDrop(sizes: List<Int>, room: Int): Int {
    val excess = sizes.sum() - room
    if (excess <= 0) return 0
    val block = (room / 3).coerceAtLeast(1)
    val goal = (excess + block - 1) / block * block
    var gone = 0
    return sizes.indexOfFirst { size ->
        gone += size
        gone >= goal
    }.let { if (it < 0) sizes.size else it + 1 }
}

/** Engine for [model]: a cloud engine is made for each answer, the local one is shared. */
internal fun engineFor(model: AnswerModel, local: InferenceEngine): InferenceEngine = when (model) {
    is AnswerModel.Cloud -> CloudEngine(model.model)
    is AnswerModel.Local -> local
}
