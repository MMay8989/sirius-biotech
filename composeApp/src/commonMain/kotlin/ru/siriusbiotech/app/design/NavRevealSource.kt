package ru.siriusbiotech.app.design

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Last pressed clickable element bounds (window coordinates). The custom indication node
 * feeds it without changing any clickable call sites.
 */
@Stable
class NavRevealSource {
    private var bounds: Rect? = null
    private var markedAt: TimeMark? = null

    fun record(value: Rect) {
        if (value.width <= 0f || value.height <= 0f) return
        bounds = value
        markedAt = TimeSource.Monotonic.markNow()
    }

    fun recentBounds(maxAgeMs: Long = 1600L): Rect? {
        val rect = bounds ?: return null
        val mark = markedAt ?: return null
        return if (mark.elapsedNow().inWholeMilliseconds <= maxAgeMs) rect else null
    }
}

val LocalNavRevealSource = staticCompositionLocalOf { NavRevealSource() }

/**
 * SirirusTheme replaces Material ripple with this capture-only indication. It records the
 * pressed element rectangle so navigation can expand the new screen from the same shape.
 */
object PressCaptureIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressCaptureNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0x51A7C0DE
}

private class PressCaptureNode(
    private val interactionSource: InteractionSource,
) : androidx.compose.ui.Modifier.Node(),
    GlobalPositionAwareModifierNode,
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {

    private var bounds: Rect? = null
    private var pressed: Boolean = false
    private var job: Job? = null
    private var revealSource: NavRevealSource? = null

    override fun onAttach() {
        super.onAttach()
        revealSource = currentValueOf(LocalNavRevealSource)
        job = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        pressed = true
                        bounds?.let { revealSource?.record(it) }
                        invalidateDraw()
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        if (pressed) {
                            pressed = false
                            invalidateDraw()
                        }
                    }
                }
            }
        }
    }

    override fun onDetach() {
        job?.cancel()
        job = null
        super.onDetach()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        bounds = coordinates.boundsInWindow()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (pressed) {
            val radius = minOf(10.dp.toPx(), size.minDimension / 2f)
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.07f),
                cornerRadius = CornerRadius(radius, radius),
            )
        }
    }
}
