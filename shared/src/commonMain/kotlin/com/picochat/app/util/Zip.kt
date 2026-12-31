package com.picochat.app.util

import okio.Buffer
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.openZip

/** Small zip files in memory: enough for docx, xlsx, pptx and odt. */
object Zip {
    /** Longest entry read, so that a hostile file cannot fill the memory. */
    private const val MAX_ENTRY = 32L * 1024 * 1024

    /** Most entries looked at in one archive. */
    private const val MAX_ENTRIES = 4000

    /** One open archive: the names of its files and a reader for each of them. */
    class Archive internal constructor(val names: List<String>, private val zip: FileSystem) {
        fun bytes(name: String): ByteArray? {
            val path = "/$name".toPath()
            if (!zip.exists(path)) return null
            return zip.read(path) {
                val out = Buffer()
                do {
                    val n = if (out.size < MAX_ENTRY) read(out, 64 * 1024L) else -1L
                } while (n >= 0)
                out.readByteArray()
            }
        }

        fun text(name: String): String? = bytes(name)?.decodeToString()

        /** Size of an entry once unpacked. */
        fun size(name: String): Long = zip.metadataOrNull("/$name".toPath())?.size ?: 0L
    }

    fun <T> open(bytes: ByteArray, block: (Archive) -> T): T {
        val tmp = "${Disk.dir("cache")}/${newId()}.zip".toPath()
        try {
            Disk.fs.write(tmp) { write(bytes) }
            val zip = Disk.fs.openZip(tmp)
            val names = zip.listRecursively("/".toPath()).take(MAX_ENTRIES).filter { zip.metadataOrNull(it)?.isDirectory != true }
                .map { it.toString().replace('\\', '/').trimStart('/') }.toList()
            return block(Archive(names, zip))
        } finally {
            Disk.fs.delete(tmp, mustExist = false)
        }
    }

    /** Entry names (no leading slash) and a reader for their text. */
    fun <T> read(bytes: ByteArray, block: (names: List<String>, text: (String) -> String?) -> T): T =
        open(bytes) { zip -> block(zip.names) { zip.text(it) } }

    /** Zip file with the texts of [files], stored without compression. */
    fun build(files: Map<String, String>): ByteArray = pack(files.map { it.key to it.value.encodeToByteArray() })

    /** Zip file with [files] in this order, stored without compression. */
    fun pack(files: List<Pair<String, ByteArray>>): ByteArray {
        val out = Buffer()
        val directory = Buffer()
        for ((name, data) in files) {
            val n = name.encodeUtf8()
            val offset = out.size.toInt()
            val crc = crc32(data)
            fun Buffer.common() {
                writeShortLe(20) // version needed
                writeShortLe(0x0800) // names are UTF-8
                writeShortLe(0) // stored
                writeShortLe(0) // time
                writeShortLe(0x21) // 1980-01-01
                writeIntLe(crc)
                writeIntLe(data.size)
                writeIntLe(data.size)
                writeShortLe(n.size)
                writeShortLe(0)
            }
            out.writeIntLe(0x04034b50)
            out.common()
            out.write(n).write(data)
            directory.writeIntLe(0x02014b50)
            directory.writeShortLe(20)
            directory.common()
            directory.writeShortLe(0) // comment
            directory.writeShortLe(0) // disk
            directory.writeShortLe(0) // internal attributes
            directory.writeIntLe(0) // external attributes
            directory.writeIntLe(offset)
            directory.write(n)
        }
        val start = out.size.toInt()
        val length = directory.size.toInt()
        out.write(directory, directory.size)
        out.writeIntLe(0x06054b50)
        out.writeIntLe(0) // disks
        out.writeShortLe(files.size)
        out.writeShortLe(files.size)
        out.writeIntLe(length)
        out.writeIntLe(start)
        out.writeShortLe(0)
        return out.readByteArray()
    }

    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    internal fun crc32(bytes: ByteArray): Int {
        var c = -1
        for (b in bytes) c = table[(c xor b.toInt()) and 0xff] xor (c ushr 8)
        return c.inv()
    }
}
