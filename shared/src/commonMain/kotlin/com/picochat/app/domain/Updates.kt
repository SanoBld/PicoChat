// Ported from LastStats: system/UpdateStartup.kt and system/UpdateInstaller.kt
package com.picochat.app.domain

import com.picochat.app.core.AppVisibility
import com.picochat.app.core.IoDispatcher
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.update.Releases
import com.picochat.app.data.update.UpdateFile
import com.picochat.app.data.update.UpdateInfo
import com.picochat.app.data.update.compareVersions
import com.picochat.app.platform.AppInstaller
import com.picochat.app.util.AppInfo
import com.picochat.app.util.Disk
import com.picochat.app.util.Http
import com.picochat.app.util.nowMillis
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.HashingSink
import okio.IOException
import okio.Path.Companion.toPath
import okio.buffer

/** What the last check said. */
enum class UpdateCheck {
    Never, Running, Failed,
    /** No version was published yet (or only betas, which the person did not ask for). */
    NothingPublished,
    UpToDate, Available,
}

/** Where the installation of the new version is. */
sealed interface UpdateStep {
    data object Idle : UpdateStep
    /** Android: the person must first allow PicoChat to install apps. */
    data object NeedsPermission : UpdateStep
    /** [progress] from 0 to 1, null when the size is not known. */
    data class Downloading(val progress: Float?) : UpdateStep
    /** Downloaded and checked. */
    data class Ready(val path: String) : UpdateStep
    /** The app is about to close, and opens again by itself. */
    data object Installing : UpdateStep
    data object Failed : UpdateStep
}

/** Looks for new versions of PicoChat and installs them. */
object Updates {
    private val scope = CoroutineScope(SupervisorJob() + IoDispatcher)
    private val checking = Mutex()
    private var job: Job? = null

    private val _check = MutableStateFlow(UpdateCheck.Never)
    val check: StateFlow<UpdateCheck> = _check

    /** The newer version, null when there is none. Anything that shows a dot follows it. */
    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = _available

    private val _step = MutableStateFlow<UpdateStep>(UpdateStep.Idle)
    val step: StateFlow<UpdateStep> = _step

    /** Checks when the app starts, then once a day while it stays open and on screen. */
    internal fun attach() {
        scope.launch {
            runCatching { clean() }
            delay(3_000) // the first seconds are for the app itself
            while (true) {
                AppVisibility.awaitVisible()
                if (Prefs.autoUpdateCheck.value) look()
                delay(DAY)
            }
        }
    }

    fun checkNow() {
        scope.launch { look() }
    }

    internal suspend fun look() = checking.withLock {
        _check.value = UpdateCheck.Running
        _check.value = try {
            val newest = Releases.fetchAll(AppInstaller.kind()).firstOrNull { Prefs.betaUpdates.value || !it.isBeta }
            Prefs.lastUpdateCheck.set(nowMillis())
            val found = newest?.takeIf { compareVersions(it.version, AppInfo.VERSION) > 0 }
            if (found?.version != _available.value?.version) {
                job?.cancel()
                _step.value = UpdateStep.Idle
            }
            _available.value = found
            when {
                newest == null -> UpdateCheck.NothingPublished
                found == null -> UpdateCheck.UpToDate
                else -> UpdateCheck.Available
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            UpdateCheck.Failed
        }
    }

    // ---- Installation

    /** Downloads [info] and starts its installation. It goes on when the page is closed. */
    fun install(info: UpdateInfo) {
        val file = info.file?.takeIf { it.installer } ?: return
        if (job?.isActive == true) return
        if (!AppInstaller.allowed()) {
            _step.value = UpdateStep.NeedsPermission
            return
        }
        _step.value = UpdateStep.Downloading(0f)
        job = scope.launch {
            try {
                val path = fetch(info.version, file)
                _step.value = UpdateStep.Ready(path)
                // Android refuses to open its question while the app is out of sight: the button stays there for later.
                if (AppVisibility.visible.value) launchInstaller(path)
            } catch (e: CancellationException) {
                _step.value = UpdateStep.Idle
                throw e
            } catch (_: Exception) {
                _step.value = UpdateStep.Failed
            }
        }
    }

    /** Opens the installer of the system on the downloaded file. */
    fun launchInstaller(path: String) {
        val closes = BackgroundService.desktop
        if (closes) _step.value = UpdateStep.Installing
        if (!AppInstaller.install(path)) _step.value = UpdateStep.Failed
    }

    fun cancel() {
        job?.cancel()
    }

    fun askPermission() = AppInstaller.askAllowed()

    /** Back from the page of the system: goes on when the person said yes. */
    fun permissionMayHaveChanged() {
        val info = _available.value ?: return
        if (_step.value == UpdateStep.NeedsPermission && AppInstaller.allowed()) install(info)
    }

    private fun folder() = Disk.dir("update")

    /** Path of the downloaded [file]. It has its name only once it is complete and is what GitHub announced. */
    internal suspend fun fetch(version: String, file: UpdateFile): String {
        val done = "${folder()}/$version/${file.name}".toPath()
        if (Disk.exists(done.toString())) return done.toString()
        Disk.listNames(folder()).forEach { Disk.fs.deleteRecursively("${folder()}/$it".toPath()) }
        Disk.fs.createDirectories(done.parent!!)
        val part = "$done.part".toPath()
        try {
            Http.stream.prepareGet(file.url).execute { res ->
                if (res.status.value != 200) throw IOException("HTTP ${res.status.value}")
                val body = res.bodyAsChannel()
                val hash = HashingSink.sha256(Disk.fs.sink(part))
                val sink = hash.buffer()
                var got = 0L
                try {
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = body.readAvailable(buf, 0, buf.size)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                        got += n
                        _step.value = UpdateStep.Downloading(if (file.size > 0) (got.toFloat() / file.size).coerceAtMost(1f) else null)
                    }
                } finally {
                    sink.close()
                }
                if (file.size > 0 && got != file.size) throw IOException("incomplete download")
                if (file.sha256 != null && hash.hash.hex() != file.sha256) throw IOException("the file is damaged")
            }
            Disk.fs.atomicMove(part, done)
        } finally {
            Disk.delete(part.toString())
        }
        return done.toString()
    }

    /** Deletes the downloads already installed, and those nobody installed for a day. */
    internal fun clean() {
        for (version in Disk.listNames(folder())) {
            val dir = "${folder()}/$version".toPath()
            val age = nowMillis() - (Disk.fs.metadataOrNull(dir)?.lastModifiedAtMillis ?: 0L)
            if (age > DAY || compareVersions(version, AppInfo.VERSION) <= 0) Disk.fs.deleteRecursively(dir)
        }
    }

    private const val DAY = 24L * 60 * 60 * 1000
}
