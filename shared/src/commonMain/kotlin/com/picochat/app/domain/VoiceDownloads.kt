package com.picochat.app.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Queue of the voice models being downloaded. It lives as long as the app: leaving the page (or the
 * introduction) that started a download does not stop it. Start and cancel from the main thread.
 */
object VoiceDownloads {
    enum class State { WAITING, RUNNING, FAILED }

    data class Task(val state: State, val error: String = "")

    /** Key of the speech recognition. The key of a voice is its language code. */
    const val ASR = "asr"
    /** Key of the more precise recognition. */
    const val PRECISE = SherpaModels.PRECISE_KEY

    private val _tasks = MutableStateFlow<Map<String, Task>>(emptyMap())
    /** By key. A finished item leaves the map. The share done of the running one is [SherpaModels.progress]. */
    val tasks: StateFlow<Map<String, Task>> = _tasks

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val turn = Mutex() // one at a time, in the order they were asked
    private val jobs = mutableMapOf<String, Job>()

    fun isReady(key: String): Boolean = when (key) {
        ASR -> SherpaModels.hasAsr()
        PRECISE -> SherpaModels.hasPreciseAsr()
        else -> SherpaModels.hasVoice(key)
    }

    /** Does nothing when it is already waiting or running. */
    fun start(key: String) {
        val now = _tasks.value[key]
        if (now != null && now.state != State.FAILED) return
        _tasks.update { it + (key to Task(State.WAITING)) }
        jobs[key] = scope.launch {
            turn.withLock {
                currentCoroutineContext().ensureActive()
                _tasks.update { it + (key to Task(State.RUNNING)) }
                val failure = try {
                    when (key) {
                        ASR -> SherpaModels.ensureAsr()
                        PRECISE -> SherpaModels.ensurePreciseAsr()
                        else -> SherpaModels.ensureVoice(key)
                    }
                    null
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive() // cancelled from here: [cancel] has removed the item
                    null // cancelled from elsewhere
                } catch (e: Exception) {
                    Task(State.FAILED, e.message.orEmpty())
                }
                _tasks.update { if (failure == null) it - key else it + (key to failure) }
            }
        }
    }

    fun cancel(key: String) {
        jobs.remove(key)?.cancel()
        SherpaModels.cancel(key) // the download itself goes on without the one who asked for it
        _tasks.update { it - key }
    }
}
