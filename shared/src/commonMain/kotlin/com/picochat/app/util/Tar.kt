package com.picochat.app.util

import okio.BufferedSource
import okio.IOException
import okio.Path.Companion.toPath
import okio.buffer

object Tar {
    private const val BLOCK = 512L

    /**
     * Unpacks the files of a .tar in [folder], without the archive's own first folder.
     * [keep] gets the path without that folder and tells if the file is wanted.
     */
    fun unpack(tar: BufferedSource, folder: String, keep: (String) -> Boolean = { true }) {
        var longName: String? = null
        while (true) {
            if (!tar.request(BLOCK)) return
            val h = tar.readByteArray(BLOCK)
            if (h.all { it == 0.toByte() }) return
            val size = octal(h, 124, 12)
            val padding = (BLOCK - size % BLOCK) % BLOCK
            when (h[156].toInt().toChar()) {
                'L' -> longName = tar.readUtf8(size).trimEnd('\u0000')
                'x' -> longName = paxPath(tar.readUtf8(size)) ?: longName
                '0', '\u0000' -> {
                    val prefix = if (text(h, 257, 5) == "ustar" && h[262] == 0.toByte()) text(h, 345, 155) else ""
                    val name = longName ?: if (prefix.isEmpty()) text(h, 0, 100) else "$prefix/" + text(h, 0, 100)
                    longName = null
                    val parts = name.split('/').filter { it.isNotEmpty() && it != "." }.drop(1)
                    if (".." in parts) throw IOException("tar: bad path")
                    val path = parts.joinToString("/")
                    if (path.isNotEmpty() && keep(path)) write(tar, "$folder/$path", size) else tar.skip(size)
                }
                else -> { // folders and links
                    longName = null
                    tar.skip(size)
                }
            }
            tar.skip(padding)
        }
    }

    private fun write(tar: BufferedSource, path: String, size: Long) {
        val p = path.toPath()
        p.parent?.let { Disk.fs.createDirectories(it) }
        val sink = Disk.fs.sink(p).buffer()
        try {
            sink.write(tar, size)
        } finally {
            sink.close()
        }
    }

    private fun text(b: ByteArray, from: Int, len: Int): String {
        var end = from
        while (end < from + len && b[end] != 0.toByte()) end++
        return b.decodeToString(from, end)
    }

    private fun octal(b: ByteArray, from: Int, len: Int): Long =
        text(b, from, len).trim().ifEmpty { "0" }.toLongOrNull(8) ?: throw IOException("tar: bad size")

    /** "27 path=folder/file\n" records of the pax header. */
    private fun paxPath(records: String): String? =
        records.lineSequence().firstOrNull { it.substringAfter(' ').startsWith("path=") }?.substringAfter("path=")
}
