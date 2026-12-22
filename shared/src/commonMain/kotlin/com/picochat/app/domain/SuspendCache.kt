package com.picochat.app.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Small in-memory cache for network lookups. A failed lookup counts as "nothing found". */
internal class SuspendCache<T : Any?>(private val maxSize: Int = 300) {
    private class Box<T>(val value: T?)

    private val lock = Mutex()
    private val done = LinkedHashMap<String, Box<T>>()

    suspend fun get(key: String, load: suspend () -> T?): T? {
        lock.withLock { done[key] }?.let { return it.value }
        val value = try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        lock.withLock {
            if (done.size >= maxSize) done.remove(done.keys.first())
            done[key] = Box(value)
        }
        return value
    }
}
