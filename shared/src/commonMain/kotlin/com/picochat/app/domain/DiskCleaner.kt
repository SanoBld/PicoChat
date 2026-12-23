package com.picochat.app.domain

import com.picochat.app.data.model.Conversation
import com.picochat.app.util.Disk
import okio.Path.Companion.toPath

/** Removes files that nothing uses any more. Called at startup, once the chats are loaded. */
internal object DiskCleaner {
    fun run(chats: List<Conversation>) {
        // Screenshots of the assistant and files already given to another app: needed only while the app runs.
        empty("files") { it.startsWith("lens_") }
        empty("share")
        empty("cache") { it.endsWith(".zip") }
        // Pictures of deleted chats. Without any chat, the list may have failed to load: nothing is deleted.
        if (chats.isEmpty()) return
        val used = chats.flatMap { it.messages }.flatMap { it.cards }.mapNotNull(Pictures::nameOf).toSet()
        empty(Pictures.FOLDER) { it !in used }
    }

    private fun empty(folder: String, which: (String) -> Boolean = { true }) {
        val dir = Disk.dir(folder)
        Disk.listNames(dir).filter(which).forEach { runCatching { Disk.fs.deleteRecursively("$dir/$it".toPath()) } }
    }
}
