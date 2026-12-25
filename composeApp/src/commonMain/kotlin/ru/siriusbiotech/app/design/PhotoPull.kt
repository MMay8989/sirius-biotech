package ru.siriusbiotech.app.design

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/**
 * Shared pull-down photo state for PPL-04 and PRF-01.
 * A strong downward fling from any scroll position expands the photo when the
 * scroll reaches the top; slow returns to top never expand it.
 */
@Stable
class PhotoPullState {
    internal var expandedState by mutableStateOf(false)
    internal var pullAccum by mutableFloatStateOf(0f)
    internal var pendingTopReveal by mutableStateOf(false)

    var expanded: Boolean
        get() = expandedState
        set(value) {
            expandedState = value
            if (!value) pullAccum = 0f
        }

    fun toggle() {
        expanded = !expanded
    }
}

@Composable
fun rememberPhotoPullState(): PhotoPullState = remember { PhotoPullState() }

@Composable
fun rememberPhotoPullConnection(
    scrollState: ScrollState,
    state: PhotoPullState,
    compact: Boolean,
): NestedScrollConnection {
    val density = LocalDensity.current
    val thresholdPx = with(density) { (if (compact) 56.dp else 64.dp).toPx() }
    val flingVelocityPx = with(density) { (if (compact) 560.dp else 620.dp).toPx() }
    val connection = remember(scrollState, thresholdPx, flingVelocityPx, state) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (state.expanded && available.y < 0f) {
                    state.expanded = false
                    state.pendingTopReveal = false
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!state.expanded && available.y > 0f) {
                    state.pullAccum += available.y
                    if (state.pullAccum >= thresholdPx) {
                        state.expanded = true
                        state.pendingTopReveal = false
                        state.pullAccum = 0f
                    }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!state.expanded && available.y >= flingVelocityPx) {
                    if (scrollState.value == 0) {
                        state.expanded = true
                        state.pendingTopReveal = false
                        state.pullAccum = 0f
                    } else {
                        state.pendingTopReveal = true
                    }
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                state.pullAccum = 0f
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(scrollState, state) {
        snapshotFlow { scrollState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && state.pendingTopReveal) {
                val reachedTop = scrollState.value == 0
                state.pendingTopReveal = false
                if (reachedTop && !state.expanded) {
                    state.expanded = true
                    state.pullAccum = 0f
                }
            }
        }
    }
    return connection
}
