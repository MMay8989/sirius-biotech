package ru.siriusbiotech.app.design

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The 100% baseline is intentionally a little larger than the old fixed
 * scale; users can still reduce or increase the whole interface from Settings.
 */
// Current pre-D-141 110% look becomes the new 100% baseline.
const val UI_SCALE_BASE = 1.166f
const val UI_SCALE_MIN = 0.90f
const val UI_SCALE_MAX = 1.15f
const val UI_SCALE_DEFAULT = 1.00f

val UI_SCALE_OPTIONS = listOf(0.90f, 0.95f, 1.00f, 1.05f, 1.10f, 1.15f)

fun normalizeUiScale(value: Float): Float {
    val clamped = value.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX)
    return UI_SCALE_OPTIONS.minByOrNull { abs(it - clamped) } ?: UI_SCALE_DEFAULT
}

fun formatUiScale(value: Float): String = "${(normalizeUiScale(value) * 100f).roundToInt()}%"
