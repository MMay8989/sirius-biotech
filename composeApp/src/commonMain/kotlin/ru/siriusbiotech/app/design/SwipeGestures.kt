package ru.siriusbiotech.app.design

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Horizontal swipe gesture that cooperates with vertical scrolling and child clicks.
 * Swipe left means "next", swipe right means "previous".
 */
@Composable
fun Modifier.horizontalSwipe(
    enabled: Boolean = true,
    threshold: Dp = 56.dp,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
): Modifier {
    val swipeLeft by rememberUpdatedState(onSwipeLeft)
    val swipeRight by rememberUpdatedState(onSwipeRight)
    val thresholdPx = with(LocalDensity.current) { threshold.toPx() }
    return this.then(
        Modifier.pointerInput(enabled, thresholdPx) {
            if (!enabled) return@pointerInput
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragCancel = { total = 0f },
                onDragEnd = {
                    if (total <= -thresholdPx) swipeLeft() else if (total >= thresholdPx) swipeRight()
                    total = 0f
                },
                onHorizontalDrag = { change, dragAmount ->
                    total += dragAmount
                    change.consume()
                },
            )
        },
    )
}
