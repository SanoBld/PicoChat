package com.picochat.app.data.model

import kotlinx.serialization.Serializable

private val quantRegex = Regex("(I?Q\\d(?:_[A-Z0-9]+)*|BF16|F16|F32)", RegexOption.IGNORE_CASE)

/** "model-Q4_K_M.gguf" -> "Q4_K_M" ("" if none). */
fun quantOf(fileName: String): String = quantRegex.findAll(fileName).lastOrNull()?.value?.uppercase() ?: ""

private val splitRegex = Regex("-(\\d{5})-of-(\\d{5})(?=\\.gguf$)", RegexOption.IGNORE_CASE)

/** Big models are cut in files that end with "-00001-of-00003.gguf". This is the name without it, the same for every piece. */
fun withoutSplit(fileName: String): String = fileName.replace(splitRegex, "")

/** Number of this piece and how many there are, or null for a model in one file. */
fun splitOf(fileName: String): Pair<Int, Int>? = splitRegex.find(fileName)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }

/** Every piece of the model that [fileName] belongs to, or just that name. */
fun splitFiles(fileName: String): List<String> {
    val count = splitOf(fileName)?.second ?: return listOf(fileName)
    fun p(n: Int) = "$n".padStart(5, '0')
    return (1..count).map { fileName.replace(splitRegex, "-${p(it)}-of-${p(count)}") }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    val decimals = if (i >= 3) 1 else 0
    return "${roundTo(v, decimals)} ${units[i]}"
}

private fun roundTo(v: Double, decimals: Int): String {
    var factor = 1.0
    repeat(decimals) { factor *= 10 }
    val r = kotlin.math.round(v * factor) / factor
    return if (decimals == 0) r.toLong().toString() else r.toString()
}

/** A model file stored on the device. */
@Serializable
data class InstalledModel(
    /** "<repo>/<fileName>" or "local/<fileName>". */
    val id: String,
    val repo: String = "local",
    val fileName: String,
    val path: String,
    val sizeBytes: Long = 0,
    val addedAt: String = "",
) {
    val displayName: String
        get() = withoutSplit(fileName).removeSuffix(".gguf").removeSuffix(".GGUF")

    /** Paths of the pieces after the first one, for a model cut in several files. */
    val otherFiles: List<String> get() = splitFiles(path).drop(1)
    val quant: String get() = quantOf(fileName)
}

/** A repo found on Hugging Face. */
data class HfModelSummary(
    val id: String,
    val downloads: Long,
    val likes: Long,
    val pipelineTag: String,
    /** The author asks to accept terms first: a token is needed. */
    val gated: Boolean = false,
) {
    val author: String get() = id.substringBefore('/', "")
    val name: String get() = id.substringAfter('/')
}

/** One .gguf file of a repo. */
data class HfFileInfo(
    /** The first piece when there are several. */
    val name: String,
    /** All the pieces together. */
    val sizeBytes: Long,
    /** The files of a model cut in pieces, in order. Empty for a single file. */
    val parts: List<HfPart> = emptyList(),
) {
    val quant: String get() = quantOf(name)
    /** Bits of each number of the model: fewer = lighter and less precise. 0 when the name does not tell. */
    val quantBits: Int get() = Regex("^I?Q(\\d)").find(quant)?.groupValues?.get(1)?.toInt() ?: 0
    val isProjector: Boolean get() = name.contains("mmproj", ignoreCase = true)

    /** A file that goes with a model but does not answer alone: projector, draft model ("MTP") or notes of the compression. */
    val isExtra: Boolean
        get() = isProjector || name.startsWith("MTP/", ignoreCase = true) ||
            name.substringAfterLast('/').let { it.startsWith("mtp-", ignoreCase = true) || it.startsWith("imatrix", ignoreCase = true) }
}

/** One file of a model cut in pieces. */
@Serializable
data class HfPart(val name: String, val sizeBytes: Long)
