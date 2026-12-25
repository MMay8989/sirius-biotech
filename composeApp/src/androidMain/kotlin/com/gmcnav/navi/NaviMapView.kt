package com.gmcnav.navi

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import com.gmcnav.navi.core.Building
import com.gmcnav.navi.core.Closure
import com.gmcnav.navi.core.ManeuverBuilder
import com.gmcnav.navi.core.Place
import com.gmcnav.navi.core.Route
import ru.siriusbiotech.app.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Interactive Biotech Floor-2 POI pin rendered on the Navigator overlay. */
data class MapPoiPin(
    val id: String,
    val title: String,
    val shortTitle: String,
    val badge: String,
    val category: String,
    val absX: Double,
    val absY: Double,
    val roomId: Int = 0,
    val number: Int? = null,
    val colorInt: Int = Color.rgb(15, 157, 138),
    val priority: Int = 1,
)

/**
 * Interactive overlay above the OpenGL ES floor plan ([MapGLView]):
 * - Sanitized Floor-2 labels & Biotech POI pins (Halls 1-8, Plenary, Atom, Library, Booths 9-31, Services)
 * - Escalator / connector badges
 * - A* routes (active Navigator blue with white casing & directional chevrons; alternatives with "+N мин" balloons)
 * - Start / finish pins
 * - Native Navigator gestures: 1-finger pan with fling inertia, 2-finger pinch-zoom & rotate, tap, double-tap zoom.
 *
 * Building coordinates are absolute plan metres; the GL map works relative to the building centre (cx, cy).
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

    /** Biotech Floor-2 POI pins overlaid on the GL floor plan. */
    var poiPins: List<MapPoiPin> = emptyList()
    var selectedPoiId: String? = null
    /** Optional category filter: null = all, "hall", "stand", "service". */
    var categoryFilter: String? = null

    var onTap: ((Int, Double, Double) -> Unit)? = null
    var onPoiPinTap: ((String) -> Unit)? = null
    var onLongPress: ((Int, Double, Double) -> Unit)? = null
    var onUserGesture: (() -> Unit)? = null
    var onViewChanged: (() -> Unit)? = null
    var onClosureTap: ((Closure) -> Unit)? = null
    var onRouteTap: ((Int) -> Unit)? = null
    var onTouchDown: (() -> Unit)? = null

    private val closureHits = ArrayList<Pair<Closure, FloatArray>>()
    private val poiHits = ArrayList<Triple<MapPoiPin, Float, Float>>()

    private val dp = resources.displayMetrics.density
    private val tmp = FloatArray(2)
    private val tmp2 = FloatArray(2)
    private val placed = ArrayList<RectF>()
    private val path = Path()

    private val pLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * dp
        color = Color.rgb(30, 41, 59)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pLabelSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * dp
        color = Color.rgb(71, 85, 105)
    }
    private val pLabelZone = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * dp
        color = Color.rgb(15, 23, 42)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * dp
        color = Color.argb(240, 255, 255, 255)
        strokeJoin = Paint.Join.ROUND
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 14f * dp
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val pBadgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * dp
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }

    private val icLift: Drawable? = ctx.getDrawable(R.drawable.ya_glyph_lift)
    private val icEsc: Drawable? = ctx.getDrawable(R.drawable.ya_glyph_escalator)
    private val icNoEntry: Drawable? = ctx.getDrawable(R.drawable.ya_no_entry)
    private val icStairsUp: Drawable? = ctx.getDrawable(R.drawable.ya_stairs_glyph)
    private val icFinish: Drawable? = ctx.getDrawable(R.drawable.ya_finish)

    private fun scr(x: Double, y: Double, out: FloatArray = tmp) {
        val d = data ?: return
        val v = vp ?: return
        v.toScreen((x - d.cx).toFloat(), (y - d.cy).toFloat(), out)
    }

    private fun matchesCategory(pin: MapPoiPin, filter: String?): Boolean {
        if (filter == null) return true
        return when (filter) {
            "hall" -> pin.category == "hall"
            "stand" -> pin.category == "stand"
            "service" -> pin.category != "hall" && pin.category != "stand"
            else -> pin.category == filter
        }
    }

    override fun onDraw(cv: Canvas) {
        val d = data ?: return
        val v = vp ?: return
        val bb = b
        val f = d.floor(floor)
        placed.clear()
        poiHits.clear()

        // 1. Escalator / connector badges from building model (subtle when POI pins exist)
        if (bb != null && v.scale >= 2.2f && poiPins.isEmpty()) {
            for (c in bb.conns) {
                val p = c.pos[f.n] ?: continue
                scr(p[0], p[1])
                if (tmp[0] < -20 || tmp[1] < -20 || tmp[0] > width + 20 || tmp[1] > height + 20) continue
                val s = 9f * dp
                pFill.color = when (c.kind) {
                    "lift" -> Color.rgb(25, 110, 255)
                    "escalator" -> Color.rgb(15, 157, 138)
                    else -> Color.rgb(40, 160, 90)
                }
                cv.drawRoundRect(tmp[0] - s, tmp[1] - s, tmp[0] + s, tmp[1] + s, 4f * dp, 4f * dp, pFill)
                val ic = when (c.kind) { "lift" -> icLift; "escalator" -> icEsc; else -> icStairsUp }
                drawIcon(cv, ic, tmp[0], tmp[1], s * 0.78f)
            }
        }

        // 2. Fallback floor labels when no custom POI pins are bound
        if (poiPins.isEmpty()) {
            var nLab = 0
            for (l in f.labels) {
                if (nLab > 220) break
                val zone = l.prio >= 2
                if (!zone && v.scale < 4.0f) continue
                if (zone && v.scale < 1.2f) continue
                v.toScreen(l.x, l.y, tmp)
                if (tmp[0] < -60 || tmp[1] < -24 || tmp[0] > width + 60 || tmp[1] > height + 24) continue
                val text = if (!zone && v.scale >= 12f && l.name.isNotEmpty()) "${l.text} ${l.name}" else l.text
                val p = if (zone) pLabelZone else pLabel
                val tw = p.measureText(text)
                val th = p.textSize
                val r = RectF(tmp[0] - tw / 2f, tmp[1] - th, tmp[0] + tw / 2f, tmp[1] + 3f)
                if (placed.any { RectF.intersects(it, r) }) continue
                placed.add(r)
                pHalo.textSize = p.textSize
                cv.drawText(text, r.left, tmp[1], pHalo)
                cv.drawText(text, r.left, tmp[1], p)
                nLab++
            }
        }

        // 3. Closures (if any)
        closureHits.clear()
        for (c in closures) {
            if (c.floor != f.n) continue
            scr(c.x, c.y)
            if (c.radius > 0) {
                pFill.color = Color.argb(55, 229, 57, 53)
                cv.drawCircle(tmp[0], tmp[1], (c.radius * v.scale).toFloat().coerceAtLeast(12f * dp), pFill)
            }
            pFill.color = Color.argb(70, 0, 0, 0)
            cv.drawCircle(tmp[0], tmp[1] + 1.5f * dp, 13f * dp, pFill)
            drawIcon(cv, icNoEntry, tmp[0], tmp[1], 13f * dp, false)
            closureHits.add(c to floatArrayOf(tmp[0], tmp[1]))
        }

        // 4. Routes: alternatives first, active A* route on top (exact Navigator blue + white casing + chevrons!)
        if (routes.isNotEmpty()) {
            for ((i, r) in routes.withIndex()) if (i != active && !guiding) drawRoute(cv, r, false)
            routes.getOrNull(active)?.let { drawRoute(cv, it, true) }
            if (!guiding) for ((i, r) in routes.withIndex()) if (i != active) balloon(cv, r, routes[active])
        }

        // 5. Biotech Floor-2 POI Pins & Labels (Halls 1-8, Plenary, Atom, Library, Booths 9-31, Services)
        if (poiPins.isNotEmpty()) {
            drawBiotechPoiPins(cv, v)
        }

        // 6. Start / Finish route pins (on top of everything!)
        start?.let { if (it.floor == f.n && !it.isMe) { scr(it.x, it.y); pinStart(cv, tmp[0], tmp[1]) } }
        goal?.let { if (it.floor == f.n) { scr(it.x, it.y); pinFinish(cv, tmp[0], tmp[1]) } }
    }

    private fun drawBiotechPoiPins(cv: Canvas, v: Viewport) {
        val selId = selectedPoiId
        val filter = categoryFilter
        val scale = v.scale

        // Draw non-selected pins first, then selected pin last so it is always on top
        val ordered = poiPins.sortedWith(
            compareBy<MapPoiPin>({ it.id == selId }, { matchesCategory(it, filter) }, { it.priority }),
        )

        for (pin in ordered) {
            val isSelected = pin.id == selId
            val isMatch = matchesCategory(pin, filter)
            // Progressive LOD so map stays clean when zoomed out, detailed when zoomed in
            val isStand = pin.category == "stand"
            val isHall = pin.category == "hall"
            val isEntrance = pin.category == "entrance"
            if (!isSelected && isStand && filter != "stand" && scale < 2.2f) continue

            scr(pin.absX, pin.absY)
            val x = tmp[0]
            val y = tmp[1]
            if (x < -48 * dp || y < -48 * dp || x > width + 48 * dp || y > height + 48 * dp) continue

            val alpha = when {
                isSelected -> 255
                isMatch -> 255
                else -> 88
            }

            if (isMatch || isSelected) {
                poiHits.add(Triple(pin, x, y))
            }

            // Selection pulsing/glow ring
            if (isSelected) {
                pFill.color = Color.argb(46, 0, 157, 161)
                cv.drawCircle(x, y, 22f * dp, pFill)
                pStroke.pathEffect = null
                pStroke.color = Color.WHITE
                pStroke.strokeWidth = 4.5f * dp
                cv.drawCircle(x, y, 15f * dp, pStroke)
                pStroke.color = Color.rgb(0, 157, 161)
                pStroke.strokeWidth = 2.5f * dp
                cv.drawCircle(x, y, 15f * dp, pStroke)
            }

            when {
                isStand -> {
                    val half = (if (isSelected) 11f else if (scale >= 5f) 9.5f else 8f) * dp
                    val rr = 3.5f * dp
                    pFill.color = Color.argb(alpha, 255, 255, 255)
                    if (isSelected) pFill.setShadowLayer(4f * dp, 0f, 1.5f * dp, Color.argb(75, 0, 0, 0))
                    cv.drawRoundRect(x - half, y - half, x + half, y + half, rr, rr, pFill)
                    pFill.clearShadowLayer()
                    pStroke.pathEffect = null
                    pStroke.color = if (isSelected) Color.rgb(0, 115, 119) else Color.argb(alpha, 15, 157, 138)
                    pStroke.strokeWidth = (if (isSelected) 2.2f else 1.4f) * dp
                    cv.drawRoundRect(x - half, y - half, x + half, y + half, rr, rr, pStroke)
                    pBadgeText.textSize = (if (isSelected) 10.5f else 8.8f) * dp
                    pBadgeText.color = Color.argb(alpha, 15, 23, 42)
                    val baseline = y - (pBadgeText.descent() + pBadgeText.ascent()) / 2f
                    cv.drawText(pin.badge, x, baseline, pBadgeText)

                    if (isSelected || (isMatch && (scale >= 5.5f || (filter == "stand" && scale >= 3.8f)))) {
                        drawCollisionLabel(cv, pin.shortTitle, x, y + half + 11f * dp, pLabelSub, alpha, force = isSelected)
                    }
                }

                isEntrance -> {
                    val r = (if (isSelected) 13f else 10.5f) * dp
                    pFill.color = Color.argb(alpha, 255, 255, 255)
                    cv.drawCircle(x, y, r + 1.8f * dp, pFill)
                    pFill.color = Color.argb(alpha, Color.red(pin.colorInt), Color.green(pin.colorInt), Color.blue(pin.colorInt))
                    cv.drawCircle(x, y, r, pFill)
                    drawIcon(cv, icEsc, x, y, r * 0.68f, tintWhite = true)
                    if (isSelected || scale >= 1.5f) {
                        drawCollisionLabel(cv, pin.shortTitle, x, y + r + 12f * dp, pLabel, alpha, force = isSelected)
                    }
                }

                isHall && pin.number != null -> {
                    val r = (if (isSelected) 13f else 10.5f) * dp
                    pFill.color = Color.argb(alpha, 255, 255, 255)
                    cv.drawCircle(x, y, r + 1.8f * dp, pFill)
                    pFill.color = Color.argb(alpha, Color.red(pin.colorInt), Color.green(pin.colorInt), Color.blue(pin.colorInt))
                    cv.drawCircle(x, y, r, pFill)
                    pBadgeText.textSize = (if (isSelected) 12f else 10.5f) * dp
                    pBadgeText.color = Color.argb(alpha, 255, 255, 255)
                    val baseline = y - (pBadgeText.descent() + pBadgeText.ascent()) / 2f
                    cv.drawText(pin.badge, x, baseline, pBadgeText)
                    if (isSelected || scale >= 2.2f || filter == "hall") {
                        drawCollisionLabel(cv, pin.shortTitle, x, y + r + 12f * dp, pLabel, alpha, force = isSelected)
                    }
                }

                isHall -> {
                    // Plenary, Atom, Library: bold crisp title directly over the teal hall polygon
                    val r = (if (isSelected) 8.5f else 6f) * dp
                    if (isSelected) {
                        pFill.color = Color.WHITE
                        cv.drawCircle(x, y, r + 2f * dp, pFill)
                        pFill.color = pin.colorInt
                        cv.drawCircle(x, y, r, pFill)
                    }
                    drawCollisionLabel(cv, pin.shortTitle, x, y + (if (isSelected) r + 13f * dp else 4f * dp), pLabelZone, alpha, force = isSelected || pin.priority >= 3)
                }

                else -> {
                    // Services, Partnering, Shelter, WC, Photozone, Info, Wardrobe, Coffee
                    val r = (if (isSelected) 12f else 9.5f) * dp
                    pFill.color = Color.argb(alpha, 255, 255, 255)
                    cv.drawCircle(x, y, r + 1.6f * dp, pFill)
                    pFill.color = Color.argb(alpha, Color.red(pin.colorInt), Color.green(pin.colorInt), Color.blue(pin.colorInt))
                    cv.drawCircle(x, y, r, pFill)
                    pBadgeText.textSize = (if (pin.badge.length > 1) 8.2f else 10f) * dp
                    pBadgeText.color = Color.argb(alpha, 255, 255, 255)
                    val baseline = y - (pBadgeText.descent() + pBadgeText.ascent()) / 2f
                    cv.drawText(pin.badge, x, baseline, pBadgeText)
                    if (isSelected || (isMatch && (scale >= 2.8f || filter == "service" || pin.priority >= 2))) {
                        drawCollisionLabel(cv, pin.shortTitle, x, y + r + 11.5f * dp, pLabelSub, alpha, force = isSelected)
                    }
                }
            }
        }
    }

    private fun drawCollisionLabel(
        cv: Canvas,
        text: String,
        cx: Float,
        baselineY: Float,
        paint: Paint,
        alpha: Int,
        force: Boolean,
    ) {
        if (text.isBlank()) return
        val tw = paint.measureText(text)
        val th = paint.textSize
        val rect = RectF(cx - tw / 2f - 2f * dp, baselineY - th, cx + tw / 2f + 2f * dp, baselineY + 3f * dp)
        if (!force && placed.any { RectF.intersects(it, rect) }) return
        placed.add(rect)
        pHalo.textSize = paint.textSize
        pHalo.typeface = paint.typeface
        pHalo.alpha = (alpha * 0.94f).roundToInt()
        val prevAlpha = paint.alpha
        paint.alpha = alpha
        cv.drawText(text, cx - tw / 2f, baselineY, pHalo)
        cv.drawText(text, cx - tw / 2f, baselineY, paint)
        paint.alpha = prevAlpha
    }

    private fun legPath(r: Route, from: Double, to: Double): Path? {
        val fNum = data?.floor(floor)?.n ?: floor
        val p = Path()
        var any = false
        for (L in r.legs) {
            if (L.floor != fNum || L.s1 < from || L.s0 > to) continue
            var started = false
            for (k in L.xs.indices) {
                val sk = L.ss[k]
                if (sk < from && k + 1 < L.xs.size && L.ss[k + 1] < from) continue
                if (sk > to && started) {
                    val pk = ManeuverBuilder.pointOnLeg(L, to)
                    scr(pk[0], pk[1])
                    p.lineTo(tmp[0], tmp[1])
                    break
                }
                if (!started) {
                    val pk = if (sk < from) ManeuverBuilder.pointOnLeg(L, from) else doubleArrayOf(L.xs[k], L.ys[k])
                    scr(pk[0], pk[1])
                    p.moveTo(tmp[0], tmp[1])
                    started = true
                    any = true
                    if (sk < from) continue
                } else {
                    scr(L.xs[k], L.ys[k])
                    p.lineTo(tmp[0], tmp[1])
                }
            }
        }
        return if (any) p else null
    }

    private fun drawRoute(cv: Canvas, r: Route, act: Boolean) {
        pStroke.pathEffect = null
        val w = if (act) 7f * dp else 5.5f * dp
        val prog = if (act && progress >= 0) progress else 0.0
        if (prog > 0) legPath(r, 0.0, prog)?.let {
            pStroke.color = Color.WHITE; pStroke.strokeWidth = w + 3f * dp; cv.drawPath(it, pStroke)
            pStroke.color = Color.rgb(170, 178, 190); pStroke.strokeWidth = w; cv.drawPath(it, pStroke)
        }
        val p = legPath(r, prog, r.length) ?: return
        pStroke.color = Color.WHITE; pStroke.strokeWidth = w + 3.5f * dp; cv.drawPath(p, pStroke)
        pStroke.color = if (act) Color.rgb(25, 110, 255) else Color.rgb(140, 175, 235)
        pStroke.strokeWidth = w
        cv.drawPath(p, pStroke)
        // directional chevrons along the active route
        val v = vp ?: return
        val fNum = data?.floor(floor)?.n ?: floor
        if (act && v.scale > 2.2f) {
            pStroke.color = Color.argb(215, 255, 255, 255)
            pStroke.strokeWidth = 1.6f * dp
            var s = prog + 6.0
            while (s < r.length) {
                val (fi, x, y) = r.pointAt(s)
                if (b?.floorOf(fi) == fNum) {
                    val h = r.headingAt(s)
                    scr(x, y); val ax = tmp[0]; val ay = tmp[1]
                    scr(x + sin(h), y + cos(h), tmp2)
                    val a = atan2((tmp2[1] - ay).toDouble(), (tmp2[0] - ax).toDouble())
                    val l = 3.2f * dp
                    cv.drawLine(ax - (l * cos(a - 0.6)).toFloat(), ay - (l * sin(a - 0.6)).toFloat(), ax, ay, pStroke)
                    cv.drawLine(ax - (l * cos(a + 0.6)).toFloat(), ay - (l * sin(a + 0.6)).toFloat(), ax, ay, pStroke)
                }
                s += (56f * dp / v.scale).coerceAtLeast(5f)
            }
        }
    }

    private val balloonAt = HashMap<Triple<Route, Route, Int>, DoubleArray?>()

    private fun balloon(cv: Canvas, r: Route, best: Route) {
        val bb = b ?: return
        val dt = (r.time - best.time) / 60.0
        if (abs(dt) < 0.5) return
        val txt = if (dt > 0) "+${Math.round(dt).toInt().coerceAtLeast(1)} мин" else "−${Math.round(-dt).toInt().coerceAtLeast(1)} мин"
        if (balloonAt.size > 64) balloonAt.clear()
        val fNum = data?.floor(floor)?.n ?: floor
        val at = balloonAt.getOrPut(Triple(r, best, fNum)) {
            var bestS = -1.0; var bestD = -1.0
            var s = 0.0
            while (s < r.length) {
                val (fi, x, y) = r.pointAt(s)
                if (bb.floorOf(fi) == fNum) {
                    val p = best.project(fi, x, y)
                    val d = p?.dist ?: 50.0
                    if (d > bestD) { bestD = d; bestS = s }
                }
                s += 4.0
            }
            if (bestS < 0) null else r.pointAt(bestS).let { doubleArrayOf(it.second, it.third) }
        } ?: return
        scr(at[0], at[1])
        pText.textSize = 15f * dp; pText.color = Color.rgb(230, 60, 50)
        val tw = pText.measureText(txt) + 20f * dp
        pFill.color = Color.WHITE; pFill.setShadowLayer(4f * dp, 0f, 1f * dp, Color.argb(60, 0, 0, 0))
        cv.drawRoundRect(tmp[0] + 6f * dp, tmp[1] - 34f * dp, tmp[0] + 6f * dp + tw, tmp[1] - 4f * dp, 15f * dp, 15f * dp, pFill)
        pFill.clearShadowLayer()
        cv.drawText(txt, tmp[0] + 6f * dp + tw / 2f, tmp[1] - 13f * dp, pText)
    }

    private fun drawIcon(cv: Canvas, ic: Drawable?, x: Float, y: Float, r: Float, tintWhite: Boolean = true) {
        ic ?: return
        if (tintWhite) ic.setTint(Color.WHITE) else ic.setTintList(null)
        ic.setBounds(Math.round(x - r), Math.round(y - r), Math.round(x + r), Math.round(y + r))
        ic.draw(cv)
    }

    private fun pinStart(cv: Canvas, x: Float, y: Float) {
        pFill.color = Color.WHITE; cv.drawCircle(x, y, 9.5f * dp, pFill)
        pFill.color = Color.rgb(244, 67, 54); cv.drawCircle(x, y, 6.8f * dp, pFill)
    }

    private fun pinFinish(cv: Canvas, x: Float, y: Float) {
        val r = 17f * dp; val cy = y - 26f * dp
        pFill.color = Color.rgb(33, 33, 33); pFill.setShadowLayer(4f * dp, 0f, 2f * dp, Color.argb(80, 0, 0, 0))
        path.reset()
        path.addCircle(x, cy, r, Path.Direction.CW)
        path.moveTo(x - 7f * dp, cy + r - 3f * dp)
        path.lineTo(x, y - 4f * dp)
        path.lineTo(x + 7f * dp, cy + r - 3f * dp)
        path.close()
        cv.drawPath(path, pFill); pFill.clearShadowLayer()
        icFinish?.let {
            it.setTint(Color.WHITE)
            it.setBounds((x - r * 0.62f).toInt(), (cy - r * 0.62f).toInt(), (x + r * 0.62f).toInt(), (cy + r * 0.62f).toInt())
            it.draw(cv)
        }
        pFill.color = Color.rgb(33, 33, 33); cv.drawCircle(x, y, 3f * dp, pFill)
    }

    // ---------------------------------------------------------------- gestures
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var lastX = 0f; private var lastY = 0f
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    private var lastTapT = 0L; private var lastTapX = 0f; private var lastTapY = 0f
    private var moved = false; private var multi = false; private var longFired = false
    private var pMidX = 0f; private var pMidY = 0f; private var pDist = 0f; private var pAng = 0f
    private var rotAcc = 0f; private var rotOn = false

    private val longPress = Runnable {
        if (!moved && !multi) {
            longFired = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            worldAt(downX, downY)?.let { onLongPress?.invoke(floor, it.first, it.second) }
        }
    }

    private fun worldAt(x: Float, y: Float): Pair<Double, Double>? {
        val v = vp ?: return null; val d = data ?: return null
        v.toWorld(x, y, tmp2)
        return (tmp2[0] + d.cx) to (tmp2[1] + d.cy)
    }

    private var vt: VelocityTracker? = null
    private var fling: ValueAnimator? = null
    private val minFling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity * 4

    fun stopFling() { fling?.cancel(); fling = null }

    /** Pan inertia after a one-finger swipe: exponential decay (friction 4.5/s). */
    private fun startFling(vx0: Float, vy0: Float) {
        stopFling()
        var vx = vx0; var vy = vy0; var last = -1L
        val an = ValueAnimator.ofFloat(0f, 1f)
        an.duration = 2500; an.interpolator = LinearInterpolator()
        an.addUpdateListener {
            val t = it.currentPlayTime
            if (last < 0) { last = t; return@addUpdateListener }
            val dt = ((t - last) / 1000f).coerceIn(0f, 0.05f); last = t
            val k = exp(-4.5f * dt)
            val f = (1f - k) / 4.5f
            vp?.pan(vx * f, vy * f); vx *= k; vy *= k
            changed()
            if (hypot(vx, vy) < 25f) stopFling()
        }
        fling = an; an.start()
    }

    private fun routeHit(x: Float, y: Float): Int? {
        if (guiding || routes.size < 2) return null
        val fNum = data?.floor(floor)?.n ?: floor
        var best = -1; var bd = 18f * dp
        for ((i, r) in routes.withIndex()) {
            if (i == active) continue
            for (L in r.legs) {
                if (L.floor != fNum) continue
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

    private fun poiPinHit(x: Float, y: Float): MapPoiPin? {
        val hitRadius = 28f * dp
        var best: MapPoiPin? = null
        var bestDist = hitRadius
        for ((pin, px, py) in poiHits) {
            val d = hypot(px - x, py - y)
            if (d < bestDist) {
                bestDist = d
                best = pin
            }
        }
        return best
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val v = vp ?: return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            vt?.recycle(); vt = VelocityTracker.obtain()
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; downT = e.eventTime; lastX = e.x; lastY = e.y
                moved = false; multi = false; longFired = false
                stopFling(); onTouchDown?.invoke()
                postDelayed(longPress, 550)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) {
                multi = true; removeCallbacks(longPress); two(e); rotAcc = 0f; rotOn = false; onUserGesture?.invoke()
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val mx = (e.getX(0) + e.getX(1)) / 2f; val my = (e.getY(0) + e.getY(1)) / 2f
                    val dist = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))
                    val ang = atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))
                    var da = ang - pAng
                    if (da > PI) da -= (2 * PI).toFloat()
                    if (da < -PI) da += (2 * PI).toFloat()
                    rotAcc += da
                    if (!rotOn && abs(rotAcc) > 0.2f) rotOn = true
                    v.twoFinger(pMidX, pMidY, mx, my, if (pDist > 0f) dist / pDist else 1f, if (rotOn) da else 0f)
                    pMidX = mx; pMidY = my; pDist = dist; pAng = ang
                    changed()
                } else if (!multi) {
                    if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                        moved = true; removeCallbacks(longPress); onUserGesture?.invoke()
                    }
                    if (moved) { v.pan(e.x - lastX, e.y - lastY); changed() }
                }
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val rest = if (e.actionIndex == 0) 1 else 0
                lastX = e.getX(rest); lastY = e.getY(rest)
                if (e.pointerCount == 3) two(e)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (!moved && !multi && !longFired && e.eventTime - downT < 400) {
                    val isDoubleTap = (e.eventTime - lastTapT < 290) && hypot(e.x - lastTapX, e.y - lastTapY) < 42f * dp
                    if (isDoubleTap) {
                        lastTapT = 0L
                        val zoomFactor = if (v.scale < 4.5f) 1.85f else 0.6f
                        v.twoFinger(e.x, e.y, e.x, e.y, zoomFactor, 0f)
                        changed()
                    } else {
                        lastTapT = e.eventTime; lastTapX = e.x; lastTapY = e.y
                        val cHit = closureHits.minByOrNull { hypot(it.second[0] - e.x, it.second[1] - e.y) }
                        val pinHit = poiPinHit(e.x, e.y)
                        val ri = if (cHit == null && pinHit == null) routeHit(e.x, e.y) else null
                        when {
                            cHit != null && hypot(cHit.second[0] - e.x, cHit.second[1] - e.y) < 26f * dp -> onClosureTap?.invoke(cHit.first)
                            pinHit != null && onPoiPinTap != null -> onPoiPinTap?.invoke(pinHit.id)
                            ri != null && onRouteTap != null -> onRouteTap?.invoke(ri)
                            else -> worldAt(e.x, e.y)?.let { onTap?.invoke(floor, it.first, it.second) }
                        }
                    }
                } else if (moved && !multi) {
                    vt?.let { t ->
                        t.computeCurrentVelocity(1000)
                        if (hypot(t.xVelocity, t.yVelocity) > minFling) startFling(t.xVelocity, t.yVelocity)
                    }
                }
                vt?.recycle(); vt = null
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); vt?.recycle(); vt = null }
        }
        return true
    }

    private fun two(e: MotionEvent) {
        pMidX = (e.getX(0) + e.getX(1)) / 2f
        pMidY = (e.getY(0) + e.getY(1)) / 2f
        pDist = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))
        pAng = atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))
    }

    fun changed() { invalidate(); onViewChanged?.invoke() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        vp?.let { synchronized(it) { it.w = w; it.h = h } }
        super.onSizeChanged(w, h, ow, oh)
    }

    @Suppress("unused") private fun dashed() = DashPathEffect(floatArrayOf(8f * dp, 6f * dp), 0f)
    @Suppress("unused") private fun now() = SystemClock.uptimeMillis()
}
