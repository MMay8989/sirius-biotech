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
import androidx.compose.material3.Icon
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
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.NativeNavigatorMapView
import ru.siriusbiotech.app.NavigatorCameraAction
import ru.siriusbiotech.app.NavigatorCameraCommand
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MapFocusRequest
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.MapZone
import ru.siriusbiotech.app.data.UpcomingRouteSuggestion
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.mainTabBottomClearance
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
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText

private data class MapCategoryTab(
    val key: String?,
    val label: String,
)

private val MAP_CATEGORIES = listOf(
    MapCategoryTab(null, "Все"),
    MapCategoryTab("hall", "Залы"),
    MapCategoryTab("stand", "Стенды"),
    MapCategoryTab("service", "Сервисы"),
)

@Composable
fun MapScreen(
    state: AppState,
    initialPoiId: String? = null,
    suggestions: List<UpcomingRouteSuggestion> = state.upcomingRouteSuggestions(),
    autoRoutePoiId: String? = state.pendingAutoRoutePoiId,
    onAutoRouteConsumed: () -> Unit = { state.consumePendingAutoRoute() },
) {
    val mapCardBottomPadding = mainTabBottomClearance(extra = 10.dp)
    var query by rememberSaveable { mutableStateOf("") }
    var categoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var legendOpen by rememberSaveable { mutableStateOf(false) }
    var legendQuery by rememberSaveable { mutableStateOf("") }
    var selectedZoneId by rememberSaveable { mutableStateOf<String?>(initialPoiId?.let(MapVenueData::canonicalId)) }
    var selectedTable by rememberSaveable { mutableStateOf<Int?>(null) }
    var detailSheetOpen by rememberSaveable { mutableStateOf(initialPoiId != null) }

    // Contextual route recommendation state
    var activeSuggestionId by rememberSaveable { mutableStateOf<String?>(null) }
    var dismissedSuggestionsKey by rememberSaveable { mutableStateOf<String?>(null) }
    val suggestionsKey = remember(suggestions) { suggestions.joinToString("|") { it.id } }
    val activeSuggestion = remember(suggestions, activeSuggestionId) {
        suggestions.firstOrNull { it.id == activeSuggestionId } ?: suggestions.firstOrNull()
    }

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
        if (routeFromId == canonicalFrom && routeToId == canonicalTo && routeDistanceMeters != null) {
            routeComputing = false
            return
        }
        routeFromId = canonicalFrom
        routeToId = canonicalTo
        routeDistanceMeters = null
        routeEtaMinutes = null
        routeComputing = true
    }

    fun defaultOriginFor(targetZoneId: String): String {
        val canonical = MapVenueData.canonicalId(targetZoneId)
        return when {
            routeFromId != null && routeFromId != canonical -> routeFromId!!
            canonical == MapVenueData.ENTRANCE_1_ID -> MapVenueData.ENTRANCE_2_ID
            else -> MapVenueData.ENTRANCE_1_ID
        }
    }

    fun selectZone(zone: MapZone, openDetails: Boolean = true) {
        selectedZoneId = zone.id
        selectedTable = null
        detailSheetOpen = openDetails
        if (routeToId != null && routeToId != zone.id) {
            clearRoute()
        }
    }

    fun closeSelection() {
        selectedZoneId = null
        selectedTable = null
        detailSheetOpen = false
        clearRoute()
    }

    LaunchedEffect(initialPoiId) {
        val id = initialPoiId ?: return@LaunchedEffect
        val zone = MapVenueData.zoneById(id) ?: return@LaunchedEffect
        selectedZoneId = zone.id
        detailSheetOpen = true
    }

    LaunchedEffect(focus?.nonce) {
        val target = focus ?: return@LaunchedEffect
        val zone = MapVenueData.zoneById(target.zoneId) ?: return@LaunchedEffect
        selectedZoneId = zone.id
        selectedTable = target.tableNumber
        detailSheetOpen = true
        if (autoRoutePoiId == null && state.pendingAutoRoutePoiId == null) {
            clearRoute()
        }
    }

    LaunchedEffect(autoRoutePoiId) {
        val rawId = autoRoutePoiId ?: return@LaunchedEffect
        val resolvedId = MapVenueData.zoneById(rawId)?.id
            ?: MapVenueData.resolvePoiForVenue(rawId)
        val zone = MapVenueData.zoneById(resolvedId)
        if (zone != null) {
            selectedZoneId = zone.id
            suggestions.firstOrNull { it.poiId == zone.id }?.let { activeSuggestionId = it.id }
            startRoute(defaultOriginFor(zone.id), zone.id)
        }
        onAutoRouteConsumed()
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

    Column(Modifier.fillMaxSize().siriusBackground()) {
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
                    } else {
                        detailSheetOpen = false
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

                // Compact switcher pill when user is inspecting a zone sheet but has upcoming enrolled routes
                if (detailSheetOpen && activeSuggestion != null && dismissedSuggestionsKey != suggestionsKey && query.isBlank()) {
                    Row(
                        modifier = Modifier
                            .shadow(3.dp, RoundedCornerShape(20.dp))
                            .clip(RoundedCornerShape(20.dp))
                            .background(SiriusColors.TealTint.copy(alpha = 0.97f))
                            .border(1.dp, SiriusColors.Teal.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                            .clickable { detailSheetOpen = false }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = WireIcons.Map,
                            contentDescription = null,
                            tint = SiriusColors.TealDark,
                            modifier = Modifier.size(14.dp),
                        )
                        WireText(
                            text = if (suggestions.size > 1) {
                                "Вы записаны · ${routeCountLabel(suggestions.size)}"
                            } else {
                                "Вы записаны · ${activeSuggestion.poiTitle}"
                            },
                            size = 11.5.sp,
                            lineHeight = 14.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.TealDeep,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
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

            // POI Detail Bottom Sheet Card OR Floating Upcoming Route Recommendation Card
            if (selectedZone != null && detailSheetOpen) {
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
                        .padding(start = 12.dp, end = 12.dp, bottom = mapCardBottomPadding, top = 10.dp),
                )
            } else if (activeSuggestion != null && dismissedSuggestionsKey != suggestionsKey && query.isBlank()) {
                MapRouteSuggestionCard(
                    suggestions = suggestions,
                    active = activeSuggestion,
                    routeFromId = routeFromId,
                    routeToId = routeToId,
                    routeDistanceMeters = routeDistanceMeters,
                    routeEtaMinutes = routeEtaMinutes,
                    routeComputing = routeComputing,
                    onSelectSuggestion = { picked ->
                        activeSuggestionId = picked.id
                        selectedZoneId = picked.poiId
                        if (routeToId != null) {
                            startRoute(defaultOriginFor(picked.poiId), picked.poiId)
                        }
                    },
                    onPlotRoute = { target ->
                        selectedZoneId = target.poiId
                        startRoute(defaultOriginFor(target.poiId), target.poiId)
                    },
                    onRouteFromEntrance = { entranceId, target ->
                        selectedZoneId = target.poiId
                        startRoute(entranceId, target.poiId)
                    },
                    onOpenDetails = { target ->
                        selectedZoneId = target.poiId
                        detailSheetOpen = true
                    },
                    onDismiss = { dismissedSuggestionsKey = suggestionsKey },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 12.dp, end = 12.dp, bottom = mapCardBottomPadding, top = 10.dp),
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
                        routeComputing -> "Прокладываем маршрут…"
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

private fun routeCountLabel(count: Int): String {
    val word = when {
        count % 10 == 1 && count % 100 != 11 -> "маршрут"
        count % 10 in 2..4 && count % 100 !in 12..14 -> "маршрута"
        else -> "маршрутов"
    }
    return "$count $word"
}

private fun suggestionKindLabel(kind: String): String = when (kind) {
    "meeting" -> "Встреча"
    "booth" -> "Стенд"
    else -> "Сессия"
}

@Composable
private fun MapRouteSuggestionCard(
    suggestions: List<UpcomingRouteSuggestion>,
    active: UpcomingRouteSuggestion,
    routeFromId: String?,
    routeToId: String?,
    routeDistanceMeters: Int?,
    routeEtaMinutes: Int?,
    routeComputing: Boolean,
    onSelectSuggestion: (UpcomingRouteSuggestion) -> Unit,
    onPlotRoute: (UpcomingRouteSuggestion) -> Unit,
    onRouteFromEntrance: (entranceId: String, target: UpcomingRouteSuggestion) -> Unit,
    onOpenDetails: (UpcomingRouteSuggestion) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRoutedHere = routeToId == MapVenueData.canonicalId(active.poiId)
    val kindLabel = suggestionKindLabel(active.kind)
    val metaLine = listOf(
        kindLabel,
        active.timeLabel.takeIf { it.isNotBlank() },
        active.venueLabel.ifBlank { active.poiTitle }.takeIf { it.isNotBlank() },
    ).filterNotNull().joinToString(" • ")

    AppCard(
        modifier = modifier
            .fillMaxWidth()
            .shadow(8.dp, SiriusShape),
        padding = PaddingValues(0.dp),
        background = SiriusColors.Surface.copy(alpha = 0.98f),
        borderColor = SiriusColors.Teal.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(SiriusShape)
                        .background(SiriusColors.TealTint),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Map,
                        contentDescription = null,
                        tint = SiriusColors.TealDark,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                WireText(
                    text = "Вы записаны · Предлагаем маршрут",
                    size = 12.sp,
                    lineHeight = 15.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.TealDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(SiriusShape)
                        .background(SiriusColors.SoftBg)
                        .border(1.dp, SiriusColors.Line, SiriusShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText("×", size = 16.sp, lineHeight = 18.sp, color = SiriusColors.Muted, softWrap = false)
                }
            }

            Spacer(Modifier.height(7.dp))
            WireText(
                text = metaLine,
                size = 11.5.sp,
                lineHeight = 15.sp,
                weight = FontWeight.SemiBold,
                color = SiriusColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WireText(
                text = active.title,
                size = 14.5.sp,
                lineHeight = 18.5.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )

            if (isRoutedHere) {
                Spacer(Modifier.height(7.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val badgeText = when {
                        routeComputing -> "Строим маршрут по 2 этажу…"
                        routeDistanceMeters != null && routeEtaMinutes != null ->
                            "${routeDistanceMeters} м · ~${routeEtaMinutes} мин пешком"
                        else -> "Маршрут отмечен"
                    }
                    Tag(
                        text = badgeText,
                        background = SiriusColors.OkBg,
                        color = SiriusColors.OkInk,
                    )
                    Tag(
                        text = active.poiTitle,
                        background = SiriusColors.TealTint,
                        color = SiriusColors.TealDeep,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isRoutedHere) {
                    PillButton(
                        text = "Отметить маршрут",
                        onClick = { onPlotRoute(active) },
                        primary = true,
                        height = 42.dp,
                        horizontalPadding = 14.dp,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1.4f),
                    )
                } else {
                    val altEntranceId = if (routeFromId == MapVenueData.ENTRANCE_1_ID) {
                        MapVenueData.ENTRANCE_2_ID
                    } else {
                        MapVenueData.ENTRANCE_1_ID
                    }
                    val altLabel = if (altEntranceId == MapVenueData.ENTRANCE_2_ID) "От Входа № 2" else "От Входа № 1"
                    PillButton(
                        text = altLabel,
                        onClick = { onRouteFromEntrance(altEntranceId, active) },
                        primary = true,
                        height = 42.dp,
                        horizontalPadding = 12.dp,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1.25f),
                    )
                }
                PillButton(
                    text = "О месте",
                    onClick = { onOpenDetails(active) },
                    primary = false,
                    height = 42.dp,
                    horizontalPadding = 12.dp,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(0.85f),
                )
            }

            if (suggestions.size > 1) {
                Spacer(Modifier.height(9.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    suggestions.take(8).forEach { item ->
                        val selected = item.id == active.id
                        val shortTime = item.timeLabel.substringAfter(", ", item.timeLabel).substringBefore('–').trim()
                        val pillLabel = listOf(
                            suggestionKindLabel(item.kind),
                            shortTime.takeIf { it.isNotBlank() },
                            item.poiTitle.takeIf { it.isNotBlank() },
                        ).filterNotNull().joinToString(" · ")
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (selected) SiriusColors.TealDark else SiriusColors.SoftBg)
                                .border(
                                    width = 1.dp,
                                    color = if (selected) SiriusColors.TealDark else SiriusColors.LineStrong,
                                    shape = RoundedCornerShape(18.dp),
                                )
                                .clickable { onSelectSuggestion(item) }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        ) {
                            WireText(
                                text = pillLabel,
                                size = 11.sp,
                                lineHeight = 14.sp,
                                weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else SiriusColors.Ink,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
