package ru.siriusbiotech.app.design

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import kotlin.math.hypot
import kotlin.math.max

@Composable
actual fun rememberThemeRevealController(): ThemeRevealController {
    val view = LocalView.current
    return remember(view) { AndroidThemeRevealController(view) }
}

private class AndroidThemeRevealController(private val anchorView: View) : ThemeRevealController {
    private var activeOverlay: ThemeRevealOverlayView? = null
    private var revealing by mutableStateOf(false)
    override val isRevealing: Boolean get() = revealing

    override fun reveal(originInWindowPx: Offset, action: () -> Unit) {
        activeOverlay?.let { old ->
            (old.parent as? ViewGroup)?.removeView(old)
            old.release()
        }
        activeOverlay = null
        revealing = false
        if (!ValueAnimator.areAnimatorsEnabled()) {
            action()
            return
        }
        val width = anchorView.width
        val height = anchorView.height
        val parent = findOverlayHost(anchorView)
        if (width <= 0 || height <= 0 || parent == null) {
            action()
            return
        }
        val snapshot = runCatching {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                anchorView.draw(Canvas(bitmap))
            }
        }.getOrNull() ?: run {
            action()
            return
        }
        val location = IntArray(2)
        anchorView.getLocationInWindow(location)
        val hostLocation = IntArray(2)
        parent.getLocationInWindow(hostLocation)
        val originX = originInWindowPx.x - location[0]
        val originY = originInWindowPx.y - location[1]
        val overlay = ThemeRevealOverlayView(anchorView.context, snapshot, originX, originY) {
            (activeOverlay?.parent as? ViewGroup)?.removeView(activeOverlay)
            activeOverlay?.release()
            activeOverlay = null
            revealing = false
        }
        activeOverlay = overlay
        val params = FrameLayout.LayoutParams(width, height).apply {
            leftMargin = location[0] - hostLocation[0]
            topMargin = location[1] - hostLocation[1]
        }
        parent.addView(overlay, params)
        overlay.translationZ = 200f
        revealing = true
        action()
        overlay.startReveal()
    }
}

private fun findOverlayHost(view: View): FrameLayout? {
    var current: View? = view.parent as? View
    var nearestFrame: FrameLayout? = null
    while (current != null) {
        if (current is FrameLayout) {
            if (current.id == android.R.id.content) return current
            if (nearestFrame == null) nearestFrame = current
        }
        current = current.parent as? View
    }
    return nearestFrame
}

private class ThemeRevealOverlayView(
    context: Context,
    private val snapshot: Bitmap,
    private val originX: Float,
    private val originY: Float,
    private val onFinished: () -> Unit,
) : View(context) {
    private var progress = 0f
    private var maxRadius = 1f
    private var finished = false
    private val clipPath = Path()
    private var animator: ValueAnimator? = null

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        maxRadius = max(
            hypot(originX, originY),
            max(hypot(w - originX, originY), max(hypot(originX, h - originY), hypot(w - originX, h - originY))),
        ) + 4f
    }

    fun startReveal() {
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 400L
            interpolator = PathInterpolator(0.42f, 0f, 0.58f, 1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!finished) {
                        finished = true
                        onFinished()
                    }
                }
            })
            start()
        }
    }

    fun release() {
        finished = true
        animator?.let { anim -> anim.removeAllUpdateListeners(); anim.removeAllListeners(); anim.cancel() }
        animator = null
        if (!snapshot.isRecycled) snapshot.recycle()
    }

    override fun onDraw(canvas: Canvas) {
        val radius = maxRadius * progress
        clipPath.reset()
        clipPath.addCircle(originX, originY, radius.coerceAtLeast(0.01f), Path.Direction.CW)
        canvas.save()
        canvas.clipOutPath(clipPath)
        canvas.drawBitmap(snapshot, 0f, 0f, null)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        finished = true
        animator?.let { anim -> anim.removeAllUpdateListeners(); anim.removeAllListeners(); anim.cancel() }
        animator = null
        if (!snapshot.isRecycled) snapshot.recycle()
    }
}
