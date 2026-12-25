package ru.siriusbiotech.app

import androidx.compose.ui.text.font.FontFamily

expect val AppFontFamily: FontFamily

expect fun currentHour(): Int

expect fun daysUntil(isoDate: String): Long?

/** Current calendar date in Moscow (UTC+3), ISO yyyy-MM-dd. */
expect fun currentMoscowDate(): String

/** Current instant in epoch milliseconds. */
expect fun currentMoscowMillis(): Long

/** Current time in Moscow (UTC+3), HH:mm. */
expect fun currentMoscowClock(): String

/** Converts an event date/time in Moscow (UTC+3) to epoch milliseconds. */
expect fun parseMoscowDateTimeMillis(date: String, time: String): Long?

/** Short Russian weekday for an ISO date: Пн, Вт, … */
expect fun weekdayShort(isoDate: String): String

/** Formats an ISO timestamp in Moscow time: «23 декабря 2026, 01:30». */
expect fun formatMoscowDateTime(isoTimestamp: String): String
