package com.picochat.app.domain

import com.picochat.app.data.cloud.CLOUD_PREFIX
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.engine.GenerationOptions
import com.picochat.app.engine.InferenceEngine
import com.picochat.app.engine.createEngine
import com.picochat.app.l10n.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Sends a message and streams the answer into the conversation. One answer at a time. */
object ChatService {
    private val localEngine: InferenceEngine by lazy { createEngine() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var titleJob: Job? = null
    private var idleJob: Job? = null

    private val _generatingChatId = MutableStateFlow<String?>(null)
    /** Id of the conversation being answered, or null. */
    val generatingChatId: StateFlow<String?> = _generatingChatId
    private val _loadingModel = MutableStateFlow(false)
    /** The model file is being read into memory. */
    val loadingModel: StateFlow<Boolean> = _loadingModel
    private val _searching = MutableStateFlow(false)
    /** Something is being looked up on the internet. */
    val searching: StateFlow<Boolean> = _searching

    // ---- Which model answers

    /**
     * [id]: a local or cloud model for one question, "" or an unknown id = the choice made in the app.
     * Null when nothing can answer.
     */
    private fun modelFor(id: String): AnswerModel? {
        if (id.isNotEmpty()) {
            if (id.startsWith(CLOUD_PREFIX) && Prefs.cloudEnabled.value) CloudStore.byId(id)?.let { return AnswerModel.Cloud(it) }
            if (!localEngine.isPlaceholder) ModelManager.byId(id)?.let { return AnswerModel.Local(it) }
        }
        CloudStore.active()?.let { return AnswerModel.Cloud(it) }
        return if (localEngine.isPlaceholder) null else ModelManager.activeModel()?.let(AnswerModel::Local)
    }

    /** False when no model is installed and no cloud model is chosen. */
    fun canChat(model: String = ""): Boolean = modelFor(model) != null

    /** True when [model] reads images. */
    fun canSee(model: String = ""): Boolean = when (val m = modelFor(model)) {
        is AnswerModel.Cloud -> m.model.info.vision
        is AnswerModel.Local -> ModelManager.projectorFor(m.model) != null
        null -> false
    }

    /** Name of the engine in use, for the About page. */
    fun engineName(): String = CloudStore.active()?.provider?.label ?: localEngine.name

    /** True when nothing can answer yet. */
    fun isDemo(): Boolean = !canChat()

    // ---- Actions

    /**
     * Adds the message and starts the answer. Does nothing when another answer is being written or when no model
     * can answer (see [canChat]). [model]: see [canChat]. [web]: search the internet first, null = decided from the
     * message and the settings.
     */
    fun send(
        chatId: String,
        text: String,
        files: List<Attachment> = emptyList(),
        model: String = "",
        web: Boolean? = null,
    ) {
        val clean = text.trim()
        val conv = ChatStore.get(chatId) ?: return
        val with = modelFor(model) ?: return
        if (clean.isEmpty() || !_generatingChatId.compareAndSet(null, chatId)) return
        ChatHooks.stopSpeaking()
        idleJob?.cancel()

        val first = conv.messages.isEmpty()
        val user = ChatMessage(
            role = ChatRole.USER,
            text = clean,
            files = files.map { it.name },
            images = files.mapNotNull { it.imagePath },
        )
        ChatStore.update(chatId) { c ->
            c.copy(
                messages = c.messages + user,
                modelId = with.id,
                title = if (c.title.isBlank() && Prefs.autoTitle.value) titleFrom(clean) else c.title,
            )
        }
        val request = AnswerRequest(
            query = clean,
            files = files,
            web = web ?: wantsWeb(clean, conv.messages, with),
            command = AutoCommands.apply(clean),
            memories = if (Prefs.memoryEnabled.value) memoryCommands(clean) else emptyList(),
        )
        start(chatId, with, request, title = first && Prefs.autoTitle.value)
    }

    private fun wantsWeb(text: String, previous: List<ChatMessage>, model: AnswerModel): Boolean {
        val always = Prefs.webSearch.value
        return (always || Prefs.webAuto.value) && WebIntent.needsWeb(text, previous, small = model.isSmall, always = always)
    }

    /** "Remember that..." and "forget that..." are done by the app: small models are unreliable. */
    private fun memoryCommands(text: String): List<String> = buildList {
        MemoryTags.rememberIntent(text)?.let { if (MemoryStore.add(it)) add("+ $it") }
        MemoryTags.forgetIntent(text)?.let { q -> MemoryStore.forget(q).forEach { add("− $it") } }
    }

    /** Deletes the last answer and writes a new one. */
    fun regenerate(chat: Conversation, model: String = "") {
        val with = modelFor(model) ?: return
        val messages = ChatStore.get(chat.id)?.messages ?: return
        val lastUser = messages.indexOfLast { it.role == ChatRole.USER }
        if (lastUser < 0 || !_generatingChatId.compareAndSet(null, chat.id)) return
        ChatHooks.stopSpeaking()
        val sources = messages.lastOrNull()?.sources.orEmpty()
        ChatStore.update(chat.id) { it.copy(messages = it.messages.take(lastUser + 1), modelId = with.id) }
        start(chat.id, with, AnswerRequest(sources = sources), title = false)
    }

    /** Stops the answer, whatever it is doing. The text already written stays. */
    fun stop() {
        job?.cancel()
    }

    /** Stops the answer and frees the memory used by the local model. */
    suspend fun release() {
        job?.cancelAndJoin()
        titleJob?.cancelAndJoin()
        localEngine.unload()
    }

    /** A model takes gigabytes: they go back to the other apps when nobody has asked anything for a while. */
    private fun unloadWhenIdle() {
        idleJob?.cancel()
        val minutes = Prefs.engineIdleMinutes.value
        if (minutes <= 0) return
        idleJob = scope.launch {
            delay(minutes * 60_000L)
            freeMemory()
        }
    }

    /** Frees the memory of the local model, unless it is answering. It is loaded again at the next question. */
    fun freeMemory() {
        if (_generatingChatId.value != null || titleJob?.isActive == true) return
        scope.launch { if (localEngine.loadedModelId != null && _generatingChatId.value == null) localEngine.unload() }
    }

    /** The button on a picture that failed: tries again. */
    fun retryImage(chatId: String, messageId: String, card: JsonObject) {
        scope.launch { Pictures.retry(chatId, messageId, card) }
    }

    // ---- Work

    private fun start(chatId: String, model: AnswerModel, request: AnswerRequest, title: Boolean) {
        val history = ChatStore.get(chatId)?.messages.orEmpty()
        val answer = ChatMessage(role = ChatRole.ASSISTANT, sources = request.sources)
        ChatStore.addMessages(chatId, answer)
        val engine = engineFor(model, localEngine)
        val previousTitle = titleJob
        val work = scope.launch {
            previousTitle?.cancelAndJoin()
            AnswerPipeline(
                chatId, answer.id, history, model, engine, request,
                onSearching = { _searching.value = it },
                onLoading = { _loadingModel.value = it },
            ).run()
        }
        job = work
        // Also runs when the answer was stopped before it started.
        work.invokeOnCompletion { error ->
            _generatingChatId.value = null
            if (error == null && title) titleJob = scope.launch { writeTitle(chatId, engine) }
            unloadWhenIdle()
        }
    }

    // ---- Titles

    /** First line of the message, cut to a readable length. */
    private fun titleFrom(text: String): String {
        val line = text.lineSequence().first().trim()
        return if (line.length <= 44) line else line.take(44).trimEnd() + "…"
    }

    /** After the first answer, the model writes a short title. The first words of the question stay if this fails. */
    private suspend fun writeTitle(chatId: String, engine: InferenceEngine) {
        val chat = ChatStore.get(chatId)?.takeIf { it.autoTitle } ?: return
        val question = chat.messages.firstOrNull { it.role == ChatRole.USER }?.text.orEmpty()
        val answer = chat.messages.lastOrNull { it.role == ChatRole.ASSISTANT && !it.failed }?.text.orEmpty()
        if (question.isBlank() || answer.isBlank() || engine.loadedModelId == null) return
        val ask = listOf(
            ChatMessage(role = ChatRole.SYSTEM, text = "You only write short conversation titles."),
            ChatMessage(
                role = ChatRole.USER,
                text = "Write a very short title (2 to 5 words, in ${Strings.englishName()}, no quotes, no emoji, no final punctuation) " +
                    "for this conversation. Answer with the title only.\nUser: ${question.take(300)}\nAssistant: ${answer.take(300)}",
            ),
        )
        try {
            val out = StringBuilder()
            engine.generate(ask, GenerationOptions(temperature = 0.3f, maxTokens = 60, side = true)).takeWhile { out.length <= 160 }.collect { out.append(it) }
            cleanTitle(out.toString())?.let { ChatStore.setAutoTitle(chatId, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // the first words of the question stay
        }
    }

    private val titlePrefix = Regex("^(title|titre|título|titel)\\s*:\\s*", RegexOption.IGNORE_CASE)

    internal fun cleanTitle(raw: String): String? = withoutThoughts(raw).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        ?.replace(titlePrefix, "")
        ?.filterNot { it in "\"“”«»*#`" }
        ?.trim { it.isWhitespace() || it in ".!?…:;," }
        ?.takeIf { it.length in 3..60 }
}
