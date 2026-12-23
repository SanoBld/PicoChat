package com.picochat.app.domain

import com.picochat.app.data.gguf.GgufInfo
import com.picochat.app.data.gguf.GgufReader
import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.HfFileInfo
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.recommendedModels
import com.picochat.app.data.store.Prefs
import com.picochat.app.util.platformName

/** How a model runs on a device. [key]: full sentence, [shortKey]: a word or two for a list. */
enum class Fit(val key: String, val shortKey: String) {
    GOOD("store_fits", "fit_good"),
    /** Fits when the other apps are closed. */
    TIGHT("store_tight", "fit_tight"),
    /** Bigger than the memory: parts of it are read from the disk again and again. */
    SLOW("store_slow", "fit_slow"),
    TOO_BIG("store_toobig", "fit_toobig"),
}

/** Memory of a device, and what an AI can take of it. */
data class DeviceMemory(val ramGb: Double, val mobile: Boolean) {
    /** The system and the other apps keep the rest. A phone closes an app that takes too much. */
    val comfortable: Long get() = gb(if (mobile) ramGb * 0.6 else maxOf(ramGb * 0.7, ramGb - 8))
    val limit: Long get() = gb(if (mobile) ramGb * 0.75 else maxOf(ramGb * 0.85, ramGb - 3))
    val disk: Long get() = if (mobile) 0 else gb(ramGb * 2)

    private fun gb(n: Double) = (n * GB).toLong()

    companion object {
        const val GB = 1024L * 1024 * 1024

        /** Null when the system does not tell its memory. */
        fun ofThisDevice(): DeviceMemory? = DeviceSpecs.ramGb()?.let { DeviceMemory(it, platformName == "android" || platformName == "ios") }
    }
}

/** Tells whether a model fits in the memory, and how long a conversation it can hold there. */
object ModelFit {
    private const val MB = 1024L * 1024

    /** Working memory of the engine, besides the model and the conversation. */
    private const val WORK = 400 * MB

    /** Size from which the engine compresses the memory of the conversation, unless told otherwise. */
    private const val COMPRESSED_FROM = 128 * MB

    /** Memory of the conversation for one token, for a model whose file is not here yet. */
    private const val USUAL_CACHE = 100L * 1024

    /** Conversation counted when a model is judged before its download. */
    private const val USUAL_CONTEXT = 4096
    private const val SMALLEST_CONTEXT = 2048
    private val memorySizes = listOf(2, 3, 4, 6, 8, 12, 16, 24, 32, 48, 64, 96, 128, 192, 256)

    /** Memory for a model of [weights] bytes (without what is read when needed) and a conversation of [context] tokens. */
    fun need(weights: Long, context: Int = USUAL_CONTEXT, cachePerToken: Long = USUAL_CACHE): Long = weights + WORK + cachePerToken * context

    fun judge(weights: Long, memory: DeviceMemory, context: Int = USUAL_CONTEXT, cachePerToken: Long = USUAL_CACHE): Fit {
        val need = need(weights, context, cachePerToken)
        return when {
            need <= memory.comfortable -> Fit.GOOD
            need <= memory.limit -> Fit.TIGHT
            need <= memory.disk -> Fit.SLOW
            else -> Fit.TOO_BIG
        }
    }

    // ---- Before the download

    val RecommendedModel.weights: Long get() = (approxMb - lazyMb) * MB

    /** Memory to buy for [model] to run well, in GB. */
    fun ramFor(model: RecommendedModel, mobile: Boolean): Int =
        memorySizes.firstOrNull { judge(model.weights, DeviceMemory(it.toDouble(), mobile)) == Fit.GOOD } ?: memorySizes.last()

    /** Tables of the models of [repo] that stay on the disk. */
    private fun lazyBytes(repo: String): Long = (recommendedModels.firstOrNull { it.repo == repo }?.lazyMb ?: 0) * MB

    fun of(repo: String, file: HfFileInfo, memory: DeviceMemory): Fit = judge((file.sizeBytes - lazyBytes(repo)).coerceAtLeast(0), memory)

    /** The usual file of a repo, or the best smaller one when only that one fits in the memory. */
    fun pick(repo: String, files: List<HfFileInfo>, memory: DeviceMemory?): HfFileInfo? {
        val usual = HfService.pickDefault(files) ?: return null
        if (memory == null || of(repo, usual, memory) == Fit.GOOD) return usual
        return files.filter { !it.isExtra && it.sizeBytes < usual.sizeBytes && it.quantBits in 2..4 && of(repo, it, memory) == Fit.GOOD }
            .maxByOrNull { it.sizeBytes } ?: usual
    }

    /** True when [pick] would probably find a lighter file: the 2-bit files weigh about 60 % of the usual ones. */
    fun hasLighterFit(model: RecommendedModel, memory: DeviceMemory): Boolean =
        judge(model.weights, memory) != Fit.GOOD && judge(model.weights * 6 / 10, memory) == Fit.GOOD

    // ---- Installed

    private val headers = mutableMapOf<String, GgufInfo?>()

    /** Header of the file, read once. Takes a moment: not on the main thread. */
    fun info(model: InstalledModel): GgufInfo? {
        val key = "${model.path}:${model.sizeBytes}"
        if (key !in headers) {
            headers[key] = GgufReader.read(model.path)?.let { first ->
                first.copy(lazyBytes = first.lazyBytes + model.otherFiles.sumOf(GgufReader::lazyBytes))
            }
        }
        return headers[key]
    }

    private fun weights(model: InstalledModel) = (model.sizeBytes - (info(model)?.lazyBytes ?: 0)).coerceAtLeast(0)

    /** The engine compresses the conversation from 16 to 8.5 bits, by itself when it is long (pico_llama_load). */
    private fun cachePerToken(model: InstalledModel, context: Int): Long {
        val plain = info(model)?.cacheBytesPerToken?.takeIf { it > 0 } ?: USUAL_CACHE
        val compressed = when (Prefs.engineKvCompress.value) {
            "on" -> true
            "off" -> false
            else -> plain * context > COMPRESSED_FROM
        }
        return if (compressed) plain * 17 / 32 else plain
    }

    fun need(model: InstalledModel, context: Int): Long = need(weights(model), context, cachePerToken(model, context))

    fun of(model: InstalledModel, memory: DeviceMemory, context: Int = context(model, memory = memory)): Fit =
        judge(weights(model), memory, context, cachePerToken(model, context))

    /**
     * Length of the conversation really used with [model]: the [wanted] one, unless the model was not made for it or the
     * memory is too small. A shorter conversation is better than an app closed by the system.
     */
    fun context(model: InstalledModel, wanted: Int = Prefs.contextSize.value, memory: DeviceMemory? = DeviceMemory.ofThisDevice()): Int {
        val trained = info(model)?.contextLength?.takeIf { it > 0 } ?: Int.MAX_VALUE
        var context = minOf(wanted, trained)
        if (memory == null) return context
        while (context / 2 >= SMALLEST_CONTEXT && need(model, context) > memory.comfortable) context /= 2
        return context
    }
}
