package com.picochat.app.domain

import com.picochat.app.platform.SherpaRuntime
import com.picochat.app.platform.SttFiles
import com.picochat.app.platform.TtsFiles
import com.picochat.app.util.Bzip2Source
import com.picochat.app.util.Disk
import com.picochat.app.util.Http
import com.picochat.app.util.Tar
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.IOException
import okio.Path.Companion.toPath
import okio.buffer

/** Downloads and unpacks the offline voice models: speech recognition (Canary) and natural voices (Supertonic). */
object SherpaModels {
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/"
    /** NVIDIA Canary (CC BY 4.0), the four languages of the app: as fast as Whisper tiny, with far fewer mistakes. */
    private const val ASR = "sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8"
    /** Downloaded by the first versions of PicoChat. Still used until the person downloads the new one. */
    private const val OLD_ASR = "sherpa-onnx-whisper-tiny"
    /** Supertonic 3 (OpenRAIL-M): more natural than Piper, one download for every language and ten voices. */
    private const val NATURAL = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11"
    /** Voices of [NATURAL]: the women first, then the men. */
    const val VOICES = 10
    const val WOMEN = 5
    private const val READY = ".ok"
    const val ASR_KEY = "asr"
    private val voices = mapOf(
        "fr" to "vits-piper-fr_FR-siwis-medium",
        "en" to "vits-piper-en_US-lessac-medium",
        "es" to "vits-piper-es_ES-davefx-medium",
        "de" to "vits-piper-de_DE-thorsten-medium",
    )

    private val _progress = MutableStateFlow<Float?>(null)
    /** 0 to 1 while downloading, null when idle. */
    val progress: StateFlow<Float?> = _progress

    private val _label = MutableStateFlow("")
    /** Name of the file being downloaded. */
    val label: StateFlow<String> = _label

    private val _current = MutableStateFlow<String?>(null)
    /** What is being downloaded: [ASR_KEY] or the language of a voice, null when idle. */
    val current: StateFlow<String?> = _current

    private val _results = MutableSharedFlow<Pair<String, Boolean>>(extraBufferCapacity = 4)
    /** A download is over: the same key as [current], and true when it worked. Nothing when it was cancelled. */
    val results: SharedFlow<Pair<String, Boolean>> = _results

    // A download goes on when the page that asked for it is closed.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val asked = MutableStateFlow<Map<Job, String>>(emptyMap()) // running and waiting downloads: what each one is for

    private val lock = Mutex() // one download at a time: they share [progress]
    private val http by lazy {
        // GitHub sends downloads to another host, and a model takes minutes
        Http.download.config {
            followRedirects = true
            install(HttpTimeout) {
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 60_000
            }
        }
    }

    /** False when this device cannot run the offline voice models. */
    val supported: Boolean get() = SherpaRuntime.available

    private fun root() = Disk.dir("sherpa")
    private fun folder(name: String) = root() + "/" + name
    private fun vadPath() = root() + "/silero_vad.onnx"
    // An empty model file (cut by a crash of the phone) closes the whole app when it is loaded.
    private fun isReady(name: String) = Disk.exists(folder(name) + "/" + READY) &&
        Disk.listNames(folder(name)).filter { it.endsWith(".onnx") }.all { (Disk.fs.metadataOrNull((folder(name) + "/" + it).toPath())?.size ?: 0L) > 0 }
    private fun voiceName(lang: String) = voices[lang] ?: voices.getValue("en")

    fun hasAsr(): Boolean = supported && Disk.exists(vadPath()) && (isReady(ASR) || isReady(OLD_ASR))

    /** False while the speech recognition is missing, or is the old one. */
    fun hasLatestAsr(): Boolean = supported && Disk.exists(vadPath()) && isReady(ASR)
    fun hasVoice(lang: String): Boolean = hasNaturalVoice() || (supported && isReady(voiceName(lang)))

    /** False while the voice is missing, or is one of the old ones. */
    fun hasNaturalVoice(): Boolean = supported && isReady(NATURAL)

    /** Space used by all the voice models, in bytes. */
    fun totalBytes(): Long = Disk.fs.listRecursively(root().toPath()).sumOf { Disk.fs.metadataOrNull(it)?.size ?: 0L }

    fun deleteAsr() {
        for (name in listOf(ASR, OLD_ASR)) Disk.fs.deleteRecursively(folder(name).toPath())
        Disk.delete(vadPath())
    }

    fun deleteVoice(lang: String) {
        for (name in listOf(NATURAL, voiceName(lang))) Disk.fs.deleteRecursively(folder(name).toPath())
    }

    fun deleteAll() = Disk.fs.deleteRecursively(root().toPath())

    /** First file of a folder that ends with [ending] (some files start with the name of the model). */
    private fun find(name: String, ending: String): String {
        val file = Disk.listNames(folder(name)).firstOrNull { it.endsWith(ending) } ?: throw IOException("$ending is missing")
        return folder(name) + "/" + file
    }

    internal fun asrFiles(): SttFiles {
        val name = if (isReady(ASR)) ASR else OLD_ASR
        return SttFiles(
            vad = vadPath(),
            encoder = find(name, "encoder.int8.onnx"),
            decoder = find(name, "decoder.int8.onnx"),
            tokens = find(name, "tokens.txt"),
            canary = name == ASR,
        )
    }

    internal fun voiceFiles(lang: String): TtsFiles {
        if (isReady(NATURAL)) return TtsFiles.Supertonic(folder(NATURAL))
        val n = voiceName(lang)
        return TtsFiles.Piper(find(n, ".onnx"), folder(n) + "/tokens.txt", folder(n) + "/espeak-ng-data")
    }

    /** Downloads the speech recognition if needed. Throws when the download fails. */
    suspend fun ensureAsr() = working(ASR_KEY, ::hasLatestAsr) {
        if (!Disk.exists(vadPath())) {
            _label.value = "VAD"
            val part = vadPath() + ".part"
            download(BASE + "asr-models/silero_vad.onnx", part, 0f, 0.02f)
            Disk.fs.atomicMove(part.toPath(), vadPath().toPath())
        }
        // The archive also holds test sounds.
        pack("asr-models", ASR, 0.02f) { it.endsWith(".int8.onnx") || it.endsWith("tokens.txt") }
        Disk.fs.deleteRecursively(folder(OLD_ASR).toPath())
    }

    /** Downloads the natural voice if needed, asked for the language [lang]. Throws when the download fails. */
    suspend fun ensureVoice(lang: String) = working(lang, ::hasNaturalVoice) {
        pack("tts-models", NATURAL, 0f) { true }
        for (old in voices.values) Disk.fs.deleteRecursively(folder(old).toPath())
    }

    /** Stops the download in progress. The page that waits for it sees a cancellation. */
    fun cancel() {
        job?.cancel()
    }

    /** Stops the downloads of [what] (a key of [current]), also one that still waits for its turn. */
    fun cancel(what: String) = asked.value.forEach { (work, key) -> if (key == what) work.cancel() }

    private suspend fun working(what: String, ready: () -> Boolean, block: suspend () -> Unit) {
        val work = scope.async {
            lock.withLock {
                if (ready()) return@withLock
                job = coroutineContext[Job]
                try {
                    _progress.value = 0f
                    _current.value = what
                    block()
                    _results.tryEmit(what to true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _results.tryEmit(what to false)
                    throw e
                } finally {
                    job = null
                    _current.value = null
                    _progress.value = null
                    _label.value = ""
                }
            }
        }
        asked.update { it + (work to what) }
        work.invokeOnCompletion { asked.update { it - work } }
        if (!currentCoroutineContext().isActive) work.cancel() // given up before it was listed
        work.await()
    }

    private suspend fun pack(group: String, name: String, from: Float, keep: (String) -> Boolean) {
        if (isReady(name)) return
        _label.value = name
        val archive = folder(name) + ".tar.bz2"
        val context = currentCoroutineContext()
        try {
            download("$BASE$group/$name.tar.bz2", archive, from, from + (1 - from) * 0.8f)
            _progress.value = from + (1 - from) * 0.85f
            Disk.fs.deleteRecursively(folder(name).toPath())
            val tar = Bzip2Source(Disk.fs.source(archive.toPath()).buffer()).buffer()
            try {
                Tar.unpack(tar, folder(name)) {
                    context.ensureActive() // unpacking takes long too: it must stop with the download
                    keep(it)
                }
                context.ensureActive()
            } finally {
                tar.close()
            }
            Disk.writeAtomic(folder(name) + "/" + READY, "1")
        } finally {
            Disk.delete(archive)
            if (!isReady(name)) Disk.fs.deleteRecursively(folder(name).toPath()) // half unpacked
        }
    }

    private suspend fun download(url: String, path: String, from: Float, to: Float) {
        http.prepareGet(url).execute { res ->
            if (!res.status.isSuccess()) throw IOException("HTTP ${res.status.value}")
            val total = res.contentLength() ?: 0L
            val body = res.bodyAsChannel()
            val sink = Disk.fs.sink(path.toPath()).buffer()
            var got = 0L
            try {
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = body.readAvailable(buf, 0, buf.size)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                    got += n
                    if (total > 0) _progress.value = from + (to - from) * (got.toFloat() / total)
                }
            } finally {
                sink.close()
            }
            if (total > 0 && got != total) throw IOException("incomplete download")
        }
    }
}
