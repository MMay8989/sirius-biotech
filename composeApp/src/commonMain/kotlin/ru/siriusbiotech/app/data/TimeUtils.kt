package ru.siriusbiotech.app.data

import ru.siriusbiotech.app.daysUntil
import ru.siriusbiotech.app.parseMoscowDateTimeMillis

const val SUMMIT_FIRST_DATE = "2027-05-17"
const val SUMMIT_LAST_DATE = "2027-05-21"

/** Subtitle under the greeting on NEWS-01, tied to the real current date in Moscow. */
fun summitSubtitle(todayMoscowIso: String): String {
    val today = todayMoscowIso.take(10)
    return when {
        today < SUMMIT_FIRST_DATE -> {
            val days = daysUntil(SUMMIT_FIRST_DATE)
            if (days != null && days > 0) "До Саммита $days дн., 17–21 мая 2027"
            else "17–21 мая 2027, Университет «Сириус»"
        }
        today in SUMMIT_FIRST_DATE..SUMMIT_LAST_DATE -> {
            val day = today.takeLast(2).toIntOrNull()?.minus(17)?.coerceIn(0, 4) ?: 0
            val ordinal = listOf("первый", "второй", "третий", "четвёртый", "пятый")[day]
            "Сегодня ${day + 17} мая, $ordinal день саммита"
        }
        else -> "Саммит завершён, 17–21 мая 2027"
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
    return dates.ifEmpty { (17..21).map { "2027-05-$it" } }
}

fun initialSummitDay(dates: List<String>, todayMoscowIso: String): String {
    val today = todayMoscowIso.take(10)
    return when {
        dates.contains(today) -> today
        else -> dates.firstOrNull { it >= today } ?: dates.lastOrNull() ?: SUMMIT_FIRST_DATE
    }
}

fun meetingTargetMillis(startsAt: String): Long? =
    parseMoscowDateTimeMillis(startsAt.take(10), startsAt.substringAfter('T', "").take(5))

const val SUMMIT_DATE_FIRST = "2027-05-17"
const val SUMMIT_DATE_LAST = "2027-05-21"
const val BOOKING_TABLE_COUNT = 20
val BOOKING_UNAVAILABLE_TABLES = setOf(2, 4, 7, 10, 13, 16, 19)
val BOOKING_TIME_SLOTS: List<String> = (0 until 20).map { index ->
    val start = 9 * 60 + index * 30
    fun fmt(mins: Int) = "${(mins / 60).toString().padStart(2, '0')}:${(mins % 60).toString().padStart(2, '0')}"
    "${fmt(start)}–${fmt(start + 30)}"
}

fun summitBookingDates(): List<String> = (17..21).map { "2027-05-$it" }

fun meetingSlotIso(date: String, startClock: String): String = "${date.take(10)}T${startClock.take(5)}:00+03:00"

private fun isoMillis(iso: String): Long? = runCatching {
    parseMoscowDateTimeMillis(iso.take(10), iso.substringAfter('T', "").take(5))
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
    val startClock = slotRange.substringBefore('–')
    val slotStart = parseMoscowDateTimeMillis(date, startClock) ?: return true
    val slotEnd = slotStart + 30 * 60_000L
    val check = { intervals: List<MeetingInterval> ->
        intervals.isEmpty() || intervals.any { intervalCovers(it, slotStart, slotEnd) }
    }
    if (options == null) return true
    return check(options.selfAvailability) && check(options.peerAvailability)
}

fun bookingSlotEnabled(date: String, slotRange: String, options: MeetingOptions?): Boolean =
    !slotIsBusy(date, slotRange, options) && slotAllowedByAvailability(date, slotRange, options)
