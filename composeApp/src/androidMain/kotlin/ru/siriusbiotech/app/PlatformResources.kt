package ru.siriusbiotech.app

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

actual val AppFontFamily: FontFamily = FontFamily(
    Font(R.font.montserrat_light, FontWeight.Light),
    Font(R.font.montserrat_regular, FontWeight.Normal),
    Font(R.font.montserrat_medium, FontWeight.Medium),
    Font(R.font.montserrat_semibold, FontWeight.SemiBold),
    Font(R.font.montserrat_bold, FontWeight.Bold),
    Font(R.font.montserrat_extrabold, FontWeight.ExtraBold),
)

private val MOSCOW_OFFSET: ZoneOffset = ZoneOffset.ofHours(3)
private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

actual fun currentHour(): Int = LocalTime.now().hour

actual fun daysUntil(isoDate: String): Long? = runCatching {
    ChronoUnit.DAYS.between(LocalDate.now(MOSCOW_OFFSET), LocalDate.parse(isoDate, DATE_FORMATTER))
}.getOrNull()

actual fun currentMoscowDate(): String =
    LocalDate.now(MOSCOW_OFFSET).format(DATE_FORMATTER)

actual fun currentMoscowMillis(): Long = System.currentTimeMillis()

actual fun currentMoscowClock(): String =
    LocalTime.now(MOSCOW_OFFSET).format(TIME_FORMATTER)

actual fun parseMoscowDateTimeMillis(date: String, time: String): Long? = runCatching {
    LocalDate.parse(date.take(10), DATE_FORMATTER)
        .atTime(LocalTime.parse(time.take(5), TIME_FORMATTER))
        .atOffset(MOSCOW_OFFSET)
        .toInstant()
        .toEpochMilli()
}.getOrNull()

private val MONTHS_GENITIVE_RU = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

actual fun formatMoscowDateTime(isoTimestamp: String): String = runCatching {
    if (isoTimestamp.isBlank()) return@runCatching ""
    val moscow = OffsetDateTime.parse(isoTimestamp).toInstant().atOffset(MOSCOW_OFFSET)
    "${moscow.dayOfMonth} ${MONTHS_GENITIVE_RU[moscow.monthValue - 1]} ${moscow.year}, " +
        "${moscow.hour.toString().padStart(2, '0')}:${moscow.minute.toString().padStart(2, '0')}"
}.getOrElse { isoTimestamp.replace('T', ' ').take(16) }

actual fun weekdayShort(isoDate: String): String = runCatching {
    when (LocalDate.parse(isoDate.take(10), DATE_FORMATTER).dayOfWeek) {
        DayOfWeek.MONDAY -> "Пн"
        DayOfWeek.TUESDAY -> "Вт"
        DayOfWeek.WEDNESDAY -> "Ср"
        DayOfWeek.THURSDAY -> "Чт"
        DayOfWeek.FRIDAY -> "Пт"
        DayOfWeek.SATURDAY -> "Сб"
        DayOfWeek.SUNDAY -> "Вс"
    }
}.getOrDefault("")
