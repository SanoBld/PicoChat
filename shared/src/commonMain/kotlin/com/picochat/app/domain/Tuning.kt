package com.picochat.app.domain

import com.picochat.app.AppContainer
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.gguf.GgufInfo
import com.picochat.app.data.store.Pref
import com.picochat.app.data.store.Prefs
import com.picochat.app.engine.Sampling

/** How much the AI works on an answer. [ULTRA] is only used when the person asks for it. */
enum class Effort(val id: String) {
    ECO("eco"),
    BALANCED("balanced"),
    MAX("max"),
    ULTRA("ultra");

    /** Chosen by the person. The numbers that were set by hand become automatic again: they follow the effort. */
    fun apply() {
        Prefs.effort.set(id)
        resetNumbers()
    }

    companion object {
        /** The one chosen in the settings, null when it is automatic. */
        fun chosen(): Effort? = entries.firstOrNull { it.id == Prefs.effort.value }

        fun automatic() {
            Prefs.effort.resetToDefault()
            resetNumbers()
        }

        private fun resetNumbers() = listOf(Prefs.temperature, Prefs.maxTokens, Prefs.contextSize).forEach { it.resetToDefault() }
    }
}

/** What an answer is written with. */
data class Tuned(
    val effort: Effort,
    val temperature: Double,
    val topK: Int,
    val topP: Double,
    val minP: Double,
    val repeatPenalty: Double,
    val maxTokens: Int,
    val contextTokens: Int,
    /** Memories sent to the AI, 0 = all. */
    val memories: Int,
    /** Web pages for one search, 0 = no limit. */
    val webSources: Int,
    /** Three questions suggested after the answer. */
    val followUps: Boolean,
) {
    val sampling get() = Sampling(topK, topP.toFloat(), minP.toFloat(), repeatPenalty.toFloat(), Prefs.seed.value)
}

/** The AI, as the recommendations see it. */
data class TunedModel(
    val name: String,
    val sizeBytes: Long = 0,
    val info: GgufInfo? = null,
    val fit: Fit? = null,
    val cloud: Boolean = false,
    /** Longest conversation of a cloud model. The one of a local model is in [info]. */
    val cloudContext: Int = 0,
    val small: Boolean = false,
) {
    /** What is read in memory for each word: this decides the speed. An expert model only uses a small part of itself. */
    val activeBytes: Long get() = if ((info?.experts ?: 0) > 0) sizeBytes / 6 else sizeBytes
}

/** What the settings show. [model]: the AI in use, null when there is none yet. */
data class Recommendation(
    val model: TunedModel?,
    /** With every setting on automatic. */
    val best: Tuned,
    /** With the effort chosen by the person: the automatic value of the other settings. */
    val forEffort: Tuned,
)

/**
 * The recommended value of every setting for the AI and the device in use, and the value to really use: the recommended
 * one, unless the person set another. Nothing else reads these settings from Prefs.
 */
object Tuning {
    private const val GB = DeviceMemory.GB
    private const val CLOUD_CONTEXT = 128_000

    /** Makers' advice for answers without long thoughts, when the file does not say. First match on the name or the architecture. */
    private val advice = listOf(
        // https://unsloth.ai/docs/models/gpt-oss-how-to-run-and-fine-tune
        listOf("gpt-oss", "gpt_oss") to Advice(1.0, 0, 1.0),
        // https://unsloth.ai/docs/models/gemma-4
        listOf("gemma") to Advice(1.0, 64, 0.95),
        // https://unsloth.ai/docs/models/qwen3.5
        listOf("qwen") to Advice(0.7, 20, 0.8),
        // https://huggingface.co/mistralai/Ministral-3-14B-Instruct-2512-GGUF
        listOf("ministral") to Advice(0.1, 40, 0.95),
    )

    private class Advice(val temperature: Double, val topK: Int, val topP: Double)

    /** The settings to use for an answer. [hard]: the question deserves more work, when the effort is automatic. */
    internal fun of(model: AnswerModel, hard: Boolean = false): Tuned {
        val memory = DeviceMemory.ofThisDevice()
        val described = describe(model, memory)
        val best = recommend(described, memory, Effort.chosen(), saving = isSaving(), hard = hard)
        val wanted = best.copy(
            temperature = Prefs.temperature.or(best.temperature),
            topK = Prefs.topK.or(best.topK),
            topP = Prefs.topP.or(best.topP),
            minP = Prefs.minP.or(best.minP),
            repeatPenalty = Prefs.repeatPenalty.or(best.repeatPenalty),
            maxTokens = Prefs.maxTokens.or(best.maxTokens),
            contextTokens = Prefs.contextSize.or(best.contextTokens),
            memories = if (Prefs.unlimited.value) 0 else Prefs.memoryLimit.or(best.memories),
            webSources = if (Prefs.unlimited.value) 0 else Prefs.webMaxSources.or(best.webSources),
            followUps = Prefs.followUps.or(best.followUps),
        )
        return when (model) {
            is AnswerModel.Local -> wanted.copy(contextTokens = ModelFit.context(model.model, wanted.contextTokens, memory))
            is AnswerModel.Cloud -> wanted.copy(contextTokens = minOf(described.cloudContext, CLOUD_CONTEXT))
        }
    }

    /** The recommended values for the AI in use. Reads a file: not on the main thread. */
    fun recommended(): Recommendation {
        val memory = DeviceMemory.ofThisDevice()
        val model = CloudStore.active()?.let { AnswerModel.Cloud(it) } ?: ModelManager.activeModel()?.let { AnswerModel.Local(it) }
        val described = model?.let { describe(it, memory) }
        fun forEffort(chosen: Effort?): Tuned {
            val best = recommend(described ?: TunedModel(""), memory, chosen, saving = isSaving())
            return best.copy(contextTokens = (model as? AnswerModel.Local)?.let { ModelFit.context(it.model, best.contextTokens, memory) } ?: best.contextTokens)
        }
        return Recommendation(described, forEffort(null), forEffort(Effort.chosen()))
    }

    /** Minutes before the local AI leaves the memory: a phone needs it back sooner. */
    fun idleMinutes(): Int = Prefs.engineIdleMinutes.or(recommendedIdleMinutes(DeviceMemory.ofThisDevice()))

    internal fun recommendedIdleMinutes(memory: DeviceMemory?): Int = when {
        memory == null -> 10
        memory.mobile -> if (memory.ramGb < 7) 5 else 10
        else -> if (memory.ramGb >= 15) 30 else 10
    }

    private fun <T> Pref<T>.or(best: T): T = if (isAuto) best else value

    private fun isSaving() = AppContainer.instanceOrNull?.state?.ecoModeActive?.value == true

    private fun describe(model: AnswerModel, memory: DeviceMemory?): TunedModel = when (model) {
        is AnswerModel.Cloud -> TunedModel(model.model.displayName, cloud = true, cloudContext = model.model.info.contextTokens)
        is AnswerModel.Local -> TunedModel(
            name = model.model.displayName,
            sizeBytes = model.model.sizeBytes,
            info = ModelFit.info(model.model),
            // Judged with a short conversation: the question here is whether the AI itself fits.
            fit = memory?.let { ModelFit.of(model.model, it, SHORT_CONTEXT) },
            small = model.isSmall,
        )
    }

    /** [chosen]: effort picked by the person, null = automatic. [saving]: the battery saver is on. */
    internal fun recommend(model: TunedModel, memory: DeviceMemory?, chosen: Effort?, saving: Boolean = false, hard: Boolean = false): Tuned {
        val struggles = model.fit == Fit.SLOW || model.fit == Fit.TOO_BIG
        val effort = chosen ?: when {
            saving || struggles -> Effort.ECO
            hard && canThinkMore(model, memory) -> Effort.MAX
            else -> Effort.BALANCED
        }
        // These two must not change from one question to the next: the model would be loaded, or the conversation read, again.
        val steady = chosen ?: Effort.BALANCED
        val context = context(model, memory, steady)
        val words = words(model)
        return Tuned(
            effort = effort,
            temperature = words.temperature,
            topK = words.topK,
            topP = words.topP,
            minP = model.info?.sampling?.get("min_p") ?: Prefs.minP.default,
            repeatPenalty = model.info?.sampling?.get("penalty_repeat") ?: Prefs.repeatPenalty.default,
            maxTokens = maxTokens(model, memory, effort).coerceAtMost(if (model.cloud) Int.MAX_VALUE else context / 2),
            contextTokens = context,
            memories = when {
                steady == Effort.ULTRA -> 0
                model.small -> 10
                steady == Effort.ECO -> 15
                else -> 30
            },
            webSources = when {
                model.small || effort == Effort.ECO -> 5
                effort == Effort.BALANCED -> 8
                else -> 12
            },
            // Each answer costs a second, short one: free and quick only on a computer that runs the AI easily.
            followUps = !saving && effort != Effort.ECO && canThinkMore(model, memory),
        )
    }

    /** True when a second pass costs seconds, not minutes, and no money. */
    private fun canThinkMore(model: TunedModel, memory: DeviceMemory?): Boolean =
        !model.cloud && !model.small && memory != null && !memory.mobile && model.fit == Fit.GOOD && model.activeBytes in 1..6 * GB

    private fun words(model: TunedModel): Advice {
        val file = model.info?.sampling.orEmpty()
        val name = "${model.name} ${model.info?.architecture.orEmpty()}".lowercase()
        val family = if (model.cloud) null else advice.firstOrNull { (names, _) -> names.any { it in name } }?.second
        val temperature = file["temp"] ?: family?.temperature ?: Prefs.temperature.default
        return Advice(
            // A tiny model that is free to choose its words says anything.
            temperature = if (model.small) minOf(temperature, Prefs.temperature.default) else temperature,
            topK = file["top_k"]?.toInt() ?: family?.topK ?: Prefs.topK.default,
            topP = file["top_p"] ?: family?.topP ?: Prefs.topP.default,
        )
    }

    /** A limit, not a goal: a simple question still gets a short answer. */
    private fun maxTokens(model: TunedModel, memory: DeviceMemory?, effort: Effort): Int = when (effort) {
        Effort.ECO -> 512
        Effort.BALANCED -> if (model.cloud) 4096 else if (model.small || memory == null || memory.mobile) 1024 else 2048
        Effort.MAX -> if (model.cloud) 8192 else 3072
        Effort.ULTRA -> if (model.cloud) 8192 else 4096
    }

    private fun context(model: TunedModel, memory: DeviceMemory?, effort: Effort): Int {
        if (model.cloud) return minOf(model.cloudContext, CLOUD_CONTEXT)
        val usual = when {
            model.small || memory == null -> 4096
            memory.mobile -> if (memory.ramGb < 7) 4096 else 8192
            memory.ramGb < 11 -> 4096
            memory.ramGb < 23 -> 8192
            memory.ramGb < 46 -> 16_384
            else -> 32_768
        }
        return when (effort) {
            Effort.ECO -> usual / 2
            Effort.BALANCED -> usual
            Effort.MAX -> usual * 2
            Effort.ULTRA -> usual * 4
        }
    }

    private const val SHORT_CONTEXT = 4096
}
