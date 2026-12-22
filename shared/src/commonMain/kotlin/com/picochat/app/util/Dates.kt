package com.picochat.app.util

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Day of the week of "2026-12-22", from 1 (Monday) to 7 (Sunday). Null when it is not a date. */
fun weekdayOf(date: String): Int? =
    runCatching { LocalDate.parse(date.take(10)).dayOfWeek.isoDayNumber }.getOrNull()

/** Clock time of an ISO instant ("2026-12-22T20:00Z") where the person is, as "21:00". Null when it cannot be read. */
fun localHourMinute(iso: String): String? {
    // Some feeds leave the seconds out, which the parser refuses.
    val full = iso.replace(Regex("""T(\d\d:\d\d)(Z|[+-])"""), "T$1:00$2")
    val t = runCatching { Instant.parse(full).toLocalDateTime(TimeZone.currentSystemDefault()) }.getOrNull() ?: return null
    return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}
