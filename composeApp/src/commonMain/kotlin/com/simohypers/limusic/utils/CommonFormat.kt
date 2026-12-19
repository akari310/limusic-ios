package com.simohypers.limusic.utils

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.floor
import kotlin.time.Instant

// Cross-platform replacements for the java.text / java.time formatting the screens used on Android.

private val MONTHS_FULL =
    listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private val MONTHS_SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val WEEKDAYS_FULL = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
private val WEEKDAYS_SHORT = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

/** `1234567` -> `1,234,567`. */
fun formatThousands(n: Long): String {
    val digits = abs(n).toString()
    val sb = StringBuilder()
    for (i in digits.indices) {
        if (i > 0 && (digits.length - i) % 3 == 0) sb.append(',')
        sb.append(digits[i])
    }
    return if (n < 0) "-$sb" else sb.toString()
}

/** `1.25` -> `1.3`, `-0.04` -> `0.0`; half-up like `String.format("%.1f")`. */
fun formatOneDecimal(v: Double): String {
    val scaled = floor(abs(v) * 10.0 + 0.5).toLong()
    val sign = if (v < 0 && scaled != 0L) "-" else ""
    return "$sign${scaled / 10}.${scaled % 10}"
}

fun epochSecsToLocalDate(epochSecs: Long): LocalDate =
    Instant.fromEpochSeconds(epochSecs).toLocalDateTime(TimeZone.currentSystemDefault()).date

/** 1..12 -> `December`. */
fun monthFullName(month: Int): String = MONTHS_FULL[(month - 1).coerceIn(0, 11)]

/** `December 2026`. */
fun formatMonthYear(d: LocalDate): String = "${monthFullName(d.monthNumber)} ${d.year}"

/** `Dec 19, 2026`. */
fun formatDateMedium(d: LocalDate): String = "${MONTHS_SHORT[d.monthNumber - 1]} ${d.day}, ${d.year}"

/** `December 19, 2026`. */
fun formatDateLong(d: LocalDate): String = "${monthFullName(d.monthNumber)} ${d.day}, ${d.year}"

/** `Saturday, December 19, 2026`. */
fun formatDateFull(d: LocalDate): String {
    val dow = weekdayFromSunday(d)
    return "${WEEKDAYS_FULL[dow]}, ${monthFullName(d.monthNumber)} ${d.day}, ${d.year}"
}

/** 0 = Sunday. 1970-01-01 was a Thursday (4). */
private fun weekdayFromSunday(d: LocalDate): Int = (((d.toEpochDays() + 4) % 7) + 7).toInt() % 7

/** [dayFromSunday] 0 = Sunday. */
fun weekdayName(
    dayFromSunday: Int,
    full: Boolean,
): String {
    val idx = ((dayFromSunday % 7) + 7) % 7
    return if (full) WEEKDAYS_FULL[idx] else WEEKDAYS_SHORT[idx]
}

/** `0` -> `12 AM`, `13` -> `1 PM`. */
fun formatHourShort(hour24: Int): String {
    val h = ((hour24 % 24) + 24) % 24
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "$h12 ${if (h < 12) "AM" else "PM"}"
}

/** `15:05` -> `3:05 PM`. */
fun formatShortClock(
    hour: Int,
    minute: Int,
): String {
    val h = ((hour % 24) + 24) % 24
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "$h12:${minute.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
}

fun clockTimeShort(unixSeconds: Long): String {
    val t = Instant.fromEpochSeconds(unixSeconds).toLocalDateTime(TimeZone.currentSystemDefault())
    return formatShortClock(t.hour, t.minute)
}

/** `yyyy-MM-dd HH:mm:ss` in the device time zone. */
fun formatBackupTimestamp(epochMillis: Long): String {
    val t = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())
    fun p(n: Int) = n.toString().padStart(2, '0')
    return "${t.year}-${p(t.monthNumber)}-${p(t.day)} ${p(t.hour)}:${p(t.minute)}:${p(t.second)}"
}
