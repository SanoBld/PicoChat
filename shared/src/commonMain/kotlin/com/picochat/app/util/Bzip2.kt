package com.picochat.app.util

import okio.Buffer
import okio.BufferedSource
import okio.IOException
import okio.Source
import okio.Timeout

/** Decompresses a .bz2 stream (the voice models are .tar.bz2). Every block's checksum is verified. */
class Bzip2Source(private val input: BufferedSource) : Source {
    private var bits = 0L
    private var bitCount = 0

    private var started = false
    private var finished = false
    private var maxBlock = 0
    private var tt = IntArray(0)

    // Output of the current block: position in the permutation and state of the run-length decoder.
    private var left = 0
    private var pos = 0
    private var last = -1
    private var same = 0
    private var pendingRun = 0
    private var expectedCrc = 0
    private var crc = 0
    private val out = ByteArray(16 * 1024)

    private fun readBits(n: Int): Int {
        while (bitCount < n) {
            bits = (bits shl 8) or (input.readByte().toLong() and 0xFF)
            bitCount += 8
        }
        bitCount -= n
        return ((bits ushr bitCount) and ((1L shl n) - 1)).toInt()
    }

    private fun readBit() = readBits(1) == 1

    override fun read(sink: Buffer, byteCount: Long): Long {
        if (byteCount == 0L) return 0
        while (true) {
            while (left == 0 && pendingRun == 0) {
                if (finished || !nextBlock()) return -1
            }
            val n = fill(minOf(byteCount, out.size.toLong()).toInt())
            if (left == 0 && pendingRun == 0 && crc.inv() != expectedCrc) throw IOException("bzip2: bad checksum")
            if (n > 0) {
                sink.write(out, 0, n)
                return n.toLong()
            }
        }
    }

    /** Writes up to [max] bytes of the block in [out]: four equal bytes are followed by a repeat count. */
    private fun fill(max: Int): Int {
        var n = 0
        while (n < max) {
            if (pendingRun > 0) {
                out[n++] = last.toByte()
                addCrc(last)
                pendingRun--
                continue
            }
            if (left == 0) break
            val entry = tt[pos]
            pos = entry ushr 8
            left--
            val b = entry and 0xFF
            if (same == 4) {
                pendingRun = b
                same = 0
                continue
            }
            same = if (same > 0 && b == last) same + 1 else 1
            last = b
            out[n++] = b.toByte()
            addCrc(b)
        }
        return n
    }

    private fun addCrc(b: Int) {
        crc = (crc shl 8) xor CRC[((crc ushr 24) xor b) and 0xFF]
    }

    private fun nextBlock(): Boolean {
        while (true) {
            if (!started) {
                if (readBits(16) != 0x425A || readBits(8) != 'h'.code) throw IOException("bzip2: not a bz2 file")
                maxBlock = (readBits(8) - '0'.code) * 100_000
                if (maxBlock !in 100_000..900_000) throw IOException("bzip2: bad header")
                tt = IntArray(maxBlock)
                started = true
            }
            val magic = (readBits(24).toLong() shl 24) or readBits(24).toLong()
            if (magic == 0x314159265359L) {
                decodeBlock()
                return true
            }
            if (magic != 0x177245385090L) throw IOException("bzip2: bad block")
            readBits(16)
            readBits(16) // checksum of the stream, already covered by the blocks
            bitCount -= bitCount % 8
            started = false
            if (bitCount == 0 && input.exhausted()) {
                finished = true
                return false
            }
        }
    }

    private fun decodeBlock() {
        expectedCrc = (readBits(16) shl 16) or readBits(16)
        crc = -1
        if (readBit()) throw IOException("bzip2: old randomised format")
        val origin = readBits(24)

        // symbols used in the block
        val ranges = readBits(16)
        val symbols = IntArray(256)
        var symbolCount = 0
        for (i in 0 until 16) {
            if (ranges and (0x8000 ushr i) == 0) continue
            val used = readBits(16)
            for (j in 0 until 16) if (used and (0x8000 ushr j) != 0) symbols[symbolCount++] = i * 16 + j
        }
        if (symbolCount == 0) throw IOException("bzip2: empty block")
        val alphabet = symbolCount + 2

        // which Huffman table is used for each group of 50 symbols
        val tableCount = readBits(3)
        val selectorCount = readBits(15)
        if (tableCount !in 2..6 || selectorCount == 0) throw IOException("bzip2: bad tables")
        val order = IntArray(tableCount) { it }
        val selectors = IntArray(selectorCount) {
            var j = 0
            while (readBit()) if (++j >= tableCount) throw IOException("bzip2: bad selector")
            val t = order[j]
            for (k in j downTo 1) order[k] = order[k - 1]
            order[0] = t
            t
        }
        val tables = Array(tableCount) {
            var len = readBits(5)
            Huffman(IntArray(alphabet) {
                while (true) {
                    if (len !in 1..20) throw IOException("bzip2: bad code length")
                    if (!readBit()) break
                    len += if (readBit()) -1 else 1
                }
                len
            })
        }

        // Huffman + move to front + zero runs
        val counts = IntArray(256)
        var size = 0
        var group = 0
        var inGroup = 0
        var table = tables[selectors[0]]
        var run = 0
        var runBit = 1
        while (true) {
            if (inGroup == 50) {
                if (++group >= selectorCount) throw IOException("bzip2: missing selector")
                table = tables[selectors[group]]
                inGroup = 0
            }
            inGroup++
            val s = readSymbol(table)
            if (s <= 1) { // RUNA, RUNB
                if (runBit > maxBlock * 2) throw IOException("bzip2: bad run")
                run += runBit shl s
                runBit = runBit shl 1
                continue
            }
            if (run > 0) {
                if (size + run > maxBlock) throw IOException("bzip2: block too big")
                val b = symbols[0]
                counts[b] += run
                repeat(run) { tt[size++] = b }
                run = 0
                runBit = 1
            }
            if (s == alphabet - 1) break
            if (size >= maxBlock) throw IOException("bzip2: block too big")
            val b = symbols[s - 1]
            symbols.copyInto(symbols, 1, 0, s - 1)
            symbols[0] = b
            counts[b]++
            tt[size++] = b
        }
        if (origin >= size) throw IOException("bzip2: bad origin")

        // inverse Burrows-Wheeler transform: the high 24 bits of tt become the "next" links
        var sum = 0
        for (i in 0 until 256) {
            val c = counts[i]
            counts[i] = sum
            sum += c
        }
        for (i in 0 until size) {
            val b = tt[i] and 0xFF
            tt[counts[b]] = tt[counts[b]] or (i shl 8)
            counts[b]++
        }
        pos = tt[origin] ushr 8
        left = size
        last = -1
        same = 0
    }

    private fun readSymbol(h: Huffman): Int {
        var len = h.minLen
        var code = readBits(len)
        while (code > h.limit[len]) {
            if (++len > h.maxLen) throw IOException("bzip2: bad code")
            code = (code shl 1) or readBits(1)
        }
        val i = code - h.base[len]
        if (i !in h.perm.indices) throw IOException("bzip2: bad code")
        return h.perm[i]
    }

    private class Huffman(lengths: IntArray) {
        val minLen = lengths.min()
        val maxLen = lengths.max()
        /** Symbols sorted by code. */
        val perm = IntArray(lengths.size)
        /** Biggest code of each length (-1 = none). */
        val limit = IntArray(maxLen + 1) { -1 }
        /** code - base = index in [perm]. */
        val base = IntArray(maxLen + 1)

        init {
            var i = 0
            var code = 0
            for (len in minLen..maxLen) {
                base[len] = code - i
                for (s in lengths.indices) {
                    if (lengths[s] == len) {
                        perm[i++] = s
                        code++
                    }
                }
                limit[len] = code - 1
                code = code shl 1
            }
        }
    }

    override fun timeout(): Timeout = input.timeout()
    override fun close() = input.close()

    private companion object {
        val CRC = IntArray(256) { i ->
            var c = i shl 24
            repeat(8) { c = if (c < 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }
            c
        }
    }
}
