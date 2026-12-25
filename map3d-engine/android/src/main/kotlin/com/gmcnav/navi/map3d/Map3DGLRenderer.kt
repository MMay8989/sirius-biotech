package com.gmcnav.navi.map3d

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

// =============================================================================
// 1. Analytic Damped Spring & Unified 2D <-> 3D Camera Controller (Pure Kotlin)
// =============================================================================

/**
 * Analytic critically/under-damped spring (mass = 1) matching `Motion.kt:Spring` physics.
 * Preserves velocity when retargeted mid-flight and runs deterministically on any frame dt.
 */
class AnalyticSpring(
    private val epsPos: Double = 1e-3,
    private val epsVel: Double = 1e-2,
) {
    var running: Boolean = false; private set
    var value: Double = 0.0; private set
    var velocity: Double = 0.0; private set
    var target: Double = 0.0; private set

    private var a = 0.0
    private var b = 0.0
    private var w = 1.0
    private var z = 0.9
    private var wd = 0.0
    private var elapsed = 0.0

    fun snap(v: Double) {
        running = false
        value = v
        target = v
        velocity = 0.0
        elapsed = 0.0
    }

    fun animateTo(from: Double, to: Double, stiffness: Double = 280.0, damping: Double = 0.88, initialVel: Double = velocity) {
        value = from
        target = to
        a = from - to
        w = sqrt(max(1.0, stiffness))
        z = damping.coerceIn(0.2, 2.0)
        elapsed = 0.0
        if (abs(a) < epsPos && abs(initialVel) < epsVel) {
            snap(to)
            return
        }
        if (z < 1.0) {
            wd = w * sqrt(1.0 - z * z)
            b = (initialVel + z * w * a) / wd
        } else {
            wd = 0.0
            b = initialVel + w * a
        }
        velocity = initialVel
        running = true
    }

    fun step(dtSec: Double): Double {
        if (!running) return value
        elapsed += dtSec.coerceIn(0.0, 0.1)
        val t = elapsed
        val disp: Double
        val vel: Double
        if (z < 1.0) {
            val e = exp(-z * w * t)
            val cw = cos(wd * t); val sw = sin(wd * t)
            disp = e * (a * cw + b * sw)
            vel = e * (-z * w * (a * cw + b * sw) + wd * (-a * sw + b * cw))
        } else {
            val e = exp(-w * t)
            disp = (a + b * t) * e
            vel = e * (b - w * (a + b * t))
        }
        value = target + disp
        velocity = vel
        if ((abs(disp) < epsPos && abs(vel) < epsVel) || elapsed > 2.5) {
            snap(target)
        }
        return value
    }

    fun cancel() {
        running = false
        velocity = 0.0
    }
}

/**
 * Unified 2D <-> 3D camera state & projection controller with exact pixel parity to
 * `com.gmcnav.navi.Viewport.toScreen()` at `pitch = 0°` (zero zoom jump on 2D <-> 3D toggle!).
 *
 * Pure Kotlin (zero JNI calls to `android.opengl.Matrix`), so projection & raycast invariants
 * are directly verifiable on JVM unit tests as well as Android devices.
 */
class Camera3DController {
    @Volatile var cx: Float = 0f
    @Volatile var cy: Float = 0f
    @Volatile var scale: Float = 4f
    @Volatile var yaw: Float = Floor2Coords.BIOTECH_PDF_ROT_RAD.toFloat()
    @Volatile var pitchDeg: Float = 0f
    @Volatile var viewportW: Int = 1080
    @Volatile var viewportH: Int = 1920
    @Volatile var density: Float = 3f
    @Volatile var northRotRad: Float = Floor2Coords.NORTH_ROT_RAD.toFloat()

    val is3D: Boolean get() = pitchDeg >= 10f

    /** Smooth vertical FOV: 14° at top-down 2D -> 45° at oblique 3D. */
    val fovYDeg: Float get() = lerp(14f, 45f, smoothstep(0f, 32f, pitchDeg))

    /** Smooth extrusion height multiplier: 0.0 at pitch=0° -> 1.0 at pitch>=14°. */
    val extrudeK: Float get() = smoothstep(0.5f, 14f, pitchDeg)

    /** Eye-to-target distance preserving exact screen pixels/metre scale at (cx, cy, 0). */
    val eyeDistanceM: Float
        get() {
            val halfFovRad = Math.toRadians(fovYDeg * 0.5)
            return (viewportH / (2.0 * max(0.1, scale.toDouble()) * tan(halfFovRad))).toFloat().coerceIn(3.5f, 900f)
        }

    // Analytic springs
    private val pitchSpring = AnalyticSpring(epsPos = 0.02, epsVel = 0.1)
    private val yawSpring = AnalyticSpring(epsPos = 5e-4, epsVel = 5e-3)
    private val cxSpring = AnalyticSpring(epsPos = 0.01, epsVel = 0.05)
    private val cySpring = AnalyticSpring(epsPos = 0.01, epsVel = 0.05)
    private val logScaleSpring = AnalyticSpring(epsPos = 5e-4, epsVel = 5e-3)

    // Pan fling inertia (matches NaviMapView.kt exp(-4.5 * dt))
    private var flingVxPx = 0f
    private var flingVyPx = 0f
    private var flinging = false

    // Scratch matrices (column-major)
    val viewMat = FloatArray(16)
    val projMat = FloatArray(16)
    val viewProjMat = FloatArray(16)
    val invViewProjMat = FloatArray(16)
    private val invViewProjMatD = DoubleArray(16)
    val eyePos = FloatArray(3)

    val isAnimating: Boolean
        get() = pitchSpring.running || yawSpring.running || cxSpring.running ||
            cySpring.running || logScaleSpring.running || flinging

    @Synchronized
    fun setViewportSize(w: Int, h: Int, dens: Float = density) {
        viewportW = max(1, w)
        viewportH = max(1, h)
        density = max(0.75f, dens)
        updateMatrices()
    }

    /** Copies exact 2D Viewport state (cx, cy, scale, rot) into this 3D camera with zero jump. */
    @Synchronized
    fun syncFrom2D(cx: Float, cy: Float, scale: Float, rotRad: Float) {
        cancelAnimations()
        this.cx = cx
        this.cy = cy
        this.scale = clampScale(scale)
        this.yaw = rotRad
        updateMatrices()
    }

    /** Fits a Floor-2 local bbox `[minX, minY, maxX, maxY]` comfortably inside viewport. */
    @Synchronized
    fun fitBbox(bbox: FloatArray, margin: Float = 0.88f, targetYaw: Float = yaw, animate: Boolean = false) {
        val bw = max(1f, bbox[2] - bbox[0])
        val bh = max(1f, bbox[3] - bbox[1])
        val c = abs(cos(targetYaw))
        val s = abs(sin(targetYaw))
        val rw = bw * c + bh * s
        val rh = bw * s + bh * c
        val tx = 0.5f * (bbox[0] + bbox[2])
        val ty = 0.5f * (bbox[1] + bbox[3])
        val ts = clampScale(min(viewportW / rw, viewportH / rh) * margin)
        if (animate) {
            focusOn(tx, ty, ts, targetYaw, pitchDeg)
        } else {
            cancelAnimations()
            cx = tx; cy = ty; scale = ts; yaw = targetYaw
            updateMatrices()
        }
    }

    /** Smooth 2D (`pitch = 0°`) <-> 3D (`pitch = 52°`) spring toggle preserving `(cx, cy, scale, yaw)`. */
    @Synchronized
    fun toggle2D3D(): Boolean {
        val to3D = pitchDeg < 10f
        setPitchAnimated(if (to3D) 52f else 0f)
        return to3D
    }

    @Synchronized
    fun setPitchAnimated(targetPitchDeg: Float) {
        flinging = false
        val clamped = targetPitchDeg.coerceIn(0f, 62f).toDouble()
        pitchSpring.animateTo(pitchDeg.toDouble(), clamped, stiffness = 280.0, damping = 0.88)
    }

    /**
     * Compass north reset: springs `yaw` smoothly to True North Up (`northRotRad = +1.584349 rad`).
     * If already True North Up (and [toggleBiotechPdfIfNorth] is true), toggles to the Biotech PDF angle (+17.6° CW).
     */
    @Synchronized
    fun resetCompassNorth(toggleBiotechPdfIfNorth: Boolean = true, resetPitchTo2D: Boolean = false) {
        flinging = false
        val deltaNorth = wrapAngleRad((northRotRad - yaw).toDouble())
        val targetYaw = if (toggleBiotechPdfIfNorth && abs(deltaNorth) < 0.06 && !resetPitchTo2D) {
            Floor2Coords.BIOTECH_PDF_ROT_RAD
        } else {
            northRotRad.toDouble()
        }
        val unwrappedGoal = yaw.toDouble() + wrapAngleRad(targetYaw - yaw.toDouble())
        yawSpring.animateTo(yaw.toDouble(), unwrappedGoal, stiffness = 320.0, damping = 0.90)
        if (resetPitchTo2D) {
            pitchSpring.animateTo(pitchDeg.toDouble(), 0.0, stiffness = 280.0, damping = 0.88)
        }
    }

    /** Smooth exponential zoom (`×1.6` / `÷1.6` or double-tap `×1.8`). */
    @Synchronized
    fun zoomByAnimated(factor: Float, anchorScreenX: Float? = null, anchorScreenY: Float? = null) {
        val targetScale = clampScale(scale * factor)
        if (anchorScreenX != null && anchorScreenY != null) {
            val ground = FloatArray(2)
            if (screenToGround(anchorScreenX, anchorScreenY, ground)) {
                val ratio = 1f - scale / targetScale
                val ncx = cx + (ground[0] - cx) * ratio
                val ncy = cy + (ground[1] - cy) * ratio
                cxSpring.animateTo(cx.toDouble(), ncx.toDouble(), stiffness = 300.0, damping = 0.92)
                cySpring.animateTo(cy.toDouble(), ncy.toDouble(), stiffness = 300.0, damping = 0.92)
            }
        }
        logScaleSpring.animateTo(ln(scale.toDouble()), ln(targetScale.toDouble()), stiffness = 300.0, damping = 0.92)
    }

    /** Smooth spring focus onto a POI, booth, hall, or route center. */
    @Synchronized
    fun focusOn(
        targetLx: Float,
        targetLy: Float,
        targetScale: Float = max(scale, 8f * density),
        targetYaw: Float = yaw,
        targetPitchDeg: Float = pitchDeg,
    ) {
        flinging = false
        cxSpring.animateTo(cx.toDouble(), targetLx.toDouble(), stiffness = 260.0, damping = 0.92)
        cySpring.animateTo(cy.toDouble(), targetLy.toDouble(), stiffness = 260.0, damping = 0.92)
        logScaleSpring.animateTo(ln(scale.toDouble()), ln(clampScale(targetScale).toDouble()), stiffness = 260.0, damping = 0.92)
        val unwrapped = yaw.toDouble() + wrapAngleRad(targetYaw.toDouble() - yaw.toDouble())
        yawSpring.animateTo(yaw.toDouble(), unwrapped, stiffness = 260.0, damping = 0.92)
        pitchSpring.animateTo(pitchDeg.toDouble(), targetPitchDeg.coerceIn(0f, 62f).toDouble(), stiffness = 280.0, damping = 0.88)
    }

    /** GUIDE live navigation follow (matches spec §2.2: pitch=58°, 6.0 m look-ahead, smooth EMA). */
    @Synchronized
    fun applyGuideFollow(userLx: Float, userLy: Float, headingRad: Float) {
        cancelAnimations()
        val targetYaw = -headingRad
        val dYaw = wrapAngleRad((targetYaw - yaw).toDouble()).toFloat()
        yaw += dYaw * 0.25f
        val lookX = userLx + 6.0f * sin(headingRad)
        val lookY = userLy + 6.0f * cos(headingRad)
        cx += (lookX - cx) * 0.35f
        cy += (lookY - cy) * 0.35f
        pitchDeg += (58f - pitchDeg) * 0.18f
        updateMatrices()
    }

    /** Ground-plane anchored 1-finger pan: keeps world ground point under finger. */
    @Synchronized
    fun panByScreenDelta(prevSx: Float, prevSy: Float, nextSx: Float, nextSy: Float) {
        cancelAnimations()
        val p0 = FloatArray(2); val p1 = FloatArray(2)
        if (screenToGround(prevSx, prevSy, p0) && screenToGround(nextSx, nextSy, p1)) {
            cx -= (p1[0] - p0[0])
            cy -= (p1[1] - p0[1])
        } else {
            val dxs = nextSx - prevSx; val dys = nextSy - prevSy
            val c = cos(yaw); val s = sin(yaw)
            val dx = dxs * c + dys * s; val dy = -dxs * s + dys * c
            cx -= dx / scale; cy += dy / scale
        }
        updateMatrices()
    }

    /** 2-finger pinch zoom + orbit yaw keeping ground point under previous midpoint locked to next midpoint. */
    @Synchronized
    fun twoFingerPinchOrbit(prevMx: Float, prevMy: Float, nextMx: Float, nextMy: Float, scaleFactor: Float, deltaYawRad: Float) {
        cancelAnimations()
        val anchor = FloatArray(2)
        val hasAnchor = screenToGround(prevMx, prevMy, anchor)
        scale = clampScale(scale * scaleFactor)
        yaw += deltaYawRad
        updateMatrices()
        if (hasAnchor) {
            val after = FloatArray(2)
            if (screenToGround(nextMx, nextMy, after)) {
                cx += (anchor[0] - after[0])
                cy += (anchor[1] - after[1])
                updateMatrices()
            }
        }
    }

    /** 2-finger parallel vertical drag tilt (`+0.35° / dp`, clamped `[0°, 62°]`). */
    @Synchronized
    fun tiltByScreenDy(deltaYPx: Float) {
        pitchSpring.cancel()
        val deltaDp = deltaYPx / density
        pitchDeg = (pitchDeg - deltaDp * 0.35f).coerceIn(0f, 62f)
        updateMatrices()
    }

    /** If user releases two-finger tilt below 6°, spring cleanly flat to 0° 2D parity. */
    @Synchronized
    fun finishTiltGesture() {
        if (pitchDeg in 0.05f..6.0f) {
            setPitchAnimated(0f)
        }
    }

    @Synchronized
    fun startFling(vxPxPerSec: Float, vyPxPerSec: Float) {
        if (hypot(vxPxPerSec.toDouble(), vyPxPerSec.toDouble()) < 40.0) return
        flingVxPx = vxPxPerSec
        flingVyPx = vyPxPerSec
        flinging = true
    }

    @Synchronized
    fun cancelAnimations() {
        pitchSpring.cancel()
        yawSpring.cancel()
        cxSpring.cancel()
        cySpring.cancel()
        logScaleSpring.cancel()
        flinging = false
        flingVxPx = 0f
        flingVyPx = 0f
    }

    /** Advances springs & fling inertia by [dtSec] and refreshes all matrices. Returns true if still animating. */
    @Synchronized
    fun step(dtSec: Double): Boolean {
        val dt = dtSec.coerceIn(0.0, 0.05)
        if (pitchSpring.running) pitchDeg = pitchSpring.step(dt).toFloat().coerceIn(0f, 62f)
        if (yawSpring.running) yaw = yawSpring.step(dt).toFloat()
        if (cxSpring.running) cx = cxSpring.step(dt).toFloat()
        if (cySpring.running) cy = cySpring.step(dt).toFloat()
        if (logScaleSpring.running) scale = clampScale(exp(logScaleSpring.step(dt)).toFloat())
        if (flinging) {
            val decay = exp(-4.5 * dt).toFloat()
            val dx = flingVxPx * dt.toFloat()
            val dy = flingVyPx * dt.toFloat()
            val c = cos(yaw); val s = sin(yaw)
            val wx = dx * c + dy * s; val wy = -dx * s + dy * c
            cx -= wx / scale
            cy += wy / scale
            flingVxPx *= decay
            flingVyPx *= decay
            if (hypot(flingVxPx.toDouble(), flingVyPx.toDouble()) < 25.0) {
                flinging = false; flingVxPx = 0f; flingVyPx = 0f
            }
        }
        updateMatrices()
        return isAnimating
    }

    /** Recomputes view, projection, viewProj, and inverse viewProj matrices (singular-free at pitch = 0°). */
    @Synchronized
    fun updateMatrices() {
        val theta = Math.toRadians(pitchDeg.toDouble())
        val st = sin(theta).toFloat()
        val ct = cos(theta).toFloat()
        val cyaw = cos(yaw)
        val syaw = sin(yaw)

        // Screen-right ground vector r and screen-up ground vector f (exact match to Viewport.toScreen!)
        val rx = cyaw; val ry = syaw
        val fx = -syaw; val fy = cyaw

        val dist = eyeDistanceM
        val ex = cx - dist * st * fx
        val ey = cy - dist * st * fy
        val ez = dist * ct
        eyePos[0] = ex; eyePos[1] = ey; eyePos[2] = ez

        // Singular-free camera up vector u = cos(theta)*f + sin(theta)*zHat
        val ux = ct * fx; val uy = ct * fy; val uz = st
        setLookAt(viewMat, ex, ey, ez, cx, cy, 0f, ux, uy, uz)

        val aspect = viewportW.toFloat() / max(1, viewportH).toFloat()
        val zNear = max(0.45f, 0.025f * dist)
        val zFar = 4.2f * dist + 420f
        if (pitchDeg < 0.2f) {
            // Exact orthographic matrix at pitch ~ 0° (0.000 px parity with 2D Viewport!)
            // Tight +/-25 m ortho depth bounds preserve sub-0.01 mm 24-bit depth resolution for 2D strata.
            val halfH = viewportH / (2f * scale)
            val halfW = viewportW / (2f * scale)
            setOrtho(projMat, -halfW, halfW, -halfH, halfH, dist - 25f, dist + 25f)
        } else {
            setPerspective(projMat, fovYDeg, aspect, zNear, zFar)
        }

        Floor2Coords.mulMat4(projMat, viewMat, viewProjMat)
        if (invertMat4Double(viewProjMat, invViewProjMatD)) {
            for (i in 0..15) invViewProjMat[i] = invViewProjMatD[i].toFloat()
        }
    }

    /** Projects Floor2LocalMetric (lx, ly, lz) -> screen pixels (sx, sy) (y-down). Returns true if in front of camera. */
    @Synchronized
    fun worldToScreen(lx: Float, ly: Float, lz: Float, out: FloatArray): Boolean {
        val m = viewProjMat
        val cxp = m[0] * lx + m[4] * ly + m[8] * lz + m[12]
        val cyp = m[1] * lx + m[5] * ly + m[9] * lz + m[13]
        val czp = m[2] * lx + m[6] * ly + m[10] * lz + m[14]
        val cwp = m[3] * lx + m[7] * ly + m[11] * lz + m[15]
        if (cwp <= 1e-5f) return false
        val ndcX = cxp / cwp
        val ndcY = cyp / cwp
        val ndcZ = czp / cwp
        out[0] = (ndcX * 0.5f + 0.5f) * viewportW
        out[1] = (0.5f - ndcY * 0.5f) * viewportH
        return ndcZ in -1.05f..1.05f
    }

    /** Exact double-precision finger-anchored unprojection: screen pixel (sx, sy) -> ground plane (z = 0) Floor2LocalMetric (lx, ly). */
    @Synchronized
    fun screenToGround(sx: Float, sy: Float, out: FloatArray): Boolean {
        val ndcX = (2.0 * sx / viewportW) - 1.0
        val ndcY = 1.0 - (2.0 * sy / viewportH)
        val m = invViewProjMatD
        fun unproj(nz: Double): DoubleArray {
            val w = m[3] * ndcX + m[7] * ndcY + m[11] * nz + m[15]
            val iw = if (abs(w) > 1e-12) 1.0 / w else 1.0
            return doubleArrayOf(
                (m[0] * ndcX + m[4] * ndcY + m[8] * nz + m[12]) * iw,
                (m[1] * ndcX + m[5] * ndcY + m[9] * nz + m[13]) * iw,
                (m[2] * ndcX + m[6] * ndcY + m[10] * nz + m[14]) * iw,
            )
        }
        val pNear = unproj(-1.0)
        val pMid = unproj(0.0)
        val dx = pMid[0] - pNear[0]
        val dy = pMid[1] - pNear[1]
        val dz = pMid[2] - pNear[2]
        if (dz >= -1e-6) return false
        val t = -pNear[2] / dz
        if (t < 0.0 || !t.isFinite()) return false
        out[0] = (pNear[0] + t * dx).toFloat()
        out[1] = (pNear[1] + t * dy).toFloat()
        return true
    }

    /** Compass needle angle in degrees relative to True North Up (`0°` = North Up). */
    val compassNeedleDeg: Float get() = Math.toDegrees(wrapAngleRad((yaw - northRotRad).toDouble())).toFloat()

    /** True when compass reset button should be visible (rotated away from North or tilted in 3D). */
    val showCompassReset: Boolean get() = abs(wrapAngleRad((yaw - northRotRad).toDouble())) > 0.05 || pitchDeg > 2.0f

    private fun clampScale(s: Float): Float = s.coerceIn(0.6f * density / 3f, 120f * density)

    companion object {
        fun smoothstep(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        fun wrapAngleRad(a: Double): Double {
            var v = a
            while (v > PI) v -= 2.0 * PI
            while (v <= -PI) v += 2.0 * PI
            return v
        }

        private fun setLookAt(
            m: FloatArray,
            ex: Float, ey: Float, ez: Float,
            tx: Float, ty: Float, tz: Float,
            ux: Float, uy: Float, uz: Float,
        ) {
            var fx = tx - ex; var fy = ty - ey; var fz = tz - ez
            val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-7f)
            fx /= fl; fy /= fl; fz /= fl

            var sx = fy * uz - fz * uy
            var sy = fz * ux - fx * uz
            var sz = fx * uy - fy * ux
            val sl = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-7f)
            sx /= sl; sy /= sl; sz /= sl

            val upX = sy * fz - sz * fy
            val upY = sz * fx - sx * fz
            val upZ = sx * fy - sy * fx

            m[0] = sx; m[1] = upX; m[2] = -fx; m[3] = 0f
            m[4] = sy; m[5] = upY; m[6] = -fy; m[7] = 0f
            m[8] = sz; m[9] = upZ; m[10] = -fz; m[11] = 0f
            m[12] = -(sx * ex + sy * ey + sz * ez)
            m[13] = -(upX * ex + upY * ey + upZ * ez)
            m[14] = (fx * ex + fy * ey + fz * ez)
            m[15] = 1f
        }

        private fun setPerspective(m: FloatArray, fovYDeg: Float, aspect: Float, zNear: Float, zFar: Float) {
            val f = (1.0 / tan(Math.toRadians(fovYDeg * 0.5))).toFloat()
            val nf = 1f / (zNear - zFar)
            m.fill(0f)
            m[0] = f / aspect
            m[5] = f
            m[10] = (zFar + zNear) * nf
            m[11] = -1f
            m[14] = 2f * zFar * zNear * nf
        }

        private fun setOrtho(m: FloatArray, left: Float, right: Float, bottom: Float, top: Float, zNear: Float, zFar: Float) {
            m.fill(0f)
            m[0] = 2f / (right - left)
            m[5] = 2f / (top - bottom)
            m[10] = -2f / (zFar - zNear)
            m[12] = -(right + left) / (right - left)
            m[13] = -(top + bottom) / (top - bottom)
            m[14] = -(zFar + zNear) / (zFar - zNear)
            m[15] = 1f
        }

        /** Analytic double-precision 4x4 matrix inversion (column-major) for sub-0.1 mm raycast accuracy. */
        fun invertMat4Double(mf: FloatArray, out: DoubleArray): Boolean {
            val m = DoubleArray(16) { mf[it].toDouble() }
            val inv = DoubleArray(16)
            inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10]
            inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10]
            inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9]
            inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9]

            inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10]
            inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10]
            inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9]
            inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9]

            inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6]
            inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6]
            inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5]
            inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5]

            inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6]
            inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6]
            inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5]
            inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5]

            val det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12]
            if (abs(det) < 1e-18) return false
            val invDet = 1.0 / det
            for (i in 0..15) out[i] = inv[i] * invDet
            return true
        }
    }
}

// =============================================================================
// 2. OpenGL ES 3.0 Renderer (Shaders, Lighting, Billboards, Beacon, 3D Photo)
// =============================================================================

/** Live user pose state rendered as hovering 3D yellow arrow + accuracy disc. */
data class UserPose3D(
    val lx: Float,
    val ly: Float,
    val headingRad: Float = Float.NaN,
    val accuracyM: Float = 2.5f,
    val alpha: Float = 1f,
)

/**
 * OpenGL ES 3.0 `GLSurfaceView.Renderer` for programmatic 3D Floor 2 + optional aligned S24 Ultra
 * `.glb` / `.splat` photogrammetry overlays.
 *
 * Rendering Pipeline (4-Pass Guaranteed Navigation Readability):
 *   Pass 0: Sky/Floor gradient matching mv/navigator clean palette (#ECEFEA light / #0F161D dark)
 *   Pass 1: Opaque programmatic Floor 2 (plinth, tiled slab, islands, welded 3.8 m walls, booths 9–31,
 *           Atom 12-tier amphitheater, escalators) + optional aligned S24 Ultra `.glb` chunks
 *   Pass 2: Translucent Biotech glass halls (4.2 m Fresnel + mullions), AO skirts, escalator glass,
 *           & optional depth-sorted S24 Ultra Gaussian Splats (`.splat`/`.spz`)
 *   Pass 3: Animated 3D route ribbon (`z = 0.35 m`), 3D red Admin Closure barriers (`z = 1.65 m`),
 *           pulsing destination beacon, & user arrow (Pass 3a `GL_LEQUAL` + Pass 3b X-ray ghost `GL_GREATER`)
 *   Pass 4: Crisp screen-space 3D Billboard POI badges with tether stems & collision culling
 */
class Map3DGLRenderer(
    private val density: Float = 3f,
) : GLSurfaceView.Renderer {

    val camera = Camera3DController().apply { this.density = this@Map3DGLRenderer.density }

    @Volatile var scene: Floor2Scene3D? = null; private set
    @Volatile var routeMeshes: Route3DMeshes? = null; private set
    @Volatile var closureLayer: HazardLayer? = null; private set
    @Volatile var userPose: UserPose3D? = null
    @Volatile var selectedHallId: String? = null
    @Volatile var photo3DEnabled: Boolean = false
    @Volatile var glbOverlays: List<GlbOverlayMesh> = emptyList(); private set
    @Volatile var splatOverlays: List<GaussianSplatCloud> = emptyList(); private set
    @Volatile var onFrameCameraUpdate: (() -> Unit)? = null

    private var sceneDirty = false
    private var routeDirty = false
    private var closureDirty = false
    private var overlayDirty = false
    private var badgesDirty = false

    private var lastFrameNs = 0L
    private var startTimeNs = 0L
    private var photoFade = 0f

    // GPU shader programs
    private var progSky = 0
    private var progArch = 0
    private var progSlab = 0
    private var progGlass = 0
    private var progRibbon = 0
    private var progHazard = 0
    private var progBeacon = 0
    private var progBillboard = 0
    private var progSplat = 0

    // Uploaded GPU meshes
    private class GpuMesh(val vao: Int, val vbo: Int, val ibo: Int, val count: Int)
    private val staticGpu = HashMap<String, GpuMesh>()
    private var escalatorBeltGpu: GpuMesh? = null
    private var routeActiveGpu: GpuMesh? = null
    private var routeHaloGpu: GpuMesh? = null
    private var routeShadowGpu: GpuMesh? = null
    private var routePassedGpu: GpuMesh? = null
    private val routeAltGpus = ArrayList<GpuMesh>()
    private var closureGpu: GpuMesh? = null
    private val glbGpus = ArrayList<Pair<GlbOverlayMesh, GpuMesh>>()
    private val splatGpus = ArrayList<Pair<GaussianSplatCloud, GpuMesh>>()

    // Reusable procedural unit quad VAO for sky / ripples / billboards
    private var quadVao = 0
    private var quadVbo = 0
    private var pinVao = 0
    private var pinVbo = 0
    private var pinVertCount = 0

    // Billboard texture atlas
    private data class AtlasEntry(
        val badge: PoiBadge3D,
        val u0: Float, val v0: Float, val u1: Float, val v1: Float,
        val widthPx: Float, val heightPx: Float,
    )
    private var atlasTex = 0
    private var atlasEntries = emptyList<AtlasEntry>()
    private val placedRects = ArrayList<RectF>()
    private val screenTmp = FloatArray(2)
    private val baseTmp = FloatArray(2)
    private var billboardLineVao = 0
    private var billboardLineVbo = 0
    private val lineScratch = FloatArray(6)
    private val lineBuf: FloatBuffer = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer()

    // Cached active hit-tested screen badges for tap picking
    @Volatile var visibleBadgeHits: List<Pair<PoiBadge3D, RectF>> = emptyList(); private set

    // =========================================================================
    // Public Thread-Safe Setters
    // =========================================================================

    fun setScene(newScene: Floor2Scene3D, fitCamera: Boolean = true) {
        scene = newScene
        sceneDirty = true
        badgesDirty = true
        camera.northRotRad = (-newScene.northHeadingRad).toFloat()
        if (fitCamera) {
            camera.fitBbox(newScene.bboxLocal, margin = 0.88f, targetYaw = Floor2Coords.BIOTECH_PDF_ROT_RAD.toFloat())
        }
    }

    fun setRoute(state: Route3DState?) {
        routeMeshes = state?.let { Floor2Mesh3DBuilder.buildRouteRibbon(it) }
        routeDirty = true
    }

    fun setClosures(closures: List<AdminClosure3D>) {
        closureLayer = if (closures.isEmpty()) null else Floor2Mesh3DBuilder.buildClosureBarriers(closures)
        closureDirty = true
        badgesDirty = true
    }

    fun setS24PhotoOverlays(glbs: List<GlbOverlayMesh> = emptyList(), splats: List<GaussianSplatCloud> = emptyList()) {
        glbOverlays = glbs
        splatOverlays = splats
        overlayDirty = true
    }

    // =========================================================================
    // GLSurfaceView.Renderer Lifecycle
    // =========================================================================

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        startTimeNs = SystemClock.elapsedRealtimeNanos()
        lastFrameNs = startTimeNs
        staticGpu.clear()
        glbGpus.clear()
        splatGpus.clear()
        escalatorBeltGpu = null
        routeActiveGpu = null; routeHaloGpu = null; routeShadowGpu = null; routePassedGpu = null
        routeAltGpus.clear()
        closureGpu = null
        atlasTex = 0

        compileShaders()
        buildUnitQuadAndPinGeometry()
        sceneDirty = scene != null
        routeDirty = routeMeshes != null
        closureDirty = closureLayer != null
        overlayDirty = glbOverlays.isNotEmpty() || splatOverlays.isNotEmpty()
        badgesDirty = scene != null
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        camera.setViewportSize(width, height, density)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val dtSec = ((nowNs - lastFrameNs).coerceIn(0L, 100_000_000L)) / 1e9
        lastFrameNs = nowNs
        val timeSec = ((nowNs - startTimeNs) / 1e9).toFloat()

        val wasAnim = camera.step(dtSec)
        if (wasAnim) onFrameCameraUpdate?.invoke()

        // Smooth 350 ms 3D Photo cross-fade
        val targetFade = if (photo3DEnabled && (glbOverlays.isNotEmpty() || splatOverlays.isNotEmpty())) 1f else 0f
        if (abs(photoFade - targetFade) > 1e-3f) {
            val step = (dtSec / 0.35).toFloat()
            photoFade = if (photoFade < targetFade) min(targetFade, photoFade + step) else max(targetFade, photoFade - step)
        }

        val sc = scene
        if (sc != null) {
            if (sceneDirty) { uploadStaticScene(sc); sceneDirty = false }
            if (routeDirty) { uploadRouteMeshes(routeMeshes); routeDirty = false }
            if (closureDirty) { uploadClosures(closureLayer); closureDirty = false }
            if (overlayDirty) { uploadOverlays(); overlayDirty = false }
            if (badgesDirty) { rebuildBillboardAtlas(sc, closureLayer?.signBadges ?: emptyList()); badgesDirty = false }
        }

        val pal = sc?.palette ?: Map3DPalette.of(Map3DTheme.LIGHT)
        GLES30.glClearColor(pal.clearRgb[0], pal.clearRgb[1], pal.clearRgb[2], 1f)
        GLES30.glClearDepthf(1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // Pass 0: Sky/Floor studio gradient backdrop (solid clear color at pitch=0°, gentle horizon in 3D)
        drawSkyBackdrop(pal)

        if (sc == null) return

        val vp = camera.viewProjMat
        val extrudeK = camera.extrudeK
        val clipAabb = activePhotoClipAabb()

        // Pass 1: Opaque structural Floor-2 geometry + aligned S24 Ultra .glb chunks (Depth write ON)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        // 1a. Outer plinth + tiled walkable slab
        drawArchLayer(sc.outerPlinth, vp, extrudeK, pal, clipAabb, photoFade)
        drawFloorSlab(sc.corridorSlab, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.floorAccents, vp, extrudeK, pal, clipAabb, photoFade)

        // 1b. Booths: flat 2D footprint at pitch ~ 0°, crisp 3D U-shaped cubicles when extrudeK > 0.05
        if (extrudeK <= 0.05f) {
            drawArchLayer(sc.booths2DFootprint, vp, 1f, pal, clipAabb, photoFade)
        } else {
            drawArchLayer(sc.booths3D, vp, extrudeK, pal, clipAabb, photoFade)
        }

        // 1c. Service islands (3.6 m), WC cores (3.2 m), Welded walls (3.8 m), rim, doors, halls plinth/cornice, Atom, escalators
        drawArchLayer(sc.serviceIslands, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.wcCores, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.walls, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.wallRim, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.doorThresholds, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.hallPlinthsAndCornices, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.atomAmphitheater, vp, extrudeK, pal, clipAabb, photoFade)
        drawArchLayer(sc.escalatorSolids, vp, extrudeK, pal, clipAabb, photoFade)

        // 1d. Optional aligned S24 Ultra .glb photogrammetry chunks (same Floor2LocalMetric frame!)
        if (photoFade > 0.01f) {
            for ((glb, gpu) in glbGpus) {
                drawRawArchGpu(gpu, glb.layer, vp, extrudeK, pal, clipAabb, 0f)
            }
        }

        // Pass 2: Translucent architectural layers (AO skirt, animated escalator belts, glass halls/roofs, 3DGS splats)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        if (extrudeK >= 0.02f) {
            drawArchLayer(sc.islandAoSkirt, vp, extrudeK, pal, clipAabb, photoFade)
        }
        drawEscalatorBelts(vp, extrudeK, pal, timeSec)
        drawGlassLayer(sc.hallGlassWalls, vp, extrudeK, mullionSpacing = 2.4f, alphaScale = 1f)
        val roofRevealScale = if (selectedHallId != null || camera.eyeDistanceM < 65f) 0.22f else 1f
        drawGlassLayer(sc.hallGlassRoofs, vp, extrudeK, mullionSpacing = 0f, alphaScale = roofRevealScale)
        drawGlassLayer(sc.escalatorGlass, vp, extrudeK, mullionSpacing = 0f, alphaScale = 1f)

        // Optional S24 Ultra 3D Gaussian Splats (.splat / .spz) tested against Pass 1 depth buffer
        if (photoFade > 0.01f && splatGpus.isNotEmpty()) {
            drawGaussianSplats(vp, extrudeK)
        }

        // Pass 3: Dynamic Navigation Overlays (3D Route Ribbon, 3D Red Admin Closures, Pulsing Beacon, User Arrow)
        drawRouteOverlays(vp, extrudeK, pal, timeSec)
        drawAdminClosures(vp, extrudeK, pal, timeSec)
        routeMeshes?.goalLocal?.let { drawPulsingDestinationBeacon(it[0], it[1], vp, extrudeK, pal, timeSec) }
        userPose?.let { drawUserArrow3D(it, vp, extrudeK, pal) }

        // Pass 4: Crisp Screen-Space 3D Billboard POI Badges + Vertical Tethers
        drawBillboards(extrudeK)

        GLES30.glDepthMask(true)
        GLES30.glBindVertexArray(0)
    }

    // =========================================================================
    // Pass Implementations
    // =========================================================================

    private fun drawSkyBackdrop(pal: Map3DPalette) {
        val tiltFrac = Camera3DController.smoothstep(2f, 52f, camera.pitchDeg)
        if (tiltFrac < 0.01f) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(progSky)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progSky, "uClear"), 1, pal.clearRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progSky, "uHorizon"), 1, pal.skyHorizonRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progSky, "uZenith"), 1, pal.skyZenithRgb, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSky, "uTiltFrac"), tiltFrac)
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawFloorSlab(layer: MeshLayer, vp: FloatArray, extrudeK: Float, pal: Map3DPalette, clipAabb: FloatArray, pFade: Float) {
        val gpu = staticGpu[layer.name] ?: return
        GLES30.glUseProgram(progSlab)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progSlab, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSlab, "uExtrudeK"), extrudeK)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(progSlab, "uSunDir"), -0.419f, -0.579f, 0.699f)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progSlab, "uSkyColor"), 1, pal.sunSkyRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progSlab, "uGroundColor"), 1, pal.sunGroundRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progSlab, "uGridColor"), 1, pal.tileGridRgb, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSlab, "uScalePxM"), camera.scale)
        GLES30.glUniform4fv(GLES30.glGetUniformLocation(progSlab, "uPhotoClipAabb"), 1, clipAabb, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSlab, "uPhotoFade"), if (isLayerSuppressed(layer.suppressKey)) pFade else 0f)
        GLES30.glBindVertexArray(gpu.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpu.count, GLES30.GL_UNSIGNED_INT, 0)
    }

    private fun drawArchLayer(layer: MeshLayer, vp: FloatArray, extrudeK: Float, pal: Map3DPalette, clipAabb: FloatArray, pFade: Float) {
        val gpu = staticGpu[layer.name] ?: return
        val fade = if (isLayerSuppressed(layer.suppressKey)) pFade else 0f
        drawRawArchGpu(gpu, layer, vp, extrudeK, pal, clipAabb, fade)
    }

    private fun drawRawArchGpu(gpu: GpuMesh, layer: MeshLayer, vp: FloatArray, extrudeK: Float, pal: Map3DPalette, clipAabb: FloatArray, fade: Float) {
        if (gpu.count <= 0) return
        GLES30.glUseProgram(progArch)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progArch, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progArch, "uExtrudeK"), extrudeK)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(progArch, "uSunDir"), -0.419f, -0.579f, 0.699f)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progArch, "uSkyColor"), 1, pal.sunSkyRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progArch, "uGroundColor"), 1, pal.sunGroundRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progArch, "uRimColor"), 1, layer.rimRgb, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progArch, "uTopZ"), layer.topZ)
        GLES30.glUniform4fv(GLES30.glGetUniformLocation(progArch, "uPhotoClipAabb"), 1, clipAabb, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progArch, "uPhotoFade"), fade)
        GLES30.glBindVertexArray(gpu.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpu.count, GLES30.GL_UNSIGNED_INT, 0)
    }

    private fun drawGlassLayer(layer: MeshLayer, vp: FloatArray, extrudeK: Float, mullionSpacing: Float, alphaScale: Float) {
        val gpu = staticGpu[layer.name] ?: return
        if (gpu.count <= 0 || extrudeK < 0.02f) return
        GLES30.glUseProgram(progGlass)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progGlass, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progGlass, "uExtrudeK"), extrudeK)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progGlass, "uEyePos"), 1, camera.eyePos, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progGlass, "uMullionSpacing"), mullionSpacing)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progGlass, "uAlphaScale"), alphaScale * extrudeK)
        GLES30.glBindVertexArray(gpu.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpu.count, GLES30.GL_UNSIGNED_INT, 0)
    }

    private fun drawEscalatorBelts(vp: FloatArray, extrudeK: Float, pal: Map3DPalette, timeSec: Float) {
        val gpu = escalatorBeltGpu ?: return
        if (gpu.count <= 0) return
        GLES30.glUseProgram(progRibbon)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progRibbon, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uExtrudeK"), extrudeK)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uTimeSec"), timeSec)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progRibbon, "uMode"), 3) // Escalator UP/DOWN chevrons
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCoreColor"), 1, pal.escUpRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCasingColor"), 1, pal.escDownRgb, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uAlpha"), 0.92f)
        GLES30.glBindVertexArray(gpu.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpu.count, GLES30.GL_UNSIGNED_INT, 0)
    }

    private fun drawRouteOverlays(vp: FloatArray, extrudeK: Float, pal: Map3DPalette, timeSec: Float) {
        if (routeActiveGpu == null && routeAltGpus.isEmpty() && routePassedGpu == null) return
        GLES30.glUseProgram(progRibbon)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progRibbon, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uExtrudeK"), max(0.15f, extrudeK))
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uTimeSec"), timeSec)

        // Ground drop shadow
        routeShadowGpu?.let { g ->
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progRibbon, "uMode"), 2) // Gaussian shadow
            GLES30.glUniform3f(GLES30.glGetUniformLocation(progRibbon, "uCoreColor"), 0.06f, 0.09f, 0.16f)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uAlpha"), 0.24f)
            GLES30.glBindVertexArray(g.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.count, GLES30.GL_UNSIGNED_INT, 0)
        }

        // Passed grey tail
        routePassedGpu?.let { g ->
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progRibbon, "uMode"), 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCoreColor"), 1, pal.routePassedRgb, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCasingColor"), 1, pal.routeCasingRgb, 0)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uAlpha"), 0.85f)
            GLES30.glBindVertexArray(g.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.count, GLES30.GL_UNSIGNED_INT, 0)
        }

        // Alternative routes
        for (alt in routeAltGpus) {
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progRibbon, "uMode"), 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCoreColor"), 1, pal.routeAltRgb, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCasingColor"), 1, pal.routeCasingRgb, 0)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uAlpha"), 0.78f)
            GLES30.glBindVertexArray(alt.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, alt.count, GLES30.GL_UNSIGNED_INT, 0)
        }

        // Additive outer luminous halo
        routeHaloGpu?.let { g ->
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progRibbon, "uMode"), 2)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCoreColor"), 1, pal.routeCoreRgb, 0)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uAlpha"), 0.34f)
            GLES30.glBindVertexArray(g.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.count, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        }

        // Active glowing 3D beveled route ribbon: Pass 3a (GL_LEQUAL crisp) + Pass 3b (GL_GREATER X-ray ghost!)
        routeActiveGpu?.let { g ->
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progRibbon, "uMode"), 1) // Animated forward chevrons
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCoreColor"), 1, pal.routeCoreRgb, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(progRibbon, "uCasingColor"), 1, pal.routeCasingRgb, 0)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uAlpha"), 0.98f)
            GLES30.glBindVertexArray(g.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.count, GLES30.GL_UNSIGNED_INT, 0)

            // Pass 3b: X-ray ghost trace behind occluding columns/booths
            GLES30.glDepthFunc(GLES30.GL_GREATER)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progRibbon, "uAlpha"), 0.30f)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.count, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        }
    }

    private fun drawAdminClosures(vp: FloatArray, extrudeK: Float, pal: Map3DPalette, timeSec: Float) {
        val g = closureGpu ?: return
        if (g.count <= 0) return
        GLES30.glUseProgram(progHazard)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progHazard, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progHazard, "uExtrudeK"), extrudeK)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progHazard, "uTimeSec"), timeSec)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progHazard, "uEyePos"), 1, camera.eyePos, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progHazard, "uRedColor"), 1, pal.closureRedRgb, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progHazard, "uStripeColor"), 1, pal.closureStripeRgb, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progHazard, "uAlphaScale"), 1f)
        GLES30.glBindVertexArray(g.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.count, GLES30.GL_UNSIGNED_INT, 0)

        // Subtle X-ray visibility behind walls
        GLES30.glDepthFunc(GLES30.GL_GREATER)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progHazard, "uAlphaScale"), 0.25f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.count, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
    }

    private fun drawPulsingDestinationBeacon(lx: Float, ly: Float, vp: FloatArray, extrudeK: Float, pal: Map3DPalette, timeSec: Float) {
        GLES30.glUseProgram(progBeacon)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progBeacon, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progBeacon, "uColor"), 1, pal.routeCoreRgb, 0)

        // 1. Dual phase-staggered pulsing ground ripples (period = 1.8 s, radius 0.55 -> 2.90 m)
        GLES30.glBindVertexArray(quadVao)
        for (phaseOff in floatArrayOf(0f, 0.5f)) {
            val t = ((timeSec / 1.8f) + phaseOff) % 1f
            val r = 0.55f + t * 2.35f
            val a = (1f - t) * (1f - t) * 0.68f
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progBeacon, "uKind"), 0) // Ripple ring
            GLES30.glUniform4f(GLES30.glGetUniformLocation(progBeacon, "uCenterScale"), lx, ly, 0.045f, r)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progBeacon, "uAlpha"), a)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }

        // 2. Bobbing 3D faceted destination pin + vertical glowing beacon stem
        val bobZ = (2.85f + 0.18f * sin(2.0 * PI * timeSec / 2.2).toFloat()) * max(0.15f, extrudeK)
        val pinScale = (camera.eyeDistanceM * 0.014f).coerceIn(0.65f, 2.4f)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progBeacon, "uKind"), 1) // 3D Pin mesh
        GLES30.glUniform4f(GLES30.glGetUniformLocation(progBeacon, "uCenterScale"), lx, ly, bobZ, pinScale)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progBeacon, "uAlpha"), 1f)
        GLES30.glBindVertexArray(pinVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, pinVertCount)
    }

    private fun drawUserArrow3D(pose: UserPose3D, vp: FloatArray, extrudeK: Float, pal: Map3DPalette) {
        GLES30.glUseProgram(progBeacon)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progBeacon, "uViewProj"), 1, false, vp, 0)

        // Ground accuracy disc (z = 0.03 m)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progBeacon, "uKind"), 2) // Filled accuracy circle
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(progBeacon, "uColor"), 1, pal.routeCoreRgb, 0)
        GLES30.glUniform4f(GLES30.glGetUniformLocation(progBeacon, "uCenterScale"), pose.lx, pose.ly, 0.032f, pose.accuracyM.coerceIn(1.2f, 40f))
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progBeacon, "uAlpha"), 0.22f * pose.alpha)
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // Hovering yellow 3D user chevron/beacon (z = 0.52 m)
        val z = 0.52f * max(0.12f, extrudeK)
        val s = (camera.eyeDistanceM * 0.012f).coerceIn(0.55f, 2.1f)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progBeacon, "uKind"), 1)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(progBeacon, "uColor"), 1.0f, 0.80f, 0.0f)
        GLES30.glUniform4f(GLES30.glGetUniformLocation(progBeacon, "uCenterScale"), pose.lx, pose.ly, z, s)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progBeacon, "uAlpha"), pose.alpha)
        GLES30.glBindVertexArray(pinVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, pinVertCount)
    }

    private fun drawGaussianSplats(vp: FloatArray, extrudeK: Float) {
        GLES30.glUseProgram(progSplat)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progSplat, "uViewProj"), 1, false, vp, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSplat, "uExtrudeK"), extrudeK)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSplat, "uFocalPx"), camera.viewportH / (2f * tan(Math.toRadians(camera.fovYDeg * 0.5)).toFloat()))
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSplat, "uFade"), photoFade)
        for ((cloud, gpu) in splatGpus) {
            if (cloud.count <= 0) continue
            GLES30.glBindVertexArray(gpu.vao)
            GLES30.glDrawArrays(GLES30.GL_POINTS, 0, cloud.count)
        }
    }

    private fun drawBillboards(extrudeK: Float) {
        if (atlasTex == 0 || atlasEntries.isEmpty()) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        placedRects.clear()
        val hits = ArrayList<Pair<PoiBadge3D, RectF>>()
        val w = camera.viewportW.toFloat()
        val h = camera.viewportH.toFloat()

        GLES30.glUseProgram(progBillboard)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlasTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progBillboard, "uTex"), 0)

        for (entry in atlasEntries) {
            val b = entry.badge
            // Progressive declutter by zoom scale
            if (b.category == "booth" && camera.scale < 2.2f * density / 3f) continue
            if (b.category == "wc" && camera.scale < 2.8f * density / 3f) continue
            if (b.category == "service" && camera.scale < 2.5f * density / 3f) continue

            val z = Camera3DController.lerp(0.10f, b.lz, extrudeK)
            if (!camera.worldToScreen(b.lx, b.ly, z, screenTmp)) continue
            val sx = screenTmp[0]; val sy = screenTmp[1]
            if (sx < -80f || sx > w + 80f || sy < -50f || sy > h + 50f) continue

            val rect = RectF(sx - entry.widthPx * 0.5f, sy - entry.heightPx * 0.5f, sx + entry.widthPx * 0.5f, sy + entry.heightPx * 0.5f)
            if (b.category != "closure" && placedRects.any { RectF.intersects(it, rect) }) continue
            placedRects.add(rect)
            hits.add(b to rect)

            // Draw crisp tether pin line in 3D when elevated
            if (extrudeK > 0.15f && camera.worldToScreen(b.lx, b.ly, b.tetherBaseZ * extrudeK, baseTmp)) {
                val nx0 = (2f * sx / w) - 1f; val ny0 = 1f - (2f * (sy + entry.heightPx * 0.45f) / h)
                val nx1 = (2f * baseTmp[0] / w) - 1f; val ny1 = 1f - (2f * baseTmp[1] / h)
                lineScratch[0] = nx0; lineScratch[1] = ny0; lineScratch[2] = 0f
                lineScratch[3] = nx1; lineScratch[4] = ny1; lineScratch[5] = 0f
                lineBuf.position(0); lineBuf.put(lineScratch); lineBuf.position(0)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(progBillboard, "uSolidLine"), 1)
                GLES30.glUniform4f(
                    GLES30.glGetUniformLocation(progBillboard, "uLineColor"),
                    Color.red(b.accentArgb) / 255f, Color.green(b.accentArgb) / 255f, Color.blue(b.accentArgb) / 255f, 0.85f * extrudeK,
                )
                GLES30.glLineWidth(max(1.5f, 1.2f * density))
                GLES30.glBindVertexArray(billboardLineVao)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, billboardLineVbo)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, 24, lineBuf)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, 2)
            }

            // Draw textured billboard pill quad in NDC
            val x0 = (2f * rect.left / w) - 1f; val x1 = (2f * rect.right / w) - 1f
            val y0 = 1f - (2f * rect.bottom / h); val y1 = 1f - (2f * rect.top / h)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progBillboard, "uSolidLine"), 0)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(progBillboard, "uNdcRect"), x0, y0, x1, y1)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(progBillboard, "uUvRect"), entry.u0, entry.v0, entry.u1, entry.v1)
            GLES30.glBindVertexArray(quadVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        visibleBadgeHits = hits
    }

    // =========================================================================
    // GPU Upload Helpers & Billboard Texture Atlas Generation
    // =========================================================================

    private fun uploadStaticScene(sc: Floor2Scene3D) {
        deleteGpuMap(staticGpu)
        val layers = sc.allOpaqueLayers() + listOf(sc.islandAoSkirt, sc.booths2DFootprint, sc.hallGlassWalls, sc.hallGlassRoofs, sc.escalatorGlass)
        for (l in layers) staticGpu[l.name] = uploadMeshLayer(l)
        escalatorBeltGpu?.let { deleteGpuMesh(it) }
        escalatorBeltGpu = uploadRibbonLayer(sc.escalatorBelts)
    }

    private fun uploadRouteMeshes(rm: Route3DMeshes?) {
        routeActiveGpu?.let { deleteGpuMesh(it) }; routeActiveGpu = null
        routeHaloGpu?.let { deleteGpuMesh(it) }; routeHaloGpu = null
        routeShadowGpu?.let { deleteGpuMesh(it) }; routeShadowGpu = null
        routePassedGpu?.let { deleteGpuMesh(it) }; routePassedGpu = null
        routeAltGpus.forEach { deleteGpuMesh(it) }; routeAltGpus.clear()
        if (rm == null) return
        routeActiveGpu = rm.activeRibbon?.let { uploadRibbonLayer(it) }
        routeHaloGpu = rm.activeHalo?.let { uploadRibbonLayer(it) }
        routeShadowGpu = rm.activeShadow?.let { uploadRibbonLayer(it) }
        routePassedGpu = rm.passedRibbon?.let { uploadRibbonLayer(it) }
        for (alt in rm.alternativeRibbons) routeAltGpus.add(uploadRibbonLayer(alt))
    }

    private fun uploadClosures(hl: HazardLayer?) {
        closureGpu?.let { deleteGpuMesh(it) }; closureGpu = null
        if (hl == null || hl.indexCount == 0) return
        val vao = genOne { GLES30.glGenVertexArrays(1, it, 0) }
        val vbo = genOne { GLES30.glGenBuffers(1, it, 0) }
        val ibo = genOne { GLES30.glGenBuffers(1, it, 0) }
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        hl.vertices.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, hl.vertexCount * HazardLayer.STRIDE_BYTES, hl.vertices, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, HazardLayer.STRIDE_BYTES, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, HazardLayer.STRIDE_BYTES, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, HazardLayer.STRIDE_BYTES, 24)
        GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, HazardLayer.STRIDE_BYTES, 32)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        hl.indices.position(0)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, hl.indexCount * 4, hl.indices, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        closureGpu = GpuMesh(vao, vbo, ibo, hl.indexCount)
    }

    private fun uploadOverlays() {
        glbGpus.forEach { deleteGpuMesh(it.second) }; glbGpus.clear()
        for (g in glbOverlays) glbGpus.add(g to uploadMeshLayer(g.layer))

        splatGpus.forEach { deleteGpuMesh(it.second) }; splatGpus.clear()
        for (s in splatOverlays) {
            if (s.count <= 0) continue
            val vao = genOne { GLES30.glGenVertexArrays(1, it, 0) }
            val vbo = genOne { GLES30.glGenBuffers(1, it, 0) }
            GLES30.glBindVertexArray(vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            s.interleaved.position(0)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, s.count * GaussianSplatCloud.STRIDE_BYTES, s.interleaved, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, GaussianSplatCloud.STRIDE_BYTES, 0)
            GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, GaussianSplatCloud.STRIDE_BYTES, 24)
            GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, GaussianSplatCloud.STRIDE_BYTES, 40)
            GLES30.glBindVertexArray(0)
            splatGpus.add(s to GpuMesh(vao, vbo, 0, s.count))
        }
    }

    private fun uploadMeshLayer(l: MeshLayer): GpuMesh {
        val vao = genOne { GLES30.glGenVertexArrays(1, it, 0) }
        val vbo = genOne { GLES30.glGenBuffers(1, it, 0) }
        val ibo = genOne { GLES30.glGenBuffers(1, it, 0) }
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        l.vertices.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, l.vertexCount * MeshLayer.STRIDE_BYTES, l.vertices, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, MeshLayer.STRIDE_BYTES, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, MeshLayer.STRIDE_BYTES, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, MeshLayer.STRIDE_BYTES, 24)
        GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, MeshLayer.STRIDE_BYTES, 40)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        l.indices.position(0)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, l.indexCount * 4, l.indices, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        return GpuMesh(vao, vbo, ibo, l.indexCount)
    }

    private fun uploadRibbonLayer(l: RibbonLayer): GpuMesh {
        val vao = genOne { GLES30.glGenVertexArrays(1, it, 0) }
        val vbo = genOne { GLES30.glGenBuffers(1, it, 0) }
        val ibo = genOne { GLES30.glGenBuffers(1, it, 0) }
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        l.vertices.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, l.vertexCount * RibbonLayer.STRIDE_BYTES, l.vertices, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, RibbonLayer.STRIDE_BYTES, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, RibbonLayer.STRIDE_BYTES, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, RibbonLayer.STRIDE_BYTES, 20)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        l.indices.position(0)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, l.indexCount * 4, l.indices, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        return GpuMesh(vao, vbo, ibo, l.indexCount)
    }

    /** Packs all Floor-2 POI pills (Halls, Booths 9–31, Escalators, Closures) into a single crisp GL_TEXTURE_2D atlas. */
    private fun rebuildBillboardAtlas(sc: Floor2Scene3D, extraBadges: List<PoiBadge3D>) {
        val all = (extraBadges + sc.badges).sortedByDescending { it.priority }
        if (all.isEmpty()) return
        val atlasW = 1024
        val atlasH = 1024
        val bmp = Bitmap.createBitmap(atlasW, atlasH, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 11.5f * density
            textAlign = Paint.Align.CENTER
        }
        val pBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val pBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f * density }

        val entries = ArrayList<AtlasEntry>(all.size)
        var curX = 6f; var curY = 6f; var rowH = 0f
        val padX = 9f * density; val padY = 5f * density

        for (b in all) {
            val label = when {
                b.category == "booth" && b.badgeNumber != null -> "${b.badgeNumber} · ${b.shortTitle}".take(20)
                b.category == "closure" -> "⛔ ${b.shortTitle}".take(18)
                else -> b.shortTitle.take(24)
            }
            val tw = pText.measureText(label)
            val fm = pText.fontMetrics
            val th = fm.descent - fm.ascent
            val pillW = (tw + padX * 2f).coerceAtLeast(24f * density)
            val pillH = th + padY * 2f
            if (curX + pillW + 6f > atlasW) { curX = 6f; curY += rowH + 6f; rowH = 0f }
            if (curY + pillH + 6f > atlasH) break

            val rect = RectF(curX, curY, curX + pillW, curY + pillH)
            val rad = pillH * 0.48f
            val isBooth = b.category == "booth"
            pBg.color = if (isBooth) Color.WHITE else b.accentArgb
            pBorder.color = if (isBooth) b.accentArgb else Color.WHITE
            cv.drawRoundRect(rect, rad, rad, pBg)
            cv.drawRoundRect(rect, rad, rad, pBorder)

            pText.color = if (isBooth) Color.rgb(15, 23, 42) else Color.WHITE
            val textY = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
            cv.drawText(label, rect.centerX(), textY, pText)

            entries.add(
                AtlasEntry(
                    badge = b,
                    u0 = curX / atlasW, v0 = curY / atlasH,
                    u1 = (curX + pillW) / atlasW, v1 = (curY + pillH) / atlasH,
                    widthPx = pillW, heightPx = pillH,
                ),
            )
            curX += pillW + 6f
            rowH = max(rowH, pillH)
        }

        if (atlasTex != 0) GLES30.glDeleteTextures(1, intArrayOf(atlasTex), 0)
        atlasTex = genOne { GLES30.glGenTextures(1, it, 0) }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlasTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        atlasEntries = entries
    }

    private fun buildUnitQuadAndPinGeometry() {
        // Unit quad [-1..1]^2 for sky backdrop, pulsing ripples, billboards
        val qData = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val qb = ByteBuffer.allocateDirect(qData.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(qData); position(0) }
        quadVao = genOne { GLES30.glGenVertexArrays(1, it, 0) }
        quadVbo = genOne { GLES30.glGenBuffers(1, it, 0) }
        GLES30.glBindVertexArray(quadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, qData.size * 4, qb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)

        // Low-poly 3D faceted diamond/teardrop pin + tapered beacon stem
        val verts = ArrayList<Float>()
        fun pushTri(a: FloatArray, b: FloatArray, c: FloatArray) {
            verts.add(a[0]); verts.add(a[1]); verts.add(a[2])
            verts.add(b[0]); verts.add(b[1]); verts.add(b[2])
            verts.add(c[0]); verts.add(c[1]); verts.add(c[2])
        }
        val segs = 12
        val topApex = floatArrayOf(0f, 0f, 0.85f)
        val botApex = floatArrayOf(0f, 0f, -0.75f)
        val stemBase = floatArrayOf(0f, 0f, -2.5f)
        for (i in 0 until segs) {
            val a0 = (2.0 * PI * i / segs).toFloat()
            val a1 = (2.0 * PI * (i + 1) / segs).toFloat()
            val p0 = floatArrayOf(0.55f * cos(a0), 0.55f * sin(a0), 0.15f)
            val p1 = floatArrayOf(0.55f * cos(a1), 0.55f * sin(a1), 0.15f)
            pushTri(topApex, p0, p1)
            pushTri(botApex, p1, p0)
            // Narrow vertical glowing stem down to ground
            val s0 = floatArrayOf(0.06f * cos(a0), 0.06f * sin(a0), -0.65f)
            val s1 = floatArrayOf(0.06f * cos(a1), 0.06f * sin(a1), -0.65f)
            pushTri(stemBase, s1, s0)
        }
        pinVertCount = verts.size / 3
        val pb = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            for (v in verts) put(v); position(0)
        }
        pinVao = genOne { GLES30.glGenVertexArrays(1, it, 0) }
        pinVbo = genOne { GLES30.glGenBuffers(1, it, 0) }
        GLES30.glBindVertexArray(pinVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, pinVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, pb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)

        // Reusable 2-vertex dynamic line VAO for billboard tether stems
        billboardLineVao = genOne { GLES30.glGenVertexArrays(1, it, 0) }
        billboardLineVbo = genOne { GLES30.glGenBuffers(1, it, 0) }
        GLES30.glBindVertexArray(billboardLineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, billboardLineVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 24, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun activePhotoClipAabb(): FloatArray {
        val g = glbOverlays.firstOrNull()?.aabbLocal ?: splatOverlays.firstOrNull()?.aabbLocal
        return if (g != null) floatArrayOf(g[0], g[1], g[3], g[4]) else floatArrayOf(0f, 0f, 0f, 0f)
    }

    private fun isLayerSuppressed(key: String): Boolean {
        if (glbOverlays.any { key in it.suppressLayers }) return true
        if (splatOverlays.any { key in it.suppressLayers }) return true
        return false
    }

    private fun deleteGpuMap(map: HashMap<String, GpuMesh>) {
        map.values.forEach { deleteGpuMesh(it) }
        map.clear()
    }

    private fun deleteGpuMesh(g: GpuMesh) {
        if (g.vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(g.vao), 0)
        if (g.vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(g.vbo), 0)
        if (g.ibo != 0) GLES30.glDeleteBuffers(1, intArrayOf(g.ibo), 0)
    }

    private fun genOne(fn: (IntArray) -> Unit): Int {
        val a = IntArray(1); fn(a); return a[0]
    }

    // =========================================================================
    // GLSL ES 3.00 Shaders
    // =========================================================================

    private fun compileShaders() {
        progSky = linkProgram(VS_SKY, FS_SKY)
        progArch = linkProgram(VS_ARCH, FS_ARCH)
        progSlab = linkProgram(VS_ARCH, FS_SLAB)
        progGlass = linkProgram(VS_ARCH, FS_GLASS)
        progRibbon = linkProgram(VS_RIBBON, FS_RIBBON)
        progHazard = linkProgram(VS_HAZARD, FS_HAZARD)
        progBeacon = linkProgram(VS_BEACON, FS_BEACON)
        progBillboard = linkProgram(VS_BILLBOARD, FS_BILLBOARD)
        progSplat = linkProgram(VS_SPLAT, FS_SPLAT)
    }

    private fun linkProgram(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(s)
                GLES30.glDeleteShader(s)
                throw IllegalStateException("GLSL compile error: $log")
            }
            return s
        }
        val p = GLES30.glCreateProgram()
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        if (ok[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            GLES30.glDeleteProgram(p)
            throw IllegalStateException("GLSL link error: $log")
        }
        return p
    }

    companion object {
        // 1. Sky / Floor Studio Gradient Backdrop (matches mv/navigator palette)
        private const val VS_SKY = """#version 300 es
            layout(location=0) in vec2 aQuad;
            out vec2 vUv;
            void main() {
                vUv = aQuad * 0.5 + 0.5;
                gl_Position = vec4(aQuad, 0.9999, 1.0);
            }
        """

        private const val FS_SKY = """#version 300 es
            precision mediump float;
            uniform vec3 uClear;
            uniform vec3 uHorizon;
            uniform vec3 uZenith;
            uniform float uTiltFrac;
            in vec2 vUv;
            out vec4 oColor;
            void main() {
                vec3 grad = mix(uClear, uHorizon, smoothstep(0.35, 0.72, vUv.y));
                grad = mix(grad, uZenith, smoothstep(0.68, 1.0, vUv.y));
                vec3 col = mix(uClear, grad, uTiltFrac);
                oColor = vec4(col, 1.0);
            }
        """

        // 2. Architectural Massing Vertex Shader (Walls, Islands, Booths, Atom, Slab, Glass)
        private const val VS_ARCH = """#version 300 es
            uniform mat4 uViewProj;
            uniform float uExtrudeK;
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            layout(location=2) in vec4 aColor;
            layout(location=3) in float aAo;
            out vec3 vWorldPos;
            out vec3 vNorm;
            out vec4 vColor;
            out float vAo;
            void main() {
                // Keep monotonic depth stratification in 2D (extrudeK == 0) so coplanar layers never z-fight
                float zScale = mix(0.01, 1.0, uExtrudeK);
                vec3 p = vec3(aPos.xy, aPos.z * zScale);
                vWorldPos = p;
                vNorm = aNorm;
                vColor = aColor;
                vAo = aAo;
                gl_Position = uViewProj * vec4(p, 1.0);
            }
        """

        // 2a. Architectural Wall / Island / Booth Fragment Shader (Directional + Hemisphere + Height AO + Crisp Edge Rim)
        private const val FS_ARCH = """#version 300 es
            precision highp float;
            uniform vec3 uSunDir;
            uniform vec3 uSkyColor;
            uniform vec3 uGroundColor;
            uniform vec3 uRimColor;
            uniform float uTopZ;
            uniform float uExtrudeK;
            uniform vec4 uPhotoClipAabb;
            uniform float uPhotoFade;
            in vec3 vWorldPos;
            in vec3 vNorm;
            in vec4 vColor;
            in float vAo;
            out vec4 oColor;
            void main() {
                vec3 N = normalize(vNorm);
                float ndl = max(dot(N, uSunDir), 0.0);
                vec3 hemi = mix(uGroundColor, uSkyColor, N.z * 0.5 + 0.5);
                float ao = mix(1.0, vAo, uExtrudeK);
                vec3 lit = vColor.rgb * (hemi * 0.62 + vec3(0.46) * ndl) * ao;

                // Crisp architectural top crown rim highlight on sidewalls
                float isSide = 1.0 - step(0.85, abs(N.z));
                float unscaledZ = vWorldPos.z / mix(0.01, 1.0, uExtrudeK);
                float topBand = smoothstep(uTopZ - 0.18, uTopZ, unscaledZ);
                lit += uRimColor * (isSide * topBand * 0.16 * uExtrudeK);

                // Subtle architectural edge contrast between orthogonal facades
                float facetContrast = isSide * (0.04 * abs(N.x) - 0.02 * abs(N.y)) * uExtrudeK;
                lit += vec3(facetContrast);

                float alpha = vColor.a;
                if (uPhotoFade > 0.001) {
                    vec2 dLo = vWorldPos.xy - uPhotoClipAabb.xy;
                    vec2 dHi = uPhotoClipAabb.zw - vWorldPos.xy;
                    float insideDist = min(min(dLo.x, dLo.y), min(dHi.x, dHi.y));
                    float clipMask = smoothstep(-0.75, 0.75, insideDist);
                    alpha *= mix(1.0, 1.0 - clipMask, uPhotoFade);
                    if (alpha < 0.01) discard;
                }
                oColor = vec4(lit, alpha);
            }
        """

        // 2b. Walkable Floor Slab Fragment Shader (Antialiased fwidth 3.0 m / 1.0 m Procedural Architectural Tile Grid)
        private const val FS_SLAB = """#version 300 es
            precision highp float;
            uniform vec3 uSunDir;
            uniform vec3 uSkyColor;
            uniform vec3 uGroundColor;
            uniform vec3 uGridColor;
            uniform float uScalePxM;
            uniform float uExtrudeK;
            uniform vec4 uPhotoClipAabb;
            uniform float uPhotoFade;
            in vec3 vWorldPos;
            in vec3 vNorm;
            in vec4 vColor;
            in float vAo;
            out vec4 oColor;
            float gridLine(vec2 p, float pitch) {
                vec2 coord = p / pitch;
                vec2 g = abs(fract(coord - 0.5) - 0.5) / max(fwidth(coord), vec2(1e-4));
                return 1.0 - min(min(g.x, g.y), 1.0);
            }
            void main() {
                vec3 N = normalize(vNorm);
                float ndl = max(dot(N, uSunDir), 0.0);
                vec3 hemi = mix(uGroundColor, uSkyColor, N.z * 0.5 + 0.5);
                vec3 lit = vColor.rgb * (hemi * 0.68 + vec3(0.36) * ndl) * mix(1.0, vAo, uExtrudeK);
                if (N.z > 0.85) {
                    float majorG = gridLine(vWorldPos.xy, 3.0) * 0.075;
                    float minorFade = smoothstep(8.0, 16.0, uScalePxM);
                    float minorG = gridLine(vWorldPos.xy, 1.0) * 0.04 * minorFade;
                    lit = mix(lit, uGridColor, clamp(majorG + minorG, 0.0, 0.14));
                }
                float alpha = vColor.a;
                if (uPhotoFade > 0.001) {
                    vec2 dLo = vWorldPos.xy - uPhotoClipAabb.xy;
                    vec2 dHi = uPhotoClipAabb.zw - vWorldPos.xy;
                    float insideDist = min(min(dLo.x, dLo.y), min(dHi.x, dHi.y));
                    float clipMask = smoothstep(-0.75, 0.75, insideDist);
                    alpha *= mix(1.0, 1.0 - clipMask, uPhotoFade);
                    if (alpha < 0.01) discard;
                }
                oColor = vec4(lit, alpha);
            }
        """

        // 2c. Translucent Biotech Glass Curtain & Mullions Fragment Shader
        private const val FS_GLASS = """#version 300 es
            precision highp float;
            uniform vec3 uEyePos;
            uniform float uMullionSpacing;
            uniform float uAlphaScale;
            in vec3 vWorldPos;
            in vec3 vNorm;
            in vec4 vColor;
            in float vAo; // Carries arc-length u for architectural mullions
            out vec4 oColor;
            void main() {
                vec3 N = normalize(vNorm);
                vec3 V = normalize(uEyePos - vWorldPos);
                float fresnel = pow(1.0 - abs(dot(N, V)), 2.4);
                float baseAlpha = clamp(0.20 + 0.42 * fresnel, 0.20, 0.68);
                vec3 col = vColor.rgb + vec3(0.18) * fresnel;
                if (uMullionSpacing > 0.1 && abs(N.z) < 0.5) {
                    float mDist = abs(fract(vAo / uMullionSpacing + 0.5) - 0.5) * uMullionSpacing;
                    float mullion = 1.0 - smoothstep(0.03, 0.06, mDist);
                    col = mix(col, vec3(0.88, 0.94, 0.94), mullion * 0.55);
                    baseAlpha = max(baseAlpha, mullion * 0.72);
                }
                oColor = vec4(col, baseAlpha * uAlphaScale * (vColor.a / 0.34));
            }
        """

        // 3. Animated 3D Glowing Route Ribbon & Escalator Chevrons
        private const val VS_RIBBON = """#version 300 es
            uniform mat4 uViewProj;
            uniform float uExtrudeK;
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec2 aUv;
            layout(location=2) in float aParam;
            out float vArcLenM;
            out float vAcross;
            out float vParam;
            void main() {
                float zScale = mix(0.01, 1.0, uExtrudeK);
                vec3 p = vec3(aPos.xy, aPos.z * zScale);
                vArcLenM = aUv.x;
                vAcross = aUv.y;
                vParam = aParam;
                gl_Position = uViewProj * vec4(p, 1.0);
            }
        """

        private const val FS_RIBBON = """#version 300 es
            precision highp float;
            uniform float uTimeSec;
            uniform int uMode; // 0=solid+casing, 1=active chevrons, 2=Gaussian halo/shadow, 3=escalator UP/DOWN
            uniform vec3 uCoreColor;
            uniform vec3 uCasingColor;
            uniform float uAlpha;
            in float vArcLenM;
            in float vAcross;
            in float vParam;
            out vec4 oColor;
            void main() {
                float ax = abs(vAcross);
                if (uMode == 2) {
                    float g = exp(-3.2 * vAcross * vAcross);
                    oColor = vec4(uCoreColor, uAlpha * g);
                    return;
                }
                if (uMode == 3) {
                    float dir = sign(vParam);
                    float phase = fract((vArcLenM - dir * uTimeSec * 0.55) / 1.40);
                    float tip = dir > 0.0 ? (phase - 0.5) - ax * 0.38 : (0.5 - phase) - ax * 0.38;
                    float chev = (1.0 - smoothstep(0.08, 0.14, abs(tip))) * (1.0 - smoothstep(0.65, 0.85, ax));
                    vec3 col = dir > 0.0 ? uCoreColor : uCasingColor;
                    if (chev < 0.05) discard;
                    oColor = vec4(col, chev * uAlpha);
                    return;
                }
                float casingMask = smoothstep(0.74, 0.78, ax);
                vec3 core = uCoreColor;
                if (uMode == 1) {
                    float phase = fract((vArcLenM - uTimeSec * 2.4) / 3.2);
                    float chevronDist = abs((phase - 0.5) - ax * 0.36);
                    float chev = (1.0 - smoothstep(0.07, 0.13, chevronDist)) * (1.0 - smoothstep(0.56, 0.62, ax));
                    core = mix(uCoreColor, vec3(1.0), chev * 0.92);
                }
                vec3 col = mix(core, uCasingColor, casingMask);
                oColor = vec4(col, uAlpha);
            }
        """

        // 4. Animated 3D Red Admin Closure Hazard Barrier
        private const val VS_HAZARD = """#version 300 es
            uniform mat4 uViewProj;
            uniform float uExtrudeK;
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            layout(location=2) in vec2 aUv;
            layout(location=3) in float aKind;
            out vec3 vWorldPos;
            out vec3 vNorm;
            out vec2 vUv;
            out float vKind;
            void main() {
                vec3 p = vec3(aPos.xy, aPos.z * max(0.05, uExtrudeK));
                vWorldPos = p;
                vNorm = aNorm;
                vUv = aUv;
                vKind = aKind;
                gl_Position = uViewProj * vec4(p, 1.0);
            }
        """

        private const val FS_HAZARD = """#version 300 es
            precision highp float;
            uniform float uTimeSec;
            uniform vec3 uEyePos;
            uniform vec3 uRedColor;
            uniform vec3 uStripeColor;
            uniform float uAlphaScale;
            in vec3 vWorldPos;
            in vec3 vNorm;
            in vec2 vUv;
            in float vKind;
            out vec4 oColor;
            void main() {
                if (vKind > 2.5) { // Dark steel stanchion post
                    oColor = vec4(0.16, 0.20, 0.25, 0.96 * uAlphaScale);
                    return;
                }
                if (vKind > 1.5) { // Ground hazard hatch disc / polygon
                    float h = step(0.5, fract((vUv.x + vUv.y - uTimeSec * 0.35) * 0.9));
                    vec3 col = mix(uRedColor, uStripeColor, h * 0.22);
                    oColor = vec4(col, 0.26 * uAlphaScale);
                    return;
                }
                if (vKind > 0.5) { // Translucent scrolling 45° red/white hazard energy wall
                    float stripe = step(0.5, fract((vUv.x + vUv.y - uTimeSec * 0.40) * 1.15));
                    vec3 N = normalize(vNorm);
                    vec3 V = normalize(uEyePos - vWorldPos);
                    float fresnel = pow(1.0 - abs(dot(N, V)), 2.0);
                    vec3 col = mix(uRedColor, uStripeColor, stripe * 0.85) + uRedColor * fresnel * 0.25;
                    oColor = vec4(col, (0.64 + 0.24 * fresnel) * uAlphaScale);
                    return;
                }
                // Solid red curb & neon-red top rail
                oColor = vec4(uRedColor, 0.96 * uAlphaScale);
            }
        """

        // 5. Pulsing 3D Destination Beacon & User Accuracy Disc
        private const val VS_BEACON = """#version 300 es
            uniform mat4 uViewProj;
            uniform int uKind; // 0=ground ripple, 1=3D pin, 2=filled disc
            uniform vec4 uCenterScale; // (lx, ly, lz, scale)
            layout(location=0) in vec3 aPos;
            out vec2 vLocal;
            out float vHeight;
            void main() {
                vLocal = aPos.xy;
                vHeight = aPos.z;
                vec3 p;
                if (uKind == 0 || uKind == 2) {
                    p = vec3(uCenterScale.xy + aPos.xy * uCenterScale.w, uCenterScale.z);
                } else {
                    p = uCenterScale.xyz + aPos * uCenterScale.w;
                }
                gl_Position = uViewProj * vec4(p, 1.0);
            }
        """

        private const val FS_BEACON = """#version 300 es
            precision highp float;
            uniform int uKind;
            uniform vec3 uColor;
            uniform float uAlpha;
            in vec2 vLocal;
            in float vHeight;
            out vec4 oColor;
            void main() {
                if (uKind == 0) {
                    float r = length(vLocal);
                    float ring = smoothstep(0.68, 0.84, r) * (1.0 - smoothstep(0.88, 1.0, r));
                    if (ring < 0.01) discard;
                    oColor = vec4(uColor, ring * uAlpha);
                    return;
                }
                if (uKind == 2) {
                    float r = length(vLocal);
                    if (r > 1.0) discard;
                    float rim = smoothstep(0.88, 0.98, r);
                    oColor = vec4(uColor, mix(uAlpha, min(1.0, uAlpha * 2.5), rim));
                    return;
                }
                vec3 col = mix(vec3(0.13, 0.13, 0.15), uColor, smoothstep(-0.3, 0.65, vHeight));
                oColor = vec4(col, uAlpha);
            }
        """

        // 6. Screen-Space 3D Billboard POI Badge + Vertical Tether
        private const val VS_BILLBOARD = """#version 300 es
            uniform int uSolidLine;
            uniform vec4 uNdcRect; // (x0, y0, x1, y1)
            uniform vec4 uUvRect;  // (u0, v0, u1, v1)
            layout(location=0) in vec3 aPos;
            out vec2 vUv;
            void main() {
                if (uSolidLine == 1) {
                    vUv = vec2(0.0);
                    gl_Position = vec4(aPos.xy, 0.0, 1.0);
                } else {
                    vec2 t = aPos.xy * 0.5 + 0.5;
                    vec2 ndc = mix(uNdcRect.xy, uNdcRect.zw, t);
                    vUv = vec2(mix(uUvRect.x, uUvRect.z, t.x), mix(uUvRect.w, uUvRect.y, t.y));
                    gl_Position = vec4(ndc, 0.0, 1.0);
                }
            }
        """

        private const val FS_BILLBOARD = """#version 300 es
            precision mediump float;
            uniform int uSolidLine;
            uniform vec4 uLineColor;
            uniform sampler2D uTex;
            in vec2 vUv;
            out vec4 oColor;
            void main() {
                if (uSolidLine == 1) {
                    oColor = uLineColor;
                    return;
                }
                vec4 c = texture(uTex, vUv);
                if (c.a < 0.04) discard;
                oColor = c;
            }
        """

        // 7. Aligned S24 Ultra Quantized 3D Gaussian Splat (.splat / .spz) Point-Splat Shader
        private const val VS_SPLAT = """#version 300 es
            uniform mat4 uViewProj;
            uniform float uExtrudeK;
            uniform float uFocalPx;
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec4 aColor;
            layout(location=2) in float aRadius;
            out vec4 vColor;
            void main() {
                float zScale = mix(0.01, 1.0, uExtrudeK);
                vec3 p = vec3(aPos.xy, aPos.z * zScale);
                vec4 clip = uViewProj * vec4(p, 1.0);
                gl_Position = clip;
                float depth = max(0.5, clip.w);
                gl_PointSize = clamp((aRadius * 2.4 * uFocalPx) / depth, 1.5, 48.0);
                vColor = aColor;
            }
        """

        private const val FS_SPLAT = """#version 300 es
            precision mediump float;
            uniform float uFade;
            in vec4 vColor;
            out vec4 oColor;
            void main() {
                vec2 d = gl_PointCoord * 2.0 - 1.0;
                float r2 = dot(d, d);
                if (r2 > 1.0) discard;
                float g = exp(-2.5 * r2);
                oColor = vec4(vColor.rgb, vColor.a * g * uFade);
            }
        """
    }
}

// =============================================================================
// 3. Drop-In Android GLSurfaceView with Complete 2D/3D Multi-Touch Gestures
// =============================================================================

/**
 * Self-contained OpenGL ES 3.0 3D Map SurfaceView ready to drop straight into `composeApp`.
 *
 * Gestures (exact `mv/navigator` parity + 3D tilt):
 *  - 1-finger drag: ground-plane anchored pan + fling inertia (`exp(-4.5 * dt)`)
 *  - 2-finger pinch + twist: zoom + orbit yaw (`|rotAcc| > 0.20 rad` deadzone)
 *  - 2-finger parallel vertical drag: smooth tilt (`0°..62°`, springs cleanly to `0°` if `< 6°`)
 *  - Single tap: 3D picking priority `Closure -> Booth -> Hall -> POI -> Ground`
 *  - Double tap: smooth `×1.8` anchor-locked zoom
 *  - Long press (550 ms): haptic feedback + `(lx, ly)` callback
 */
class Map3DGLSurfaceView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(ctx, attrs) {

    val renderer3D = Map3DGLRenderer(resources.displayMetrics.density)
    val camera: Camera3DController get() = renderer3D.camera

    var onGroundTap: ((lx: Float, ly: Float) -> Unit)? = null
    var onGroundLongPress: ((lx: Float, ly: Float) -> Unit)? = null
    var onBadgeTap: ((PoiBadge3D) -> Unit)? = null
    var onCameraChanged: ((pitchDeg: Float, compassNeedleDeg: Float, showCompass: Boolean) -> Unit)? = null

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var vt: VelocityTracker? = null

    private var downX = 0f; private var downY = 0f
    private var prevX = 0f; private var prevY = 0f
    private var moved = false
    private var multiTouch = false
    private var prevSpan = 0f
    private var prevAngle = 0f
    private var prevMidX = 0f; private var prevMidY = 0f
    private var prevY0 = 0f; private var prevY1 = 0f
    private var rotAcc = 0f
    private var rotActive = false
    private var tiltActive = false
    private var lastTapMs = 0L; private var lastTapX = 0f; private var lastTapY = 0f

    private val longPressRunnable = Runnable {
        if (!moved && !multiTouch) {
            val g = FloatArray(2)
            if (camera.screenToGround(downX, downY, g)) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onGroundLongPress?.invoke(g[0], g[1])
            }
        }
    }

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(DepthMsaaConfigChooser())
        setRenderer(renderer3D)
        renderMode = RENDERMODE_CONTINUOUSLY
        renderer3D.onFrameCameraUpdate = { notifyCameraUi() }
    }

    fun setScene(scene: Floor2Scene3D, fitCamera: Boolean = true) {
        queueEvent { renderer3D.setScene(scene, fitCamera) }
        requestRender()
    }

    fun setRoute(state: Route3DState?) {
        queueEvent { renderer3D.setRoute(state) }
        requestRender()
    }

    fun setClosures(closures: List<AdminClosure3D>) {
        queueEvent { renderer3D.setClosures(closures) }
        requestRender()
    }

    fun setUserPose(pose: UserPose3D?) {
        renderer3D.userPose = pose
        requestRender()
    }

    fun toggle2D3D(): Boolean {
        val to3D = camera.toggle2D3D()
        notifyCameraUi()
        requestRender()
        return to3D
    }

    fun resetCompassNorth(resetPitchTo2D: Boolean = false) {
        camera.resetCompassNorth(toggleBiotechPdfIfNorth = true, resetPitchTo2D = resetPitchTo2D)
        notifyCameraUi()
        requestRender()
    }

    fun zoomIn() { camera.zoomByAnimated(1.6f); requestRender() }
    fun zoomOut() { camera.zoomByAnimated(1f / 1.6f); requestRender() }

    private fun notifyCameraUi() {
        val cb = onCameraChanged ?: return
        val p = camera.pitchDeg
        val needle = camera.compassNeedleDeg
        val show = camera.showCompassReset
        mainHandler.post { cb(p, needle, show) }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                camera.cancelAnimations()
                vt?.recycle(); vt = VelocityTracker.obtain().also { it.addMovement(ev) }
                downX = ev.x; downY = ev.y; prevX = ev.x; prevY = ev.y
                moved = false; multiTouch = false; rotAcc = 0f; rotActive = false; tiltActive = false
                mainHandler.postDelayed(longPressRunnable, 550L)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (ev.pointerCount >= 2) {
                    multiTouch = true
                    moved = true
                    prevMidX = 0.5f * (ev.getX(0) + ev.getX(1))
                    prevMidY = 0.5f * (ev.getY(0) + ev.getY(1))
                    prevSpan = hypot((ev.getX(1) - ev.getX(0)).toDouble(), (ev.getY(1) - ev.getY(0)).toDouble()).toFloat().coerceAtLeast(10f)
                    prevAngle = atan2((ev.getY(1) - ev.getY(0)).toDouble(), (ev.getX(1) - ev.getX(0)).toDouble()).toFloat()
                    prevY0 = ev.getY(0); prevY1 = ev.getY(1)
                    rotAcc = 0f; rotActive = false; tiltActive = false
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(ev)
                if (ev.pointerCount >= 2) {
                    val x0 = ev.getX(0); val y0 = ev.getY(0)
                    val x1 = ev.getX(1); val y1 = ev.getY(1)
                    val midX = 0.5f * (x0 + x1); val midY = 0.5f * (y0 + y1)
                    val span = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat().coerceAtLeast(10f)
                    val ang = atan2((y1 - y0).toDouble(), (x1 - x0).toDouble()).toFloat()
                    val scaleRatio = span / prevSpan
                    val dy0 = y0 - prevY0; val dy1 = y1 - prevY1
                    val dyMid = midY - prevMidY

                    // Distinguish 2-finger parallel vertical tilt vs pinch/twist
                    val parallelVertical = !rotActive &&
                        abs(dyMid) > 2.5f &&
                        dy0 * dy1 > 0f &&
                        abs(dy0 - dy1) < 0.45f * abs(dyMid) &&
                        scaleRatio in 0.92f..1.08f

                    if (parallelVertical || tiltActive) {
                        tiltActive = true
                        camera.tiltByScreenDy(dyMid)
                    } else {
                        val dAng = Camera3DController.wrapAngleRad((ang - prevAngle).toDouble()).toFloat()
                        if (!rotActive) {
                            rotAcc += dAng
                            if (abs(rotAcc) > 0.20f) rotActive = true // 11.5° twist deadzone matching NaviMapView.kt
                        }
                        camera.twoFingerPinchOrbit(prevMidX, prevMidY, midX, midY, scaleRatio, if (rotActive) dAng else 0f)
                    }
                    prevMidX = midX; prevMidY = midY; prevSpan = span; prevAngle = ang
                    prevY0 = y0; prevY1 = y1
                    notifyCameraUi()
                    requestRender()
                } else if (!multiTouch) {
                    if (!moved && hypot((ev.x - downX).toDouble(), (ev.y - downY).toDouble()) > slop) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    if (moved) {
                        camera.panByScreenDelta(prevX, prevY, ev.x, ev.y)
                        prevX = ev.x; prevY = ev.y
                        notifyCameraUi()
                        requestRender()
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (tiltActive) camera.finishTiltGesture()
                if (ev.pointerCount == 2) {
                    val keep = if (ev.actionIndex == 0) 1 else 0
                    prevX = ev.getX(keep); prevY = ev.getY(keep)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (tiltActive) camera.finishTiltGesture()
                if (ev.actionMasked == MotionEvent.ACTION_UP && !moved && !multiTouch) {
                    val now = SystemClock.uptimeMillis()
                    val isDouble = (now - lastTapMs) < 300L && hypot((ev.x - lastTapX).toDouble(), (ev.y - lastTapY).toDouble()) < 48f * resources.displayMetrics.density
                    if (isDouble) {
                        lastTapMs = 0L
                        camera.zoomByAnimated(1.8f, ev.x, ev.y)
                        requestRender()
                    } else {
                        lastTapMs = now; lastTapX = ev.x; lastTapY = ev.y
                        handleSingleTap(ev.x, ev.y)
                    }
                } else if (ev.actionMasked == MotionEvent.ACTION_UP && moved && !multiTouch) {
                    vt?.computeCurrentVelocity(1000)
                    camera.startFling(vt?.xVelocity ?: 0f, vt?.yVelocity ?: 0f)
                    requestRender()
                }
                vt?.recycle(); vt = null
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun handleSingleTap(sx: Float, sy: Float) {
        val pad = 10f * resources.displayMetrics.density
        // Priority 1: Visible billboard badges (Closures first because sorted by priority desc!)
        for ((badge, rect) in renderer3D.visibleBadgeHits) {
            if (sx >= rect.left - pad && sx <= rect.right + pad && sy >= rect.top - pad && sy <= rect.bottom + pad) {
                onBadgeTap?.invoke(badge)
                return
            }
        }
        // Priority 2: Ground raycast tap
        val g = FloatArray(2)
        if (camera.screenToGround(sx, sy, g)) {
            onGroundTap?.invoke(g[0], g[1])
        }
    }

    /** Chooses 24-bit Depth Buffer + 4x MSAA EGL config for crisp architectural edges and zero z-fighting. */
    private class DepthMsaaConfigChooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            fun pick(samples: Int, depthBits: Int): EGLConfig? {
                val attrs = mutableListOf(
                    EGL10.EGL_RED_SIZE, 8,
                    EGL10.EGL_GREEN_SIZE, 8,
                    EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, depthBits,
                    EGL10.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT_KHR
                )
                if (samples > 0) attrs += listOf(EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, samples)
                attrs += EGL10.EGL_NONE
                val cfgs = arrayOfNulls<EGLConfig>(1)
                val num = IntArray(1)
                return if (egl.eglChooseConfig(display, attrs.toIntArray(), cfgs, 1, num) && num[0] > 0) cfgs[0] else null
            }
            return pick(4, 24) ?: pick(2, 24) ?: pick(0, 24) ?: pick(0, 16)
                ?: throw IllegalStateException("No OpenGL ES 3.0 depth-buffered EGLConfig available")
        }
    }
}
