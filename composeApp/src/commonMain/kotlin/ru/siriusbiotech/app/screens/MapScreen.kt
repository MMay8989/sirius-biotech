package ru.siriusbiotech.app.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MapPoint
import ru.siriusbiotech.app.data.MapTable
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.MapZone
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.mainTabBottomClearance
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SearchField
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.NativeNavigatorMapView
import ru.siriusbiotech.app.NavigatorCameraAction
import ru.siriusbiotech.app.NavigatorCameraCommand
import ru.siriusbiotech.app.rememberMapBaseBitmap

private data class MapRect(val left: Float, val top: Float, val width: Float, val height: Float)

private fun fitScale(viewport: IntSize, bitmap: ImageBitmap): Float {
    if (viewport.width <= 0 || viewport.height <= 0 || bitmap.width <= 0 || bitmap.height <= 0) return 0f
    return minOf(viewport.width.toFloat() / bitmap.width, viewport.height.toFloat() / bitmap.height) * 0.98f
}

private fun mapRect(
    viewport: IntSize,
    bitmap: ImageBitmap,
    zoom: Float,
    centerU: Float,
    centerV: Float,
): MapRect {
    val fit = fitScale(viewport, bitmap)
    val w = bitmap.width * fit * zoom
    val h = bitmap.height * fit * zoom
    return MapRect(
        left = viewport.width / 2f - centerU * w,
        top = viewport.height / 2f - centerV * h,
        width = w,
        height = h,
    )
}

private fun rotateAround(point: Offset, degrees: Float, pivot: Offset): Offset {
    if (degrees == 0f) return point
    val rad = degrees * (kotlin.math.PI / 180.0)
    val c = kotlin.math.cos(rad).toFloat()
    val s = kotlin.math.sin(rad).toFloat()
    val dx = point.x - pivot.x
    val dy = point.y - pivot.y
    return Offset(pivot.x + dx * c - dy * s, pivot.y + dx * s + dy * c)
}

private fun normalizeRotation(degrees: Float): Float {
    var value = degrees % 360f
    if (value > 180f) value -= 360f
    if (value < -180f) value += 360f
    return value
}

private fun clampCenter(
    u: Float,
    v: Float,
    zoom: Float,
    viewport: IntSize,
    bitmap: ImageBitmap,
): Pair<Float, Float> {
    val fit = fitScale(viewport, bitmap)
    if (fit <= 0f) return 0.5f to 0.5f
    val mapW = bitmap.width * fit * zoom
    val mapH = bitmap.height * fit * zoom
    val minVisibleX = if (mapW <= viewport.width * 1.02f) mapW * 0.62f else viewport.width * 0.30f
    val minVisibleY = if (mapH <= viewport.height * 1.02f) mapH * 0.55f else viewport.height * 0.30f
    val minU = (minVisibleX - viewport.width / 2f) / mapW
    val maxU = 1f + (viewport.width / 2f - minVisibleX) / mapW
    val minV = (minVisibleY - viewport.height / 2f) / mapH
    val maxV = 1f + (viewport.height / 2f - minVisibleY) / mapH
    return u.coerceIn(minOf(minU, maxU), maxOf(minU, maxU)) to v.coerceIn(minOf(minV, maxV), maxOf(minV, maxV))
}

private fun centerForTarget(
    point: MapPoint,
    zoom: Float,
    viewport: IntSize,
    bitmap: ImageBitmap,
    targetX: Float,
    targetY: Float,
): Pair<Float, Float> {
    val fit = fitScale(viewport, bitmap)
    if (fit <= 0f) return 0.5f to 0.5f
    val mapW = bitmap.width * fit * zoom
    val mapH = bitmap.height * fit * zoom
    val rawU = point.x + (viewport.width / 2f - targetX) / mapW
    val rawV = point.y + (viewport.height / 2f - targetY) / mapH
    return clampCenter(rawU, rawV, zoom, viewport, bitmap)
}

private fun zoomForZone(zone: MapZone): Float = when (zone.category) {
    "hall" -> if (zone.id == "atom" || zone.id == "plenary") 1.8f else 2.0f
    "partner" -> 2.05f
    "stand", "entrance" -> 2.4f
    else -> 2.25f
}

private fun pointInPolygon(x: Float, y: Float, points: List<MapPoint>): Boolean {
    if (points.size < 3) return false
    var inside = false
    var j = points.lastIndex
    for (i in points.indices) {
        val pi = points[i]
        val pj = points[j]
        val intersect = ((pi.y > y) != (pj.y > y)) &&
            (x < (pj.x - pi.x) * (y - pi.y) / ((pj.y - pi.y).takeIf { it != 0f } ?: 0.00001f) + pi.x)
        if (intersect) inside = !inside
        j = i
    }
    return inside
}

private fun polygonArea(points: List<MapPoint>): Float {
    var sum = 0f
    for (i in points.indices) {
        val a = points[i]
        val b = points[(i + 1) % points.size]
        sum += a.x * b.y - b.x * a.y
    }
    return kotlin.math.abs(sum) / 2f
}

private data class MapHit(val zone: MapZone)

private fun hitTest(
    x: Float,
    y: Float,
    viewport: IntSize,
    bitmap: ImageBitmap,
    zoom: Float,
    centerU: Float,
    centerV: Float,
    pointRadiusPx: Float,
    rotation: Float = 0f,
): MapHit? {
    val rect = mapRect(viewport, bitmap, zoom, centerU, centerV)
    if (rect.width <= 0f || rect.height <= 0f) return null
    val pivot = Offset(viewport.width / 2f, viewport.height / 2f)
    val local = rotateAround(Offset(x, y), -rotation, pivot)
    val u = (local.x - rect.left) / rect.width
    val v = (local.y - rect.top) / rect.height
    if (u !in 0f..1f || v !in 0f..1f) return null

    val pointZones = MapVenueData.allZones.filter { it.point != null }
    var bestPoint: Pair<MapZone, Float>? = null
    pointZones.forEach { zone ->
        val p = zone.point ?: return@forEach
        val dx = (p.x - u) * rect.width
        val dy = (p.y - v) * rect.height
        val dist = dx * dx + dy * dy
        if (dist <= pointRadiusPx * pointRadiusPx && (bestPoint == null || dist < bestPoint!!.second)) {
            bestPoint = zone to dist
        }
    }
    if (bestPoint != null) return MapHit(bestPoint!!.first)

    return MapVenueData.allZones
        .map { zone -> zone to zone.highlightShapes.sumOf { polygonArea(it).toDouble() }.toFloat() }
        .filter { (zone, _) -> zone.highlightShapes.any { pointInPolygon(u, v, it) } }
        .minByOrNull { it.second }
        ?.let { MapHit(it.first) }
}

@Composable
fun MapScreen(state: AppState) {
    var query by rememberSaveable { mutableStateOf("") }
    var legendOpen by rememberSaveable { mutableStateOf(false) }
    var legendQuery by rememberSaveable { mutableStateOf("") }
    var selectedZoneId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTable by rememberSaveable { mutableStateOf<Int?>(null) }
    var cameraNonce by remember { mutableStateOf(0L) }
    var cameraCommand by remember { mutableStateOf<NavigatorCameraCommand?>(null) }
    val focus = state.mapFocus
    val selectedZone = selectedZoneId?.let(MapVenueData::zoneById)
    val cardBottomPadding = mainTabBottomClearance(extra = 10.dp)

    fun issueCamera(action: NavigatorCameraAction) {
        cameraNonce += 1L
        cameraCommand = NavigatorCameraCommand(action, cameraNonce)
    }

    fun selectZone(zone: MapZone) {
        selectedZoneId = zone.id
        selectedTable = null
    }

    fun closeSelection() {
        selectedZoneId = null
        selectedTable = null
    }

    LaunchedEffect(focus?.nonce) {
        val target = focus ?: return@LaunchedEffect
        val zone = MapVenueData.zoneById(target.zoneId) ?: return@LaunchedEffect
        selectedZoneId = zone.id
        selectedTable = target.tableNumber
    }

    val searchMatches = remember(query) {
        val q = query.trim()
        if (q.isBlank()) emptyList()
        else MapVenueData.allZones.filter { zone ->
            zone.name.contains(q, ignoreCase = true) ||
                zone.aliases.any { it.contains(q, ignoreCase = true) } ||
                zone.number?.toString() == q ||
                zone.description.contains(q, ignoreCase = true)
        }.take(6)
    }

    Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
        SharedHeader(state)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Поиск по карте",
                modifier = Modifier.weight(1f),
            )
            PillButton(
                text = "Легенда",
                onClick = { legendOpen = true },
                primary = false,
                height = 48.dp,
                horizontalPadding = 12.dp,
                fontSize = 12.sp,
            )
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
        ) {
            NativeNavigatorMapView(
                selectedPoiId = selectedZoneId,
                routeFromId = null,
                routeToId = null,
                onPoiSelected = { poiId ->
                    val zone = MapVenueData.zoneById(poiId)
                    if (zone != null) {
                        query = ""
                        selectZone(zone)
                    }
                },
                onRouteComputed = { _, _ -> },
                modifier = Modifier.fillMaxSize(),
                categoryFilter = null,
                cameraCommand = cameraCommand,
                onEmptyTap = { closeSelection() },
            )

            if (query.isNotBlank() && searchMatches.isNotEmpty()) {
                AppCard(
                    modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 17.dp, vertical = 8.dp),
                    padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    searchMatches.forEach { zone ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(SiriusShape)
                                .clickable {
                                    query = ""
                                    selectZone(zone)
                                }
                                .padding(horizontal = 6.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WireText(
                                text = (zone.number?.let { "$it, " } ?: "") + zone.name,
                                size = 13.5.sp,
                                lineHeight = 17.sp,
                                weight = FontWeight.SemiBold,
                                color = SiriusColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            WireText("→", size = 13.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MapControlButton("+") { issueCamera(NavigatorCameraAction.ZoomIn) }
                MapControlButton("−") { issueCamera(NavigatorCameraAction.ZoomOut) }
                MapControlButton("⟲") {
                    issueCamera(NavigatorCameraAction.ResetView)
                    closeSelection()
                }
            }

            if (selectedZone != null) {
                MapZoneCard(
                    state = state,
                    zone = selectedZone,
                    focus = focus,
                    onClose = {
                        if (focus != null && focus.zoneId == selectedZone.id) state.clearMapFocus()
                        closeSelection()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 12.dp, end = 12.dp, bottom = cardBottomPadding),
                )
            }
        }
    }

    if (legendOpen) {
        WireBottomSheet(onDismiss = { legendOpen = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    "Легенда карты",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { legendOpen = false })
            }
            Spacer(Modifier.height(10.dp))
            SearchField(
                value = legendQuery,
                onValueChange = { legendQuery = it },
                placeholder = "Зал, стенд или сервис",
            )
            Spacer(Modifier.height(10.dp))
            val filtered = MapVenueData.allZones.filter { zone ->
                val q = legendQuery.trim()
                q.isBlank() || zone.name.contains(q, true) || zone.aliases.any { it.contains(q, true) } || zone.number?.toString() == q
            }
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "hall" to "Залы",
                    "partner" to "Партнёрство",
                    "service" to "Сервисы",
                    "entrance" to "Входы",
                    "stand" to "Стенды",
                ).forEach { (category, title) ->
                    val group = filtered.filter { it.category == category }
                    if (group.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        WireText(title, size = 12.sp, lineHeight = 15.sp, weight = FontWeight.Bold, color = SiriusColors.Muted)
                        group.forEach { zone ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SiriusShape)
                                    .clickable {
                                        legendOpen = false
                                        legendQuery = ""
                                        query = ""
                                        selectZone(zone)
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (zone.number != null) {
                                    Box(
                                        modifier = Modifier.size(28.dp).clip(SiriusShape).background(SiriusColors.TealTint),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        WireText(zone.number.toString(), size = 12.sp, lineHeight = 14.sp, weight = FontWeight.Bold, color = SiriusColors.TealDark)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                }
                                WireText(zone.name, size = 13.5.sp, lineHeight = 17.sp, weight = FontWeight.Medium, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                                WireText("→", size = 13.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun MapControlButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(SiriusShape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.LineStrong, SiriusShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WireText(label, size = 19.sp, lineHeight = 21.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, softWrap = false)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapZoneCard(
    state: AppState,
    zone: MapZone,
    focus: ru.siriusbiotech.app.data.MapFocusRequest?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppCard(modifier = modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 310.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 15.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    text = zone.name,
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = onClose)
            }
            Spacer(Modifier.height(6.dp))
            WireText(zone.description, size = 13.sp, lineHeight = 18.sp, color = SiriusColors.Muted)

            val relatedFocus = focus?.takeIf { it.zoneId == zone.id }
            if (relatedFocus != null && (relatedFocus.title.isNotBlank() || relatedFocus.subtitle.isNotBlank())) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .background(SiriusColors.TealTint)
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                ) {
                    WireText("Ваше мероприятие", size = 11.sp, lineHeight = 14.sp, weight = FontWeight.Bold, color = SiriusColors.TealDark)
                    if (relatedFocus.title.isNotBlank()) {
                        WireText(relatedFocus.title, size = 13.5.sp, lineHeight = 17.sp, weight = FontWeight.SemiBold, color = SiriusColors.Ink, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (relatedFocus.subtitle.isNotBlank()) {
                        WireText(relatedFocus.subtitle, size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (relatedFocus.tableNumber != null) {
                        WireText(
                            text = "Стол ${relatedFocus.tableNumber}",
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.TealDark,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            if (zone.category == "hall") {
                Spacer(Modifier.height(12.dp))
                SiriusButton(
                    text = "Мероприятия в зале",
                    onClick = { state.openScheduleForZone(zone) },
                    kind = SiriusButtonKind.Secondary,
                    height = 48.dp,
                )
            }
        }
    }
}
