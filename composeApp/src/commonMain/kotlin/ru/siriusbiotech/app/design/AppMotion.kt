package ru.siriusbiotech.app.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween

/** Shared ease-in-out curve for every motion in the app. */
val AppEaseInOut: Easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

const val AppMotionFastMs = 140
const val AppMotionMediumMs = 210
const val AppMotionSlowMs = 420

fun <T> appTween(durationMillis: Int = AppMotionMediumMs): TweenSpec<T> =
    tween(durationMillis = durationMillis, easing = AppEaseInOut)
