package com.picochat.app

import com.picochat.app.data.hf.HfService
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.ModelManager
import com.picochat.app.util.Disk
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** A big model cut in pieces, from a small copy of Hugging Face on this computer. */
class ModelDownloadTest {
    private val repo = "maker/Big-GGUF"
    private val names = (1..3).map { "Q4_K_M/Big-Q4_K_M-0000$it-of-00003.gguf" }
    private val contents = names.mapIndexed { i, _ -> "GGUF".encodeToByteArray() + ByteArray(200_000 + i) { (it * (i + 3)).toByte() } }
    private val asked = CopyOnWriteArrayList<String>()

    /** The connection to this piece fails. */
    private var broken: String? = null

    private val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
        routing {
            get("/api/models/maker/Big-GGUF/tree/main") {
                val files = names.zip(contents) { n, c -> """{"type":"file","path":"$n","size":${c.size}}""" }
                call.respondText(files.joinToString(",", "[", "]"), ContentType.Application.Json)
            }
            names.forEachIndexed { i, name ->
                get("/maker/Big-GGUF/resolve/main/$name") {
                    val from = call.request.headers[HttpHeaders.Range]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    asked += "$i:$from"
                    when {
                        name == broken -> call.respondText("", status = HttpStatusCode.ServiceUnavailable)
                        from > 0 -> call.respondBytes(contents[i].copyOfRange(from, contents[i].size), status = HttpStatusCode.PartialContent)
                        else -> call.respondBytes(contents[i])
                    }
                }
            }
        }
    }.start(wait = false)

    private val folder = File(Disk.dir("models"))
    private fun file(i: Int) = File(folder, "maker_Big-GGUF__Big-Q4_K_M-0000${i + 1}-of-00003.gguf")

    @BeforeTest
    fun start() = runBlocking {
        ModelManager.deleteAll()
        Prefs.hfEndpoint.set("http://127.0.0.1:${server.engine.resolvedConnectors().first().port}")
    }

    @AfterTest
    fun stop() {
        ModelManager.deleteAll()
        Prefs.hfEndpoint.resetToDefault()
        server.stop(0, 0)
    }

    private suspend fun installed() = withTimeout(20_000) { ModelManager.installed.first { it.isNotEmpty() } }.single()

    @Test
    fun allThePiecesMakeOneModel() = runBlocking {
        ModelManager.downloadDefault(repo)
        val model = installed()
        assertEquals("Big-Q4_K_M", model.displayName)
        assertEquals(contents.sumOf { it.size }.toLong(), model.sizeBytes)
        assertEquals(file(0).path, model.path)
        contents.forEachIndexed { i, c -> assertContentEquals(c, file(i).readBytes()) }
        ModelManager.delete(model)
        assertEquals(emptyList(), folder.list().orEmpty().toList())
    }

    @Test
    fun aStoppedDownloadGoesOnWhereItWas() = runBlocking<Unit> {
        broken = names[1]
        val remote = HfService.listFiles(repo).single()
        ModelManager.download(repo, remote)
        val key = ModelManager.key(repo, remote.name)
        withTimeout(20_000) { ModelManager.tasks.first { it[key]?.waiting == true } }
        ModelManager.pause(key)
        // part of the second piece came before the connection was lost, then the app was closed
        File(file(1).path + ".part").writeBytes(contents[1].copyOf(50_000))
        ModelManager.init()
        assertEquals(contents[0].size + 50_000L, ModelManager.tasks.value.getValue(key).doneBytes)
        broken = null
        asked.clear()
        ModelManager.resume(key)
        installed()
        assertEquals(listOf("1:50000", "2:0"), asked.toList())
        contents.forEachIndexed { i, c -> assertContentEquals(c, file(i).readBytes()) }
        withTimeout(5_000) { ModelManager.tasks.first { it.isEmpty() } } // the model is listed just before the task goes
    }

    @Test
    fun aLostConnectionGoesOnByItselfAtTheMissingPiece() = runBlocking {
        broken = names[1]
        val remote = HfService.listFiles(repo).single()
        ModelManager.download(repo, remote)
        val key = ModelManager.key(repo, remote.name)
        withTimeout(20_000) { ModelManager.tasks.first { it[key]?.waiting == true } }
        broken = null
        installed()
        assertEquals(listOf("0:0", "1:0", "1:0", "2:0"), asked.toList())
        contents.forEachIndexed { i, c -> assertContentEquals(c, file(i).readBytes()) }
    }

    @Test
    fun aCancelledDownloadLeavesNothing() = runBlocking {
        broken = names[2]
        val remote = HfService.listFiles(repo).single()
        ModelManager.download(repo, remote)
        val key = ModelManager.key(repo, remote.name)
        withTimeout(20_000) { ModelManager.tasks.first { it[key]?.waiting == true } }
        assertTrue(file(0).exists() && file(1).exists())
        ModelManager.cancel(key)
        withTimeout(5_000) { while (folder.list().orEmpty().isNotEmpty()) kotlinx.coroutines.delay(20) }
    }
}
