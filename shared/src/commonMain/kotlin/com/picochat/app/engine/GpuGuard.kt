package com.picochat.app.engine

import com.picochat.app.data.store.Prefs
import com.picochat.app.util.Disk

/**
 * A bad graphics driver can close the whole app while a model loads, and no error can be caught. A small file is there
 * during the load: found at the next loads, it means that the last one never ended. After two of them in a row the graphics
 * card is turned off in the settings, where the person can turn it on again.
 */
internal object GpuGuard {
    private const val MAX_CRASHES = 2
    private fun file() = Disk.dir("data") + "/engine-loading"

    fun check(setup: LlamaSetup): LlamaSetup {
        if (setup.gpu == LlamaSetup.OFF || crashes() < MAX_CRASHES) return setup
        Disk.delete(file())
        Prefs.engineGpu.set("off")
        return setup.copy(gpu = LlamaSetup.OFF)
    }

    fun <T> watch(setup: LlamaSetup, load: () -> T): T {
        if (setup.gpu == LlamaSetup.OFF) return load()
        runCatching { Disk.writeAtomic(file(), (crashes() + 1).toString()) }
        try {
            return load()
        } finally {
            Disk.delete(file())
        }
    }

    private fun crashes() = Disk.readText(file())?.trim()?.toIntOrNull() ?: 0
}
