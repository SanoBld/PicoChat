// What an AI can and cannot do in PicoChat, for the model picker and the store. The only place that decides it.
package com.picochat.app.domain

import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.recommendedModels
import com.picochat.app.data.store.Prefs

enum class Can { YES, SOME, NO }

enum class Skill(val key: String) {
    CHAT("can_chat"),
    DOCS("can_docs"),
    FILES("can_files"),
    EDIT("can_edit"),
    CODE("can_code"),
    REASON("can_reason"),
    SEE("can_see"),
    DRAW("can_draw"),
    OBJECTS_3D("can_3d"),
    VOICE("can_voice"),
    WEB("can_web"),
    OFFLINE("can_offline"),
}

/** [note] is a translation key that says why, or how; [name] fills its {name}. */
data class Ability(val skill: Skill, val can: Can, val note: String = "", val name: String = "")

object Abilities {
    fun of(model: InstalledModel): List<Ability> {
        val suggestion = recommendedModels.firstOrNull { it.repo == model.repo }
        val sees = ModelManager.projectorFor(model) != null
        return local(
            megabytes = model.sizeBytes / (1024 * 1024),
            billions = suggestion?.let { billionsOf(it.params) } ?: billionsOf(model.displayName) ?: (model.sizeBytes / 0.65e9),
            see = when {
                sees -> Ability(Skill.SEE, Can.YES)
                suggestion?.vision == true -> Ability(Skill.SEE, Can.NO, "can_see_get")
                else -> Ability(Skill.SEE, Can.NO)
            },
        )
    }

    /** Before the download, as it will be with its vision part. */
    fun of(model: RecommendedModel): List<Ability> = local(
        megabytes = model.approxMb.toLong(),
        billions = billionsOf(model.params) ?: 1.0,
        see = if (model.vision) Ability(Skill.SEE, Can.YES, "can_see_option") else Ability(Skill.SEE, Can.NO),
    )

    fun of(model: CloudModel): List<Ability> {
        val info = model.info
        val painter = CloudStore.painterFor(model)
        val draw = when {
            info.image -> Ability(Skill.DRAW, Can.YES)
            painter != null -> Ability(Skill.DRAW, Can.YES, "can_draw_via", painter.displayName)
            else -> Ability(Skill.DRAW, Can.NO, "can_draw_need")
        }
        return listOf(
            Ability(Skill.CHAT, Can.YES),
            Ability(Skill.DOCS, Can.YES),
            Ability(Skill.FILES, Can.YES),
            Ability(Skill.EDIT, Can.YES, "can_edit_layout"),
            Ability(Skill.CODE, Can.YES),
            Ability(Skill.REASON, Can.YES),
            Ability(Skill.SEE, if (info.vision) Can.YES else Can.NO),
            draw,
            Ability(Skill.OBJECTS_3D, Can.YES, "can_3d_how"),
            Ability(Skill.VOICE, Can.YES, "can_voice_app"),
            web(small = false),
            Ability(Skill.OFFLINE, Can.NO, "can_offline_cloud", model.provider.shortName),
        )
    }

    /** Sizes of the files thread's rules: very small models write short files, big ones edit a Word file and keep its look. */
    private const val SHORT_FILES_MB = 1400L
    private const val KEEPS_LAYOUT_MB = 6 * 1024L

    /** A local model: its size says what it does well. */
    private fun local(billions: Double, megabytes: Long, see: Ability): List<Ability> {
        fun from(skill: Skill, yes: Double, some: Double, note: String = "") = when {
            billions >= yes -> Ability(skill, Can.YES, note)
            billions >= some -> Ability(skill, Can.SOME, "can_small")
            else -> Ability(skill, Can.NO, "can_too_small")
        }
        return listOf(
            Ability(Skill.CHAT, Can.YES),
            if (billions >= 2) Ability(Skill.DOCS, Can.YES) else Ability(Skill.DOCS, Can.SOME, "can_docs_short"),
            if (megabytes >= SHORT_FILES_MB) Ability(Skill.FILES, Can.YES) else Ability(Skill.FILES, Can.SOME, "can_files_short"),
            if (megabytes >= KEEPS_LAYOUT_MB) Ability(Skill.EDIT, Can.YES, "can_edit_layout") else Ability(Skill.EDIT, Can.SOME, "can_edit_rewrite"),
            from(Skill.CODE, yes = 4.0, some = 1.0),
            from(Skill.REASON, yes = 8.0, some = 3.0),
            see,
            Ability(Skill.DRAW, Can.NO, "can_draw_need"),
            from(Skill.OBJECTS_3D, yes = 7.0, some = 3.0, note = "can_3d_how"),
            Ability(Skill.VOICE, Can.YES, "can_voice_app"),
            web(small = billions < 2),
            Ability(Skill.OFFLINE, Can.YES, "can_offline_private"),
        )
    }

    /** The search is made by the app, for every model, unless it is turned off. */
    private fun web(small: Boolean): Ability = when {
        !Prefs.webAuto.value && !Prefs.webSearch.value -> Ability(Skill.WEB, Can.NO, "can_web_off")
        small -> Ability(Skill.WEB, Can.SOME, "can_small")
        else -> Ability(Skill.WEB, Can.YES)
    }

    /** "Qwen3.5 9B" -> 9.0, "700M" -> 0.7. Null when the name does not tell. */
    internal fun billionsOf(name: String): Double? {
        val found = Regex("(?<![A-Za-z0-9.])[Ee]?(\\d+(?:\\.\\d+)?)([BbMm])(?![A-Za-z0-9])").find(name) ?: return null
        val n = found.groupValues[1].toDouble()
        return if (found.groupValues[2].lowercase() == "m") n / 1000 else n
    }
}
