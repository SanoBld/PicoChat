package com.picochat.app.domain

import com.picochat.app.data.cloud.CLOUD_PREFIX
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.engine.GenerationOptions
import com.picochat.app.engine.InferenceEngine
import com.picochat.app.engine.createEngine
import com.picochat.app.l10n.Strings
import com.picochat.app.util.newId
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
    private var prepareJob: Job? = null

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
     * message and the settings. [spoken]: said in a voice conversation, the answer will be read out loud.
     */
    fun send(
        chatId: String,
        text: String,
        files: List<Attachment> = emptyList(),
        model: String = "",
        web: Boolean? = null,
        spoken: Boolean = false,
    ) {
        val clean = text.trim()
        val conv = ChatStore.get(chatId) ?: return
        val with = modelFor(model) ?: return
        if (clean.isEmpty() || !_generatingChatId.compareAndSet(null, chatId)) return
        ChatHooks.stopSpeaking()

        val first = conv.messages.isEmpty()
        val user = ChatMessage(
            role = ChatRole.USER,
            text = clean,
            files = files.map { it.name },
            images = files.mapNotNull { it.imagePath },
        )
        files.forEach { f -> (f.path ?: f.imagePath)?.let(DocStore::bytes)?.let { DocStore.put(user, f.name, it) } }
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
            web = web ?: wantsWeb(clean, conv.messages, with, conv.projectId),
            command = AutoCommands.apply(clean),
            settings = if (files.isEmpty()) SettingsCommands.run(clean, conv.messages) else null,
            memories = if (Prefs.memoryEnabled.value) memoryCommands(clean, with, conv.projectId) else emptyList(),
            spoken = spoken,
        )
        start(chatId, with, request, title = first && Prefs.autoTitle.value)
    }

    private fun wantsWeb(text: String, previous: List<ChatMessage>, model: AnswerModel, projectId: String): Boolean {
        // A project can keep the internet out, and its documents come before the web.
        val project = ProjectStore.get(projectId)
        if (project != null && (!project.web || ProjectKnowledge.answers(project, text))) return false
        val always = Prefs.webSearch.value
        return (always || Prefs.webAuto.value) && WebIntent.needsWeb(text, previous, small = model.isGuided, always = always, tiny = model.isSmall)
    }

    /** "Remember that..." and "forget that..." are done by the app: small models are unreliable. */
    private fun memoryCommands(text: String, model: AnswerModel, projectId: String): List<String> = buildList {
        val inProject = ProjectStore.get(projectId) != null
        val asked = MemoryTags.rememberIntent(text)
        val facts = if (asked != null) listOf(asked) else if (model.isGuided) MemoryTags.personalFacts(text) else emptyList()
        facts.forEach { if (if (inProject) ProjectStore.addFact(projectId, it) else MemoryStore.add(it)) add("+ $it") }
        MemoryTags.forgetIntent(text)?.let { q -> (ProjectStore.forgetFacts(projectId, q) + MemoryStore.forget(q)).forEach { add("− $it") } }
    }

    /**
     * Writes a new answer to the last question. The old one stays in its versions. [style] says what to change ("much shorter").
     * [web]: search the internet first, null = as the first time.
     */
    fun regenerate(chat: Conversation, model: String = "", style: String = "", web: Boolean? = null) {
        val with = modelFor(model) ?: return
        val messages = ChatStore.get(chat.id)?.messages ?: return
        val at = messages.indexOfLast { it.role == ChatRole.USER }
        if (at < 0 || !_generatingChatId.compareAndSet(null, chat.id)) return
        ChatHooks.stopSpeaking()
        val user = messages[at]
        val old = messages.drop(at + 1).lastOrNull()
        // An error or a stop before the writing: the data was never gathered, everything starts again.
        val unfinished = old == null || ((old.failed || old.stopped) && old.text.isBlank() && old.sources.isEmpty() && old.cards.isEmpty())
        val request = if (unfinished || web == true) {
            AnswerRequest(
                query = user.text,
                files = attachmentsOf(user),
                web = web ?: wantsWeb(user.text, messages.take(at), with, chat.projectId),
                settings = if (user.files.isEmpty()) SettingsCommands.run(user.text, messages.take(at), old) else null,
                versions = AnswerVersions.before(old),
            )
        } else {
            AnswerRequest(sources = old?.sources.orEmpty(), style = style, previous = old?.text.orEmpty(), versions = AnswerVersions.before(old))
        }
        ChatStore.update(chat.id) { it.copy(messages = it.messages.take(at + 1), modelId = with.id) }
        start(chat.id, with, request, title = false)
    }

    /** The files of a question already sent. The pictures are only known until the app closes. */
    private fun attachmentsOf(m: ChatMessage): List<Attachment> =
        FileContext.read(m.context).map { it.copy(path = DocStore.find(m, it.name)) } + m.images.map { Attachment(it.substringAfterLast('/'), "", it) }

    /** Replaces a question, with its files, and answers it. What came after it is removed. */
    fun edit(chatId: String, messageId: String, text: String) {
        val messages = ChatStore.get(chatId)?.messages ?: return
        val at = messages.indexOfFirst { it.id == messageId && it.role == ChatRole.USER }
        if (at < 0 || text.isBlank() || _generatingChatId.value != null || !canChat()) return
        val files = attachmentsOf(messages[at])
        ChatStore.update(chatId) { it.copy(messages = it.messages.take(at)) }
        send(chatId, text, files)
    }

    /** Goes on with the last answer, stopped or too long. */
    fun continueAnswer(chatId: String) {
        val messages = ChatStore.get(chatId)?.messages ?: return
        val old = messages.lastOrNull()?.takeIf { it.role == ChatRole.ASSISTANT && it.text.isNotBlank() } ?: return
        val with = modelFor("") ?: return
        if (messages.none { it.role == ChatRole.USER } || !_generatingChatId.compareAndSet(null, chatId)) return
        ChatHooks.stopSpeaking()
        ChatStore.updateMessage(chatId, old.id) { it.copy(stopped = false, cut = false, failed = false, error = "", errorKind = "", followUps = emptyList()) }
        launchAnswer(chatId, old.id, messages.dropLast(1), with, AnswerRequest(memories = old.memories, continued = old), title = false)
    }

    /** Shows another version of an answer. */
    fun showVersion(chatId: String, messageId: String, index: Int) {
        if (_generatingChatId.value == chatId) return
        ChatStore.updateMessage(chatId, messageId) { AnswerVersions.show(it, index) }
    }

    /** Removes an answer, or a question with its answer. */
    fun delete(chatId: String, messageId: String) {
        if (_generatingChatId.value == chatId) return
        ChatStore.update(chatId) { c ->
            val at = c.messages.indexOfFirst { it.id == messageId }
            if (at < 0) return@update c
            val next = if (c.messages[at].role != ChatRole.USER) at + 1 else {
                (at + 1..c.messages.lastIndex).firstOrNull { c.messages[it].role == ChatRole.USER } ?: c.messages.size
            }
            c.copy(messages = c.messages.take(at) + c.messages.drop(next))
        }
    }

    /** A new chat that starts with the messages up to [messageId]. Returns its id. */
    fun branch(chatId: String, messageId: String): String? {
        val from = ChatStore.get(chatId) ?: return null
        val at = from.messages.indexOfFirst { it.id == messageId }
        if (at < 0) return null
        val copy = Conversation(
            title = from.title, autoTitle = false, modelId = from.modelId, instructions = from.instructions, projectId = from.projectId,
            messages = from.messages.take(at + 1).map { it.copy(id = newId()) },
        )
        ChatStore.importChat(copy)
        return copy.id
    }

    /** Stops the answer, whatever it is doing. The text already written stays. */
    fun stop() {
        job?.cancel()
    }

    /** Stops the answer and frees the memory used by the local model. */
    suspend fun release() {
        prepareJob?.cancelAndJoin()
        job?.cancelAndJoin()
        titleJob?.cancelAndJoin()
        localEngine.unload()
    }

    /** Loads the local model before the question is asked, so that the answer starts sooner. Nothing for a cloud model. */
    fun prepare(model: String = "") {
        val local = (modelFor(model) as? AnswerModel.Local)?.model ?: return
        if (_generatingChatId.value != null || prepareJob?.isActive == true || localEngine.loadedModelId == local.id) return
        idleJob?.cancel()
        prepareJob = scope.launch {
            try {
                localEngine.load(local, Tuning.of(AnswerModel.Local(local)).contextTokens, ModelManager.projectorFor(local))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the answer itself will show the error
            }
            if (_generatingChatId.value == null) unloadWhenIdle()
        }
    }

    /** A model takes gigabytes: they go back to the other apps when nobody has asked anything for a while. */
    private fun unloadWhenIdle() {
        idleJob?.cancel()
        val minutes = Tuning.idleMinutes()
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
        scope.launch {
            when (card.cardType) {
                PhotoCards.TYPE -> PhotoCards.retry(chatId, messageId, card)
                AudioCards.TYPE -> AudioCards.retry(chatId, messageId, card)
                else -> Pictures.retry(chatId, messageId, card)
            }
        }
    }

    /** A sound file of an answer, from its menu. */
    fun makeAudio(chatId: String, messageId: String) {
        val text = ChatStore.get(chatId)?.messages?.firstOrNull { it.id == messageId }?.text?.takeIf { it.isNotBlank() } ?: return
        scope.launch { AudioCards.fill(chatId, messageId, AudioCards.add(chatId, messageId, Citations.remove(withoutThoughts(text)))) }
    }

    // ---- Work

    private fun start(chatId: String, model: AnswerModel, request: AnswerRequest, title: Boolean) {
        val history = ChatStore.get(chatId)?.messages.orEmpty()
        val answer = ChatMessage(role = ChatRole.ASSISTANT, sources = request.sources)
        ChatStore.addMessages(chatId, answer)
        launchAnswer(chatId, answer.id, history, model, request, title)
    }

    private fun launchAnswer(chatId: String, answerId: String, history: List<ChatMessage>, model: AnswerModel, request: AnswerRequest, title: Boolean) {
        idleJob?.cancel()
        val engine = engineFor(model, localEngine)
        val previousTitle = titleJob
        val work = scope.launch {
            previousTitle?.cancelAndJoin()
            AnswerPipeline(
                chatId, answerId, history, model, engine, request,
                onSearching = { _searching.value = it },
                onLoading = { _loadingModel.value = it },
            ).run()
        }
        job = work
        // Also runs when the answer was stopped before it started.
        work.invokeOnCompletion { error ->
            _generatingChatId.value = null
            val followUps = error == null && !request.spoken && Tuning.of(model).followUps
            if (error == null && (title || followUps)) {
                titleJob = scope.launch {
                    if (title) writeTitle(chatId, engine)
                    if (followUps) writeFollowUps(chatId, answerId, engine)
                }
            }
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

    // ---- What to ask next

    /** Three questions the person could ask next, when the setting is on. */
    private suspend fun writeFollowUps(chatId: String, answerId: String, engine: InferenceEngine) {
        val messages = ChatStore.get(chatId)?.messages.orEmpty()
        val answer = messages.lastOrNull()?.takeIf { it.id == answerId && !it.failed && !it.stopped && it.text.length > 40 } ?: return
        val question = messages.lastOrNull { it.role == ChatRole.USER }?.text.orEmpty()
        if (engine.loadedModelId == null) return
        val language = TextLanguage.of(question) ?: Strings.englishName()
        val ask = listOf(
            ChatMessage(role = ChatRole.SYSTEM, text = "You suggest the next questions of a conversation."),
            ChatMessage(
                role = ChatRole.USER,
                text = "User: ${question.take(400)}\nAssistant: ${withoutThoughts(answer.text).take(900)}\n\n" +
                    "Write 3 short questions (max 10 words each) that the user could ask next, from the user's point of view, in $language. " +
                    "One per line, without numbers or comments.",
            ),
        )
        try {
            val out = StringBuilder()
            engine.generate(ask, GenerationOptions(temperature = 0.5f, maxTokens = 90, side = true)).takeWhile { out.length <= 400 }.collect { out.append(it) }
            val questions = cleanQuestions(out.toString())
            // Not saved: they only make sense right after the answer.
            if (questions.isNotEmpty()) ChatStore.updateMessage(chatId, answerId) { it.copy(followUps = questions) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // no suggestion this time
        }
    }

    private val listMark = Regex("^[\\s\\-*•\\d.)]+")

    internal fun cleanQuestions(raw: String): List<String> = withoutThoughts(raw).lines()
        .map { it.replace(listMark, "").trim().trim('"', '«', '»', '*', ' ') }
        .filter { it.length in 6..90 && it.endsWith('?') }.distinct().take(3)

    private val titlePrefix = Regex("^(title|titre|título|titel)\\s*:\\s*", RegexOption.IGNORE_CASE)

    internal fun cleanTitle(raw: String): String? = withoutThoughts(raw).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        ?.replace(titlePrefix, "")
        ?.filterNot { it in "\"“”«»*#`" }
        ?.trim { it.isWhitespace() || it in ".!?…:;," }
        // "Salut ! Oui, comment puis-je t'aider": a small model answered instead of giving a title.
        ?.takeIf { it.length in 3..60 && it.none { c -> c in "!?" } && it.split(' ').size <= 8 }
}
