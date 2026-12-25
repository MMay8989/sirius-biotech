package ru.siriusbiotech.app.design

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 100% interface scale keeps the original approved sizing (density x1.06).
 * Users can reduce or increase the whole interface from Settings.
 */
const val UI_SCALE_BASE = 1.06f
const val UI_SCALE_MIN = 0.90f
const val UI_SCALE_MAX = 1.15f
const val UI_SCALE_DEFAULT = 1.00f

val UI_SCALE_OPTIONS = listOf(0.90f, 0.95f, 1.00f, 1.05f, 1.10f, 1.15f)

fun normalizeUiScale(value: Float): Float {
    val clamped = value.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX)
    return UI_SCALE_OPTIONS.minByOrNull { abs(it - clamped) } ?: UI_SCALE_DEFAULT
}

fun formatUiScale(value: Float): String = "${(normalizeUiScale(value) * 100f).roundToInt()}%"
