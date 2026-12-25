package ru.siriusbiotech.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.ContextWrapper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.gmcnav.navi.MapData
import com.gmcnav.navi.MapGLView
import com.gmcnav.navi.MapPoiPin
import com.gmcnav.navi.NaviMapView
import com.gmcnav.navi.Viewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.siriusbiotech.app.data.MapVenueData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Matches the official Sirius.Biotech Floor-2 orientation (East Wing vertical, entrances across bottom)
private const val BIOTECH_DISPLAY_ROT_RAD = 0.30717795f // +17.6 deg

private class NavigatorViewController(
    val container: FrameLayout,
    val gl: MapGLView,
    val overlay: NaviMapView,
    val vp: Viewport,
    val mapData: MapData?,
) {
    var fittedOnce = false
    private var camAnim: ValueAnimator? = null

    fun cancelCameraAnim() {
        camAnim?.cancel()
        camAnim = null
    }

    fun fitFloor2(animate: Boolean) {
        val d = mapData ?: return
        if (vp.w <= 1 || vp.h <= 1) return
        val bb = d.floor(MapVenueData.FLOOR_NUMBER).bbox
        val bw = (bb[2] - bb[0]).coerceAtLeast(1f)
        val bh = (bb[3] - bb[1]).coerceAtLeast(1f)
        val c = abs(cos(BIOTECH_DISPLAY_ROT_RAD))
        val s = abs(sin(BIOTECH_DISPLAY_ROT_RAD))
        val rw = bw * c + bh * s
        val rh = bw * s + bh * c
        val targetCx = (bb[0] + bb[2]) / 2f
        val targetCy = (bb[1] + bb[3]) / 2f
        val targetScale = (minOf(vp.w / rw, vp.h / rh) * 0.88f).coerceIn(0.6f, 80f)
        if (animate) {
            animateCamera(targetCx, targetCy, targetScale, BIOTECH_DISPLAY_ROT_RAD, 360L)
        } else {
            cancelCameraAnim()
            synchronized(vp) {
                vp.cx = targetCx
                vp.cy = targetCy
                vp.scale = targetScale
                vp.rot = BIOTECH_DISPLAY_ROT_RAD
            }
            overlay.changed()
        }
    }

    fun zoomBy(factor: Float) {
        if (vp.w <= 1 || vp.h <= 1) return
        val targetScale = (vp.scale * factor).coerceIn(0.75f, 80f)
        animateCamera(vp.cx, vp.cy, targetScale, vp.rot, 240L)
    }

    fun focusPoi(poiId: String) {
        val d = mapData ?: return
        val meta = MapVenueData.poiMetaById(poiId) ?: return
        if (vp.w <= 1 || vp.h <= 1) return
        val localX = (meta.visualAbsX - d.cx).toFloat()
        val localY = (meta.visualAbsY - d.cy).toFloat()
        val zone = MapVenueData.zoneById(poiId)
        val targetScale = when {
            zone?.id == "atom" || zone?.id == "plenary" -> maxOf(vp.scale, 3.8f).coerceAtMost(8.5f)
            zone?.category == "stand" -> maxOf(vp.scale, 7.2f).coerceAtMost(14f)
            zone?.category == "hall" -> maxOf(vp.scale, 5.2f).coerceAtMost(11f)
            else -> maxOf(vp.scale, 5.6f).coerceAtMost(11f)
        }
        // Offset camera slightly south in screen space so the POI sits comfortably above the bottom card
        val shiftScreenY = vp.h * 0.14f
        val rot = vp.rot
        val c = cos(rot)
        val s = sin(rot)
        val dxWorld = (shiftScreenY * s) / targetScale
        val dyWorld = -(shiftScreenY * c) / targetScale
        animateCamera(localX + dxWorld, localY + dyWorld, targetScale, rot, 360L)
    }

    fun fitRoute(computed: ComputedFloor2Route) {
        val d = mapData ?: return
        if (vp.w <= 1 || vp.h <= 1) return
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        for (leg in computed.route.legs) {
            for (k in leg.xs.indices) {
                val lx = leg.xs[k] - d.cx
                val ly = leg.ys[k] - d.cy
                if (lx < minX) minX = lx
                if (ly < minY) minY = ly
                if (lx > maxX) maxX = lx
                if (ly > maxY) maxY = ly
            }
        }
        if (minX > maxX) return
        val pad = 22.0
        minX -= pad; minY -= pad; maxX += pad; maxY += pad
        val bw = (maxX - minX).toFloat().coerceAtLeast(15f)
        val bh = (maxY - minY).toFloat().coerceAtLeast(15f)
        val rot = vp.rot
        val c = abs(cos(rot))
        val s = abs(sin(rot))
        val rw = bw * c + bh * s
        val rh = bw * s + bh * c
        val usableH = (vp.h * 0.62f).coerceAtLeast(120f)
        val usableW = (vp.w * 0.86f).coerceAtLeast(120f)
        val targetScale = minOf(usableW / rw, usableH / rh).coerceIn(1.2f, 18f)
        val midX = ((minX + maxX) / 2.0).toFloat()
        val midY = ((minY + maxY) / 2.0).toFloat()
        val shiftScreenY = vp.h * 0.10f
        val cr = cos(rot); val sr = sin(rot)
        val dxWorld = (shiftScreenY * sr) / targetScale
        val dyWorld = -(shiftScreenY * cr) / targetScale
        animateCamera(midX + dxWorld, midY + dyWorld, targetScale, rot, 460L)
    }

    private fun animateCamera(targetCx: Float, targetCy: Float, targetScale: Float, targetRot: Float, durationMs: Long) {
        cancelCameraAnim()
        overlay.stopFling()
        val startCx = vp.cx
        val startCy = vp.cy
        val startScale = vp.scale
        val startRot = vp.rot
        var dRot = targetRot - startRot
        while (dRot > PI) dRot -= (2.0 * PI).toFloat()
        while (dRot <= -PI) dRot += (2.0 * PI).toFloat()
        camAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                synchronized(vp) {
                    vp.cx = startCx + (targetCx - startCx) * t
                    vp.cy = startCy + (targetCy - startCy) * t
                    vp.scale = startScale + (targetScale - startScale) * t
                    vp.rot = startRot + dRot * t
                }
                overlay.changed()
            }
            start()
        }
    }
}

private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is LifecycleOwner) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? LifecycleOwner
}

private fun buildBiotechPoiPins(): List<MapPoiPin> = MapVenueData.zones.mapNotNull { zone ->
    val meta = MapVenueData.poiMetaById(zone.id) ?: return@mapNotNull null
    MapPoiPin(
        id = zone.id,
        title = zone.name,
        shortTitle = meta.shortName,
        badge = meta.badge,
        category = zone.category,
        absX = meta.visualAbsX,
        absY = meta.visualAbsY,
        roomId = meta.roomId,
        number = zone.number,
        colorInt = meta.colorHex.toInt(),
        priority = meta.priority,
    )
}

@Composable
actual fun NativeNavigatorMapView(
    selectedPoiId: String?,
    routeFromId: String?,
    routeToId: String?,
    onPoiSelected: (String) -> Unit,
    onRouteComputed: (distanceMeters: Int, etaMinutes: Int) -> Unit,
    modifier: Modifier,
    categoryFilter: String?,
    cameraCommand: NavigatorCameraCommand?,
    onEmptyTap: (() -> Unit)?,
) {
    val context = LocalContext.current
    val latestOnPoiSelected by rememberUpdatedState(onPoiSelected)
    val latestOnRouteComputed by rememberUpdatedState(onRouteComputed)
    val latestOnEmptyTap by rememberUpdatedState(onEmptyTap)

    val pins = remember { buildBiotechPoiPins() }
    val mapData = remember(context) { BiotechNavigatorStore.mapData(context) }
    val routingDeferred = remember(context) { BiotechNavigatorStore.routingModelDeferred(context) }
    var routingModel by remember { mutableStateOf(BiotechNavigatorStore.currentModelOrNull()) }
    var layoutReady by remember { mutableStateOf(false) }

    LaunchedEffect(routingDeferred) {
        if (routingModel == null) {
            routingModel = routingDeferred.await()
        }
    }

    val controller = remember(context, mapData) {
        val vp = Viewport()
        val gl = MapGLView(context).apply {
            renderer.floor = MapVenueData.FLOOR_NUMBER
        }
        val overlay = NaviMapView(context).apply {
            this.data = mapData
            this.vp = vp
            this.floor = MapVenueData.FLOOR_NUMBER
            this.poiPins = pins
        }
        val frame = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            addView(
                gl,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                overlay,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        if (mapData != null) {
            gl.bind(mapData, vp)
            gl.setFloor(MapVenueData.FLOOR_NUMBER, animate = false)
        }
        NavigatorViewController(frame, gl, overlay, vp, mapData).also { ctrl ->
            overlay.onViewChanged = { gl.requestRender() }
            overlay.onTouchDown = { ctrl.cancelCameraAnim() }
            overlay.onPoiPinTap = { poiId -> latestOnPoiSelected(poiId) }
            overlay.onTap = { _, absX, absY ->
                // 1. Check exact room hit on Floor-2 nav grid (halls 1-8, Plenary, Atom, Library, Shelter, WCs)
                val b = overlay.b
                val roomZone = if (b != null) {
                    val fi = b.fi(MapVenueData.FLOOR_NUMBER).takeIf { it >= 0 } ?: 0
                    val roomId = b.roomIdAt(fi, absX, absY)
                    if (roomId != 0 && roomId != 1108) MapVenueData.poiByRoomId(roomId) else null
                } else null
                if (roomZone != null) {
                    latestOnPoiSelected(roomZone.id)
                } else {
                    // 2. Nearest POI in plan metres (works smoothly even when zoomed out)
                    val nearest = MapVenueData.allPoiMeta
                        .map { it to hypot(it.visualAbsX - absX, it.visualAbsY - absY) }
                        .filter { it.second <= 8.5 }
                        .minByOrNull { it.second }
                        ?.first
                    if (nearest != null) {
                        latestOnPoiSelected(nearest.id)
                    } else {
                        latestOnEmptyTap?.invoke()
                    }
                }
            }
            overlay.addOnLayoutChangeListener { _, l, t, r, btm, _, _, _, _ ->
                val w = r - l
                val h = btm - t
                if (w > 0 && h > 0) {
                    synchronized(vp) { vp.w = w; vp.h = h }
                    if (!ctrl.fittedOnce) {
                        ctrl.fittedOnce = true
                        ctrl.fitFloor2(animate = false)
                        layoutReady = true
                    } else {
                        gl.requestRender()
                    }
                }
            }
        }
    }

    // Bind Building model as soon as background load finishes
    LaunchedEffect(routingModel) {
        val m = routingModel ?: return@LaunchedEffect
        controller.overlay.b = m.building
        controller.overlay.changed()
    }

    // Manage GLSurfaceView resume/pause cleanly with host Activity lifecycle & Compose disposal
    DisposableEffect(context, controller) {
        controller.gl.onResume()
        val owner = context.findLifecycleOwner()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    controller.gl.onResume()
                    controller.overlay.changed()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    controller.cancelCameraAnim()
                    controller.overlay.stopFling()
                    controller.gl.onPause()
                }
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            controller.cancelCameraAnim()
            controller.overlay.stopFling()
            controller.gl.onPause()
        }
    }

    // Sync selected POI & category filter + animate camera to selected POI
    val canonicalSelected = remember(selectedPoiId) { selectedPoiId?.let(MapVenueData::canonicalId) }
    LaunchedEffect(canonicalSelected, categoryFilter, layoutReady) {
        controller.overlay.selectedPoiId = canonicalSelected
        controller.overlay.categoryFilter = categoryFilter
        controller.overlay.changed()
        if (canonicalSelected != null && routeToId == null && layoutReady) {
            controller.focusPoi(canonicalSelected)
        }
    }

    // Handle external zoom / recenter camera commands from Compose overlay controls
    LaunchedEffect(cameraCommand?.nonce) {
        val cmd = cameraCommand ?: return@LaunchedEffect
        when (cmd.action) {
            NavigatorCameraAction.ZoomIn -> controller.zoomBy(1.45f)
            NavigatorCameraAction.ZoomOut -> controller.zoomBy(1f / 1.45f)
            NavigatorCameraAction.ResetView -> controller.fitFloor2(animate = true)
        }
    }

    // Compute and display real A* shortest path on Floor-2 nav2.u16 whenever routeFromId/routeToId change
    LaunchedEffect(routeFromId, routeToId, routingModel) {
        if (routeFromId.isNullOrBlank() || routeToId.isNullOrBlank()) {
            controller.overlay.routes = emptyList()
            controller.overlay.active = 0
            controller.overlay.start = null
            controller.overlay.goal = null
            controller.overlay.changed()
            return@LaunchedEffect
        }
        val model = routingModel ?: routingDeferred.await() ?: return@LaunchedEffect
        val computed = withContext(Dispatchers.Default) {
            BiotechNavigatorStore.computeRoute(model, routeFromId, routeToId)
        }
        if (computed != null) {
            controller.overlay.b = model.building
            controller.overlay.routes = listOf(computed.route)
            controller.overlay.active = 0
            controller.overlay.start = computed.startPlace
            controller.overlay.goal = computed.goalPlace
            controller.overlay.changed()
            if (controller.fittedOnce) {
                controller.fitRoute(computed)
            }
            latestOnRouteComputed(computed.distanceMeters, computed.etaMinutes)
        } else {
            controller.overlay.routes = emptyList()
            controller.overlay.start = null
            controller.overlay.goal = null
            controller.overlay.changed()
        }
    }

    AndroidView(
        factory = { controller.container },
        modifier = modifier,
    )
}
