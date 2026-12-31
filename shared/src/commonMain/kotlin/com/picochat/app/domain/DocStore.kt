package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.util.Disk
import okio.Path.Companion.toPath

/**
 * The files of the messages: the documents attached to a question (to open them again, and change them), and the ones
 * the app changed for an answer. Kept by the date of the message, which a copy of a chat keeps too.
 */
internal object DocStore {
    /** Bigger files are read but not kept. */
    private const val MAX_KEPT = 40L * 1024 * 1024

    private fun safe(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").takeLast(120).ifEmpty { "file" }

    private fun folder(message: ChatMessage) = "files/" + message.createdAt.filter { it.isLetterOrDigit() }

    private fun path(message: ChatMessage, name: String) = "${Disk.dir(folder(message))}/${safe(name)}"

    fun put(message: ChatMessage, name: String, bytes: ByteArray) {
        if (bytes.size > MAX_KEPT) return
        runCatching { Disk.fs.write(path(message, name).toPath()) { write(bytes) } }
    }

    /** The path of a kept file, null when it was not kept (or belongs to another device). */
    fun find(message: ChatMessage, name: String): String? = runCatching { path(message, name).takeIf(Disk::exists) }.getOrNull()

    fun bytes(path: String): ByteArray? = runCatching { Disk.fs.read(path.toPath()) { readByteArray() } }.getOrNull()

    /** Removes the files of messages that no longer exist. */
    fun keepOnly(messages: Sequence<ChatMessage>) {
        runCatching {
            val alive = messages.flatMap { sequenceOf(it) + it.versions.asSequence() }.map { folder(it).substringAfter('/') }.toSet()
            val root = Disk.dir("files")
            Disk.listNames(root).filter { it !in alive }.forEach { Disk.fs.deleteRecursively("$root/$it".toPath()) }
        }
    }
}
