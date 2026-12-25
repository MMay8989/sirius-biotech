package ru.siriusbiotech.app

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import ru.siriusbiotech.app.design.WireIcons
import kotlin.math.floor

/** Authentic MSS typeface on iOS: system SF Pro (`FontFamily.SansSerif`). */
actual val AppFontFamily: FontFamily = FontFamily.SansSerif

private const val MOSCOW_OFFSET_SECONDS = 3L * 3600L
private const val SECONDS_PER_DAY = 86_400L

private val MONTHS_GENITIVE_RU = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

private val WEEKDAYS_SHORT_RU = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

private data class CivilDate(val year: Int, val month: Int, val day: Int)

private fun isLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (isLeapYear(year)) 29 else 28
    else -> 0
}

/**
 * Howard Hinnant's exact civil-to-epoch-day algorithm (1970-01-01 = 0).
 * Pure math — zero locale/DST hazards and 100% parity with `java.time.LocalDate`.
 */
private fun civilToEpochDay(year: Int, month: Int, day: Int): Long {
    val y = year.toLong() - if (month <= 2) 1L else 0L
    val era = if (y >= 0L) y / 400L else (y - 399L) / 400L
    val yoe = y - era * 400L
    val m = month.toLong()
    val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    return era * 146_097L + doe - 719_468L
}

private fun epochDayToCivil(epochDay: Long): CivilDate {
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
    return CivilDate(finalYear, m, d)
}

private fun parseIsoDate(raw: String): CivilDate? {
    val s = raw.trim().take(10)
    if (s.length != 10 || s[4] != '-' || s[7] != '-') return null
    val y = s.substring(0, 4).toIntOrNull() ?: return null
    val m = s.substring(5, 7).toIntOrNull() ?: return null
    val d = s.substring(8, 10).toIntOrNull() ?: return null
    if (m !in 1..12) return null
    if (d !in 1..daysInMonth(y, m)) return null
    return CivilDate(y, m, d)
}

private fun nowUtcEpochSeconds(): Long = floor(NSDate().timeIntervalSince1970).toLong()

private fun floorDiv(a: Long, b: Long): Long {
    var q = a / b
    if ((a xor b) < 0L && q * b != a) q -= 1L
    return q
}

private fun floorMod(a: Long, b: Long): Long = a - floorDiv(a, b) * b

actual fun currentHour(): Int =
    NSCalendar.currentCalendar.component(NSCalendarUnitHour, fromDate = NSDate()).toInt()

actual fun currentMoscowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual fun currentMoscowDate(): String {
    val moscowSec = nowUtcEpochSeconds() + MOSCOW_OFFSET_SECONDS
    val civil = epochDayToCivil(floorDiv(moscowSec, SECONDS_PER_DAY))
    return "${civil.year.toString().padStart(4, '0')}-" +
        "${civil.month.toString().padStart(2, '0')}-" +
        "${civil.day.toString().padStart(2, '0')}"
}

actual fun currentMoscowClock(): String {
    val moscowSec = nowUtcEpochSeconds() + MOSCOW_OFFSET_SECONDS
    val secOfDay = floorMod(moscowSec, SECONDS_PER_DAY).toInt()
    val hour = secOfDay / 3600
    val minute = (secOfDay % 3600) / 60
    return "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}

actual fun daysUntil(isoDate: String): Long? {
    val target = parseIsoDate(isoDate) ?: return null
    val moscowSec = nowUtcEpochSeconds() + MOSCOW_OFFSET_SECONDS
    val todayEpochDay = floorDiv(moscowSec, SECONDS_PER_DAY)
    val targetEpochDay = civilToEpochDay(target.year, target.month, target.day)
    return targetEpochDay - todayEpochDay
}

actual fun parseMoscowDateTimeMillis(date: String, time: String): Long? {
    val civil = parseIsoDate(date) ?: return null
    val t = time.trim().take(5)
    if (t.length != 5 || t[2] != ':') return null
    val hour = t.substring(0, 2).toIntOrNull() ?: return null
    val minute = t.substring(3, 5).toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    val epochDay = civilToEpochDay(civil.year, civil.month, civil.day)
    val utcSec = epochDay * SECONDS_PER_DAY + hour * 3600L + minute * 60L - MOSCOW_OFFSET_SECONDS
    return utcSec * 1000L
}

actual fun weekdayShort(isoDate: String): String {
    val civil = parseIsoDate(isoDate) ?: return ""
    val epochDay = civilToEpochDay(civil.year, civil.month, civil.day)
    // 1970-01-01 (epochDay = 0) was Thursday -> index 3 in Mon..Sun.
    val index = floorMod(epochDay + 3L, 7L).toInt()
    return WEEKDAYS_SHORT_RU.getOrElse(index) { "" }
}

private fun parseIsoOffsetTimestampToUtcSeconds(isoTimestamp: String): Long? {
    val s = isoTimestamp.trim()
    val tIdx = s.indexOf('T').takeIf { it >= 10 } ?: s.indexOf(' ').takeIf { it >= 10 } ?: return null
    val civil = parseIsoDate(s.substring(0, 10)) ?: return null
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
    // Skip optional fractional seconds (.123456)
    if (idx < rest.length && rest[idx] == '.') {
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
    return localSec - offsetSeconds
}

actual fun formatMoscowDateTime(isoTimestamp: String): String {
    if (isoTimestamp.isBlank()) return ""
    val utcSec = parseIsoOffsetTimestampToUtcSeconds(isoTimestamp)
        ?: return isoTimestamp.replace('T', ' ').take(16)
    val moscowSec = utcSec + MOSCOW_OFFSET_SECONDS
    val civil = epochDayToCivil(floorDiv(moscowSec, SECONDS_PER_DAY))
    val secOfDay = floorMod(moscowSec, SECONDS_PER_DAY).toInt()
    val hour = secOfDay / 3600
    val minute = (secOfDay % 3600) / 60
    return "${civil.day} ${MONTHS_GENITIVE_RU[civil.month - 1]} ${civil.year}, " +
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}

/**
 * Pure Compose Multiplatform lookup for authentic MSS `mss_*` icons on iOS,
 * backed directly by the decompiled MSS vector paths in [WireIcons].
 */
object IosMssIcons {
    fun byName(name: String): ImageVector? = when (name.trim().lowercase().removePrefix("mss_")) {
        "home", "home_16" -> WireIcons.Home
        "calendar", "calendar_32_small", "schedule" -> WireIcons.Calendar
        "add_to_calendar" -> WireIcons.CalendarPlus
        "profile", "badge" -> WireIcons.Profile
        "user", "attendee_32", "attendee_56" -> WireIcons.User
        "people", "account", "attendees" -> WireIcons.People
        "chat", "chat_16", "chat_24", "chat_48", "message" -> WireIcons.Message
        "meeting", "meetings" -> WireIcons.Meeting
        "star" -> WireIcons.Star
        "star_filled" -> WireIcons.StarFilled
        "star_checked" -> WireIcons.StarChecked
        "map" -> WireIcons.Map
        "news" -> WireIcons.News
        "hand", "partners" -> WireIcons.Hand
        "polls", "poll" -> WireIcons.Polls
        "qr", "qr_code" -> WireIcons.Qr
        "exit", "logout" -> WireIcons.Exit
        "settings" -> WireIcons.Settings
        "back" -> WireIcons.Back
        "plus", "add" -> WireIcons.Plus
        "close", "close_24" -> WireIcons.Close
        "close_bold_16" -> WireIcons.CloseBold
        "close_circle_16", "close_circle_24" -> WireIcons.CloseCircle
        "close_filled_16" -> WireIcons.CloseFilled
        "clear_16" -> WireIcons.Clear
        "filter", "tags" -> WireIcons.Filter
        "time", "hourglass" -> WireIcons.Hourglass
        "share" -> WireIcons.Share
        "pin", "location" -> WireIcons.Pin
        "chevron", "chevron_24" -> WireIcons.ChevronRight
        "chevron_16" -> WireIcons.ChevronRightSmall
        "arrow_down" -> WireIcons.ArrowDown
        "arrow_dropdown" -> WireIcons.ArrowDropdown
        "arrow_right" -> WireIcons.ArrowForward
        "bell", "notifications" -> WireIcons.Bell
        "bell_off_12", "bell_off_13" -> WireIcons.SpeakerOff
        "search" -> WireIcons.Search
        "send" -> WireIcons.SendArrow
        "check", "check_16" -> WireIcons.Check
        "check_20" -> WireIcons.CheckSingle
        "check_outlined_16", "check_outlined_24" -> WireIcons.CheckOutlined
        "check_filled_24", "check_filled_48" -> WireIcons.CheckFilled
        "check_filled_tertiary_16" -> WireIcons.CheckFilledTertiary
        "clock", "clock_16" -> WireIcons.ClockSmall
        "alarm" -> WireIcons.Alarm
        "heart", "favorite" -> WireIcons.Heart
        "camera_16", "camera" -> WireIcons.Camera
        "gallery", "pick_image" -> WireIcons.Gallery
        "attach_file_16", "attach_file_24" -> WireIcons.FileText
        "attachment_16", "attachment_24", "attachment_32" -> WireIcons.Attachment
        "catalog_file_24" -> WireIcons.CatalogFile
        "catalog_video_24" -> WireIcons.CatalogVideo
        "eye", "eye_on" -> WireIcons.Eye
        "eye_off" -> WireIcons.EyeOff
        "report", "flag" -> WireIcons.Flag
        "edit", "pencil" -> WireIcons.Pencil
        "trash", "delete" -> WireIcons.Trash
        "menu" -> WireIcons.Menu
        "more", "more_options" -> WireIcons.MoreOptions
        "block_16", "blocked_24" -> WireIcons.Blocked
        "attention" -> WireIcons.Attention
        "warning" -> WireIcons.Warning
        "info" -> WireIcons.Info
        "lock" -> WireIcons.Lock
        "no_connection" -> WireIcons.NoConnection
        "broadcast_24" -> WireIcons.Broadcast
        "anonymous_24", "anonymous_56" -> WireIcons.AnonymousAvatar
        "scan" -> WireIcons.Scan
        "download" -> WireIcons.Download
        "copy" -> WireIcons.Copy
        "link" -> WireIcons.Link
        "email" -> WireIcons.Email
        "phone" -> WireIcons.Phone
        "reply" -> WireIcons.Reply
        "like" -> WireIcons.Like
        "theme" -> WireIcons.Theme
        "language" -> WireIcons.Language
        "reload" -> WireIcons.Reload
        "question" -> WireIcons.Question
        "interests" -> WireIcons.Interests
        else -> null
    }
}
