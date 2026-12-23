package com.picochat.app.domain

import com.picochat.app.core.AppVisibility
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.hf.HfException
import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.AppJson
import com.picochat.app.data.model.HfFileInfo
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.store.Prefs
import com.picochat.app.util.Disk
import com.picochat.app.util.FilePick
import com.picochat.app.util.Http
import com.picochat.app.util.nowIso
import com.picochat.app.util.nowMillis
import com.picochat.app.util.platformName
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okio.IOException
import okio.Path.Companion.toPath
import okio.buffer

enum class DownloadState { RUNNING, PAUSED, FAILED }

/** A download in progress (finished downloads move to the installed list). */
data class DownloadTask(
    val key: String,
    val repo: String,
    val fileName: String,
    val totalBytes: Long,
    val doneBytes: Long = 0,
    val state: DownloadState = DownloadState.RUNNING,
    val bytesPerSec: Long = 0,
    val error: String = "",
    /** The connection was lost: it tries again by itself. */
    val waiting: Boolean = false,
    /** Name in the repo, when it is not [fileName]. */
    val remoteName: String = fileName,
) {
    /** A file being copied from the device: it can be cancelled, not paused. */
    val isImport: Boolean get() = repo == LOCAL_REPO

    val progress: Float get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

private const val LOCAL_REPO = "local"

enum class ImportResult { DONE, CANCELLED, NOT_A_MODEL }

/** Installed models and resumable downloads from Hugging Face. */
object ModelManager {
    private val _installed = MutableStateFlow<List<InstalledModel>>(emptyList())
    val installed: StateFlow<List<InstalledModel>> = _installed

    private val _tasks = MutableStateFlow<Map<String, DownloadTask>>(emptyMap())
    val tasks: StateFlow<Map<String, DownloadTask>> = _tasks

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = mutableMapOf<String, Job>()
    private val serializer = ListSerializer(InstalledModel.serializer())

    private fun modelsDir() = Disk.dir("models")
    private fun registry() = Disk.dir("data") + "/models.json"

    /** A download that is not finished: it comes back at the next start, paused unless it was [running]. */
    @Serializable
    private data class Partial(
        val repo: String,
        val fileName: String,
        val total: Long = 0,
        val remoteName: String = fileName,
        val running: Boolean = false,
    )

    private var interrupted = emptyList<String>()

    private val partials = ListSerializer(Partial.serializer())
    private fun partialsFile() = Disk.dir("data") + "/downloads.json"

    fun key(repo: String, file: String) = "$repo/$file"
    private fun localName(repo: String, file: String) = repo.replace('/', '_') + "__" + file.substringAfterLast('/')

    fun init() {
        val txt = Disk.readText(registry())
        val list = txt?.let { runCatching { AppJson.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()
        // The folder of the app moves when iOS updates it: only the file name is reliable.
        _installed.value = list.map { it.copy(path = modelsDir() + "/" + it.path.replace('\\', '/').substringAfterLast('/')) }
            .filter { Disk.exists(it.path) }
        if (activeModel() == null) Prefs.activeModelId.set(_installed.value.firstOrNull()?.id ?: "")
        val unfinished = Disk.readText(partialsFile())?.let { runCatching { AppJson.decodeFromString(partials, it) }.getOrNull() }.orEmpty()
        _tasks.value = unfinished.mapNotNull { p ->
            val done = Disk.size(partPath(p.repo, p.fileName))
            if ((done == 0L && !p.running) || isInstalled(p.repo, p.fileName)) return@mapNotNull null
            DownloadTask(key(p.repo, p.fileName), p.repo, p.fileName, p.total, done, DownloadState.PAUSED, remoteName = p.remoteName)
        }.associateBy { it.key }
        interrupted = unfinished.filter { it.running }.map { key(it.repo, it.fileName) }
    }

    /** Goes on with the downloads that were running when the app was closed or stopped by the system. */
    internal fun resumeInterrupted() {
        interrupted.forEach(::resume)
        interrupted = emptyList()
    }

    private fun savePartials() {
        val list = _tasks.value.values.filterNot { it.isImport }
            .map { Partial(it.repo, it.fileName, it.totalBytes, it.remoteName, running = it.state == DownloadState.RUNNING) }
        runCatching { Disk.writeAtomic(partialsFile(), AppJson.encodeToString(partials, list)) }
    }

    private fun saveRegistry() {
        runCatching { Disk.writeAtomic(registry(), AppJson.encodeToString(serializer, _installed.value)) }
    }

    fun byId(id: String): InstalledModel? = _installed.value.firstOrNull { it.id == id }

    fun activeModel(): InstalledModel? = byId(Prefs.activeModelId.value)

    /** The person picks a local model: chats use it instead of a cloud model. */
    fun setActive(id: String) {
        Prefs.activeModelId.set(id)
        CloudStore.clearActive()
    }

    fun delete(model: InstalledModel) {
        Disk.delete(model.path)
        _installed.update { list -> list.filterNot { it.id == model.id } }
        // The projector goes with the last model of its repo.
        if (_installed.value.none { it.repo == model.repo }) Disk.delete(projectorPath(model.repo))
        if (Prefs.activeModelId.value == model.id) Prefs.activeModelId.set(_installed.value.firstOrNull()?.id ?: "")
        saveRegistry()
    }

    fun totalBytes(): Long = _installed.value.sumOf { it.sizeBytes }

    /** Deletes unfinished downloads (paused or failed) and their files. */
    fun clearPartials() {
        _tasks.value.filterValues { it.state != DownloadState.RUNNING }.keys.toList().forEach { cancel(it) }
        val keep = _tasks.value.values.map { localName(it.repo, it.fileName) + ".part" }.toSet()
        Disk.listNames(modelsDir()).filter { it.endsWith(".part") && it !in keep }.forEach { Disk.delete(modelsDir() + "/" + it) }
    }

    /** Removes every model and download. */
    fun deleteAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        _tasks.value = emptyMap()
        Disk.listNames(modelsDir()).forEach { Disk.delete(modelsDir() + "/" + it) }
        _installed.value = emptyList()
        saveRegistry()
        savePartials()
    }

    fun isInstalled(repo: String, file: String): Boolean = _installed.value.any { it.id == key(repo, file) }

    /** Downloads the default file of a repo (used by the recommended list). */
    suspend fun downloadDefault(repo: String): HfFileInfo? {
        val file = HfService.pickDefault(HfService.listFiles(repo)) ?: return null
        download(repo, file)
        return file
    }

    fun download(repo: String, file: HfFileInfo) {
        if (!isInstalled(repo, file.name)) startDownload(repo, file.name, file)
    }

    /** [remote] is the file in the repo, [fileName] its name here. */
    private fun startDownload(repo: String, fileName: String, remote: HfFileInfo) {
        val k = key(repo, fileName)
        if (jobs[k]?.isActive == true) return
        setTask(DownloadTask(k, repo, fileName, remote.sizeBytes, Disk.size(partPath(repo, fileName)), remoteName = remote.name))
        savePartials()
        jobs[k] = scope.launch { runDownload(k, repo, fileName, remote) }
    }

    // ---- Vision projector: makes a model of the same repo read images. It is never listed as a model.

    private const val PROJECTOR = "mmproj.gguf"
    private fun projectorPath(repo: String) = modelsDir() + "/" + localName(repo, PROJECTOR)

    /** Projector saved for the repo of [m], or null. */
    fun projectorFor(m: InstalledModel): String? =
        if (m.repo == LOCAL_REPO) null else projectorPath(m.repo).takeIf(Disk::exists)

    fun projectorTask(repo: String): DownloadTask? = _tasks.value[key(repo, PROJECTOR)]

    /** Starts the download of the projector of [repo]. Throws [HfException] ("notFound" when it has none). */
    suspend fun downloadProjector(repo: String) {
        if (Disk.exists(projectorPath(repo))) return
        val pick = HfService.pickProjector(HfService.listFiles(repo)) ?: throw HfException("notFound")
        startDownload(repo, PROJECTOR, pick)
    }

    // ---- Import

    /** Lets the person choose a .gguf file of the device and copies it (its progress shows in [tasks]). */
    suspend fun importFile(): ImportResult = withContext(Dispatchers.IO) {
        // Android does not know this file type: every file has to be selectable there.
        val file = FilePick.open(if (platformName == "android") null else listOf("gguf")).firstOrNull() ?: return@withContext ImportResult.CANCELLED
        if (file.head(MAGIC.length).decodeToString() != MAGIC) return@withContext ImportResult.NOT_A_MODEL
        val k = key(LOCAL_REPO, file.name)
        val part = partPath(LOCAL_REPO, file.name)
        val job = currentCoroutineContext()[Job]
        setTask(DownloadTask(k, LOCAL_REPO, file.name, file.size))
        try {
            var lastTick = 0L
            file.copyTo(part) { done ->
                job?.ensureActive()
                if (_tasks.value[k] == null) throw CancellationException("import cancelled")
                if (nowMillis() - lastTick >= 300) {
                    lastTick = nowMillis()
                    updateTask(k) { it.copy(doneBytes = done) }
                }
            }
            install(LOCAL_REPO, file.name, part)
            ImportResult.DONE
        } catch (e: CancellationException) {
            Disk.delete(part)
            job?.ensureActive()
            ImportResult.CANCELLED
        } catch (e: Exception) {
            Disk.delete(part)
            throw e
        } finally {
            _tasks.update { it - k }
        }
    }

    fun pause(k: String) {
        if (_tasks.value[k]?.isImport == true) return
        jobs[k]?.cancel()
        updateTask(k) { it.copy(state = DownloadState.PAUSED, bytesPerSec = 0, waiting = false) }
        savePartials()
    }

    fun resume(k: String) {
        val t = _tasks.value[k] ?: return
        if (jobs[k]?.isActive == true) return
        setTask(t.copy(state = DownloadState.RUNNING, error = ""))
        savePartials()
        val before = jobs[k]
        jobs[k] = scope.launch {
            before?.join() // it may still be closing the file
            runDownload(k, t.repo, t.fileName, HfFileInfo(t.remoteName, t.totalBytes))
        }
    }

    fun cancel(k: String) {
        val running = jobs.remove(k)
        running?.cancel()
        val t = _tasks.value[k]
        _tasks.update { it - k }
        savePartials()
        if (t == null || t.isImport) return // the import deletes its own file
        scope.launch {
            running?.join() // Windows cannot delete an open file
            if (jobs[k]?.isActive != true) Disk.delete(partPath(t.repo, t.fileName))
        }
    }

    private fun partPath(repo: String, file: String) = modelsDir() + "/" + localName(repo, file) + ".part"

    private fun setTask(t: DownloadTask) = _tasks.update { it + (t.key to t) }

    /** Does nothing when the task was cancelled. */
    private fun updateTask(k: String, change: (DownloadTask) -> DownloadTask) =
        _tasks.update { all -> all[k]?.let { all + (k to change(it)) } ?: all }

    private suspend fun runDownload(k: String, repo: String, fileName: String, file: HfFileInfo) {
        val part = partPath(repo, fileName)
        var tries = 0
        while (true) {
            val before = Disk.size(part)
            val problem = try {
                val total = fetchToPart(k, repo, file, part)
                finish(k, repo, fileName, part, total)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            if (Disk.size(part) > before) tries = 0
            if (!isTemporary(problem) || tries >= MAX_TRIES) {
                return fail(k, (problem as? HfException)?.kind ?: problem.message ?: "other")
            }
            updateTask(k) { it.copy(waiting = true, bytesPerSec = 0) }
            waitBeforeRetry(tries++)
        }
    }

    /** The file could not be written: trying again does not make room on the disk. */
    private class DiskException(cause: IOException) : Exception(cause.message, cause)

    private inline fun <T> onDisk(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw DiskException(e)
    }

    /** Wi-Fi out of reach, a server that is busy, a phone that slept: the download goes on from where it stopped. */
    private fun isTemporary(e: Exception): Boolean = when (e) {
        is HfException -> e.kind in setOf("server", "rateLimit", "incomplete")
        is DiskException -> false
        else -> true
    }

    /** Longer each time, but at once when the person comes back to the app. */
    private suspend fun waitBeforeRetry(tries: Int) {
        withTimeoutOrNull(minOf(MAX_WAIT_MS, 2_000L shl minOf(tries, 5))) { AppVisibility.visible.drop(1).first { it } }
    }

    /** About half an hour without any progress. */
    private const val MAX_TRIES = 34
    private const val MAX_WAIT_MS = 60_000L

    private fun fail(k: String, message: String) {
        updateTask(k) { it.copy(state = DownloadState.FAILED, error = message, bytesPerSec = 0, waiting = false) }
        savePartials()
    }

    /** Streams the file into [part] (resuming when it already exists). Returns the total size. */
    private suspend fun fetchToPart(k: String, repo: String, file: HfFileInfo, part: String): Long {
        var url = HfService.resolveUrl(repo, file.name)
        val hfHost = Url(HfService.endpoint()).host
        var redirects = 0
        while (true) {
            var start = Disk.size(part)
            var next: String? = null
            var total = file.sizeBytes
            Http.download.prepareGet(url) {
                // the token goes to Hugging Face only, never to the CDN it redirects to
                if (Url(url).host == hfHost) HfService.authHeader()?.let { header(HttpHeaders.Authorization, it) }
                if (start > 0) header(HttpHeaders.Range, "bytes=$start-")
            }.execute { resp ->
                val code = resp.status.value
                when {
                    code in listOf(301, 302, 303, 307, 308) -> {
                        val loc = resp.headers[HttpHeaders.Location] ?: throw HfException("other", code)
                        next = if (loc.startsWith("http")) loc else originOf(url) + loc
                    }
                    code == 416 -> total = start // already complete
                    code == 200 || code == 206 -> {
                        if (code == 200 && start > 0) {
                            Disk.delete(part)
                            start = 0
                        }
                        val len = resp.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: 0L
                        if (len > 0) total = start + len
                        writeBody(k, resp.bodyAsChannel(), part, start, total)
                    }
                    code == 401 || code == 403 -> throw HfException("auth", code)
                    code == 404 -> throw HfException("notFound", code)
                    code == 429 -> throw HfException("rateLimit", code)
                    code in 500..599 -> throw HfException("server", code)
                    else -> throw HfException("other", code)
                }
                Unit
            }
            val n = next
            if (n == null) return total
            if (++redirects > 8) throw HfException("other", 310)
            url = n
        }
    }

    /** "https://host[:port]" of a URL, used to resolve relative redirects. */
    private fun originOf(url: String): String {
        val u = Url(url)
        val port = if (u.port == u.protocol.defaultPort) "" else ":${u.port}"
        return "${u.protocol.name}://${u.host}$port"
    }

    private suspend fun writeBody(k: String, ch: io.ktor.utils.io.ByteReadChannel, part: String, start: Long, total: Long) {
        val path = part.toPath()
        val sink = onDisk { (if (start > 0) Disk.fs.appendingSink(path) else Disk.fs.sink(path)).buffer() }
        updateTask(k) { it.copy(waiting = false) }
        var done = start
        var lastTick = nowMillis()
        var lastDone = done
        val buf = ByteArray(64 * 1024)
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = ch.readAvailable(buf, 0, buf.size)
                if (n < 0) break
                onDisk { sink.write(buf, 0, n) }
                done += n
                val now = nowMillis()
                if (now - lastTick >= 300) {
                    val speed = (done - lastDone) * 1000 / (now - lastTick)
                    updateTask(k) { it.copy(doneBytes = done, totalBytes = if (total > 0) total else it.totalBytes, bytesPerSec = speed) }
                    lastTick = now
                    lastDone = done
                }
            }
        } finally {
            onDisk { sink.close() }
        }
    }

    private fun finish(k: String, repo: String, fileName: String, part: String, total: Long) {
        if (total > 0 && Disk.size(part) != total) throw HfException("incomplete")
        val magic = Disk.fs.read(part.toPath()) { if (request(MAGIC.length.toLong())) readUtf8(MAGIC.length.toLong()) else "" }
        if (magic != MAGIC) {
            Disk.delete(part)
            throw HfException("invalid")
        }
        if (fileName == PROJECTOR) {
            Disk.fs.atomicMove(part.toPath(), projectorPath(repo).toPath())
        } else {
            install(repo, fileName, part)
        }
        _tasks.update { it - k }
        savePartials()
    }

    /** A complete file becomes a model of the list. The first one is used at once. */
    private fun install(repo: String, fileName: String, part: String) {
        val path = modelsDir() + "/" + localName(repo, fileName)
        Disk.fs.atomicMove(part.toPath(), path.toPath())
        val model = InstalledModel(
            id = key(repo, fileName),
            repo = repo,
            fileName = fileName.substringAfterLast('/'),
            path = path,
            sizeBytes = Disk.size(path),
            addedAt = nowIso(),
        )
        _installed.update { list -> list.filterNot { it.id == model.id } + model }
        if (activeModel() == null) Prefs.activeModelId.set(model.id)
        saveRegistry()
    }

    /** First bytes of every GGUF file. */
    private const val MAGIC = "GGUF"
}
