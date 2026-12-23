package com.picochat.app

import com.picochat.app.data.model.HfFileInfo
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.BackgroundService
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.ModelManager
import com.picochat.app.util.Disk
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Downloads that go on by themselves, with a small file server on this computer. */
class DownloadsTest {
    private val file = "GGUF".encodeToByteArray() + ByteArray(300_000) { (it % 251).toByte() }
    private val starts = CopyOnWriteArrayList<Int>() // first byte asked by each request
    private var answer: (HttpExchange, Int) -> Unit = { call, from -> send(call, from) }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        createContext("/") { call ->
            val from = call.requestHeaders.getFirst("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
            starts += from
            call.use { answer(it, from) }
        }
    }
    private val remote = HfFileInfo("m.gguf", file.size.toLong())
    private val key = ModelManager.key(REPO, remote.name)

    private fun send(call: HttpExchange, from: Int, until: Int = file.size) {
        call.sendResponseHeaders(if (from > 0) 206 else 200, (file.size - from).toLong())
        call.responseBody.write(file, from, until - from)
        call.responseBody.flush()
    }

    @BeforeTest
    fun start() {
        Prefs.resetAll()
        ModelManager.deleteAll()
        server.start()
        Prefs.hfEndpoint.set("http://127.0.0.1:${server.address.port}")
    }

    @AfterTest
    fun stop() {
        ModelManager.deleteAll()
        server.stop(0)
        Prefs.resetAll()
    }

    private suspend fun awaitModel() = withTimeout(20_000) { ModelManager.installed.first { all -> all.any { it.id == key } } }.first { it.id == key }

    @Test
    fun lostConnectionGoesOnWhereItStopped() = runBlocking<Unit> {
        answer = { call, from ->
            when (starts.size) {
                1 -> {
                    send(call, from, until = 200_000)
                    Thread.sleep(500) // the connection is cut once these bytes were read
                }
                2 -> call.sendResponseHeaders(503, -1)
                else -> send(call, from)
            }
        }
        ModelManager.download(REPO, remote)
        withTimeout(10_000) { ModelManager.tasks.first { it[key]?.waiting == true } }
        assertEquals(DownloadState.RUNNING, ModelManager.tasks.value[key]?.state)
        assertContentEquals(file, File(awaitModel().path).readBytes())
        assertEquals(3, starts.size)
        assertTrue(starts[2] in 1..200_000, "It started again from ${starts[2]}")
    }

    @Test
    fun refusedDownloadIsNotTriedAgain() = runBlocking<Unit> {
        answer = { call, _ -> call.sendResponseHeaders(404, -1) }
        ModelManager.download(REPO, remote)
        val task = withTimeout(10_000) { ModelManager.tasks.first { it[key]?.state == DownloadState.FAILED } }.getValue(key)
        assertEquals("notFound", task.error)
        assertEquals(1, starts.size)
    }

    @Test
    fun onlyRunningDownloadsGoOnAfterARestart() = runBlocking<Unit> {
        fun part(name: String) = File(Disk.dir("models"), "test_repo__$name.part")
        part("m.gguf").writeBytes(file.copyOf(100_000))
        part("paused.gguf").writeBytes(file.copyOf(1000))
        Disk.writeAtomic(
            Disk.dir("data") + "/downloads.json",
            """[{"repo":"$REPO","fileName":"m.gguf","total":${file.size},"running":true},{"repo":"$REPO","fileName":"paused.gguf","total":${file.size}}]""",
        )
        ModelManager.init()
        ModelManager.resumeInterrupted()
        assertContentEquals(file, File(awaitModel().path).readBytes())
        assertEquals(listOf(100_000), starts.toList())
        assertEquals(DownloadState.PAUSED, ModelManager.tasks.value[ModelManager.key(REPO, "paused.gguf")]?.state)
    }

    @Test
    fun aDownloadIsWorkToFinishInTheBackground() = runBlocking<Unit> {
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        answer = { call, from ->
            send(call, from, until = 1000)
            Thread.sleep(3_000)
        }
        try {
            BackgroundService.attach(scope)
            ModelManager.download(REPO, remote)
            withTimeout(5_000) { BackgroundService.working.first { it } }
            ModelManager.pause(key)
            withTimeout(5_000) { BackgroundService.working.first { !it } }
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        const val REPO = "test/repo"
    }
}
