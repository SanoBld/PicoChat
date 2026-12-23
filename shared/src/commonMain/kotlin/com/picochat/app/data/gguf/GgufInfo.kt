package com.picochat.app.data.gguf

import com.picochat.app.util.Disk
import okio.BufferedSource
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/** What the header of a GGUF file says about the model. Zero = not written. */
data class GgufInfo(
    val architecture: String,
    val layers: Int = 0,
    /** Longest conversation the model was trained for, in tokens. */
    val contextLength: Int = 0,
    /** Bytes the conversation takes in memory for one token, not compressed. */
    val cacheBytesPerToken: Long = 0,
    /** Above 0: a mixture of experts, where only a small part of the model works for each word. */
    val experts: Int = 0,
    /** Tables read from the disk when needed (Gemma 4, Qwen 4): they do not have to fit in memory. */
    val lazyBytes: Long = 0,
    /** How the makers advise to pick the words, "temp", "top_k", "top_p", "min_p", "penalty_repeat". Often empty. */
    val sampling: Map<String, Double> = emptyMap(),
)

/** Reads the start of a GGUF file: https://github.com/ggml-org/ggml/blob/master/docs/gguf.md */
object GgufReader {
    private const val MAGIC = 0x46554747 // "GGUF"
    private const val STRING = 8
    private const val ARRAY = 9
    private const val MAX_ITEMS = 10_000_000L
    private const val SAMPLING = "general.sampling."
    private const val LAZY_TENSOR = "per_layer_token_embd.weight"

    /** Null when the file is not a GGUF this version understands. */
    fun read(path: String): GgufInfo? = runCatching {
        Disk.fs.source(path.toPath()).buffer().use { read(it, Disk.size(path)) }
    }.getOrNull()

    /** Bytes of the tables read when needed in one file of a model. */
    fun lazyBytes(path: String): Long = read(path)?.lazyBytes ?: 0L

    internal fun read(source: BufferedSource, fileSize: Long): GgufInfo? {
        if (source.readIntLe() != MAGIC || source.readIntLe() < 2) return null
        val tensors = source.readLongLe()
        val entries = source.readLongLe()
        if (tensors !in 0..MAX_ITEMS || entries !in 0..MAX_ITEMS) return null
        val values = mutableMapOf<String, Any>()
        for (i in 0 until entries) {
            val key = source.readText()
            source.readValue(source.readIntLe(), keep = !key.startsWith("tokenizer."))?.let { values[key] = it }
        }
        return describe(values, lazyBytes(source, tensors, fileSize))
    }

    private fun lazyBytes(source: BufferedSource, tensors: Long, fileSize: Long): Long {
        val offsets = mutableListOf<Long>()
        var lazy = -1L
        for (i in 0 until tensors) {
            val name = source.readText()
            source.skip(source.readIntLe() * 8L + 4) // dimensions, type
            val offset = source.readLongLe()
            offsets += offset
            if (name == LAZY_TENSOR) lazy = offset
        }
        if (lazy < 0) return 0
        // The last tensor ends with the file. The header, a few megabytes at most, is counted with it.
        return (offsets.filter { it > lazy }.minOrNull() ?: fileSize) - lazy
    }

    private fun describe(values: Map<String, Any>, lazyBytes: Long): GgufInfo {
        val arch = values["general.architecture"] as? String ?: ""
        fun number(key: String): Long = when (val v = values["$arch.$key"]) {
            is Long -> v
            is List<*> -> v.maxOfOrNull { it as? Long ?: 0L } ?: 0L
            else -> 0L
        }

        val layers = number("block_count")
        val heads = number("attention.head_count")
        val headSize = if (heads > 0) number("embedding_length") / heads else 0L
        val keySize = number("attention.key_length").takeIf { it > 0 } ?: headSize
        val valueSize = number("attention.value_length").takeIf { it > 0 } ?: headSize
        // Some models have a different number of heads in each layer.
        val perLayer = values["$arch.attention.head_count_kv"] as? List<*>
        val allHeads = perLayer?.sumOf { it as? Long ?: 0L }
            ?: ((number("attention.head_count_kv").takeIf { it > 0 } ?: heads) * layers)
        // Hybrid models (Qwen 3.5) only remember every word in one layer out of a few.
        val interval = number("full_attention_interval").coerceAtLeast(1)
        return GgufInfo(
            architecture = arch,
            layers = layers.toInt(),
            contextLength = number("context_length").coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            cacheBytesPerToken = allHeads * (keySize + valueSize) * 2 / interval,
            experts = number("expert_count").toInt(),
            lazyBytes = lazyBytes,
            sampling = values.filterKeys { it.startsWith(SAMPLING) }
                .mapNotNull { (key, value) -> (value as? Number)?.let { key.removePrefix(SAMPLING) to it.toDouble() } }.toMap(),
        )
    }

    private fun BufferedSource.readText(): String {
        val length = readLongLe()
        require(length in 0..MAX_ITEMS)
        return readUtf8(length)
    }

    /** Whole numbers as Long, decimal numbers as Float, texts, and short lists of whole numbers. Null for the rest, which is skipped. */
    private fun BufferedSource.readValue(type: Int, keep: Boolean): Any? = when (type) {
        0 -> readByte().toLong() and 0xFF
        1, 7 -> readByte().toLong()
        2 -> readShortLe().toLong() and 0xFFFF
        3 -> readShortLe().toLong()
        4 -> readIntLe().toLong() and 0xFFFFFFFFL
        5 -> readIntLe().toLong()
        6 -> Float.fromBits(readIntLe())
        STRING -> {
            val length = readLongLe()
            require(length >= 0)
            if (keep && length <= 1024) readUtf8(length) else skip(length).let { null }
        }
        ARRAY -> {
            val item = readIntLe()
            val count = readLongLe()
            require(count in 0..MAX_ITEMS)
            if (keep && count <= 4096 && item != STRING && item != ARRAY) {
                List(count.toInt()) { readValue(item, true) as? Long }
            } else {
                for (i in 0 until count) readValue(item, false)
                null
            }
        }
        10, 11 -> readLongLe()
        12 -> skip(8).let { null }
        else -> throw IllegalArgumentException("Unknown GGUF value type $type")
    }
}
