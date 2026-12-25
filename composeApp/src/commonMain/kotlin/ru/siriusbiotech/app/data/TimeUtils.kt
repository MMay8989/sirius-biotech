package ru.siriusbiotech.app.data

import ru.siriusbiotech.app.daysUntil
import ru.siriusbiotech.app.parseMoscowDateTimeMillis

const val SUMMIT_FIRST_DATE = "2027-05-20"
const val SUMMIT_LAST_DATE = "2027-05-22"

private const val MOSCOW_OFFSET_SECONDS = 3L * 3600L
private const val SECONDS_PER_DAY = 86_400L

private data class CivilDateParts(val year: Int, val month: Int, val day: Int)

private fun isLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (isLeapYear(year)) 29 else 28
    else -> 0
}

private fun civilToEpochDay(year: Int, month: Int, day: Int): Long {
    val y = year.toLong() - if (month <= 2) 1L else 0L
    val era = if (y >= 0L) y / 400L else (y - 399L) / 400L
    val yoe = y - era * 400L
    val m = month.toLong()
    val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    return era * 146_097L + doe - 719_468L
}

private fun epochDayToCivil(epochDay: Long): CivilDateParts {
    val z = epochDay + 719_468L
    val era = if (z >= 0L) z / 146_097L else (z - 146_096L) / 146_097L
    val doe = z - era * 146_097L
    val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
    val y = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val d = (doy - (153L * mp + 2L) / 5L + 1L).toInt()
    val m = (mp + if (mp < 10L) 3L else -9L).toInt()
    val finalYear = (y + if (m <= 2) 1L else 0L).toInt()
    return CivilDateParts(finalYear, m, d)
}

private fun floorDivLong(a: Long, b: Long): Long {
    var q = a / b
    if ((a xor b) < 0L && q * b != a) q -= 1L
    return q
}

private fun floorModLong(a: Long, b: Long): Long = a - floorDivLong(a, b) * b

private fun parseIsoCivilDate(raw: String): CivilDateParts? {
    val s = raw.trim().take(10)
    if (s.length != 10 || s[4] != '-' || s[7] != '-') return null
    val y = s.substring(0, 4).toIntOrNull() ?: return null
    val m = s.substring(5, 7).toIntOrNull() ?: return null
    val d = s.substring(8, 10).toIntOrNull() ?: return null
    if (m !in 1..12) return null
    if (d !in 1..daysInMonth(y, m)) return null
    return CivilDateParts(y, m, d)
}

/**
 * Pure-KMP ISO-8601 offset parser (`Z`, `+00:00`, `+03:00`, `-HH:MM`, optional fractional seconds).
 * Naive timestamps without an explicit offset default to Moscow time (`+03:00`).
 */
fun parseIsoToEpochMillis(iso: String): Long? {
    val s = iso.trim()
    val tIdx = s.indexOf('T').takeIf { it >= 10 }
        ?: s.indexOf('t').takeIf { it >= 10 }
        ?: s.indexOf(' ').takeIf { it >= 10 }
        ?: return null
    val civil = parseIsoCivilDate(s.substring(0, 10)) ?: return null
    val rest = s.substring(tIdx + 1)
    if (rest.length < 5 || rest[2] != ':') return null
    val hour = rest.substring(0, 2).toIntOrNull() ?: return null
    val minute = rest.substring(3, 5).toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null

    var idx = 5
    var second = 0
    if (idx + 2 < rest.length && rest[idx] == ':') {
        second = rest.substring(idx + 1, idx + 3).toIntOrNull() ?: return null
        if (second !in 0..59) return null
        idx += 3
    }
    if (idx < rest.length && (rest[idx] == '.' || rest[idx] == ',')) {
        idx++
        while (idx < rest.length && rest[idx].isDigit()) idx++
    }

    val tzPart = rest.substring(idx).trim()
    val offsetSeconds: Long = when {
        tzPart.isEmpty() -> MOSCOW_OFFSET_SECONDS
        tzPart == "Z" || tzPart == "z" -> 0L
        tzPart[0] == '+' || tzPart[0] == '-' -> {
            val sign = if (tzPart[0] == '+') 1L else -1L
            val digits = tzPart.substring(1).replace(":", "")
            val tzHour = digits.take(2).toIntOrNull() ?: return null
            val tzMin = if (digits.length >= 4) digits.substring(2, 4).toIntOrNull() ?: return null else 0
            if (tzHour !in 0..23 || tzMin !in 0..59) return null
            sign * (tzHour * 3600L + tzMin * 60L)
        }
        else -> return null
    }

    val epochDay = civilToEpochDay(civil.year, civil.month, civil.day)
    val localSec = epochDay * SECONDS_PER_DAY + hour * 3600L + minute * 60L + second.toLong()
    val utcSec = localSec - offsetSeconds
    return utcSec * 1000L
}

/**
 * Converts an ISO-8601 timestamp (including `Z`, `+00:00`, `+03:00`, etc.) into
 * Moscow (`+03:00`) `(yyyy-MM-dd, HH:mm)`.
 */
fun isoToMoscowDateAndClock(iso: String): Pair<String, String>? {
    val utcMillis = parseIsoToEpochMillis(iso) ?: return null
    val utcSec = floorDivLong(utcMillis, 1000L)
    val moscowSec = utcSec + MOSCOW_OFFSET_SECONDS
    val civil = epochDayToCivil(floorDivLong(moscowSec, SECONDS_PER_DAY))
    val secOfDay = floorModLong(moscowSec, SECONDS_PER_DAY).toInt()
    val hour = secOfDay / 3600
    val minute = (secOfDay % 3600) / 60
    val dateStr = "${civil.year.toString().padStart(4, '0')}-" +
        "${civil.month.toString().padStart(2, '0')}-" +
        "${civil.day.toString().padStart(2, '0')}"
    val clockStr = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
    return dateStr to clockStr
}

fun isoMoscowDate(iso: String): String =
    isoToMoscowDateAndClock(iso)?.first ?: iso.trim().take(10)

fun isoMoscowClock(iso: String): String =
    isoToMoscowDateAndClock(iso)?.second ?: iso.substringAfter('T', "").take(5)

/** Subtitle under the greeting on Home, tied to the real current date in Moscow. */
fun summitSubtitle(todayMoscowIso: String): String {
    val today = todayMoscowIso.take(10)
    return when {
        today < SUMMIT_FIRST_DATE -> {
            val days = daysUntil(SUMMIT_FIRST_DATE)
            if (days != null && days > 0) "До Саммита $days дн., 20–22 мая 2027"
            else "20–22 мая 2027, Университет «Сириус»"
        }
        today in SUMMIT_FIRST_DATE..SUMMIT_LAST_DATE -> {
            val day = today.takeLast(2).toIntOrNull()?.minus(20)?.coerceIn(0, 2) ?: 0
            val ordinal = listOf("первый", "второй", "третий")[day]
            "Сегодня ${day + 20} мая, $ordinal день саммита"
        }
        else -> "Саммит завершён, 20–22 мая 2027"
    }
}

/** Countdown for the nearest event, recalculated from the device clock. */
fun formatEventCountdown(targetMillis: Long, nowMillis: Long, compact: Boolean): String {
    val diff = targetMillis - nowMillis
    if (diff <= 0L) return "Сейчас"
    val totalMinutes = diff / 60_000L
    val days = totalMinutes / (24 * 60)
    val hours = (totalMinutes % (24 * 60)) / 60
    val minutes = totalMinutes % 60
    return when {
        days > 0L -> if (compact) "Осталось $days дн." else "Осталось $days дн. $hours ч"
        hours > 0L -> "Осталось $hours ч $minutes мин"
        minutes > 0L -> "Осталось $minutes мин"
        else -> "Менее минуты"
    }
}

fun summitDayDates(sessions: List<SessionItem>): List<String> {
    val dates = sessions.map { it.date.take(10) }.filter { it.length == 10 }.distinct().sorted()
    return dates.ifEmpty { (20..22).map { "2027-05-$it" } }
}

fun initialSummitDay(dates: List<String>, todayMoscowIso: String): String {
    val today = todayMoscowIso.take(10)
    return when {
        dates.contains(today) -> today
        else -> dates.firstOrNull { it >= today } ?: dates.lastOrNull() ?: SUMMIT_FIRST_DATE
    }
}

fun meetingTargetMillis(startsAt: String): Long? =
    parseIsoToEpochMillis(startsAt)
        ?: parseMoscowDateTimeMillis(isoMoscowDate(startsAt), isoMoscowClock(startsAt))

const val SUMMIT_DATE_FIRST = "2027-05-20"
const val SUMMIT_DATE_LAST = "2027-05-22"
const val BOOKING_TABLE_COUNT = 20
val BOOKING_UNAVAILABLE_TABLES: Set<Int> = emptySet()
val BOOKING_TIME_SLOTS: List<String> = (0 until 20).map { index ->
    val start = 9 * 60 + index * 30
    fun fmt(mins: Int) = "${(mins / 60).toString().padStart(2, '0')}:${(mins % 60).toString().padStart(2, '0')}"
    "${fmt(start)}–${fmt(start + 30)}"
}

fun summitBookingDates(): List<String> = (20..22).map { "2027-05-$it" }

fun meetingSlotIso(date: String, startClock: String): String = "${date.take(10)}T${startClock.take(5)}:00+03:00"

private fun isoMillis(iso: String): Long? =
    parseIsoToEpochMillis(iso) ?: runCatching {
        parseMoscowDateTimeMillis(isoMoscowDate(iso), isoMoscowClock(iso))
    }.getOrNull()

fun slotIsBusy(date: String, slotRange: String, options: MeetingOptions?): Boolean {
    val startClock = slotRange.substringBefore('–')
    val slotStart = parseMoscowDateTimeMillis(date, startClock) ?: return false
    val slotEnd = slotStart + 30 * 60_000L
    return options?.busy.orEmpty().any { busy ->
        val busyStart = isoMillis(busy.start) ?: return@any false
        val busyEnd = isoMillis(busy.end) ?: (busyStart + 30 * 60_000L)
        slotStart < busyEnd && slotEnd > busyStart
    }
}

private fun intervalCovers(interval: MeetingInterval, slotStart: Long, slotEnd: Long): Boolean {
    val start = isoMillis(interval.start) ?: return false
    val end = isoMillis(interval.end) ?: return false
    return slotStart >= start && slotEnd <= end
}

fun slotAllowedByAvailability(date: String, slotRange: String, options: MeetingOptions?): Boolean {
    if (options == null) return true
    if (options.selfUnavailableAll || options.peerUnavailableAll) return false
    val startClock = slotRange.substringBefore('–')
    val slotStart = parseMoscowDateTimeMillis(date, startClock) ?: return true
    val slotEnd = slotStart + 30 * 60_000L
    val check = { intervals: List<MeetingInterval> ->
        intervals.isEmpty() || intervals.any { intervalCovers(it, slotStart, slotEnd) }
    }
    return check(options.selfAvailability) && check(options.peerAvailability)
}

fun bookingSlotEnabled(date: String, slotRange: String, options: MeetingOptions?): Boolean =
    !slotIsBusy(date, slotRange, options) && slotAllowedByAvailability(date, slotRange, options)
