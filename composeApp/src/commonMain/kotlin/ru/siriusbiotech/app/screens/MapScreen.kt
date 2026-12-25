package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.NativeNavigatorMapView
import ru.siriusbiotech.app.NavigatorCameraAction
import ru.siriusbiotech.app.NavigatorCameraCommand
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MapFocusRequest
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.MapZone
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SearchField
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireText

private data class MapCategoryTab(
    val key: String?,
    val label: String,
)

private val MAP_CATEGORIES = listOf(
    MapCategoryTab(null, "Все"),
    MapCategoryTab("hall", "Залы"),
    MapCategoryTab("stand", "Стенды 9–31"),
    MapCategoryTab("service", "Сервисы"),
)

@Composable
fun MapScreen(
    state: AppState,
    initialPoiId: String? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var categoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var legendOpen by rememberSaveable { mutableStateOf(false) }
    var legendQuery by rememberSaveable { mutableStateOf("") }
    var selectedZoneId by rememberSaveable { mutableStateOf<String?>(initialPoiId?.let(MapVenueData::canonicalId)) }
    var selectedTable by rememberSaveable { mutableStateOf<Int?>(null) }

    // A* routing state (Floor 2 nav2.u16)
    var routeFromId by rememberSaveable { mutableStateOf<String?>(null) }
    var routeToId by rememberSaveable { mutableStateOf<String?>(null) }
    var routeDistanceMeters by rememberSaveable { mutableStateOf<Int?>(null) }
    var routeEtaMinutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var routeComputing by remember { mutableStateOf(false) }

    // Camera command channel for zoom/recenter buttons
    var cameraNonce by remember { mutableLongStateOf(0L) }
    var cameraCommand by remember { mutableStateOf<NavigatorCameraCommand?>(null) }

    val focus = state.mapFocus
    val selectedZone = selectedZoneId?.let(MapVenueData::zoneById)

    fun issueCamera(action: NavigatorCameraAction) {
        cameraNonce += 1L
        cameraCommand = NavigatorCameraCommand(action, cameraNonce)
    }

    fun clearRoute() {
        routeFromId = null
        routeToId = null
        routeDistanceMeters = null
        routeEtaMinutes = null
        routeComputing = false
    }

    fun startRoute(fromEntranceId: String, toZoneId: String) {
        val canonicalTo = MapVenueData.canonicalId(toZoneId)
        val canonicalFrom = MapVenueData.canonicalId(fromEntranceId)
        if (canonicalFrom == canonicalTo) {
            routeFromId = canonicalFrom
            routeToId = canonicalTo
            routeDistanceMeters = 0
            routeEtaMinutes = 0
            routeComputing = false
            return
        }
        routeFromId = canonicalFrom
        routeToId = canonicalTo
        routeDistanceMeters = null
        routeEtaMinutes = null
        routeComputing = true
    }

    fun selectZone(zone: MapZone) {
        selectedZoneId = zone.id
        selectedTable = null
        if (routeToId != null && routeToId != zone.id) {
            clearRoute()
        }
    }

    fun closeSelection() {
        selectedZoneId = null
        selectedTable = null
        clearRoute()
    }

    LaunchedEffect(initialPoiId) {
        val id = initialPoiId ?: return@LaunchedEffect
        val zone = MapVenueData.zoneById(id) ?: return@LaunchedEffect
        selectedZoneId = zone.id
    }

    LaunchedEffect(focus?.nonce) {
        val target = focus ?: return@LaunchedEffect
        val zone = MapVenueData.zoneById(target.zoneId) ?: return@LaunchedEffect
        selectedZoneId = zone.id
        selectedTable = target.tableNumber
        clearRoute()
    }

    val searchMatches = remember(query, categoryFilter) {
        val q = query.trim()
        if (q.isBlank()) emptyList()
        else MapVenueData.allZones.filter { zone ->
            val matchesQuery = zone.name.contains(q, ignoreCase = true) ||
                zone.aliases.any { it.contains(q, ignoreCase = true) } ||
                zone.number?.toString() == q ||
                zone.description.contains(q, ignoreCase = true)
            val matchesCat = when (categoryFilter) {
                null -> true
                "hall" -> zone.category == "hall"
                "stand" -> zone.category == "stand"
                "service" -> zone.category != "hall" && zone.category != "stand"
                else -> true
            }
            matchesQuery && matchesCat
        }.take(7)
    }

    Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
        SharedHeader(state)

        // Full-screen interactive vector Navigator map with sleek Sirius.Biotech overlays
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
        ) {
            NativeNavigatorMapView(
                selectedPoiId = selectedZoneId,
                routeFromId = routeFromId,
                routeToId = routeToId,
                onPoiSelected = { poiId ->
                    val zone = MapVenueData.zoneById(poiId)
                    if (zone != null) {
                        query = ""
                        selectZone(zone)
                    }
                },
                onRouteComputed = { distanceMeters, etaMinutes ->
                    routeDistanceMeters = distanceMeters
                    routeEtaMinutes = etaMinutes
                    routeComputing = false
                },
                modifier = Modifier.fillMaxSize(),
                categoryFilter = categoryFilter,
                cameraCommand = cameraCommand,
                onEmptyTap = {
                    if (routeToId == null) {
                        closeSelection()
                    }
                },
            )

            // Top floating search bar + category filter chips + live A* route banner
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Зал, стенд 9–31 или сервис",
                        modifier = Modifier
                            .weight(1f)
                            .shadow(4.dp, SiriusShape),
                        minHeight = 46.dp,
                    )
                    PillButton(
                        text = "Легенда",
                        onClick = { legendOpen = true },
                        primary = false,
                        height = 46.dp,
                        horizontalPadding = 12.dp,
                        fontSize = 12.sp,
                        modifier = Modifier.shadow(4.dp, SiriusShape),
                    )
                }

                // Category chips: Все, Залы, Стенды 9–31, Сервисы
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MAP_CATEGORIES.forEach { tab ->
                        val active = categoryFilter == tab.key
                        Box(
                            modifier = Modifier
                                .shadow(2.dp, RoundedCornerShape(20.dp))
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (active) SiriusColors.TealDark else SiriusColors.Surface.copy(alpha = 0.96f))
                                .border(
                                    width = 1.dp,
                                    color = if (active) SiriusColors.TealDark else SiriusColors.LineStrong,
                                    shape = RoundedCornerShape(20.dp),
                                )
                                .clickable {
                                    categoryFilter = if (active && tab.key != null) null else tab.key
                                }
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                        ) {
                            WireText(
                                text = tab.label,
                                size = 12.sp,
                                lineHeight = 15.sp,
                                weight = FontWeight.SemiBold,
                                color = if (active) Color.White else SiriusColors.Ink,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // Floor-2 badge pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(SiriusColors.TealTint.copy(alpha = 0.96f))
                            .border(1.dp, SiriusColors.Teal.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        WireText(
                            text = "2 этаж",
                            size = 11.5.sp,
                            lineHeight = 14.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.TealDeep,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                // Live A* route summary bar when routing is active
                val activeToZone = routeToId?.let(MapVenueData::zoneById)
                val activeFromZone = routeFromId?.let(MapVenueData::zoneById)
                if (activeToZone != null && activeFromZone != null && query.isBlank()) {
                    AppCard(
                        modifier = Modifier.shadow(5.dp, SiriusShape),
                        padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                        background = SiriusColors.Surface.copy(alpha = 0.98f),
                        borderColor = SiriusColors.Teal,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                WireText(
                                    text = "${activeFromZone.name} → ${activeToZone.name}",
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Bold,
                                    color = SiriusColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val metricText = when {
                                    routeComputing -> "Строим маршрут по 2 этажу…"
                                    routeDistanceMeters != null && routeEtaMinutes != null ->
                                        "${routeDistanceMeters} м · ~${routeEtaMinutes} мин пешком"
                                    else -> "Маршрут по 2 этажу"
                                }
                                WireText(
                                    text = metricText,
                                    size = 11.5.sp,
                                    lineHeight = 15.sp,
                                    weight = FontWeight.SemiBold,
                                    color = SiriusColors.TealDark,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            CloseButton(onClick = { clearRoute() })
                        }
                    }
                }

                // Search suggestions dropdown
                if (query.isNotBlank() && searchMatches.isNotEmpty()) {
                    AppCard(
                        modifier = Modifier.shadow(6.dp, SiriusShape),
                        padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        background = SiriusColors.Surface.copy(alpha = 0.98f),
                    ) {
                        searchMatches.forEach { zone ->
                            val meta = MapVenueData.poiMetaById(zone.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SiriusShape)
                                    .clickable {
                                        query = ""
                                        selectZone(zone)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (zone.number != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(SiriusShape)
                                            .background(SiriusColors.TealTint),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        WireText(
                                            text = zone.number.toString(),
                                            size = 11.5.sp,
                                            lineHeight = 14.sp,
                                            weight = FontWeight.Bold,
                                            color = SiriusColors.TealDark,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    WireText(
                                        text = zone.name,
                                        size = 13.5.sp,
                                        lineHeight = 17.sp,
                                        weight = FontWeight.SemiBold,
                                        color = SiriusColors.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (meta != null && meta.subtitle.isNotBlank()) {
                                        WireText(
                                            text = meta.subtitle,
                                            size = 11.sp,
                                            lineHeight = 14.sp,
                                            color = SiriusColors.Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                WireText("→", size = 13.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
                            }
                        }
                    }
                }
            }

            // Right-side Zoom & Recenter controls
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                MapControlButton("+") { issueCamera(NavigatorCameraAction.ZoomIn) }
                MapControlButton("−") { issueCamera(NavigatorCameraAction.ZoomOut) }
                MapControlButton("⟲") { issueCamera(NavigatorCameraAction.ResetView) }
            }

            // POI Detail Bottom Sheet Card with live A* routing controls
            if (selectedZone != null) {
                MapZoneCard(
                    state = state,
                    zone = selectedZone,
                    focus = focus,
                    selectedTable = selectedTable,
                    routeFromId = routeFromId,
                    routeToId = routeToId,
                    routeDistanceMeters = routeDistanceMeters,
                    routeEtaMinutes = routeEtaMinutes,
                    routeComputing = routeComputing,
                    onRouteFromEntrance1 = { startRoute(MapVenueData.ENTRANCE_1_ID, selectedZone.id) },
                    onRouteFromEntrance2 = { startRoute(MapVenueData.ENTRANCE_2_ID, selectedZone.id) },
                    onClearRoute = { clearRoute() },
                    onClose = {
                        if (focus != null && MapVenueData.canonicalId(focus.zoneId) == selectedZone.id) {
                            state.clearMapFocus()
                        }
                        closeSelection()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }

    // Legend Bottom Sheet with all 51 Floor-2 POIs
    if (legendOpen) {
        WireBottomSheet(onDismiss = { legendOpen = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    "Легенда · 2 этаж",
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
                placeholder = "Поиск зала, стенда 9–31 или сервиса",
                minHeight = 44.dp,
            )
            Spacer(Modifier.height(10.dp))
            val filtered = MapVenueData.allZones.filter { zone ->
                val q = legendQuery.trim()
                q.isBlank() ||
                    zone.name.contains(q, ignoreCase = true) ||
                    zone.aliases.any { it.contains(q, ignoreCase = true) } ||
                    zone.number?.toString() == q
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "hall" to "Залы конференции и площадки",
                    "stand" to "Выставочные стенды 9–31",
                    "partner" to "Партнеринг",
                    "entrance" to "Входы и эскалаторы",
                    "service" to "Сервисы и инфраструктура",
                ).forEach { (category, title) ->
                    val group = filtered.filter { it.category == category }
                    if (group.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        WireText(
                            text = "$title (${group.size})",
                            size = 12.sp,
                            lineHeight = 15.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Muted,
                        )
                        group.forEach { zone ->
                            val meta = MapVenueData.poiMetaById(zone.id)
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
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(SiriusShape)
                                        .background(SiriusColors.TealTint),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WireText(
                                        text = zone.number?.toString() ?: meta?.badge.orEmpty().ifBlank { "•" },
                                        size = 11.sp,
                                        lineHeight = 13.sp,
                                        weight = FontWeight.Bold,
                                        color = SiriusColors.TealDark,
                                    )
                                }
                                Spacer(Modifier.width(9.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    WireText(
                                        text = zone.name,
                                        size = 13.5.sp,
                                        lineHeight = 17.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (meta != null && meta.subtitle.isNotBlank()) {
                                        WireText(
                                            text = meta.subtitle,
                                            size = 11.sp,
                                            lineHeight = 14.sp,
                                            color = SiriusColors.Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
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
            .size(42.dp)
            .shadow(4.dp, SiriusShape)
            .clip(SiriusShape)
            .background(SiriusColors.Surface.copy(alpha = 0.96f))
            .border(1.2.dp, SiriusColors.LineStrong, SiriusShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = label,
            size = 19.sp,
            lineHeight = 21.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            softWrap = false,
        )
    }
}

@Composable
private fun MapZoneCard(
    state: AppState,
    zone: MapZone,
    focus: MapFocusRequest?,
    selectedTable: Int?,
    routeFromId: String?,
    routeToId: String?,
    routeDistanceMeters: Int?,
    routeEtaMinutes: Int?,
    routeComputing: Boolean,
    onRouteFromEntrance1: () -> Unit,
    onRouteFromEntrance2: () -> Unit,
    onClearRoute: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRoutedHere = routeToId == zone.id
    val fromEntrance1Active = isRoutedHere && routeFromId == MapVenueData.ENTRANCE_1_ID
    val fromEntrance2Active = isRoutedHere && routeFromId == MapVenueData.ENTRANCE_2_ID

    AppCard(
        modifier = modifier
            .fillMaxWidth()
            .shadow(8.dp, SiriusShape),
        padding = PaddingValues(0.dp),
        background = SiriusColors.Surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 340.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 15.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (zone.number != null) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(SiriusShape)
                                .background(SiriusColors.Teal),
                            contentAlignment = Alignment.Center,
                        ) {
                            WireText(
                                text = zone.number.toString(),
                                size = 13.sp,
                                lineHeight = 15.sp,
                                weight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        WireText(
                            text = zone.name,
                            size = 18.sp,
                            lineHeight = 22.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                CloseButton(onClick = onClose)
            }

            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tag(
                    text = zone.categoryLabel,
                    background = SiriusColors.TealTint,
                    color = SiriusColors.TealDark,
                )
                Tag(
                    text = "2 этаж",
                    background = SiriusColors.SoftBg,
                    color = SiriusColors.Muted,
                )
                if (isRoutedHere && routeDistanceMeters != null && routeEtaMinutes != null) {
                    Tag(
                        text = "${routeDistanceMeters} м · ~${routeEtaMinutes} мин",
                        background = SiriusColors.OkBg,
                        color = SiriusColors.OkInk,
                    )
                }
            }

            Spacer(Modifier.height(7.dp))
            WireText(
                text = zone.description,
                size = 13.sp,
                lineHeight = 18.sp,
                color = SiriusColors.Muted,
            )

            val relatedFocus = focus?.takeIf { MapVenueData.canonicalId(it.zoneId) == zone.id }
            if (relatedFocus != null && (relatedFocus.title.isNotBlank() || relatedFocus.subtitle.isNotBlank())) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .background(SiriusColors.TealTint)
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                ) {
                    WireText(
                        "Ваше мероприятие",
                        size = 11.sp,
                        lineHeight = 14.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.TealDark,
                    )
                    if (relatedFocus.title.isNotBlank()) {
                        WireText(
                            relatedFocus.title,
                            size = 13.5.sp,
                            lineHeight = 17.sp,
                            weight = FontWeight.SemiBold,
                            color = SiriusColors.Ink,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (relatedFocus.subtitle.isNotBlank()) {
                        WireText(
                            relatedFocus.subtitle,
                            size = 12.sp,
                            lineHeight = 15.sp,
                            color = SiriusColors.Muted,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    val tableNum = selectedTable ?: relatedFocus.tableNumber
                    if (tableNum != null) {
                        WireText(
                            text = "Стол $tableNum",
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.TealDark,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            // A* shortest-path route buttons (from Entrance № 1 or Entrance № 2)
            Spacer(Modifier.height(11.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (zone.id != MapVenueData.ENTRANCE_1_ID) {
                    PillButton(
                        text = if (fromEntrance1Active && routeComputing) "Строим…" else "Маршрут от Входа № 1",
                        onClick = onRouteFromEntrance1,
                        primary = !fromEntrance2Active,
                        height = 44.dp,
                        horizontalPadding = 12.dp,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1.35f),
                    )
                }
                if (zone.id != MapVenueData.ENTRANCE_2_ID) {
                    PillButton(
                        text = if (fromEntrance2Active && routeComputing) "Строим…" else "От Входа № 2",
                        onClick = onRouteFromEntrance2,
                        primary = fromEntrance2Active || zone.id == MapVenueData.ENTRANCE_1_ID,
                        height = 44.dp,
                        horizontalPadding = 10.dp,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (isRoutedHere) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val routeStatus = when {
                        routeComputing -> "Вычисляем кратчайший путь A*…"
                        routeDistanceMeters != null && routeEtaMinutes != null ->
                            "Кратчайший маршрут: ${routeDistanceMeters} м (~${routeEtaMinutes} мин)"
                        else -> "Маршрут построен"
                    }
                    WireText(
                        text = routeStatus,
                        size = 11.5.sp,
                        lineHeight = 15.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.TealDark,
                        modifier = Modifier.weight(1f),
                    )
                    WireText(
                        text = "Сбросить",
                        size = 11.5.sp,
                        lineHeight = 15.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Muted,
                        modifier = Modifier
                            .clip(SiriusShape)
                            .clickable(onClick = onClearRoute)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }

            if (zone.category == "hall" && zone.id != "library" && zone.id != "hall-8") {
                Spacer(Modifier.height(10.dp))
                SiriusButton(
                    text = "Мероприятия в зале",
                    onClick = { state.openScheduleForZone(zone) },
                    kind = SiriusButtonKind.Secondary,
                    height = 46.dp,
                )
            }
        }
    }
}
