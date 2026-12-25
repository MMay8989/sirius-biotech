package com.gmcnav.navi

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.gmcnav.navi.core.Building
import com.gmcnav.navi.core.Closure
import com.gmcnav.navi.core.Fix
import com.gmcnav.navi.core.GroundTruth
import com.gmcnav.navi.core.ManeuverBuilder
import com.gmcnav.navi.core.Place
import com.gmcnav.navi.core.Route
import ru.siriusbiotech.app.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Admin-managed restricted area cover polygon in absolute plan coordinates (x + cx, y + cy). */
data class MaskedZoneOverlay(
    val id: String = "",
    val floor: Int = 2,
    val polygon: List<Pair<Double, Double>>,
)

/**
 * Authentic mv/navigator overlay above the GL Floor-2 plan: labels, connectors, routes (active blue with white casing
 * and directional chevrons, alternatives lighter with "+N мин" balloons, passed part grey), start/finish pins, closures,
 * masked zones, the yellow navigation arrow with accuracy circle, and gestures (pan with fling inertia, pinch-zoom,
 * two-finger rotate, tap, long-press).
 */
class NaviMapView(ctx: Context) : View(ctx) {
    var data: MapData? = null
    var b: Building? = null
    var vp: Viewport? = null
    var floor = 2
    var routes: List<Route> = emptyList()
    var active = 0
    var progress = -1.0
    var guiding = false
    var start: Place? = null
    var goal: Place? = null
    var closures: List<Closure> = emptyList()
    var maskedZones: List<MaskedZoneOverlay> = emptyList()
    var fix: Fix? = null
    var fixAlpha = 1f
    var arrowX = Double.NaN; var arrowY = Double.NaN; var arrowFloor = 0; var arrowHeading = Double.NaN
    var truth: GroundTruth? = null
    var debug = false
    var outside = false
    var onTap: ((Int, Double, Double) -> Unit)? = null
    var onLongPress: ((Int, Double, Double) -> Unit)? = null
    var onUserGesture: (() -> Unit)? = null
    var onViewChanged: (() -> Unit)? = null
    var onClosureTap: ((Closure) -> Unit)? = null
    /** Tap on an alternative route line (route choice): its index. */
    var onRouteTap: ((Int) -> Unit)? = null
    /** Finger down on the map: camera animations stop. */
    var onTouchDown: (() -> Unit)? = null

    private val closureHits = ArrayList<Pair<Closure, FloatArray>>()

    private val dp = resources.displayMetrics.density
    private val tmp = FloatArray(2); private val tmp2 = FloatArray(2)
    private val placed = ArrayList<RectF>()
    private val standLabelPrefixRe = Regex("^стенд\\s*(?:№\\s*)?", RegexOption.IGNORE_CASE)
    private val path = Path()
    private val pLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11 * dp; color = Color.rgb(70, 78, 88) }
    private val pLabelZone = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11 * dp; color = Color.rgb(100, 108, 120) }
    private val pHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = Color.argb(230, 255, 255, 255) }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pMaskFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFDAEEEC.toInt() // #DAEEEC clean opaque pale-mint cover
    }
    private val pMaskStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * dp
        strokeJoin = Paint.Join.ROUND
        color = 0xFFC3DFDC.toInt() // #C3DFDC subtle matching shell edge
    }
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * dp; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val icLift: Drawable? = ctx.getDrawable(R.drawable.ya_glyph_lift)
    private val icEsc: Drawable? = ctx.getDrawable(R.drawable.ya_glyph_escalator)
    private val icNoEntry: Drawable? = ctx.getDrawable(R.drawable.ya_no_entry)
    private val icStairsUp: Drawable? = ctx.getDrawable(R.drawable.ya_stairs_glyph)
    private val icFinish: Drawable? = ctx.getDrawable(R.drawable.ya_finish)

    private fun scr(x: Double, y: Double, out: FloatArray = tmp) {
        val d = data!!; vp!!.toScreen((x - d.cx).toFloat(), (y - d.cy).toFloat(), out)
    }

    override fun onDraw(cv: Canvas) {
        val d = data ?: return; val v = vp ?: return; val bb = b
        val f = d.floors.firstOrNull { it.n == floor } ?: return
        placed.clear()
        // masked zones: opaque pale-mint (#DAEEEC) cover polygons over restricted floor-plan areas
        val hasMasks = maskedZones.isNotEmpty()
        if (hasMasks) drawMaskedZones(cv)
        // labels (clean sanitized Floor-2 halls, booths 9-31, entrances, partnering & services)
        var nLab = 0
        for (l in f.labels) {
            if (nLab > 220) break
            val zone = l.prio >= 2
            if (!zone && v.scale < 5.0f) continue
            if (zone && v.scale < 1.8f) continue
            if (hasMasks && isPointMasked(l.x + d.cx, l.y + d.cy)) continue
            v.toScreen(l.x, l.y, tmp)
            if (tmp[0] < -50 || tmp[1] < -20 || tmp[0] > width + 50 || tmp[1] > height + 20) continue
            val cleanLabel = l.text.replace(standLabelPrefixRe, "").trim().ifEmpty { l.text }
            val text = if (!zone && v.scale >= 12f && l.name.isNotEmpty()) "$cleanLabel · ${l.name}" else cleanLabel
            val p = if (zone) pLabelZone else pLabel
            val tw = p.measureText(text); val th = p.textSize
            val r = RectF(tmp[0] - tw / 2, tmp[1] - th, tmp[0] + tw / 2, tmp[1] + 3)
            if (placed.any { RectF.intersects(it, r) }) continue
            placed.add(r)
            pHalo.textSize = p.textSize
            cv.drawText(text, r.left, tmp[1], pHalo); cv.drawText(text, r.left, tmp[1], p)
            nLab++
        }
        // connectors (escalators)
        if (bb != null && v.scale >= 2.5f) for (c in bb.conns) {
            val p = c.pos[floor] ?: continue
            if (hasMasks && isPointMasked(p[0], p[1])) continue
            scr(p[0], p[1])
            if (tmp[0] < -20 || tmp[1] < -20 || tmp[0] > width + 20 || tmp[1] > height + 20) continue
            val s = 9 * dp
            pFill.color = when (c.kind) { "lift" -> Color.rgb(25, 110, 255); "escalator" -> Color.rgb(140, 90, 200); else -> Color.rgb(40, 160, 90) }
            cv.drawRoundRect(tmp[0] - s, tmp[1] - s, tmp[0] + s, tmp[1] + s, 4 * dp, 4 * dp, pFill)
            val ic = when (c.kind) { "lift" -> icLift; "escalator" -> icEsc; else -> icStairsUp }
            drawIcon(cv, ic, tmp[0], tmp[1], s * 0.78f)
        }
        // closures: translucent red polygons / circles + read-only tappable "no entry" signs (parity with iOS)
        closureHits.clear()
        for (c in closures) {
            if (c.connId != 0) {
                val conn = bb?.conns?.firstOrNull { it.id == c.connId } ?: continue
                val p = conn.pos[floor] ?: continue
                scr(p[0], p[1])
                pFill.color = Color.argb(60, 229, 57, 53); cv.drawCircle(tmp[0], tmp[1], 16 * dp, pFill)
                val s = 9 * dp
                drawIcon(cv, icNoEntry, tmp[0] + s, tmp[1] - s, 8 * dp, false)
                closureHits.add(c to floatArrayOf(tmp[0], tmp[1]))
                continue
            }
            if (c.floor != floor) continue
            if (c.polygon.size >= 3) {
                buildMaskPath(c.polygon)
                pFill.color = 0x3AE53935
                cv.drawPath(path, pFill)
                pStroke.color = 0xB8E53935.toInt()
                pStroke.strokeWidth = 1.6f * dp
                pStroke.pathEffect = null
                cv.drawPath(path, pStroke)
                val badges = c.badgePoints.ifEmpty { listOf(c.x to c.y) }
                for ((bx, by) in badges) {
                    scr(bx, by)
                    pFill.color = Color.argb(70, 0, 0, 0)
                    cv.drawCircle(tmp[0], tmp[1] + 1.5f * dp, 13 * dp, pFill)
                    drawIcon(cv, icNoEntry, tmp[0], tmp[1], 13 * dp, false)
                    closureHits.add(c to floatArrayOf(tmp[0], tmp[1]))
                }
                continue
            }
            scr(c.x, c.y)
            if (c.radius > 0) {
                val radiusPx = (c.radius * v.scale).toFloat().coerceAtLeast(12 * dp)
                pFill.color = 0x3AE53935
                cv.drawCircle(tmp[0], tmp[1], radiusPx, pFill)
                pStroke.color = 0xB8E53935.toInt()
                pStroke.strokeWidth = 1.4f * dp
                pStroke.pathEffect = null
                cv.drawCircle(tmp[0], tmp[1], radiusPx, pStroke)
            }
            pFill.color = Color.argb(70, 0, 0, 0); cv.drawCircle(tmp[0], tmp[1] + 1.5f * dp, 13 * dp, pFill)
            drawIcon(cv, icNoEntry, tmp[0], tmp[1], 13 * dp, false)
            closureHits.add(c to floatArrayOf(tmp[0], tmp[1]))
        }
        // routes: alternatives first, active on top
        if (routes.isNotEmpty()) {
            for ((i, r) in routes.withIndex()) if (i != active && !guiding) drawRoute(cv, r, false)
            routes.getOrNull(active)?.let { drawRoute(cv, it, true) }
            if (!guiding) for ((i, r) in routes.withIndex()) if (i != active) balloon(cv, r, routes[active])
            routes.getOrNull(active)?.let { connMarkers(cv, it) }
        }
        // pins
        start?.let { if (it.floor == floor && !it.isMe) { scr(it.x, it.y); pinStart(cv, tmp[0], tmp[1]) } }
        goal?.let { if (it.floor == floor) { scr(it.x, it.y); pinFinish(cv, tmp[0], tmp[1]) } }
        // user navigation arrow (if positioning active)
        val fx = fix
        if (fx != null && !arrowX.isNaN() && arrowFloor == floor) {
            scr(arrowX, arrowY)
            val cx = tmp[0]; val cy = tmp[1]
            pFill.color = Color.argb((50 * fixAlpha).toInt(), 25, 110, 255)
            cv.drawCircle(cx, cy, (fx.acc * v.scale).toFloat().coerceIn(14 * dp, 2000f), pFill)
            pStroke.color = Color.argb((90 * fixAlpha).toInt(), 25, 110, 255); pStroke.strokeWidth = 1.2f * dp; pStroke.pathEffect = null
            cv.drawCircle(cx, cy, (fx.acc * v.scale).toFloat().coerceIn(14 * dp, 2000f), pStroke)
            if (!arrowHeading.isNaN()) {
                scr(arrowX + sin(arrowHeading), arrowY + cos(arrowHeading), tmp2)
                val ang = atan2((tmp2[1] - cy).toDouble(), (tmp2[0] - cx).toDouble()) + PI / 2
                drawArrow(cv, cx, cy, ang.toFloat())
            } else {
                pFill.color = Color.WHITE; cv.drawCircle(cx, cy, 11 * dp, pFill)
                pFill.color = Color.rgb(255, 200, 30); cv.drawCircle(cx, cy, 8 * dp, pFill)
            }
        }
    }

    private fun buildMaskPath(polygon: List<Pair<Double, Double>>) {
        path.reset()
        for (i in polygon.indices) {
            val (ax, ay) = polygon[i]
            scr(ax, ay)
            if (i == 0) path.moveTo(tmp[0], tmp[1]) else path.lineTo(tmp[0], tmp[1])
        }
        path.close()
    }

    private fun drawMaskedZones(cv: Canvas) {
        for (mz in maskedZones) {
            if (mz.floor != floor || mz.polygon.size < 3) continue
            buildMaskPath(mz.polygon)
            cv.drawPath(path, pMaskStroke)
        }
        for (mz in maskedZones) {
            if (mz.floor != floor || mz.polygon.size < 3) continue
            buildMaskPath(mz.polygon)
            cv.drawPath(path, pMaskFill)
        }
    }

    private fun pointInPoly(absX: Double, absY: Double, poly: List<Pair<Double, Double>>): Boolean {
        if (poly.size < 3) return false
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val xi = poly[i].first; val yi = poly[i].second
            val xj = poly[j].first; val yj = poly[j].second
            val denom = if (yj != yi) (yj - yi) else 1e-12
            if (((yi > absY) != (yj > absY)) && (absX < (xj - xi) * (absY - yi) / denom + xi)) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    private fun isPointMasked(absX: Double, absY: Double): Boolean {
        for (mz in maskedZones) {
            if (mz.floor == floor && pointInPoly(absX, absY, mz.polygon)) return true
        }
        return false
    }

    private fun legPath(r: Route, from: Double, to: Double): Path? {
        val p = Path(); var any = false
        for (L in r.legs) {
            if (L.floor != floor || L.s1 < from || L.s0 > to) continue
            var started = false
            for (k in L.xs.indices) {
                val sk = L.ss[k]
                if (sk < from && k + 1 < L.xs.size && L.ss[k + 1] < from) continue
                if (sk > to && started) {
                    val pk = ManeuverBuilder.pointOnLeg(L, to); scr(pk[0], pk[1]); p.lineTo(tmp[0], tmp[1]); break
                }
                if (!started) {
                    val pk = if (sk < from) ManeuverBuilder.pointOnLeg(L, from) else doubleArrayOf(L.xs[k], L.ys[k])
                    scr(pk[0], pk[1]); p.moveTo(tmp[0], tmp[1]); started = true; any = true
                    if (sk < from) continue
                } else { scr(L.xs[k], L.ys[k]); p.lineTo(tmp[0], tmp[1]) }
            }
        }
        return if (any) p else null
    }

    private fun drawRoute(cv: Canvas, r: Route, act: Boolean) {
        pStroke.pathEffect = null
        val w = if (act) 7f * dp else 5.5f * dp
        val prog = if (act && progress >= 0) progress else 0.0
        if (prog > 0) legPath(r, 0.0, prog)?.let {
            pStroke.color = Color.WHITE; pStroke.strokeWidth = w + 3 * dp; cv.drawPath(it, pStroke)
            pStroke.color = Color.rgb(170, 178, 190); pStroke.strokeWidth = w; cv.drawPath(it, pStroke)
        }
        val p = legPath(r, prog, r.length) ?: return
        pStroke.color = Color.WHITE; pStroke.strokeWidth = w + 3.5f * dp; cv.drawPath(p, pStroke)
        pStroke.color = if (act) Color.rgb(25, 110, 255) else Color.rgb(140, 175, 235); pStroke.strokeWidth = w; cv.drawPath(p, pStroke)
        // chevrons along the active route
        if (act && vp!!.scale > 4f) {
            pStroke.color = Color.argb(200, 255, 255, 255); pStroke.strokeWidth = 1.6f * dp
            var s = prog + 6.0
            while (s < r.length) {
                val (fi, x, y) = r.pointAt(s)
                if (b?.floorOf(fi) == floor) {
                    val h = r.headingAt(s)
                    scr(x, y); val ax = tmp[0]; val ay = tmp[1]
                    scr(x + sin(h), y + cos(h), tmp2)
                    val a = atan2((tmp2[1] - ay).toDouble(), (tmp2[0] - ax).toDouble())
                    val l = 3.2f * dp
                    cv.drawLine(ax - (l * cos(a - 0.6)).toFloat(), ay - (l * sin(a - 0.6)).toFloat(), ax, ay, pStroke)
                    cv.drawLine(ax - (l * cos(a + 0.6)).toFloat(), ay - (l * sin(a + 0.6)).toFloat(), ax, ay, pStroke)
                }
                s += (60 * dp / vp!!.scale).coerceAtLeast(5f)
            }
        }
    }

    private fun connMarkers(cv: Canvas, r: Route) {
        val bb = b ?: return
        for (cs in r.connSteps) {
            val fromF = bb.floorOf(cs.fromFi); val toF = bb.floorOf(cs.toFi)
            val between = floor != fromF && floor != toF && floor in minOf(fromF, toF)..maxOf(fromF, toF)
            if (floor != fromF && floor != toF && !between) continue
            if (between) {
                val pos = cs.conn?.pos?.get(floor) ?: continue
                scr(pos[0], pos[1])
            } else {
                val (fi, x, y) = r.pointAt(if (floor == fromF) cs.s - 0.01 else cs.s + 0.02)
                if (bb.floorOf(fi) != floor) continue
                scr(x, y)
            }
            val ic = when (cs.kind) { "lift" -> icLift; "escalator" -> icEsc; else -> icStairsUp }
            drawBadge(cv, tmp[0], tmp[1], Color.rgb(25, 110, 255), ic)
            val t = if (floor == fromF || between) "→ $toF эт." else "с $fromF эт."
            pText.textSize = 12 * dp; pText.color = Color.rgb(25, 110, 255)
            pHalo.textSize = pText.textSize
            val tw = pText.measureText(t)
            cv.drawText(t, tmp[0] - tw / 2 + 14 * dp + tw / 2, tmp[1] - 14 * dp, pHalo.apply { textAlign = Paint.Align.CENTER })
            cv.drawText(t, tmp[0] + 14 * dp + tw / 2, tmp[1] - 14 * dp, pText)
            pHalo.textAlign = Paint.Align.LEFT
        }
    }

    private val balloonAt = HashMap<Triple<Route, Route, Int>, DoubleArray?>()

    private fun balloon(cv: Canvas, r: Route, best: Route) {
        val bb = b ?: return
        val dt = ((r.time - best.time) / 60.0)
        if (abs(dt) < 0.5) return
        val txt = if (dt > 0) "+${Math.round(dt).toInt().coerceAtLeast(1)} мин" else "−${Math.round(-dt).toInt().coerceAtLeast(1)} мин"
        if (balloonAt.size > 64) balloonAt.clear()
        val at = balloonAt.getOrPut(Triple(r, best, floor)) {
            var bestS = -1.0; var bestD = -1.0
            var s = 0.0
            while (s < r.length) {
                val (fi, x, y) = r.pointAt(s)
                if (bb.floorOf(fi) == floor) {
                    val p = best.project(fi, x, y); val d = p?.dist ?: 50.0
                    if (d > bestD) { bestD = d; bestS = s }
                }
                s += 4.0
            }
            if (bestS < 0) null else r.pointAt(bestS).let { doubleArrayOf(it.second, it.third) }
        } ?: return
        scr(at[0], at[1])
        pText.textSize = 15 * dp; pText.color = Color.rgb(230, 60, 50)
        val tw = pText.measureText(txt) + 20 * dp
        pFill.color = Color.WHITE; pFill.setShadowLayer(4 * dp, 0f, 1 * dp, Color.argb(60, 0, 0, 0))
        cv.drawRoundRect(tmp[0] + 6 * dp, tmp[1] - 34 * dp, tmp[0] + 6 * dp + tw, tmp[1] - 4 * dp, 15 * dp, 15 * dp, pFill)
        pFill.clearShadowLayer()
        cv.drawText(txt, tmp[0] + 6 * dp + tw / 2, tmp[1] - 13 * dp, pText)
    }

    private fun drawIcon(cv: Canvas, ic: Drawable?, x: Float, y: Float, r: Float, tintWhite: Boolean = true) {
        ic ?: return
        if (tintWhite) ic.setTint(Color.WHITE) else ic.setTintList(null)
        ic.setBounds(Math.round(x - r), Math.round(y - r), Math.round(x + r), Math.round(y + r)); ic.draw(cv)
    }

    private fun drawBadge(cv: Canvas, x: Float, y: Float, col: Int, ic: Drawable?) {
        val s = 12 * dp
        pFill.color = Color.WHITE; cv.drawCircle(x, y, s + 2 * dp, pFill)
        pFill.color = col; cv.drawCircle(x, y, s, pFill)
        drawIcon(cv, ic, x, y, s * 0.72f)
    }

    private fun pinStart(cv: Canvas, x: Float, y: Float) {
        pFill.color = Color.WHITE; cv.drawCircle(x, y, 9 * dp, pFill)
        pFill.color = Color.rgb(244, 67, 54); cv.drawCircle(x, y, 6.5f * dp, pFill)
    }

    private fun pinFinish(cv: Canvas, x: Float, y: Float) {
        val r = 17 * dp; val cy = y - 26 * dp
        pFill.color = Color.rgb(33, 33, 33); pFill.setShadowLayer(4 * dp, 0f, 2 * dp, Color.argb(80, 0, 0, 0))
        path.reset(); path.addCircle(x, cy, r, Path.Direction.CW); path.moveTo(x - 7 * dp, cy + r - 3 * dp); path.lineTo(x, y - 4 * dp); path.lineTo(x + 7 * dp, cy + r - 3 * dp); path.close()
        cv.drawPath(path, pFill); pFill.clearShadowLayer()
        icFinish?.let { it.setTint(Color.WHITE); it.setBounds((x - r * 0.62f).toInt(), (cy - r * 0.62f).toInt(), (x + r * 0.62f).toInt(), (cy + r * 0.62f).toInt()); it.draw(cv) }
        pFill.color = Color.rgb(33, 33, 33); cv.drawCircle(x, y, 3 * dp, pFill)
    }

    private fun drawArrow(cv: Canvas, x: Float, y: Float, ang: Float) {
        cv.save(); cv.translate(x, y); cv.rotate(Math.toDegrees(ang.toDouble()).toFloat())
        val s = 15 * dp
        path.reset()
        path.moveTo(0f, -s * 1.15f); path.lineTo(s * 0.9f, s * 0.95f); path.lineTo(0f, s * 0.45f); path.lineTo(-s * 0.9f, s * 0.95f); path.close()
        pFill.color = Color.argb((255 * fixAlpha).toInt(), 255, 255, 255); pFill.setShadowLayer(5 * dp, 0f, 2 * dp, Color.argb(90, 0, 0, 0))
        pStroke.color = Color.WHITE; pStroke.strokeWidth = 5 * dp; pStroke.pathEffect = null
        cv.drawPath(path, pStroke)
        pFill.clearShadowLayer()
        pFill.color = Color.argb((255 * fixAlpha).toInt(), 255, 204, 0); cv.drawPath(path, pFill)
        path.reset(); path.moveTo(0f, -s * 1.15f); path.lineTo(s * 0.9f, s * 0.95f); path.lineTo(0f, s * 0.45f); path.close()
        pFill.color = Color.argb((255 * fixAlpha).toInt(), 240, 170, 0); cv.drawPath(path, pFill)
        cv.restore()
    }

    // ---------------------------------------------------------------- gestures
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var lastX = 0f; private var lastY = 0f; private var downX = 0f; private var downY = 0f; private var downT = 0L
    private var moved = false; private var multi = false; private var longFired = false
    private var pMidX = 0f; private var pMidY = 0f; private var pDist = 0f; private var pAng = 0f; private var rotAcc = 0f; private var rotOn = false
    private val longPress = Runnable {
        if (!moved && !multi) {
            longFired = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            worldAt(downX, downY)?.let { onLongPress?.invoke(floor, it.first, it.second) }
        }
    }

    private fun worldAt(x: Float, y: Float): Pair<Double, Double>? {
        val v = vp ?: return null; val d = data ?: return null
        v.toWorld(x, y, tmp2); return (tmp2[0] + d.cx) to (tmp2[1] + d.cy)
    }

    private var vt: android.view.VelocityTracker? = null
    private var fling: android.animation.ValueAnimator? = null
    private val minFling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity * 4

    fun stopFling() { fling?.cancel(); fling = null }

    /** Pan inertia after a one-finger swipe: exponential decay (friction 4.5/s). */
    private fun startFling(vx0: Float, vy0: Float) {
        stopFling()
        var vx = vx0; var vy = vy0; var last = -1L
        val an = android.animation.ValueAnimator.ofFloat(0f, 1f)
        an.duration = 2500; an.interpolator = android.view.animation.LinearInterpolator()
        an.addUpdateListener {
            val t = it.currentPlayTime
            if (last < 0) { last = t; return@addUpdateListener }
            val dt = ((t - last) / 1000f).coerceIn(0f, 0.05f); last = t
            val k = kotlin.math.exp(-4.5f * dt)
            val f = (1 - k) / 4.5f
            vp?.pan(vx * f, vy * f); vx *= k; vy *= k
            changed()
            if (hypot(vx, vy) < 25f) stopFling()
        }
        fling = an; an.start()
    }

    private fun routeHit(x: Float, y: Float): Int? {
        if (guiding || routes.size < 2) return null
        var best = -1; var bd = 18 * dp
        for ((i, r) in routes.withIndex()) {
            if (i == active) continue
            for (L in r.legs) {
                if (L.floor != floor) continue
                var px = 0f; var py = 0f
                for (k in L.xs.indices) {
                    scr(L.xs[k], L.ys[k])
                    if (k > 0) {
                        val vx = tmp[0] - px; val vy = tmp[1] - py; val l2 = vx * vx + vy * vy
                        val t = if (l2 > 0) (((x - px) * vx + (y - py) * vy) / l2).coerceIn(0f, 1f) else 0f
                        val d = hypot(x - px - vx * t, y - py - vy * t)
                        if (d < bd) { bd = d; best = i }
                    }
                    px = tmp[0]; py = tmp[1]
                }
            }
        }
        return best.takeIf { it >= 0 }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val v = vp ?: return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { vt?.recycle(); vt = android.view.VelocityTracker.obtain() }
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; downT = e.eventTime; lastX = e.x; lastY = e.y; moved = false; multi = false; longFired = false
                stopFling(); onTouchDown?.invoke()
                postDelayed(longPress, 550)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) {
                multi = true; removeCallbacks(longPress); two(e); rotAcc = 0f; rotOn = false; onUserGesture?.invoke()
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val mx = (e.getX(0) + e.getX(1)) / 2; val my = (e.getY(0) + e.getY(1)) / 2
                    val dist = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))
                    val ang = atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))
                    var da = ang - pAng; if (da > PI) da -= (2 * PI).toFloat(); if (da < -PI) da += (2 * PI).toFloat()
                    rotAcc += da
                    if (!rotOn && abs(rotAcc) > 0.2f) rotOn = true
                    v.twoFinger(pMidX, pMidY, mx, my, if (pDist > 0) dist / pDist else 1f, if (rotOn) da else 0f)
                    pMidX = mx; pMidY = my; pDist = dist; pAng = ang
                    changed()
                } else if (!multi) {
                    if (!moved && hypot(e.x - downX, e.y - downY) > slop) { moved = true; removeCallbacks(longPress); onUserGesture?.invoke() }
                    if (moved) { v.pan(e.x - lastX, e.y - lastY); changed() }
                }
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_POINTER_UP -> { val rest = if (e.actionIndex == 0) 1 else 0; lastX = e.getX(rest); lastY = e.getY(rest); if (e.pointerCount == 3) two(e) }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (!moved && !multi && !longFired && e.eventTime - downT < 400) {
                    val hit = closureHits.minByOrNull { hypot(it.second[0] - e.x, it.second[1] - e.y) }
                    val badgeHit = hit != null && hypot(hit.second[0] - e.x, hit.second[1] - e.y) < 26 * dp
                    val worldPt = worldAt(e.x, e.y)
                    val polyClosureHit = if (!badgeHit && worldPt != null) {
                        closures.firstOrNull { c ->
                            c.floor == floor && c.polygon.size >= 3 && pointInPoly(worldPt.first, worldPt.second, c.polygon)
                        }
                    } else null
                    val ri = if (!badgeHit && polyClosureHit == null) routeHit(e.x, e.y) else null
                    if (badgeHit) onClosureTap?.invoke(hit!!.first)
                    else if (polyClosureHit != null) onClosureTap?.invoke(polyClosureHit)
                    else if (ri != null && onRouteTap != null) onRouteTap?.invoke(ri)
                    else worldPt?.let { onTap?.invoke(floor, it.first, it.second) }
                } else if (moved && !multi) {
                    vt?.let { t -> t.computeCurrentVelocity(1000); if (hypot(t.xVelocity, t.yVelocity) > minFling) startFling(t.xVelocity, t.yVelocity) }
                }
                vt?.recycle(); vt = null
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); vt?.recycle(); vt = null }
        }
        return true
    }

    private fun two(e: MotionEvent) {
        pMidX = (e.getX(0) + e.getX(1)) / 2; pMidY = (e.getY(0) + e.getY(1)) / 2
        pDist = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)); pAng = atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))
    }

    fun changed() { invalidate(); onViewChanged?.invoke() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        vp?.let { synchronized(it) { it.w = w; it.h = h } }
        super.onSizeChanged(w, h, ow, oh)
    }

    @Suppress("unused") private fun dashed() = DashPathEffect(floatArrayOf(8 * dp, 6 * dp), 0f)
    @Suppress("unused") private fun now() = SystemClock.uptimeMillis()
}
