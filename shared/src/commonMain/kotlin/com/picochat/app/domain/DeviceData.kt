package com.picochat.app.domain

import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.recommendedModels
import com.picochat.app.domain.ModelFit.weights
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.platform.PhoneData
import com.picochat.app.platform.PhoneSource
import com.picochat.app.platform.totalRamGb
import kotlinx.coroutines.CancellationException

/** [text] goes to the AI, [step] (translation key) and [detail] to the timeline of the answer. */
data class DeviceResult(val text: String, val step: String, val detail: String)

/**
 * Optional access to the phone (Android): contacts, text messages, notifications, calendar. Each source is off
 * by default, needs the Android permission, and is only read when the question is about it.
 */
object DeviceData {
    val supported: Boolean get() = PhoneData.supported

    /** True on the lock screen: phone data is never read there. */
    var locked = false

    fun pref(source: PhoneSource): BoolPref = when (source) {
        PhoneSource.CONTACTS -> Prefs.accContacts
        PhoneSource.SMS -> Prefs.accSms
        PhoneSource.CALENDAR -> Prefs.accCalendar
        PhoneSource.NOTIFICATIONS -> Prefs.accNotif
    }

    fun granted(source: PhoneSource): Boolean = PhoneData.granted(source)

    /** True when PicoChat may read the notifications (granted in the Android settings). */
    fun notifAccess(): Boolean = granted(PhoneSource.NOTIFICATIONS)

    /** Asks the Android permission. For the notifications, false means that the Android settings page opened. */
    suspend fun enable(source: PhoneSource): Boolean = supported && (granted(source) || PhoneData.request(source))

    private const val DENIED = "The user asked about this but did not give PicoChat the Android permission. " +
        "Tell them to grant it in PicoChat Settings → Phone access."

    private val contactWords = Regex(
        "contacts?|num[ée]ro de|t[ée]l[ée]phone de|phone number|telefonnummer|n[úu]mero de tel",
        RegexOption.IGNORE_CASE,
    )
    private val smsWords = Regex(
        "\\bsms\\b|\\btexto|mes messages|derniers? messages?|messages? re[çc]us?|text messages?|my messages|nachrichten|mensajes",
        RegexOption.IGNORE_CASE,
    )
    private val notifWords = Regex("notifications?|benachrichtigung|notificaci", RegexOption.IGNORE_CASE)
    private val calendarWords = Regex(
        "agenda|calendrier|rendez-vous|[ée]v[ée]nements?|calendar|appointments?|meetings?|r[ée]union|planning|termine|calendario|reuni[óo]n",
        RegexOption.IGNORE_CASE,
    )

    /** The enabled source that [question] is about, or null. */
    internal fun sourceFor(question: String): PhoneSource? = listOf(
        PhoneSource.NOTIFICATIONS to notifWords,
        PhoneSource.SMS to smsWords,
        PhoneSource.CALENDAR to calendarWords,
        PhoneSource.CONTACTS to contactWords,
    ).firstOrNull { (source, words) -> pref(source).value && words.containsMatchIn(question) }?.first

    /** What the phone knows about [question], or null when it is not about the phone. */
    suspend fun build(question: String): DeviceResult? {
        if (!supported || locked) return null
        val source = sourceFor(question) ?: return null
        val detail = if (source == PhoneSource.SMS) "SMS" else source.name.lowercase()
        fun result(text: String, detail: String) = DeviceResult(text, "step_device", detail)
        if (!granted(source)) return result(DENIED, detail)
        return try {
            when (source) {
                PhoneSource.NOTIFICATIONS -> result(list(PhoneData.notifications(), "No recent notification.", "Recent notifications (newest first):"), detail)
                PhoneSource.SMS -> result(list(PhoneData.sms(10), "No text message found.", "Latest text messages received:"), detail)
                PhoneSource.CALENDAR -> result(list(PhoneData.calendar(14), "No event in the next 14 days.", "Calendar, next 14 days:"), detail)
                PhoneSource.CONTACTS -> result(list(PhoneData.contacts(names(question)), "No matching contact.", "Contacts:"), detail)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result("Reading the phone data failed: ${e.message}. Tell the user.", "error")
        }
    }

    private fun list(items: List<String>, empty: String, title: String) =
        if (items.isEmpty()) empty else title + "\n" + items.joinToString("\n")

    /** Names are the capitalised words of the question. */
    internal fun names(question: String): List<String> =
        question.split(Regex("[^\\p{L}\\p{N}'-]+"))
            .filter { it.length >= 3 && it.first().isUpperCase() && !contactWords.containsMatchIn(it) }
            .distinct()
}

/** Memory of the device, to suggest a model that runs well on it. */
object DeviceSpecs {
    private val ram: Double? by lazy { runCatching { totalRamGb() }.getOrNull() }

    /** Total memory in GB, or null when the system does not tell. */
    fun ramGb(): Double? = ram

    /**
     * The best suggested model that runs well with this [memory], or null. A model that works whole for each word is slow
     * when it is big, unless there is a graphics card: beyond a size, only the mixtures of experts are suggested. The giants
     * stay in the store, for those who look for them: nobody expects a first download of 35 GB.
     */
    fun bestFor(memory: DeviceMemory): RecommendedModel? = recommendedModels
        .filter { ModelFit.judge(it.weights, memory) == Fit.GOOD }
        .filter { it.approxMb <= if (it.moe) BIGGEST_MB else if (memory.mobile) BIGGEST_PHONE_MB else BIGGEST_WHOLE_MB }
        .maxByOrNull { it.approxMb }

    private const val BIGGEST_MB = 20_000
    private const val BIGGEST_WHOLE_MB = 5500
    private const val BIGGEST_PHONE_MB = 5100
}
