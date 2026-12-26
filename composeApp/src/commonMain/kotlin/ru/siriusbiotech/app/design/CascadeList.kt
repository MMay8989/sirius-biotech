package ru.siriusbiotech.app.design

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

private sealed interface CascadeCell<out T> {
    data class Item<T>(val value: T) : CascadeCell<T>
    data object Empty : CascadeCell<Nothing>
}

private data class CascadeSlotTarget<T>(
    val contentKey: Any,
    val index: Int,
    val cell: CascadeCell<T>?,
)

/**
 * Fast staggered replacement list: each old slot lifts slightly and fades out top-to-bottom,
 * then the new slot appears in its place. The next slot starts ~20 ms after the previous one.
 * When [contentKey] is unchanged the content updates in place without replaying the cascade.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun <T> CascadeList(
    items: List<T>,
    contentKey: Any,
    spacing: Dp,
    modifier: Modifier = Modifier,
    emptyContent: @Composable () -> Unit,
    content: @Composable (T) -> Unit,
) {
    val density = LocalDensity.current
    val liftPx = with(density) { 9.dp.roundToPx() }
    val exitMs = 130
    val enterMs = 140
    val staggerMs = 20
    val capacity = maxOf(16, items.size)
    val targetCells: List<CascadeCell<T>?> = if (items.isEmpty()) {
        listOf(CascadeCell.Empty)
    } else {
        items.map { CascadeCell.Item(it) }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        for (index in 0 until capacity) {
            key(index) {
                val target = CascadeSlotTarget(
                    contentKey = contentKey,
                    index = index,
                    cell = targetCells.getOrNull(index),
                )
                AnimatedContent(
                    targetState = target,
                    contentKey = { slot -> if (slot.cell == null) "empty" else slot.contentKey },
                    transitionSpec = {
                        val exitDelay = index * staggerMs
                        val hasOld = initialState.cell != null
                        val enterDelay = exitDelay + if (hasOld) exitMs else 0
                        val enterSpec = tween<IntOffset>(
                            durationMillis = enterMs,
                            delayMillis = enterDelay,
                            easing = AppEaseInOut,
                        )
                        val exitSpec = tween<IntOffset>(
                            durationMillis = exitMs,
                            delayMillis = exitDelay,
                            easing = AppEaseInOut,
                        )
                        (
                            fadeIn(tween(enterMs, enterDelay, AppEaseInOut)) +
                                slideInVertically(enterSpec) { liftPx }
                            ) togetherWith (
                            fadeOut(tween(exitMs, exitDelay, AppEaseInOut)) +
                                slideOutVertically(exitSpec) { -liftPx }
                            )
                    },
                    label = "cascadeSlot$index",
                ) { slot ->
                    when (val cell = slot.cell) {
                        is CascadeCell.Item -> Box(
                            modifier = Modifier.fillMaxWidth().padding(bottom = spacing),
                        ) {
                            content(cell.value)
                        }
                        CascadeCell.Empty -> Box(
                            modifier = Modifier.fillMaxWidth().padding(bottom = spacing),
                        ) {
                            emptyContent()
                        }
                        null -> Unit
                    }
                }
            }
        }
    }
}
