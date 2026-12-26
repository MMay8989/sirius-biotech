package ru.siriusbiotech.app.design

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val PullAutoCompleteThreshold = 0.36f

/**
 * Shared pull-down photo state for profile and participant profiles.
 * Dragging from the top grows the photo continuously from a circular avatar
 * into the full-width square. After a threshold the expansion finishes on its
 * own; releasing before it returns smoothly. Scrolling the content collapses
 * the photo immediately.
 */
@Stable
class PhotoPullState internal constructor(private val scope: CoroutineScope) {
    var progress by mutableFloatStateOf(0f)
        private set
    var isDragging by mutableStateOf(false)
        private set
    var autoCompleting by mutableStateOf(false)
        private set
    var isCollapsing by mutableStateOf(false)
        private set
    private var animationJob: Job? = null

    val expanded: Boolean
        get() = progress >= 0.5f

    fun toggle() {
        if (expanded) collapse() else expand()
    }

    fun expand() {
        if (progress >= 0.999f) return
        animationJob?.cancel()
        isDragging = false
        isCollapsing = false
        autoCompleting = false
        animateTo(1f, 220) { autoCompleting = false }
    }

    fun collapse() {
        if (progress <= 0.001f && !isCollapsing) return
        animationJob?.cancel()
        isDragging = false
        autoCompleting = false
        isCollapsing = true
        animateTo(0f, 220) { isCollapsing = false }
    }

    internal fun beginPull() {
        if (isDragging && !autoCompleting) return
        animationJob?.cancel()
        animationJob = null
        isCollapsing = false
        autoCompleting = false
        isDragging = true
    }

    internal fun updatePull(deltaPx: Float, fullDistancePx: Float) {
        if (!isDragging || autoCompleting || fullDistancePx <= 0f) return
        val next = (progress + deltaPx / fullDistancePx).coerceIn(0f, 1f)
        progress = next
        if (next >= PullAutoCompleteThreshold) {
            isDragging = false
            autoCompleting = true
            animateTo(1f, 200) { autoCompleting = false }
        }
    }

    internal fun releasePull() {
        if (!isDragging || autoCompleting) return
        isDragging = false
        animateTo(0f, 180) { autoCompleting = false }
    }

    internal fun collapseFromScroll() {
        if (isCollapsing || progress <= 0.001f) return
        animationJob?.cancel()
        isDragging = false
        autoCompleting = false
        isCollapsing = true
        animateTo(0f, 220) { isCollapsing = false }
    }

    private fun animateTo(target: Float, durationMs: Int, onEnd: () -> Unit) {
        animationJob?.cancel()
        val start = progress
        if (kotlin.math.abs(target - start) < 0.0005f) {
            progress = target
            onEnd()
            return
        }
        animationJob = scope.launch {
            val anim = Animatable(start)
            anim.animateTo(
                targetValue = target,
                animationSpec = appTween(durationMillis = durationMs),
            ) {
                progress = value
            }
            onEnd()
        }
    }
}

@Composable
fun rememberPhotoPullState(): PhotoPullState {
    val scope = rememberCoroutineScope()
    return remember(scope) { PhotoPullState(scope) }
}

@Composable
fun rememberPhotoPullConnection(
    scrollState: ScrollState,
    state: PhotoPullState,
    compact: Boolean,
): NestedScrollConnection {
    val density = LocalDensity.current
    val fullDistancePx = with(density) { (if (compact) 190.dp else 210.dp).toPx() }
    return remember(scrollState, fullDistancePx, state) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f) {
                    if (state.isDragging && !state.autoCompleting) {
                        state.updatePull(available.y, fullDistancePx)
                        return Offset(0f, available.y)
                    }
                    if (state.progress > 0f || state.isCollapsing) {
                        if (!state.autoCompleting && !state.isCollapsing) state.collapseFromScroll()
                        return Offset(0f, available.y)
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && scrollState.value == 0) {
                    if (state.autoCompleting) return Offset(0f, available.y)
                    if (!state.isDragging) state.beginPull()
                    state.updatePull(available.y, fullDistancePx)
                    return Offset(0f, available.y)
                }
                if (available.y < 0f && state.isDragging && !state.autoCompleting) {
                    state.updatePull(available.y, fullDistancePx)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.isDragging) {
                    state.releasePull()
                    return Velocity.Zero
                }
                if (available.y < 0f && (state.progress > 0f || state.isCollapsing)) {
                    if (!state.autoCompleting && !state.isCollapsing) state.collapseFromScroll()
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (state.isDragging) state.releasePull()
                return Velocity.Zero
            }
        }
    }
}
