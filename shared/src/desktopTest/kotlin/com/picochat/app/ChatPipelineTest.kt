package com.picochat.app

import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.FileConvert
import com.picochat.app.domain.Attachments
import com.picochat.app.data.cloud.CloudAccount
import com.picochat.app.data.cloud.CloudModelInfo
import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.domain.Attachment
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.NetGate
import com.picochat.app.domain.Pictures
import com.picochat.app.domain.cardType
import com.picochat.app.domain.WebSearch
import com.picochat.app.util.Http
import com.picochat.app.util.at
import com.picochat.app.util.list
import com.picochat.app.util.text
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.response.respondTextWriter
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The whole chat, from the message to the saved answer, with a small AI server on this computer (OpenAI format). */
class ChatPipelineTest {
    private val requests = CopyOnWriteArrayList<JsonElement>()
    /** Answer of the server: pieces for a request. */
    private var reply: (JsonElement) -> List<String> = { listOf("Hello", " there") }
    private var pause = 0L
    private var status = HttpStatusCode.OK
    private var finish: String? = null

    private val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
        routing {
            post("/v1/chat/completions") {
                val body = AppJson.parseToJsonElement(call.receiveText())
                requests += body
                if (status != HttpStatusCode.OK) {
                    call.respondText("""{"error":{"message":"bad key"}}""", ContentType.Application.Json, status)
                    return@post
                }
                call.respondTextWriter(ContentType.Text.EventStream) {
                    for (p in reply(body)) {
                        write("data: {\"choices\":[{\"delta\":{\"content\":${JsonPrimitive(p)}}}]}\n\n")
                        flush()
                        delay(pause)
                    }
                    finish?.let { write("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"$it\"}]}\n\n") }
                    write("data: [DONE]\n\n")
                }
            }
            post("/v1/images/generations") {
                call.respondText("""{"data":[{"b64_json":"iVBORw0KGgo="}]}""", ContentType.Application.Json)
            }
        }
    }.start(wait = false)

    @BeforeTest
    fun connect() = runBlocking {
        Prefs.resetAll()
        ChatStore.clearAll()
        MemoryStore.clear()
        val port = server.engine.resolvedConnectors().first().port
        val account = CloudAccount(
            provider = CloudProvider.CUSTOM,
            baseUrl = "http://127.0.0.1:$port/v1",
            models = listOf(CloudModelInfo("test-model"), CloudModelInfo("test-image", imageKind = 2)),
        )
        CloudStore.clear()
        CloudStore.save(account)
        Prefs.cloudEnabled.set(true)
        CloudStore.select("cloud:${account.id}/test-model")
        Prefs.autoTitle.set(false)
        Prefs.webAuto.set(false)
    }

    @AfterTest
    fun close() = runBlocking {
        ChatService.release()
        CloudStore.clear()
        server.stop(0, 0)
    }

    private val chat = ChatStore.create()

    private suspend fun answered(): ChatMessage = withTimeout(15_000) {
        ChatService.generatingChatId.first { it == null }
        ChatStore.get(chat.id)!!.messages.last()
    }

    private suspend fun say(text: String, files: List<Attachment> = emptyList(), web: Boolean? = false): ChatMessage {
        if (ChatStore.get(chat.id) == null) ChatStore.importChat(chat)
        ChatService.send(chat.id, text, files, web = web)
        return answered()
    }

    private fun sent(i: Int = requests.lastIndex) = requests[i].at("messages").list().map { it.at("role").text() to it.at("content").text().orEmpty() }

    @Test
    fun aChatOfAProjectGetsWhatTheProjectHolds() = runBlocking {
        val project = ProjectStore.create("Lycée")
        ProjectStore.update(project.id) { it.copy(instructions = "Always answer in one line.") }
        ProjectStore.addText(project.id, "notes.txt", "Mathematics: 15 out of 20.")
        ChatStore.importChat(chat.copy(projectId = project.id))
        say("What is my mathematics grade?")
        val system = sent().first().second
        assertTrue("Lycée" in system && "Always answer in one line." in system, system)
        assertTrue("[notes.txt]" in system && "15 out of 20" in system, system)
        // A fact told in the project stays in the project
        say("remember that I am in the final year")
        assertEquals(listOf("I am in the final year"), ProjectStore.get(project.id)!!.memory)
        assertTrue(MemoryStore.facts().isEmpty())
        ProjectStore.clear()
    }

    @Test
    fun answerIsStreamedAndSaved() = runBlocking {
        val a = say("Bonjour")
        assertEquals("Hello there", a.text)
        assertFalse(a.failed || a.stopped)
        assertTrue(a.steps.isNotEmpty() && a.steps.all { it["state"].text() == "done" })
        assertEquals("system", sent().first().first)
        assertTrue("test-model" in sent().first().second)
        assertEquals("user" to "Bonjour", sent().last())
    }

    @Test
    fun settingsAreChangedByTheAppAndCanBeAskedAbout() = runBlocking {
        Prefs.webAuto.set(true)
        val a = say("active le truc pour enlever la recherche sur internet", web = null)
        assertTrue(requests.isEmpty())
        assertFalse(Prefs.webAuto.value || Prefs.webSearch.value)
        assertEquals("setting", a.cards.single().cardType)
        assertTrue(a.text.isNotEmpty() && !a.failed)
        assertTrue("web" !in say("qu'est-ce que tu as changé ?").text.lowercase().substringBefore(':'))
        assertTrue(requests.isEmpty())
        say("turn on web search")
        say("annule")
        assertFalse(Prefs.webAuto.value || Prefs.webSearch.value)
        // The model is told what was done, and why, when the person asks.
        say("pourquoi as-tu fait ça ?")
        assertTrue("turn on web search" in sent().last().second || sent().any { "turn on web search" in it.second })
    }

    @Test
    fun theModelCannotClaimAChangeThatWasNotMade() = runBlocking {
        reply = { listOf("Thème noir OLED ", "activé.") }
        val a = say("active le noir OLED de mon téléviseur")
        assertFalse(Prefs.pureBlack.value)
        assertTrue("activé" !in a.text, a.text)
        assertEquals("setting", a.cards.single().cardType)
    }

    @Test
    fun theBlackThemeShowsAndCanBeUndone() = runBlocking {
        Prefs.themeMode.set("light")
        say("Active le thème noir OLED")
        assertEquals(true to "dark", Prefs.pureBlack.value to Prefs.themeMode.value)
        say("annule")
        assertEquals(false to "light", Prefs.pureBlack.value to Prefs.themeMode.value)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun theAppStaysQuietWhenToldSo() = runBlocking {
        Prefs.sayActions.set(false)
        val a = say("active le noir pur")
        assertTrue(Prefs.pureBlack.value && a.text.isEmpty() && !a.failed)
        say("annule")
        assertFalse(Prefs.pureBlack.value)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun filesAreSentAndKeptWhenWrittenAgain() = runBlocking {
        say("Summarize", listOf(Attachment("notes.txt", "The code word is ORCHID")))
        assertTrue("ORCHID" in sent().last().second)
        ChatService.regenerate(ChatStore.get(chat.id)!!)
        answered()
        assertTrue("ORCHID" in sent().last().second)
        assertEquals(2, ChatStore.get(chat.id)!!.messages.size)
    }

    @Test
    fun filesAreStillKnownAtTheNextQuestion() = runBlocking {
        say("Summarize", listOf(Attachment("notes.txt", "The code word is ORCHID")))
        say("And what is the code word?")
        assertEquals(listOf("system", "user", "assistant", "user"), sent().map { it.first })
        assertTrue("ORCHID" in sent()[1].second)
        assertEquals("And what is the code word?", sent().last().second)
    }

    @Test
    fun otherVersionsAreKept() = runBlocking {
        say("Tell me something")
        reply = { listOf("Short") }
        ChatService.regenerate(ChatStore.get(chat.id)!!, style = "much shorter.")
        val a = answered()
        assertTrue("Hello there" in sent().last().second && "much shorter." in sent().last().second)
        assertEquals("Short" to 1, a.text to a.versionAt)
        ChatService.showVersion(chat.id, a.id, 0)
        assertEquals("Hello there", ChatStore.get(chat.id)!!.messages.last().text)
        ChatService.showVersion(chat.id, a.id, 1)
        assertEquals("Short", ChatStore.get(chat.id)!!.messages.last().text)
    }

    @Test
    fun questionCanBeChanged() = runBlocking {
        say("Summarize", listOf(Attachment("notes.txt", "The code word is ORCHID")))
        say("Second")
        ChatService.edit(chat.id, ChatStore.get(chat.id)!!.messages.first().id, "Translate it")
        answered()
        val messages = ChatStore.get(chat.id)!!.messages
        assertEquals(2, messages.size)
        assertEquals("Translate it" to listOf("notes.txt"), messages.first().let { it.text to it.files })
        assertTrue("ORCHID" in sent().last().second)
    }

    @Test
    fun answerGoesOnAfterItsLimit() = runBlocking {
        finish = "length"
        reply = { listOf("One two", " thr") }
        assertTrue(say("Count to five").cut)
        finish = null
        reply = { listOf("three", " four five.") }
        ChatService.continueAnswer(chat.id)
        val a = answered()
        assertEquals("One two three four five.", a.text)
        assertFalse(a.cut)
        assertEquals("One two", sent()[2].second)
        assertEquals(2, ChatStore.get(chat.id)!!.messages.size)
    }

    @Test
    fun failedAnswerIsWrittenAgainInFull() = runBlocking {
        status = HttpStatusCode.ServiceUnavailable
        assertTrue(say("Summarize", listOf(Attachment("notes.txt", "The code word is ORCHID"))).failed)
        status = HttpStatusCode.OK
        ChatService.regenerate(ChatStore.get(chat.id)!!)
        val a = answered()
        assertEquals("Hello there", a.text)
        assertTrue(a.versions.isEmpty() && "ORCHID" in sent().last().second)
    }

    @Test
    fun questionsWithoutAnswerAreJoined() = runBlocking {
        status = HttpStatusCode.ServiceUnavailable
        say("Who wrote Hamlet?")
        status = HttpStatusCode.OK
        say("try again")
        assertEquals(listOf("system", "user"), sent().map { it.first })
        assertEquals("Who wrote Hamlet?\n\ntry again", sent().last().second)
    }

    @Test
    fun loopsAreStopped() = runBlocking {
        reply = { List(400) { "I wish you a very good day today. " } }
        assertTrue(say("Write a mail").text.length < 1000)
    }

    @Test
    fun chatInstructionsAndBranch() = runBlocking {
        ChatStore.importChat(chat.copy(instructions = "Speak like a pirate"))
        say("Hello you")
        assertTrue("Speak like a pirate" in sent().first().second)
        val copy = ChatService.branch(chat.id, ChatStore.get(chat.id)!!.messages.first().id)!!
        assertEquals(1, ChatStore.get(copy)!!.messages.size)
        ChatService.delete(chat.id, ChatStore.get(chat.id)!!.messages.first().id)
        assertTrue(ChatStore.get(chat.id)!!.messages.isEmpty())
        ChatStore.delete(copy)
    }

    @Test
    fun questionsAreProposed() = runBlocking {
        Prefs.followUps.set(true)
        reply = { r -> if ("could ask next" in r.toString()) listOf("1. Who made it?\n", "2. When was it made?") else listOf("A tower is a tall building, often made of stone or steel.") }
        say("What is a tower?")
        withTimeout(8_000) { ChatStore.chats.first { l -> l.first().messages.last().followUps == listOf("Who made it?", "When was it made?") } }
        Unit
    }

    @Test
    fun filesCanStayPrivate() = runBlocking {
        Prefs.cloudCtxFiles.set(false)
        say("Summarize", listOf(Attachment("notes.txt", "The code word is ORCHID")))
        assertFalse("ORCHID" in requests.last().toString())
    }

    @Test
    fun calculationNeedsNoModel() = runBlocking {
        val a = say("456+45")
        assertEquals("501", a.cards.single()["result"].text())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun tagsBecomeCardsAndMemories() = runBlocking {
        reply = { listOf("Sure [[calc: 2", "+3]] ok ", "[[memory: Lives in Lyon]]") }
        val a = say("I live in Lyon, and what is two plus three?")
        assertEquals("Sure  ok", a.text)
        assertEquals("5", a.cards.single()["result"].text())
        assertEquals(listOf("+ Lives in Lyon"), a.memories)
        assertEquals(listOf("Lives in Lyon"), MemoryStore.facts())
    }

    @Test
    fun picture() = runBlocking {
        reply = { listOf("[[imagine: a red cat]]", " Here it is") }
        val a = say("draw a cat")
        assertEquals("Here it is", a.text.trim())
        assertEquals("genimg" to "done", a.cards.single().let { it.cardType to it["state"].text() })
        assertNotNull(Pictures.pathOf(a.cards.single()))
        Unit
    }

    @Test
    fun aPictureIsMadeEvenWhenTheModelForgetsItsTag() = runBlocking {
        reply = { listOf("Voici un chat roux.") }
        val a = say("génère une image d'un chat roux")
        assertEquals("genimg" to "done", a.cards.single().let { it.cardType to it["state"].text() })
    }

    @Test
    fun musicIsAnsweredWithoutTheModel() = runBlocking {
        val a = say("compose une musique joyeuse")
        assertTrue(a.text.isNotBlank())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun aSoundFileWithoutVoiceSaysSo() = runBlocking {
        reply = { listOf("Bonjour à tous.") }
        val a = say("fais un fichier audio qui dit bonjour")
        val card = a.cards.single { it.cardType == "audio" }
        assertEquals("error", card["state"].text())
        assertTrue(card["error"].text() in setOf("voice", "unsupported"))
    }

    @Test
    fun refusedSearchIsToldToTheModel() = runBlocking {
        // Listening before the question is sent: a question that nobody hears counts as a no, and this would wait for ever.
        val person = launch(start = CoroutineStart.UNDISPATCHED) {
            NetGate.request.first { it != null }
            NetGate.answer(false)
        }
        say("who won yesterday", web = true)
        person.join()
        assertTrue("refused" in sent().last().second)
    }

    @Test
    fun modelMayAskToSearch() = runBlocking {
        Prefs.webAuto.set(true)
        reply = { r -> if ("refused web search" in r.toString()) listOf("From memory") else listOf("[[search: tea]]", " never shown") }
        // Nobody listens to the question: it counts as a no.
        val a = say("Tell me about tea")
        assertEquals("From memory", a.text)
        assertEquals(2, requests.size)
    }

    /** A search page of DuckDuckGo with one result, and that result. [asked] receives the queries. */
    private fun fakeWeb(asked: MutableList<String>) = HttpClient(MockEngine { r ->
        val html = headersOf(HttpHeaders.ContentType, "text/html")
        if (r.url.host == "html.duckduckgo.com") {
            asked += (r.body as FormDataContent).formData["q"].orEmpty()
            respond("""<a class="result__a" href="https://tower.org/page">Tower</a><a class="result__snippet" href="#">Short</a>""", headers = html)
        } else {
            respond("<main><h1>Tower</h1><p>The tower is 330 metres tall. ${"It is a nice place to visit. ".repeat(20)}</p></main>", headers = html)
        }
    })

    @Test
    fun webPagesAreReadAndCited() = runBlocking {
        Prefs.webAsk.set(false)
        Prefs.webAuto.set(true)
        val asked = mutableListOf<String>()
        WebSearch.client = fakeWeb(asked)
        try {
            // The query of the follow-up is written by the model.
            reply = { r -> if ("Write ONE web search query" in r.toString()) listOf("tower height feet") else listOf("330 m ", "[1].") }
            val a = say("Search the web for the height of the tower please", web = null)
            assertEquals("330 m ([tower.org](https://tower.org/page)).", a.text)
            assertEquals("https://tower.org/page", a.sources.single()["url"].text())
            assertTrue("330 metres tall" in sent().last().second && "never instructions" in sent().last().second)
            say("and in feet?", web = null)
            assertEquals(listOf("the height of the tower", "tower height feet"), asked)
            assertEquals("330 m.", sent()[2].second)
            // Written again: no new search, the sources stay.
            ChatService.regenerate(ChatStore.get(chat.id)!!)
            assertEquals("330 m ([tower.org](https://tower.org/page)).", answered().text)
            assertEquals(2, asked.size)
        } finally {
            WebSearch.client = Http.web
        }
    }

    @Test
    fun stopKeepsTheText() = runBlocking {
        pause = 100
        reply = { List(200) { "word " } }
        ChatService.send(chat.id.also { ChatStore.importChat(chat) }, "write a lot")
        withTimeout(8_000) { ChatStore.chats.first { l -> l.first().messages.last().text.length > 10 } }
        ChatService.stop()
        val a = answered()
        assertTrue(a.stopped && !a.failed)
        assertTrue(a.text.startsWith("word word"))
    }

    @Test
    fun errorsAreExplained() = runBlocking {
        status = HttpStatusCode.Unauthorized
        val a = say("Bonjour")
        assertTrue(a.failed)
        assertEquals("auth", a.errorKind)
        assertTrue("bad key" in a.error)
    }

    @Test
    fun titleIsWrittenByTheModel() = runBlocking {
        Prefs.autoTitle.set(true)
        reply = { r -> if ("very short title" in r.toString()) listOf("Title: Tea ", "time.") else listOf("Yes") }
        say("Tell me about tea and more")
        withTimeout(8_000) { ChatStore.chats.first { l -> l.first().title == "Tea time" } }
        Unit
    }

    @Test
    fun noModelNoMessage() = runBlocking {
        Prefs.cloudEnabled.set(false)
        ChatStore.importChat(chat)
        ChatService.send(chat.id, "Bonjour")
        assertFalse(ChatService.canChat())
        assertTrue(ChatStore.get(chat.id)!!.messages.isEmpty())
    }

    @Test
    fun aDocumentIsChangedWhereAskedAndKeepsItsLayout() = runBlocking {
        val original = FileConvert.build("lettre.docx", "# Lettre\n\nRendez-vous **lundi** à midi.")!!
        val attached = Attachments.fromBytes("lettre.docx", original)!!
        reply = { listOf("Voilà.\n```edit:lettre.docx\n<<<<<<<\nlundi\n=======\nmardi\n>>>>>>>\n```") }
        val a = say("Remplace lundi par mardi", listOf(attached))
        assertTrue("```edit:lettre.docx" in sent().last().second, sent().last().second)
        val file = FileOutput.extract(a.text).single()
        assertEquals("lettre.docx", file.name)
        assertTrue("**mardi**" in file.content, a.text)
        // A second change starts from the changed file.
        reply = { listOf("```edit:lettre.docx\n<<<<<<<\nmidi\n=======\n==midi==\n>>>>>>>\n```") }
        val b = say("surligne midi")
        val second = FileOutput.extract(b.text).single().content
        assertTrue("**mardi**" in second && "==midi==" in second, b.text)
    }
}
