package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.currentMoscowClock
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.MapZone
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.PollItem
import ru.siriusbiotech.app.data.SESSION_QA_MAX_LENGTH
import ru.siriusbiotech.app.data.SESSION_RATING_COMMENT_MAX_LENGTH
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.SessionQaItem
import ru.siriusbiotech.app.data.SessionRatingSummary
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.initialSummitDay
import ru.siriusbiotech.app.data.localizeTaxonomyTag
import ru.siriusbiotech.app.data.summitDayDates
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAnimatedChevron
import ru.siriusbiotech.app.design.MssAnimatedProgressBar
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssExpandableCardContent
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssSearchField
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTabItem
import ru.siriusbiotech.app.design.MssTabRow
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssUnauthorizedState
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.horizontalSwipe
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.design.mssSpringFromRight
import ru.siriusbiotech.app.rememberShareAction
import ru.siriusbiotech.app.weekdayShort

// ---------------------------------------------------------------------------
// Authentic MSS Schedule Tokens (`regular_schedule_*`, `session_*`, `colors.xml`)
// ---------------------------------------------------------------------------

private object MssScheduleSpec {
    val TimeColumnWidth: Dp = 64.dp
    val CardEndMargin: Dp = 10.dp
    val CardVerticalGap: Dp = 4.dp // 2dp top + 2dp bottom (Widget.Eventicious.Schedule.Card)
    val LiveBadgeRed: Color = Color(0xFFFF4D4F) // hardcoded in regular_schedule_report_view.xml
    val LiveBadgeShape: RoundedCornerShape = RoundedCornerShape(18.dp)

    // Exact MSS tag bullet palette derived from icon_tags_24.xml & colors.xml
    val TagColors: List<Color> = listOf(
        Color(0xFF356AFF), // lightish_blue
        Color(0xFFFA5251), // icon_tags red
        Color(0xFF0FC42E), // green
        Color(0xFF3BC9DB), // icon_tags cyan
        Color(0xFF511BDF), // purple
        Color(0xFFF5A623), // warm amber
        Color(0xFF94D82E), // icon_tags lime
        Color(0xFF0F94F3), // azure
    )

    fun tagColor(tag: String): Color {
        if (tag.isBlank()) return TagColors.first()
        val idx = abs(tag.trim().lowercase().hashCode()) % TagColors.size
        return TagColors[idx]
    }

    val transparentCardBg: Color
        get() = if (SiriusColors.isDark) {
            SiriusColors.SurfaceContainerHigh.copy(alpha = 0.72f)
        } else {
            // wg.e.d(ctx, Theme.Dark): #2a333d @ 10% alpha
            Color(0xFF2A333D).copy(alpha = 0.10f)
        }

    val unselectedChipBg: Color
        get() = if (SiriusColors.isDark) {
            SiriusColors.SurfaceContainerHigh
        } else {
            // TransformerChipBackgroundTheme (Theme.Dark): #2a333d @ 10% alpha
            Color(0xFF2A333D).copy(alpha = 0.10f)
        }

    val locationStripBg: Color
        get() = if (SiriusColors.isDark) {
            SiriusColors.SurfaceContainerHigh
        } else {
            // ?attr/colorSurfaceVariant
            Color(0xFFE9EBEF)
        }

    val stickyDayBannerBg: Color
        get() = if (SiriusColors.isDark) {
            SiriusColors.SurfaceContainerHigh.copy(alpha = 0.94f)
        } else {
            // wg.e.c(ctx, Theme.Dark) harmonized for light canvas legibility
            Color(0xFFE9EBEF).copy(alpha = 0.94f)
        }
}

private enum class SessionCardKind { Report, Event, Filler }

private enum class SessionDetailTab { Polls, Info, Questions }

private data class PersonalScheduleEntry(
    val key: String,
    val date: String,
    val start: String,
    val end: String,
    val title: String,
    val tags: List<String>,
    val speakers: List<String>,
    val room: String,
    val description: String,
    val isMeeting: Boolean,
    val meetingPeerName: String = "",
    val session: SessionItem? = null,
    val meetingId: String? = null,
    val poiId: String? = null,
)

private data class PersonalScheduleGroup(
    val key: String,
    val date: String,
    val options: List<PersonalScheduleEntry>,
)

// ---------------------------------------------------------------------------
// Schedule Screen (`pager_view.xml`, `regular_schedule_view.xml`,
// `favorite_schedule_view.xml`, `search_schedule_view.xml`)
// ---------------------------------------------------------------------------

private data class ScheduleTopicOption(
    val key: String,
    val rawTag: String,
    val label: String,
)

private const val SCHEDULE_TOPICS_DELIMITER = "\u001F"

private fun canonicalTopicKey(raw: String): String =
    localizeScheduleTag(raw, ru = true).trim().lowercase().replace('ё', 'е')

private fun decodeSelectedTopics(encoded: String?): List<String> {
    if (encoded.isNullOrBlank()) return emptyList()
    return encoded.split(SCHEDULE_TOPICS_DELIMITER)
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinctBy { canonicalTopicKey(it) }
}

private fun encodeSelectedTopics(topics: Collection<String>): String? {
    val clean = topics
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinctBy { canonicalTopicKey(it) }
    return if (clean.isEmpty()) null else clean.joinToString(SCHEDULE_TOPICS_DELIMITER)
}

@Composable
fun ScheduleScreen(
    state: AppState,
    favoritesOnly: Boolean = false,
) {
    val ru = state.lang != "en"
    var today by remember { mutableStateOf(currentMoscowDate()) }
    var nowClock by remember { mutableStateOf(currentMoscowClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            today = currentMoscowDate()
            nowClock = currentMoscowClock()
        }
    }
    val dates = remember(state.sessions) { summitDayDates(state.sessions) }
    val defaultDate = remember(dates, today) { initialSummitDay(dates, today) }
    val selectedDate = state.scheduleDate.takeIf { it.isNotBlank() && it in dates } ?: defaultDate

    LaunchedEffect(dates) {
        if (state.scheduleDate.isBlank() || (dates.isNotEmpty() && state.scheduleDate !in dates)) {
            state.scheduleDate = defaultDate
        }
    }

    val showingFavorites = favoritesOnly || state.scheduleTab == 0
    var searchMode by remember { mutableStateOf(state.scheduleProgramQuery.isNotBlank()) }
    var tagsModalOpen by remember { mutableStateOf(false) }

    PlatformBackHandler(enabled = searchMode) {
        state.scheduleProgramQuery = ""
        searchMode = false
    }

    // Multi-tag filter persisted in state.scheduleProgramCategory so navigating into SessionDetail & back never resets it
    val selectedRawTopics = remember(state.scheduleProgramCategory) {
        decodeSelectedTopics(state.scheduleProgramCategory)
    }
    val selectedTopicKeys = remember(selectedRawTopics) {
        selectedRawTopics.map { canonicalTopicKey(it) }.toSet()
    }

    // All halls (`location_item_view.xml` strip) and all canonical deduplicated topics (`tags_selection_view.xml`)
    val rooms = remember(state.sessions) {
        state.sessions
            .map { MapVenueData.zoneForRoom(it.room, it.kind, it.category) }
            .distinctBy { it.id }
            .sortedWith(compareBy<MapZone>({ it.number ?: 999 }, { it.name }))
            .map { it.name }
    }
    val allTopics = remember(state.sessions, ru) {
        state.sessions
            .flatMap { s -> s.tags.ifEmpty { listOfNotNull(s.category.takeIf { it.isNotBlank() }) } }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { raw ->
                ScheduleTopicOption(
                    key = canonicalTopicKey(raw),
                    rawTag = raw,
                    label = localizeScheduleTag(raw, ru),
                )
            }
            .filter { it.key.isNotBlank() && it.label.isNotBlank() }
            .distinctBy { it.key }
    }
    val peopleByName = remember(state.people) {
        state.people.associateBy { it.name.trim().lowercase() }
    }

    val regularListState = rememberLazyListState()
    val favoritesListState = rememberLazyListState()
    val searchListState = rememberLazyListState()

    // Scroll back to top on day or hall selection change (matches MSS e0.java)
    LaunchedEffect(selectedDate, state.scheduleProgramRoom, selectedTopicKeys) {
        if (regularListState.firstVisibleItemIndex > 0 || regularListState.firstVisibleItemScrollOffset > 0) {
            regularListState.scrollToItem(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        if (searchMode) {
            // Exact MSS `search_schedule_view.xml`: SearchInputView + RecyclerView inside Widget.Eventicious.ContentCard
            MssScheduleSearchBody(
                state = state,
                query = state.scheduleProgramQuery,
                onQueryChange = { state.scheduleProgramQuery = it },
                onBack = {
                    state.scheduleProgramQuery = ""
                    searchMode = false
                },
                peopleByName = peopleByName,
                listState = searchListState,
                today = today,
                nowClock = nowClock,
                ru = ru,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            )
        } else {
            // Exact MSS `pager_view.xml`: ONE 56dp Toolbar on SiriusColors.Background with embedded compact 42dp TabLayout
            val favoritesCount = remember(state.sessions, state.favorites, state.meetings, state.profile?.id, state.isGuest) {
                if (state.isGuest) 0 else countPersonalItems(state)
            }
            MssSchedulePagerToolbar(
                selectedTabIndex = if (showingFavorites) 1 else 0,
                favoritesCount = favoritesCount,
                ru = ru,
                onBack = { state.handleBack() },
                onSelectTab = { idx ->
                    state.scheduleTab = if (idx == 0) 1 else 0
                },
                onOpenSearch = { searchMode = true },
            )

            // Crossfade between Regular Schedule (`regular_schedule_view`) and Favorites (`favorite_schedule_view`)
            AnimatedContent(
                targetState = showingFavorites,
                transitionSpec = { mssFadeTransition() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "SchedulePagerTab",
            ) { inFavorites ->
                if (inFavorites) {
                    FavoritesScheduleTab(
                        state = state,
                        dates = dates,
                        peopleByName = peopleByName,
                        listState = favoritesListState,
                        today = today,
                        nowClock = nowClock,
                        ru = ru,
                    )
                } else {
                    RegularScheduleTab(
                        state = state,
                        dates = dates,
                        selectedDate = selectedDate,
                        rooms = rooms,
                        allTopics = allTopics,
                        selectedTopicKeys = selectedTopicKeys,
                        selectedRawTopics = selectedRawTopics,
                        peopleByName = peopleByName,
                        listState = regularListState,
                        today = today,
                        nowClock = nowClock,
                        ru = ru,
                        onSelectDate = { state.scheduleDate = it },
                        onOpenTagFilter = { tagsModalOpen = true },
                        onResetFilters = {
                            state.scheduleProgramRoom = null
                            state.scheduleProgramCategory = null
                        },
                    )
                }
            }
        }
    }

    // Exact MSS `tags_selection_view.xml` + `tag_selection_item_view.xml` modal sheet
    if (tagsModalOpen) {
        MssTagsSelectionModal(
            topics = allTopics,
            selectedTopicKeys = selectedTopicKeys,
            ru = ru,
            onApply = { pickedKeys ->
                val resolvedTags = pickedKeys.mapNotNull { key ->
                    allTopics.firstOrNull { it.key == key }?.rawTag
                        ?: selectedRawTopics.firstOrNull { canonicalTopicKey(it) == key }
                }
                state.scheduleProgramCategory = encodeSelectedTopics(resolvedTags)
                tagsModalOpen = false
            },
            onDismiss = { tagsModalOpen = false },
        )
    }
}

// ---------------------------------------------------------------------------
// Exact MSS `pager_view.xml` Single-Row Toolbar with Embedded Compact TabLayout
// (`height = 56dp`, `contentInsetStartWithNavigation = 16dp`, inline 42dp fixed tabs,
// `3dp` rounded indicator fitting tab text width, no duplicated white header)
// ---------------------------------------------------------------------------

@Composable
private fun MssSchedulePagerToolbar(
    selectedTabIndex: Int,
    favoritesCount: Int,
    ru: Boolean,
    onBack: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onOpenSearch: () -> Unit,
) {
    val density = LocalDensity.current
    var tab0Bounds by remember { mutableStateOf(0f to 0f) }
    var tab1Bounds by remember { mutableStateOf(0f to 0f) }

    val selectedBounds = if (selectedTabIndex == 0) tab0Bounds else tab1Bounds
    // `tabIndicatorFullWidth = false` + `pager_tab_indicator.xml` (2dp inset around label content)
    val contentHorizontalPadPx = with(density) { 10.dp.toPx() }
    val rawStartPx = (selectedBounds.first + contentHorizontalPadPx).coerceAtLeast(0f)
    val rawWidthPx = (selectedBounds.second - contentHorizontalPadPx * 2f).coerceAtLeast(0f)
    val indicatorStartTarget = with(density) { rawStartPx.toDp() }
    val indicatorWidthTarget = with(density) { rawWidthPx.toDp() }

    val indicatorX = remember { Animatable(0.dp, Dp.VectorConverter) }
    val indicatorW = remember { Animatable(0.dp, Dp.VectorConverter) }
    var indicatorInitialized by remember { mutableStateOf(false) }

    LaunchedEffect(indicatorStartTarget, indicatorWidthTarget) {
        if (indicatorWidthTarget <= 0.dp) return@LaunchedEffect
        if (!indicatorInitialized) {
            indicatorInitialized = true
            indicatorX.snapTo(indicatorStartTarget)
            indicatorW.snapTo(indicatorWidthTarget)
        } else {
            val spec = tween<Dp>(
                durationMillis = MssMotion.ShortAnimMs,
                easing = MssMotion.FastOutExtraSlowIn,
            )
            launch { indicatorX.animateTo(indicatorStartTarget, spec) }
            launch { indicatorW.animateTo(indicatorWidthTarget, spec) }
        }
    }

    // Exact `TransformerTabTextTheme.java`: selected = e.a(ctx, theme), unselected = 70% alpha
    val tab0Color by animateColorAsState(
        targetValue = if (selectedTabIndex == 0) SiriusColors.Ink else SiriusColors.Ink.copy(alpha = 0.70f),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "PagerTab0Color",
    )
    val tab1Color by animateColorAsState(
        targetValue = if (selectedTabIndex == 1) SiriusColors.Ink else SiriusColors.Ink.copy(alpha = 0.70f),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "PagerTab1Color",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppSpacing.actionBarSize)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Back button (`48dp` hit area, `contentInsetStartWithNavigation = 16dp`)
            Box(
                modifier = Modifier
                    .size(AppSpacing.touchTarget)
                    .clip(CircleShape)
                    .mssMenuViewPress()
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Back,
                    contentDescription = if (ru) "Назад" else "Back",
                    tint = SiriusColors.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(Modifier.width(4.dp))

            // Center: Inline compact `TabLayout` (`42dp` height, fixed mode, 3dp rounded indicator)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(AppSpacing.tabCompactHeight),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.fillMaxHeight()) {
                    Row(
                        modifier = Modifier.fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Tab 0: «Программа» / "Schedule"
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .onPlaced { coords ->
                                    tab0Bounds = coords.positionInParent().x to coords.size.width.toFloat()
                                }
                                .clip(RoundedCornerShape(8.dp))
                                .mssMenuViewPress()
                                .clickable { onSelectTab(0) }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WireText(
                                text = if (ru) "Программа" else "Schedule",
                                size = 16.sp,
                                lineHeight = 22.sp,
                                weight = FontWeight.Medium,
                                color = tab0Color,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                softWrap = false,
                            )
                        }

                        // Tab 1: «Избранное» / "Favorites" + subtle count badge if > 0
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .onPlaced { coords ->
                                    tab1Bounds = coords.positionInParent().x to coords.size.width.toFloat()
                                }
                                .clip(RoundedCornerShape(8.dp))
                                .mssMenuViewPress()
                                .clickable { onSelectTab(1) }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                WireText(
                                    text = if (ru) "Избранное" else "Favorites",
                                    size = 16.sp,
                                    lineHeight = 22.sp,
                                    weight = FontWeight.Medium,
                                    color = tab1Color,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    softWrap = false,
                                )
                                if (favoritesCount > 0) {
                                    Spacer(Modifier.width(5.dp))
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                            .clip(CircleShape)
                                            .background(
                                                SiriusColors.Ink.copy(
                                                    alpha = if (selectedTabIndex == 1) 0.12f else 0.08f,
                                                ),
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        WireText(
                                            text = if (favoritesCount > 99) "99+" else favoritesCount.toString(),
                                            size = 11.sp,
                                            lineHeight = 13.sp,
                                            weight = FontWeight.Medium,
                                            color = tab1Color,
                                            letterSpacing = 0.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Exact `pager_tab_indicator.xml`: 3dp height, 3dp corner radius, dynamicTabIndicatorColor="eventTheme"
                    if (indicatorW.value > 0.dp) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .offset(x = indicatorX.value)
                                .width(indicatorW.value)
                                .height(3.dp)
                                .clip(MssShapes.PagerTabIndicator)
                                .background(SiriusColors.Ink),
                        )
                    }
                }
            }

            Spacer(Modifier.width(4.dp))

            // Right: Search icon button (`48dp` hit area)
            MssTopBarActionButton(
                icon = WireIcons.Search,
                contentDescription = if (ru) "Поиск" else "Search",
                tint = SiriusColors.Ink,
                onClick = onOpenSearch,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Regular Schedule Tab (`regular_schedule_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun RegularScheduleTab(
    state: AppState,
    dates: List<String>,
    selectedDate: String,
    rooms: List<String>,
    allTopics: List<ScheduleTopicOption>,
    selectedTopicKeys: Set<String>,
    selectedRawTopics: List<String>,
    peopleByName: Map<String, Person>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    today: String,
    nowClock: String,
    ru: Boolean,
    onSelectDate: (String) -> Unit,
    onOpenTagFilter: () -> Unit,
    onResetFilters: () -> Unit,
) {
    val showHallStrip = rooms.size > 1
    val showDayBar = dates.size > 1
    val isLoading = state.refreshing && state.sessions.isEmpty()

    val filteredSessions = remember(
        state.sessions,
        selectedDate,
        state.scheduleProgramRoom,
        selectedTopicKeys,
    ) {
        val roomFilter = state.scheduleProgramRoom
        state.sessions
            .filter { it.date == selectedDate }
            .filter { roomFilter == null || MapVenueData.zoneForRoom(it.room, it.kind, it.category).name == roomFilter }
            .filter { session ->
                if (selectedTopicKeys.isEmpty()) true
                else {
                    val sessionTopics = buildList {
                        addAll(session.tags)
                        if (session.category.isNotBlank()) add(session.category)
                    }
                    sessionTopics.any { canonicalTopicKey(it) in selectedTopicKeys }
                }
            }
            .sortedWith(compareBy<SessionItem> { clockMinutes(it.startTime) ?: Int.MAX_VALUE }.thenBy { it.title })
    }

    val hasActiveFilter = state.scheduleProgramRoom != null || selectedTopicKeys.isNotEmpty()
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }

    // Exact MSS `regular_schedule_view.xml` + `b.v(view)`: 300ms slide-up + fade-in reveal once loaded.
    // P2-34: Set `hasRevealedList = true` only AFTER `animateTo(1f)` finishes so a cancelled reveal never freezes at alpha < 1f.
    val listRevealProgress = remember { Animatable(0f) }
    var hasRevealedList by remember { mutableStateOf(false) }
    LaunchedEffect(isLoading, filteredSessions.isNotEmpty()) {
        if (!isLoading && filteredSessions.isNotEmpty()) {
            if (!hasRevealedList) {
                listRevealProgress.snapTo(0f)
                listRevealProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = MssMotion.CrossfadeMs,
                        easing = MssMotion.Decelerate,
                    ),
                )
                hasRevealedList = true
            } else if (listRevealProgress.value < 1f) {
                listRevealProgress.snapTo(1f)
            }
        }
    }
    val chromeAlpha by animateFloatAsState(
        targetValue = if (isLoading) 0f else 1f,
        animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
        label = "ScheduleChromeAlpha",
    )

    Column(modifier = Modifier.fillMaxSize()) {
        // Main area above bottom day bar
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. Horizontal Hall / Location Chip Strip (`location_item_view.xml`)
                if (showHallStrip) {
                    MssLocationsChipStrip(
                        rooms = rooms,
                        selectedRoom = state.scheduleProgramRoom,
                        ru = ru,
                        onSelectRoom = { state.scheduleProgramRoom = it },
                        modifier = Modifier.graphicsLayer { alpha = chromeAlpha },
                    )
                    Spacer(Modifier.height(10.dp))
                }

                // 2. Sessions list + top scroll shadow (`regular_schedule_view.xml`)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalSwipe(
                            threshold = 60.dp,
                            onSwipeLeft = {
                                val index = dates.indexOf(selectedDate)
                                if (index >= 0 && index < dates.lastIndex) onSelectDate(dates[index + 1])
                            },
                            onSwipeRight = {
                                val index = dates.indexOf(selectedDate)
                                if (index > 0) onSelectDate(dates[index - 1])
                            },
                        ),
                ) {
                    SwipeRefreshBox(
                        refreshing = state.refreshing,
                        onRefresh = { state.refreshAll() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        when {
                            isLoading -> {
                                // Exact `regular_schedule_view.xml`: centered indeterminate CircularProgressIndicator (`progressView`)
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        color = SiriusColors.Ink,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(40.dp),
                                    )
                                }
                            }
                            filteredSessions.isEmpty() -> {
                                MssSchedulePlaceholder(
                                    icon = WireIcons.EmptySchedule,
                                    title = if (hasActiveFilter) {
                                        if (ru) "Ничего не найдено" else "Nothing found"
                                    } else {
                                        if (ru) "Нет мероприятий" else "No events"
                                    },
                                    message = if (hasActiveFilter) {
                                        if (ru) "По выбранным фильтрам сессий нет" else "No matching sessions"
                                    } else {
                                        if (ru) "В расписании нет ни одного мероприятия" else "There are no events on the schedule"
                                    },
                                    actionText = if (hasActiveFilter) {
                                        if (ru) "Сбросить" else "Reset"
                                    } else {
                                        null
                                    },
                                    onAction = if (hasActiveFilter) onResetFilters else null,
                                )
                            }
                            else -> {
                                val favoriteIds = state.favoriteSessionIds
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val p = listRevealProgress.value
                                            alpha = p
                                            translationY = (1f - p) * (size.height * 0.16f).coerceAtMost(140.dp.toPx())
                                        },
                                    contentPadding = PaddingValues(
                                        top = if (showHallStrip) 0.dp else 8.dp,
                                        bottom = 92.dp, // exact regular_schedule_view.xml paddingBottom="92dp"
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(MssScheduleSpec.CardVerticalGap),
                                ) {
                                    itemsIndexed(
                                        items = filteredSessions,
                                        key = { _, session -> session.id },
                                    ) { index, session ->
                                        val prev = filteredSessions.getOrNull(index - 1)
                                        val showTimeHeader = prev == null ||
                                            prev.startTime != session.startTime ||
                                            prev.endTime != session.endTime
                                        val isEnrolled = session.scheduled || session.id in favoriteIds
                                        val isLive = isSessionLiveNow(session, today, nowClock)

                                        MssRegularSessionRow(
                                            session = session,
                                            showTimeHeader = showTimeHeader,
                                            isFavorite = isEnrolled,
                                            isLive = isLive,
                                            showLocation = state.scheduleProgramRoom == null && session.room.isNotBlank(),
                                            peopleByName = peopleByName,
                                            ru = ru,
                                            onClick = { state.openSession(session.id) },
                                            onToggleFavorite = { toggleSessionEnrollment(state, session) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Exact MSS `sessionsShadowView` (`Widget.Eventicious.Schedule.Shadow`, 17dp)
                    MssScrollElevationShadow(
                        scrolled = scrolled,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }

            // 3. Floating Tag Filter Button (`schedule_filter_view.xml`)
            val hasTopics = remember(state.sessions) {
                state.sessions.any { it.tags.isNotEmpty() || it.category.isNotBlank() }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = hasTopics && !isLoading,
                enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) +
                    scaleIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard), initialScale = 0.8f),
                exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) +
                    scaleOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard), targetScale = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (!showDayBar) Modifier.navigationBarsPadding() else Modifier)
                    .padding(16.dp),
            ) {
                MssScheduleFilterFab(
                    allTopics = allTopics,
                    selectedTopicKeys = selectedTopicKeys,
                    selectedRawTopics = selectedRawTopics,
                    ru = ru,
                    onClick = onOpenTagFilter,
                )
            }
        }

        // 4. Bottom Day Strip (`regular_schedule_view.xml` + `schedule_day_item_view.xml`)
        AnimatedVisibility(
            visible = showDayBar && !isLoading,
            enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
            exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
        ) {
            MssBottomDayStrip(
                dates = dates,
                selectedDate = selectedDate,
                ru = ru,
                onSelectDate = onSelectDate,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Favorites Schedule Tab (`favorite_schedule_view.xml`)
// ---------------------------------------------------------------------------

private enum class FavoritesContentStage { Guest, Loading, Empty, Content }

@Composable
private fun FavoritesScheduleTab(
    state: AppState,
    dates: List<String>,
    peopleByName: Map<String, Person>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    today: String,
    nowClock: String,
    ru: Boolean,
) {
    val me = state.profile?.id.orEmpty()
    val isLoading = state.refreshing && state.sessions.isEmpty()
    var conflictGroup by remember { mutableStateOf<PersonalScheduleGroup?>(null) }

    val groupedByDate = remember(state.sessions, state.favorites, state.meetings, state.people, dates, me) {
        val allDates = (dates + state.meetings.map { it.startsAt.take(10) })
            .filter { it.length == 10 }
            .distinct()
            .sorted()
        allDates.mapNotNull { day ->
            val groups = buildPersonalScheduleGroups(state, day, me)
            if (groups.isEmpty()) null else day to groups
        }
    }

    val stage = when {
        state.isGuest -> FavoritesContentStage.Guest
        isLoading -> FavoritesContentStage.Loading
        groupedByDate.isEmpty() -> FavoritesContentStage.Empty
        else -> FavoritesContentStage.Content
    }
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }

    Box(modifier = Modifier.fillMaxSize()) {
        SwipeRefreshBox(
            refreshing = state.refreshing,
            onRefresh = { state.refreshAll() },
            modifier = Modifier.fillMaxSize(),
        ) {
            // Exact `favorite_schedule_view.xml`: 300ms crossfade (`b.t` / `b.j`) between progress, empty, list
            AnimatedContent(
                targetState = stage,
                transitionSpec = { mssFadeTransition() },
                modifier = Modifier.fillMaxSize(),
                label = "FavoritesStageCrossfade",
            ) { currentStage ->
                when (currentStage) {
                    FavoritesContentStage.Guest -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .navigationBarsPadding(),
                            contentAlignment = Alignment.Center,
                        ) {
                            MssUnauthorizedState(
                                onLogin = { state.openGuestLogin() },
                                message = if (ru) "Войдите, чтобы сохранять доклады и встречи" else "Sign in to save sessions and meetings",
                                loginText = if (ru) "Войти" else "Sign in",
                            )
                        }
                    }
                    FavoritesContentStage.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = SiriusColors.Ink,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }
                    FavoritesContentStage.Empty -> {
                        MssSchedulePlaceholder(
                            icon = WireIcons.EmptyFavourites,
                            title = if (ru) "В избранном пока ничего нет" else "Nothing here yet",
                            message = if (ru) {
                                "Отмечайте события звёздочкой, чтобы составить своё расписание"
                            } else {
                                "Star events to create your own schedule"
                            },
                            actionText = if (ru) "Открыть программу" else "Browse schedule",
                            onAction = { state.scheduleTab = 1 },
                        )
                    }
                    FavoritesContentStage.Content -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .navigationBarsPadding(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(MssScheduleSpec.CardVerticalGap),
                        ) {
                            groupedByDate.forEach { (date, groups) ->
                                item(key = "fav-header-$date") {
                                    MssFavoritesStickyDayBanner(date = date, ru = ru)
                                }
                                itemsIndexed(
                                    items = groups,
                                    key = { _, group -> group.key },
                                ) { idx, group ->
                                    val selectedKey = state.scheduleChoices[group.key]
                                    val entry = group.options.firstOrNull { it.key == selectedKey } ?: group.options.first()
                                    val prevGroup = groups.getOrNull(idx - 1)
                                    val prevEntry = prevGroup?.let { pg ->
                                        val pk = state.scheduleChoices[pg.key]
                                        pg.options.firstOrNull { it.key == pk } ?: pg.options.first()
                                    }
                                    val showTimeHeader = prevEntry == null ||
                                        prevEntry.start != entry.start ||
                                        prevEntry.end != entry.end

                                    if (entry.isMeeting) {
                                        MssFavoriteMeetingRow(
                                            entry = entry,
                                            showTimeHeader = showTimeHeader,
                                            conflictCount = if (group.options.size > 1) group.options.size else 0,
                                            ru = ru,
                                            onClick = { entry.meetingId?.let(state::openMeeting) },
                                            onOpenConflictPicker = if (group.options.size > 1) ({ conflictGroup = group }) else null,
                                            onPlotRoute = entry.poiId?.let { targetPoiId ->
                                                {
                                                    val tableNum = Regex("""стол\s*(\d+)""", RegexOption.IGNORE_CASE)
                                                        .find(entry.room)
                                                        ?.groupValues
                                                        ?.getOrNull(1)
                                                        ?.toIntOrNull()
                                                    state.openMapWithRouteTo(
                                                        poiId = targetPoiId,
                                                        title = entry.title,
                                                        subtitle = listOf(
                                                            formatDayMonth(entry.date),
                                                            "${entry.start}–${entry.end}",
                                                            entry.room,
                                                        ).filter { it.isNotBlank() }.joinToString(" · "),
                                                        tableNumber = tableNum,
                                                    )
                                                }
                                            },
                                        )
                                    } else {
                                        val session = entry.session
                                        if (session != null) {
                                            val isLive = isSessionLiveNow(session, today, nowClock)
                                            MssRegularSessionRow(
                                                session = session,
                                                showTimeHeader = showTimeHeader,
                                                isFavorite = true,
                                                isLive = isLive,
                                                showLocation = session.room.isNotBlank(),
                                                peopleByName = peopleByName,
                                                ru = ru,
                                                conflictCount = if (group.options.size > 1) group.options.size else 0,
                                                onClick = { state.openSession(session.id) },
                                                onToggleFavorite = { toggleSessionEnrollment(state, session) },
                                                onOpenConflictPicker = if (group.options.size > 1) ({ conflictGroup = group }) else null,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        MssScrollElevationShadow(
            scrolled = stage == FavoritesContentStage.Content && scrolled,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }

    // Conflict resolution bottom sheet (`MssBottomSheet`)
    conflictGroup?.let { group ->
        val selectedKey = state.scheduleChoices[group.key] ?: group.options.first().key
        MssBottomSheet(
            visible = true,
            onDismiss = { conflictGroup = null },
            title = if (ru) "События на ${group.options.first().start}" else "Events at ${group.options.first().start}",
            showCloseButton = true,
        ) {
            group.options.forEachIndexed { idx, option ->
                val selected = option.key == selectedKey
                MssBottomSheetItem(
                    text = option.title,
                    subtitle = listOf(
                        if (option.isMeeting) {
                            if (ru) "Встреча 1:1" else "1:1 Meeting"
                        } else {
                            option.tags.firstOrNull()?.let { localizeScheduleTag(it, ru) }
                        },
                        option.room.takeIf { it.isNotBlank() },
                    ).filterNotNull().joinToString(" · "),
                    icon = if (option.isMeeting) WireIcons.Meeting else WireIcons.Calendar,
                    iconTint = if (selected) SiriusColors.Accent else SiriusColors.Muted,
                    selected = selected,
                    onClick = {
                        state.scheduleChoices[group.key] = option.key
                        conflictGroup = null
                        state.showEventSelected(option.isMeeting)
                    },
                )
                if (idx < group.options.lastIndex) {
                    MssDivider(startIndent = 56.dp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Search Schedule View (`search_schedule_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssScheduleSearchBody(
    state: AppState,
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    peopleByName: Map<String, Person>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    today: String,
    nowClock: String,
    ru: Boolean,
    modifier: Modifier = Modifier,
) {
    val trimmed = query.trim()
    val results = remember(state.sessions, trimmed, ru) {
        if (trimmed.isEmpty()) {
            emptyList()
        } else {
            state.sessions
                .filter { session ->
                    listOf(
                        session.title,
                        session.room,
                        session.speakerLine,
                        session.category,
                        localizeScheduleTag(session.category, ru),
                        session.tags.joinToString(" "),
                        session.tags.joinToString(" ") { localizeScheduleTag(it, ru) },
                        session.description,
                    ).any { it.contains(trimmed, ignoreCase = true) }
                }
                .sortedWith(compareBy<SessionItem> { it.date }.thenBy { clockMinutes(it.startTime) ?: Int.MAX_VALUE })
        }
    }

    val groupedResults = remember(results) { results.groupBy { it.date } }

    // Exact `search_schedule_view.xml`: SearchInputView + results inside Widget.Eventicious.ContentCard (marginTop=10dp)
    Column(
        modifier = modifier
            .padding(
                start = AppSpacing.contentCardMarginH,
                end = AppSpacing.contentCardMarginH,
                top = 10.dp,
            )
            .then(
                if (!SiriusColors.isDark) {
                    Modifier.shadow(MssElevation.ContentCard, MssShapes.ContentCardTop)
                } else {
                    Modifier
                },
            )
            .clip(MssShapes.ContentCardTop)
            .background(SiriusColors.Surface),
    ) {
        MssSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = if (ru) "Поиск по программе" else "Search schedule",
            onBack = onBack,
            showDivider = true,
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                trimmed.isEmpty() -> {
                    MssSearchEmptyPlaceholder(
                        message = if (ru) {
                            "Ищите по названию выступления, теме, месту проведения или деталям выступающего"
                        } else {
                            "Search by title, theme, location or speaker's details"
                        },
                    )
                }
                results.isEmpty() -> {
                    MssSearchEmptyPlaceholder(
                        message = if (ru) {
                            "Ничего не найдено.\nПопробуйте другой поисковый запрос"
                        } else {
                            "Nothing found.\nTry another search request"
                        },
                    )
                }
                else -> {
                    val favoriteIds = state.favoriteSessionIds
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        groupedResults.forEach { (date, daySessions) ->
                            item(key = "search-date-$date") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MssScheduleSpec.locationStripBg)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    WireText(
                                        text = formatDayHeaderLabel(date, ru),
                                        size = 13.sp,
                                        lineHeight = 18.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Ink,
                                        letterSpacing = 0.sp,
                                    )
                                }
                            }
                            itemsIndexed(
                                items = daySessions,
                                key = { _, s -> "search-${s.id}" },
                            ) { _, session ->
                                val isEnrolled = session.scheduled || session.id in favoriteIds
                                val isLive = isSessionLiveNow(session, today, nowClock)
                                Box(modifier = Modifier.padding(horizontal = 8.dp)) {
                                    MssModalSearchSessionCard(
                                        session = session,
                                        isFavorite = isEnrolled,
                                        isLive = isLive,
                                        peopleByName = peopleByName,
                                        ru = ru,
                                        onClick = { state.openSession(session.id) },
                                        onToggleFavorite = { toggleSessionEnrollment(state, session) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MssSearchEmptyPlaceholder(message: String) {
    // Exact `search_schedule_view.xml` `emptyView`: icon_search_96 tinted ?attr/colorOutline, 14sp/20sp, px=50dp
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 50.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = WireIcons.EmptySearch,
                contentDescription = null,
                tint = SiriusColors.Outline,
                modifier = Modifier.size(96.dp),
            )
            Spacer(Modifier.height(10.dp))
            WireText(
                text = message,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Horizontal Hall Chip Strip (`location_item_view.xml`, `spring_from_right`)
// ---------------------------------------------------------------------------

@Composable
private fun MssLocationsChipStrip(
    rooms: List<String>,
    selectedRoom: String?,
    ru: Boolean,
    onSelectRoom: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val allChips = remember(rooms, ru) {
        listOf<String?>(null) + rooms
    }
    var playedIntro by remember { mutableStateOf(false) }
    val animateIntro = !playedIntro
    LaunchedEffect(Unit) { playedIntro = true }

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        contentPadding = PaddingValues(
            start = MssScheduleSpec.TimeColumnWidth - 2.dp, // aligns flush with cards (endless/sessions/k.java)
            end = MssScheduleSpec.CardEndMargin,
        ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(
            items = allChips,
            key = { _, room -> room ?: "__all__" },
        ) { index, room ->
            val selected = selectedRoom == room
            val label = room ?: if (ru) "Все" else "All"
            val bgColor by animateColorAsState(
                targetValue = if (selected) SiriusColors.Accent else MssScheduleSpec.unselectedChipBg,
                animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                label = "HallChipBg",
            )
            val textColor by animateColorAsState(
                targetValue = if (selected) Color.White else SiriusColors.Ink,
                animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                label = "HallChipText",
            )

            Box(
                modifier = Modifier
                    .mssSpringFromRight(index = index, enabled = animateIntro && index < 6)
                    .widthIn(max = 220.dp)
                    .clip(MssShapes.FilterChip) // exact cornerRadius="20dp"
                    .background(bgColor)
                    .mssMenuViewPress()
                    .clickable { onSelectRoom(room) }
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                WireText(
                    text = label,
                    size = 15.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Normal,
                    color = textColor,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Animated Bottom Day Strip (`regular_schedule_view.xml`, `schedule_day_item_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssBottomDayStrip(
    dates: List<String>,
    selectedDate: String,
    ru: Boolean,
    onSelectDate: (String) -> Unit,
) {
    val useShortWeekday = dates.size > 3
    val dayListState = rememberLazyListState()

    LaunchedEffect(selectedDate, dates) {
        val idx = dates.indexOf(selectedDate)
        if (idx >= 0 && dates.size > 5) {
            dayListState.animateScrollToItem(idx)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(6.dp)
            .background(SiriusColors.Surface)
            .navigationBarsPadding()
            .padding(bottom = 10.dp),
    ) {
        MssDivider()
        if (dates.size <= 5) {
            // Exact DaysLayoutManager (`regular/sessions/z.java`): <= 5 items fill 100% equally
            Row(modifier = Modifier.fillMaxWidth()) {
                dates.forEach { date ->
                    MssScheduleDayItem(
                        date = date,
                        selected = date == selectedDate,
                        useShortWeekday = useShortWeekday,
                        ru = ru,
                        onClick = { onSelectDate(date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            // Exact DaysLayoutManager: > 5 items => itemWidth = parentWidth / 4.5f
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val cellWidth = maxWidth / 4.5f
                LazyRow(
                    state = dayListState,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(dates, key = { _, d -> d }) { _, date ->
                        MssScheduleDayItem(
                            date = date,
                            selected = date == selectedDate,
                            useShortWeekday = true,
                            ru = ru,
                            onClick = { onSelectDate(date) },
                            modifier = Modifier.width(cellWidth),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MssScheduleDayItem(
    date: String,
    selected: Boolean,
    useShortWeekday: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dayNumber = remember(date) {
        date.take(10).split("-").getOrNull(2)?.trimStart('0')?.ifEmpty { "0" } ?: date
    }
    val dayLabel = remember(date, useShortWeekday, ru) {
        formatDaySubLabel(date, useShortWeekday, ru)
    }

    // Exact `schedule_day_item_view.xml`: clean tint swap without artificial bouncy scaling
    val digitBg by animateColorAsState(
        targetValue = if (selected) SiriusColors.Accent else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "DayDigitBg",
    )
    val digitInk by animateColorAsState(
        targetValue = if (selected) Color.White else SiriusColors.Ink,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "DayDigitInk",
    )
    val nameInk by animateColorAsState(
        targetValue = if (selected) SiriusColors.Accent else SiriusColors.Muted,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "DayNameInk",
    )

    Column(
        modifier = modifier
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(6.dp))
        // Exact `dayDigitView`: 14sp Bold, min 24dp x 24dp, cornerRadius 12dp, paddingHorizontal 4dp
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(digitBg)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = dayNumber,
                size = 14.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Bold,
                color = digitInk,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.height(2.dp))
        // Exact `dayNameView`: 12sp regular, uppercase, marginTop 2dp, marginBottom 4dp
        WireText(
            text = dayLabel,
            size = 12.sp,
            lineHeight = 15.sp,
            weight = FontWeight.Normal,
            color = nameInk,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Floating Tag Filter FAB (`schedule_filter_view.xml`, `ScheduleFilterView.java`)
// ---------------------------------------------------------------------------

@Composable
private fun MssScheduleFilterFab(
    allTopics: List<ScheduleTopicOption>,
    selectedTopicKeys: Set<String>,
    selectedRawTopics: List<String>,
    ru: Boolean,
    onClick: () -> Unit,
) {
    val label = when (selectedTopicKeys.size) {
        0 -> ""
        1 -> {
            val onlyKey = selectedTopicKeys.first()
            allTopics.firstOrNull { it.key == onlyKey }?.label
                ?: selectedRawTopics.firstOrNull()?.let { localizeScheduleTag(it, ru) }
                ?: ""
        }
        else -> if (ru) "Темы (${selectedTopicKeys.size})" else "Topics (${selectedTopicKeys.size})"
    }
    val extended = label.isNotEmpty()
    val fabShape = RoundedCornerShape(16.dp)

    Row(
        modifier = Modifier
            .height(56.dp)
            .defaultMinSize(minWidth = 56.dp)
            .shadow(6.dp, fabShape)
            .clip(fabShape)
            .background(SiriusColors.Surface)
            .border(1.dp, SiriusColors.OutlineVariant, fabShape)
            .animateContentSize(
                animationSpec = tween(
                    durationMillis = MssMotion.ShortAnimMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
            )
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = if (extended) 16.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (extended) {
            WireText(
                text = label,
                size = 14.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        Icon(
            imageVector = WireIcons.Tags, // exact 4 multicolor dots icon_tags_24 (iconTint="@null")
            contentDescription = if (ru) "Фильтр по темам" else "Filter topics",
            tint = Color.Unspecified,
            modifier = Modifier.size(24.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Tag Selection Modal (`tags_selection_view.xml`, `tag_selection_item_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssTagsSelectionModal(
    topics: List<ScheduleTopicOption>,
    selectedTopicKeys: Set<String>,
    ru: Boolean,
    onApply: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(selectedTopicKeys) { mutableStateOf(selectedTopicKeys) }

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        useDialog = true,
    ) {
        // Top header bar matching `tags_selection_view.xml` (`actionView` = "Все темы")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WireText(
                text = if (ru) "Выберите темы" else "Pick some topics",
                size = 18.sp,
                lineHeight = 24.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .mssMenuViewPress()
                    .clickable {
                        draft = emptySet()
                        onApply(emptySet())
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                WireText(
                    text = if (ru) "Все темы" else "All topics",
                    size = 14.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Accent,
                    letterSpacing = 0.sp,
                    softWrap = false,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        MssDivider()

        if (topics.isEmpty()) {
            MssEmptyState(
                message = if (ru) {
                    "Данные скоро будут опубликованы. Следите за обновлениями!"
                } else {
                    "We're still working on this section, please check back later!"
                },
                icon = null,
            )
        } else {
            // Exact `tag_selection_item_view.xml` rows
            topics.forEachIndexed { index, topic ->
                val checked = topic.key in draft
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .mssMenuViewPress()
                        .clickable {
                            draft = if (checked) draft - topic.key else draft + topic.key
                        }
                        .padding(start = 14.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(MssScheduleSpec.tagColor(topic.key)),
                    )
                    Spacer(Modifier.width(16.dp))
                    WireText(
                        text = topic.label,
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier.size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = checked,
                            enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.7f),
                            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f),
                        ) {
                            Icon(
                                imageVector = WireIcons.Check,
                                contentDescription = null,
                                tint = SiriusColors.Accent,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                if (index < topics.lastIndex) {
                    MssDivider(startIndent = 42.dp)
                }
            }
        }

        MssDivider()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            val btnLabel = when {
                draft.isEmpty() -> if (ru) "Применить выбор" else "Apply"
                else -> if (ru) "Применить выбор (${draft.size})" else "Apply (${draft.size})"
            }
            SiriusButton(
                text = btnLabel,
                onClick = { onApply(draft) },
                enabled = draft.isNotEmpty() || selectedTopicKeys.isNotEmpty(),
                kind = SiriusButtonKind.Primary,
                height = 48.dp,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Exact MSS Favorite Buttons (`SessionFavoriteButton` 16dp on cards,
// `FavoriteMenuView` 24dp in SessionDetail Toolbar — no artificial bounce)
// ---------------------------------------------------------------------------

@Composable
private fun MssCardFavoriteButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    ru: Boolean,
    isTransparentCard: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // Exact `favorite_button_tint.xml` & `SessionFavoriteButtonThemeTransformer`
    val uncheckedTint = when {
        isTransparentCard && SiriusColors.isDark -> Color.White.copy(alpha = 0.40f)
        isTransparentCard -> Color(0xFF8F9DAD).copy(alpha = 0.50f)
        SiriusColors.isDark -> SiriusColors.Muted.copy(alpha = 0.45f)
        else -> Color(0xFF8F9DAD).copy(alpha = 0.40f)
    }
    val tint by animateColorAsState(
        targetValue = if (isFavorite) SiriusColors.SunflowerYellow else uncheckedTint,
        animationSpec = tween(durationMillis = 120, easing = MssMotion.Standard),
        label = "MssCardFavoriteTint",
    )

    // Exact `SessionFavoriteButton`: 16dp star positioned at top=8dp, end=8dp inside a 40dp touch target
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
            ),
        contentAlignment = Alignment.TopEnd,
    ) {
        Icon(
            imageVector = WireIcons.StarFilled,
            contentDescription = if (ru) {
                if (isFavorite) "Убрать из избранного" else "В избранное"
            } else {
                if (isFavorite) "Remove from favorites" else "Add to favorites"
            },
            tint = tint,
            modifier = Modifier
                .padding(top = 8.dp, end = 8.dp)
                .size(16.dp),
        )
    }
}

@Composable
private fun MssToolbarFavoriteButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    ru: Boolean,
    modifier: Modifier = Modifier,
) {
    // Exact `FavoriteMenuView.setTint`: #FFD900 checked; white@40% on dark / toolbarTint@20% on light
    val uncheckedTint = if (SiriusColors.isDark) {
        Color.White.copy(alpha = 0.40f)
    } else {
        SiriusColors.Ink.copy(alpha = 0.20f)
    }
    val tint by animateColorAsState(
        targetValue = if (isFavorite) SiriusColors.SunflowerYellow else uncheckedTint,
        animationSpec = tween(durationMillis = 120, easing = MssMotion.Standard),
        label = "MssToolbarFavoriteTint",
    )

    Box(
        modifier = modifier
            .size(AppSpacing.touchTarget)
            .clip(CircleShape)
            .mssMenuViewPress()
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = WireIcons.StarFilled,
            contentDescription = if (ru) {
                if (isFavorite) "Убрать из избранного" else "В избранное"
            } else {
                if (isFavorite) "Remove from favorites" else "Add to favorites"
            },
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Session Row Anatomy (`regular_schedule_report_view.xml`,
// `regular_schedule_event_view.xml`, `regular_schedule_filler_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssRegularSessionRow(
    session: SessionItem,
    showTimeHeader: Boolean,
    isFavorite: Boolean,
    isLive: Boolean,
    showLocation: Boolean,
    peopleByName: Map<String, Person>,
    ru: Boolean,
    conflictCount: Int = 0,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenConflictPicker: (() -> Unit)? = null,
) {
    val cardKind = classifySessionCardKind(session)

    if (cardKind == SessionCardKind.Filler) {
        // Exact `regular_schedule_filler_view.xml`: full-bleed transparent strip, cornerRadius=0dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MssScheduleSpec.transparentCardBg)
                .mssMenuViewPress()
                .clickable(onClick = onClick)
                .padding(end = 18.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(MssScheduleSpec.TimeColumnWidth)
                    .padding(top = 14.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Icon(
                    imageVector = WireIcons.ClockAlarm,
                    contentDescription = null,
                    tint = SiriusColors.Ink,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = "${session.title}\u200A",
                fontFamily = AppFontFamily,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontStyle = FontStyle.Italic,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.sp,
                color = SiriusColors.Ink,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
            )
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = MssScheduleSpec.CardEndMargin),
        verticalAlignment = Alignment.Top,
    ) {
        // Left Time Column (`pc.java`, 64dp gutter: Line 1 start 100%, Line 2 end 50% alpha)
        MssTimeColumnGutter(
            startTime = session.startTime,
            endTime = session.endTime,
            visible = showTimeHeader,
        )

        if (cardKind == SessionCardKind.Event) {
            // Exact `regular_schedule_event_view.xml`: Card.Transparent, cornerRadius=4dp
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(MssShapes.ScheduleCard)
                    .background(MssScheduleSpec.transparentCardBg)
                    .mssMenuViewPress()
                    .clickable(onClick = onClick),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 28.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = WireIcons.ClockAlarm,
                        contentDescription = null,
                        tint = SiriusColors.Ink,
                        modifier = Modifier
                            .padding(top = 14.dp)
                            .size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    WireText(
                        text = session.title,
                        size = 15.sp,
                        lineHeight = 18.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 12.dp),
                    )
                }
                MssCardFavoriteButton(
                    isFavorite = isFavorite,
                    onToggle = onToggleFavorite,
                    ru = ru,
                    isTransparentCard = true,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        } else {
            // Exact `regular_schedule_report_view.xml`: Card.Solid (#FFFFFF, cornerRadius=4dp, elev=1dp)
            MssRegularReportCard(
                session = session,
                isFavorite = isFavorite,
                isLive = isLive,
                showLocation = showLocation,
                peopleByName = peopleByName,
                ru = ru,
                conflictCount = conflictCount,
                containerColor = SiriusColors.Surface,
                elevation = MssElevation.ContentCard,
                onClick = onClick,
                onToggleFavorite = onToggleFavorite,
                onOpenConflictPicker = onOpenConflictPicker,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MssRegularReportCard(
    session: SessionItem,
    isFavorite: Boolean,
    isLive: Boolean,
    showLocation: Boolean,
    peopleByName: Map<String, Person>,
    ru: Boolean,
    conflictCount: Int,
    containerColor: Color,
    elevation: Dp,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenConflictPicker: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tags = remember(session.tags, session.category) {
        session.tags.ifEmpty { listOfNotNull(session.category.takeIf { it.isNotBlank() }) }
            .distinctBy { canonicalTopicKey(it) }
    }
    val conflictAction = if (conflictCount > 1) onOpenConflictPicker else null
    val hasConflictPill = conflictAction != null
    val cardShape = MssShapes.ScheduleCard // exact cornerRadius="4dp"

    Column(
        modifier = modifier
            .then(if (elevation > 0.dp && !SiriusColors.isDark) Modifier.shadow(elevation, cardShape) else Modifier)
            .clip(cardShape)
            .background(containerColor)
            .then(if (SiriusColors.isDark) Modifier.border(0.8.dp, SiriusColors.OutlineVariant, cardShape) else Modifier)
            .mssMenuViewPress()
            .clickable(onClick = onClick),
    ) {
        // Optional `liveView` pill (#ff4d4f, r=18dp, px=16dp py=8dp, mt=12dp ms=12dp)
        if (isLive) {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, start = 12.dp)
                    .clip(MssScheduleSpec.LiveBadgeShape)
                    .background(MssScheduleSpec.LiveBadgeRed)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                WireText(
                    text = if (ru) "Идет сейчас" else "On air",
                    size = 12.sp,
                    lineHeight = 12.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Exact inner `ConstraintLayout` of `regular_schedule_report_view.xml`:
        // `titleView` (mt=12, ms=12, me=28), `tagsView` (mt=6, ms=12, me=8),
        // `speakersView` (mt=16/goneMt=0, mb=12, ms=12, me=8), `locationView` (bottom strip),
        // overlaid with top-end `favoriteButton` (mt=8, me=8, 16dp star, 40dp hit area).
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                WireText(
                    text = session.title,
                    size = 15.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 12.dp,
                            top = 12.dp,
                            end = 28.dp,
                            bottom = if (tags.isEmpty() && session.speakers.isEmpty() && !hasConflictPill) 12.dp else 0.dp,
                        ),
                )

                // Exact `BulletListView` (`tagsView`: 8dp colored circle + 8dp gap + 12sp medium #8f9dad)
                if (tags.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 12.dp,
                                end = 8.dp,
                                top = 6.dp,
                                bottom = if (session.speakers.isEmpty() && !hasConflictPill) 12.dp else 0.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        tags.forEach { tag ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MssScheduleSpec.tagColor(canonicalTopicKey(tag))),
                                )
                                Spacer(Modifier.width(8.dp))
                                WireText(
                                    text = localizeScheduleTag(tag, ru),
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Exact `SessionReportSpeakersView` (`session_report_speakers_view.xml`)
                if (session.speakers.isNotEmpty()) {
                    MssCardSpeakersBlock(
                        speakers = session.speakers,
                        peopleByName = peopleByName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 12.dp,
                                end = 8.dp,
                                top = if (tags.isNotEmpty()) 16.dp else 12.dp,
                                bottom = 12.dp,
                            ),
                    )
                }

                // Conflict switch row (only when overlapping items exist in Favorites)
                if (conflictAction != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 12.dp,
                                end = 12.dp,
                                top = if (session.speakers.isEmpty()) 8.dp else 0.dp,
                                bottom = 10.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = if (ru) "Наложение · выбрать ($conflictCount)" else "Conflict · switch ($conflictCount)",
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Accent,
                            letterSpacing = 0.sp,
                            modifier = Modifier
                                .clip(MssShapes.Badge)
                                .background(SiriusColors.PrimaryContainer)
                                .clickable(onClick = conflictAction)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                // Exact `locationView` (`Widget.Eventicious.SessionItem.Location`: #E9EBEF, ps=12, pe=8, py=4, right-aligned; GONE when empty or filtered to single hall)
                if (showLocation && session.room.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MssScheduleSpec.locationStripBg)
                            .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        WireText(
                            text = session.room,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            MssCardFavoriteButton(
                isFavorite = isFavorite,
                onToggle = onToggleFavorite,
                ru = ru,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

@Composable
private fun MssModalSearchSessionCard(
    session: SessionItem,
    isFavorite: Boolean,
    isLive: Boolean,
    peopleByName: Map<String, Person>,
    ru: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    // Modal & Search schedule cards (`modal_schedule_view.xml`): flat elevation=0dp on colorPrimaryContainer (#e9eef5)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        MssTimeColumnGutter(
            startTime = session.startTime,
            endTime = session.endTime,
            visible = true,
            width = 54.dp,
        )
        MssRegularReportCard(
            session = session,
            isFavorite = isFavorite,
            isLive = isLive,
            showLocation = session.room.isNotBlank(),
            peopleByName = peopleByName,
            ru = ru,
            conflictCount = 0,
            containerColor = SiriusColors.PrimaryContainer,
            elevation = MssElevation.None,
            onClick = onClick,
            onToggleFavorite = onToggleFavorite,
            onOpenConflictPicker = null,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MssFavoriteMeetingRow(
    entry: PersonalScheduleEntry,
    showTimeHeader: Boolean,
    conflictCount: Int,
    ru: Boolean,
    onClick: () -> Unit,
    onOpenConflictPicker: (() -> Unit)?,
    onPlotRoute: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = MssScheduleSpec.CardEndMargin),
        verticalAlignment = Alignment.Top,
    ) {
        MssTimeColumnGutter(
            startTime = entry.start,
            endTime = entry.end,
            visible = showTimeHeader,
        )
        val shape = MssShapes.ScheduleCard
        Column(
            modifier = Modifier
                .weight(1f)
                .then(if (!SiriusColors.isDark) Modifier.shadow(MssElevation.ContentCard, shape) else Modifier)
                .clip(shape)
                .background(SiriusColors.Surface)
                .then(if (SiriusColors.isDark) Modifier.border(0.8.dp, SiriusColors.OutlineVariant, shape) else Modifier)
                .mssMenuViewPress()
                .clickable(onClick = onClick),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.Green),
                    )
                    WireText(
                        text = if (ru) "Встреча 1:1" else "1:1 Meeting",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.OkInk,
                        letterSpacing = 0.sp,
                    )
                }
                Spacer(Modifier.height(4.dp))
                WireText(
                    text = entry.title,
                    size = 15.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.meetingPeerName.isNotBlank()) {
                    WireText(
                        text = entry.meetingPeerName,
                        size = 13.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (onPlotRoute != null || (conflictCount > 1 && onOpenConflictPicker != null)) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onPlotRoute != null) {
                            MssRouteToHallPillButton(
                                text = if (ru) "Маршрут в зал" else "Route to hall",
                                onClick = onPlotRoute,
                            )
                        }
                        if (conflictCount > 1 && onOpenConflictPicker != null) {
                            WireText(
                                text = if (ru) "Выбрать ($conflictCount)" else "Switch ($conflictCount)",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Muted,
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .clickable(onClick = onOpenConflictPicker)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            if (entry.room.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MssScheduleSpec.locationStripBg)
                        .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    WireText(
                        text = entry.room,
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MssTimeColumnGutter(
    startTime: String,
    endTime: String,
    visible: Boolean,
    width: Dp = MssScheduleSpec.TimeColumnWidth,
) {
    Column(
        modifier = Modifier
            .width(width)
            .padding(top = 6.dp, start = 4.dp, end = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (visible && startTime.isNotBlank()) {
            // Exact pc.java: 13sp bold, Line 1 full opacity, Line 2 50% alpha
            WireText(
                text = startTime,
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
            if (endTime.isNotBlank()) {
                WireText(
                    text = endTime,
                    size = 13.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink.copy(alpha = 0.50f),
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun MssCardSpeakersBlock(
    speakers: List<String>,
    peopleByName: Map<String, Person>,
    modifier: Modifier = Modifier,
) {
    if (speakers.isEmpty()) return
    if (speakers.size == 1) {
        val rawName = speakers.first()
        val person = peopleByName[rawName.trim().lowercase()]
        val company = person?.company.orEmpty()
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssAvatar(
                name = person?.name ?: rawName,
                avatarUrl = person?.avatarUrl,
                size = 32.dp, // exact session_report_speakers_view.xml photoView 32dp x 32dp
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                WireText(
                    text = person?.name ?: rawName,
                    size = 13.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = if (company.isNotBlank()) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (company.isNotBlank()) {
                    WireText(
                        text = company,
                        size = 13.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    } else {
        // 2+ speakers: exact icon_mic_16 (12dp x 16dp) + 4dp gap + comma-separated names
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = WireIcons.Mic,
                contentDescription = null,
                tint = SiriusColors.Muted,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(width = 12.dp, height = 16.dp),
            )
            Spacer(Modifier.width(4.dp))
            WireText(
                text = speakers.joinToString(", "),
                size = 13.sp,
                lineHeight = 17.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MssFavoritesStickyDayBanner(
    date: String,
    ru: Boolean,
) {
    // Exact favorites/g.java: height 32dp, marginTop 14dp, marginBottom 6dp, paddingStart 10dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp)
            .height(AppSpacing.stickyHeaderHeight)
            .background(MssScheduleSpec.stickyDayBannerBg)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        WireText(
            text = formatDayHeaderLabel(date, ru),
            size = 13.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
        )
    }
}

@Composable
private fun MssRouteToHallPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MssShapes.Badge // 8dp crisp MSS control pill
    Row(
        modifier = modifier
            .clip(shape)
            .background(SiriusColors.PrimaryContainer)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = WireIcons.PinSmall,
            contentDescription = null,
            tint = SiriusColors.Accent,
            modifier = Modifier.size(14.dp),
        )
        WireText(
            text = text,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Accent,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

// ---------------------------------------------------------------------------
// Schedule & Favorites Placeholder (`sessions_placeholder.xml`)
// Positioned cleanly above the 50% horizontal `centerGuideline`
// ---------------------------------------------------------------------------

@Composable
private fun MssSchedulePlaceholder(
    icon: ImageVector,
    message: String,
    title: String? = null,
    iconSize: Dp = 48.dp,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    // P2-34: Inner verticalScroll with bounded BoxWithConstraints height enables pull-to-refresh on empty schedule.
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        val upperHalf = viewportHeight * 0.54f
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = upperHalf)
                    .padding(horizontal = 40.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = SiriusColors.Ink.copy(alpha = 0.80f),
                    modifier = Modifier.size(iconSize),
                )
                Spacer(Modifier.height(12.dp))
                if (!title.isNullOrBlank()) {
                    WireText(
                        text = title,
                        size = 20.sp,
                        lineHeight = 28.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                WireText(
                    text = message,
                    size = 16.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Ink.copy(alpha = 0.72f),
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
                if (!actionText.isNullOrBlank() && onAction != null) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(MssShapes.Control)
                            .mssMenuViewPress()
                            .clickable(onClick = onAction)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        WireText(
                            text = actionText,
                            size = 14.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Accent,
                            letterSpacing = 0.sp,
                        )
                    }
                }
            }
            Spacer(Modifier.height((viewportHeight - upperHalf).coerceAtLeast(24.dp)))
        }
    }
}

// ===========================================================================
// Session Detail Screen (`session_view.xml`, `session_header_view.xml`,
// `session_info_view.xml`, `session_rating_*`, `session_questions_view.xml`,
// `session_polls_view.xml`)
// ===========================================================================

@Composable
fun SessionDetailScreen(state: AppState, sessionId: String) {
    val ru = state.lang != "en"
    var today by remember { mutableStateOf(currentMoscowDate()) }
    var nowClock by remember { mutableStateOf(currentMoscowClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            today = currentMoscowDate()
            nowClock = currentMoscowClock()
        }
    }
    val session = state.sessions.firstOrNull { it.id == sessionId }
    val isEnrolled = session != null && (session.scheduled || sessionId in state.favoriteSessionIds)
    val shareAction = rememberShareAction()

    LaunchedEffect(sessionId, state.isGuest) {
        state.loadSessionEngagement(sessionId)
    }

    val ratingSummary = state.sessionRatingsMap[sessionId]
    val qaItems = state.sessionQaMap[sessionId].orEmpty()
    val sessionPolls = remember(state.polls, sessionId) {
        state.polls.filter { it.sessionId == sessionId }
    }

    // Exact MSS dynamic tab ordering (`ui/session/h.java`: POLLS -> INFO -> QUESTIONS)
    // Suppresses tab bar automatically when only `INFO` is present (`Single-Tab Collapse Suppression`).
    val hasQuestionsTab = session != null && (classifySessionCardKind(session) != SessionCardKind.Filler || qaItems.isNotEmpty())
    val availableTabs = remember(sessionPolls.isNotEmpty(), hasQuestionsTab) {
        buildList {
            if (sessionPolls.isNotEmpty()) add(SessionDetailTab.Polls)
            add(SessionDetailTab.Info)
            if (hasQuestionsTab) add(SessionDetailTab.Questions)
        }
    }
    var activeTab by remember(sessionId) { mutableStateOf(SessionDetailTab.Info) }
    if (activeTab !in availableTabs) {
        activeTab = SessionDetailTab.Info
    }

    var ratingModalOpen by remember(sessionId) { mutableStateOf(false) }

    val infoScrollState = rememberScrollState()
    val qaListState = rememberLazyListState()
    val pollsScrollState = rememberScrollState()

    val isScrolled by remember(activeTab) {
        derivedStateOf {
            when (activeTab) {
                SessionDetailTab.Info -> infoScrollState.value > 0
                SessionDetailTab.Questions -> qaListState.canScrollBackward
                SessionDetailTab.Polls -> pollsScrollState.value > 0
            }
        }
    }

    // Exact `sa.c` collapsing toolbar title: hidden while header title is visible, slides up into Toolbar on scroll
    val toolbarTitleReveal by remember(activeTab, sessionId) {
        derivedStateOf {
            val raw = when (activeTab) {
                SessionDetailTab.Info -> (infoScrollState.value - 24f) / 72f
                SessionDetailTab.Questions -> if (qaListState.firstVisibleItemIndex > 0 || qaListState.firstVisibleItemScrollOffset > 48) 1f else 0f
                SessionDetailTab.Polls -> (pollsScrollState.value - 24f) / 72f
            }
            raw.coerceIn(0f, 1f)
        }
    }

    // Exact `ui/session/g.java`: 300ms fade-in of tabLayout when tabCount > 1
    val tabsFadeIn = remember(sessionId) { Animatable(0f) }
    LaunchedEffect(sessionId, availableTabs.size > 1) {
        if (availableTabs.size > 1) {
            tabsFadeIn.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = MssMotion.CrossfadeMs, easing = MssMotion.Standard),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        // Exact `session_view.xml` single Toolbar on SiriusColors.Background (`←` + collapsing title + Calendar/Share + 24dp Favorite star)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SiriusColors.Background)
                .statusBarsPadding()
                .height(AppSpacing.actionBarSize)
                .padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(AppSpacing.touchTarget)
                    .clip(CircleShape)
                    .mssMenuViewPress()
                    .clickable { state.handleBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Back,
                    contentDescription = if (ru) "Назад" else "Back",
                    tint = SiriusColors.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clipToBounds(),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (session == null) {
                    WireText(
                        text = if (ru) "Сессия" else "Session",
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    WireText(
                        text = session.title,
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = toolbarTitleReveal
                            translationY = (1f - toolbarTitleReveal) * 18.dp.toPx()
                        },
                    )
                }
            }
            if (session != null) {
                MssTopBarActionButton(
                    icon = WireIcons.CalendarPlus,
                    contentDescription = if (ru) "Добавить в календарь" else "Add to calendar",
                    tint = SiriusColors.Ink,
                    onClick = {
                        val summary = buildString {
                            append(session.title)
                            append("\n")
                            append(formatDayMonth(session.date))
                            if (session.timeRange.isNotBlank()) {
                                append(", ")
                                append(session.timeRange)
                            }
                            if (session.room.isNotBlank()) {
                                append("\n")
                                append(session.room)
                            }
                        }
                        shareAction(session.title, summary)
                    },
                )
                MssToolbarFavoriteButton(
                    isFavorite = isEnrolled,
                    onToggle = { toggleSessionEnrollment(state, session) },
                    ru = ru,
                )
            }
        }

        if (session == null) {
            MssSchedulePlaceholder(
                icon = WireIcons.EmptySchedule,
                message = if (ru) "Сессия не найдена" else "Session not found",
            )
            return@Column
        }

        val resolvedPoiId = remember(session.room, session.kind) {
            MapVenueData.resolvePoiForVenue(
                location = session.room,
                fallbackKind = session.kind.ifBlank { "session" },
            )
        }
        val resolvedRoomName = session.room.ifBlank {
            MapVenueData.poiMetaById(resolvedPoiId)?.shortName
                ?: MapVenueData.zoneById(resolvedPoiId)?.name
                ?: if (ru) "Конференц-зал" else "Conference Hall"
        }
        val openRoute = {
            state.openMapWithRouteTo(
                poiId = resolvedPoiId,
                title = session.title,
                subtitle = listOf(
                    formatDayMonth(session.date),
                    session.timeRange,
                    resolvedRoomName,
                ).filter { it.isNotBlank() }.joinToString(" · "),
            )
        }
        val isLive = isSessionLiveNow(session, today, nowClock)

        // Exact `Widget.Eventicious.ContentCard` shell (`marginHorizontal=10dp`, `marginTop=1dp`, top corners `6dp`, `elevation=1dp`)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(
                    start = AppSpacing.contentCardMarginH,
                    end = AppSpacing.contentCardMarginH,
                    top = 1.dp,
                )
                .then(
                    if (!SiriusColors.isDark) {
                        Modifier.shadow(MssElevation.ContentCard, MssShapes.ContentCardTop)
                    } else {
                        Modifier
                    },
                )
                .clip(MssShapes.ContentCardTop)
                .background(SiriusColors.Surface),
        ) {
            // Exact `session_header_view.xml`: Title (`16sp/21sp Medium`, `mt=12dp`, `mx=12dp`) + Dynamic TabLayout (`mt=16dp`, hidden if only Info)
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isLive) {
                    Box(
                        modifier = Modifier
                            .padding(start = 12.dp, top = 12.dp)
                            .clip(MssScheduleSpec.LiveBadgeShape)
                            .background(MssScheduleSpec.LiveBadgeRed)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        WireText(
                            text = if (ru) "Идет сейчас" else "On air",
                            size = 12.sp,
                            lineHeight = 12.sp,
                            weight = FontWeight.Medium,
                            color = Color.White,
                            letterSpacing = 0.sp,
                        )
                    }
                }
                WireText(
                    text = session.title,
                    size = 16.sp,
                    lineHeight = 21.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = 12.dp,
                            bottom = if (availableTabs.size <= 1) 16.dp else 0.dp,
                        ),
                )

                if (availableTabs.size > 1) {
                    Spacer(Modifier.height(16.dp))
                    val tabItems = availableTabs.map { tab ->
                        when (tab) {
                            SessionDetailTab.Polls -> MssTabItem(
                                label = if (ru) "Опросы" else "Surveys",
                                icon = WireIcons.Polls,
                                badgeCount = sessionPolls.count { p ->
                                    val st = p.status.trim().lowercase()
                                    !p.isVoted && st != "closed" && st != "pending"
                                },
                            )
                            SessionDetailTab.Info -> MssTabItem(
                                label = if (ru) "Инфо" else "Info",
                                icon = WireIcons.Info,
                            )
                            SessionDetailTab.Questions -> MssTabItem(
                                label = if (ru) "Обсудить" else "Discuss",
                                icon = WireIcons.Question,
                                badgeCount = qaItems.size,
                            )
                        }
                    }
                    MssTabRow(
                        tabs = tabItems,
                        selectedIndex = availableTabs.indexOf(activeTab).coerceAtLeast(0),
                        onSelect = { idx -> activeTab = availableTabs[idx] },
                        indicatorColor = SiriusColors.Accent,
                        selectedColor = SiriusColors.Accent,
                        unselectedColor = SiriusColors.Muted,
                        containerColor = SiriusColors.Surface,
                        showDivider = true,
                        modifier = Modifier.graphicsLayer { alpha = tabsFadeIn.value },
                    )
                }
            }

            // Tab Body (`viewShifter` crossfade) + subtle scroll elevation shadow
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { mssFadeTransition() },
                    modifier = Modifier.fillMaxSize(),
                    label = "SessionDetailTab",
                ) { tab ->
                    when (tab) {
                        SessionDetailTab.Info -> {
                            SessionInfoTabContent(
                                state = state,
                                session = session,
                                resolvedRoomName = resolvedRoomName,
                                ratingSummary = ratingSummary,
                                scrollState = infoScrollState,
                                ru = ru,
                                onPlotRoute = openRoute,
                                onOpenRatingModal = { ratingModalOpen = true },
                                onSelectTagFilter = { tag ->
                                    state.scheduleProgramRoom = null
                                    state.scheduleProgramQuery = ""
                                    state.scheduleProgramCategory = encodeSelectedTopics(listOf(tag))
                                    if (session.date.isNotBlank()) {
                                        state.scheduleDate = session.date
                                    }
                                    state.openProgram()
                                },
                            )
                        }
                        SessionDetailTab.Questions -> {
                            SessionQuestionsTabContent(
                                sessionId = session.id,
                                serverItems = qaItems,
                                submitting = state.sessionQaSubmitting,
                                listState = qaListState,
                                ru = ru,
                                onSubmitQuestion = { text, anonymous, onResult ->
                                    state.postSessionQuestion(session.id, text, anonymous, onResult)
                                },
                                onToggleUpvote = { qaId ->
                                    state.upvoteSessionQuestion(session.id, qaId)
                                },
                            )
                        }
                        SessionDetailTab.Polls -> {
                            SessionPollsTabContent(
                                polls = sessionPolls,
                                scrollState = pollsScrollState,
                                ru = ru,
                                onVote = { pollId, optionId -> state.votePoll(pollId, optionId) },
                            )
                        }
                    }
                }

                MssScrollElevationShadow(
                    scrolled = isScrolled,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }

    // Live Rating Modal (`poll_view.xml`, `poll_question_rating.xml`, `poll_question_text.xml`, `poll_completion.xml`)
    if (ratingModalOpen && session != null) {
        MssSessionRatingModal(
            sessionTitle = session.title,
            ratingSummary = ratingSummary,
            submitting = state.sessionRatingSubmitting,
            ru = ru,
            onSubmit = { stars, comment, onResult ->
                state.rateSession(session.id, stars, comment, onResult)
            },
            onDismiss = { ratingModalOpen = false },
        )
    }
}

// ---------------------------------------------------------------------------
// Session Info Tab (`session_info_view.xml`, exact 8-section vertical order:
// 1. Stream -> 2. Rating Banner -> 3. Speakers -> 4. Tags -> 5. Location ->
// 6. Time -> 7. Attachments -> 8. Description; 16dp inter-section gaps)
// ---------------------------------------------------------------------------

@Suppress("DEPRECATION")
@Composable
private fun SessionInfoTabContent(
    state: AppState,
    session: SessionItem,
    resolvedRoomName: String,
    ratingSummary: SessionRatingSummary?,
    scrollState: androidx.compose.foundation.ScrollState,
    ru: Boolean,
    onPlotRoute: () -> Unit,
    onOpenRatingModal: () -> Unit,
    onSelectTagFilter: (String) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current
    var descriptionExpanded by remember(session.id) { mutableStateOf(false) }
    var streamLinkCopied by remember(session.id) { mutableStateOf(false) }

    LaunchedEffect(streamLinkCopied) {
        if (streamLinkCopied) {
            delay(1800L)
            streamLinkCopied = false
        }
    }

    val (streamUrl, attachmentUrls) = remember(session.description) {
        extractSessionUrls(session.description)
    }
    val showRatingBanner = classifySessionCardKind(session) == SessionCardKind.Report || ratingSummary?.isRated == true
    val tags = remember(session.tags, session.category) {
        session.tags.ifEmpty { listOfNotNull(session.category.takeIf { it.isNotBlank() }) }
            .distinctBy { canonicalTopicKey(it) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(top = 16.dp, bottom = 12.dp),
    ) {
        var hasPriorSection = false

        // Section 1: Stream CTA (`session_stream_view.xml`) — shown when stream URL is present
        if (streamUrl != null) {
            hasPriorSection = true
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(MssShapes.Control)
                        .background(SiriusColors.Accent)
                        .mssMenuViewPress()
                        .clickable { runCatching { uriHandler.openUri(streamUrl) } }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start,
                ) {
                    Icon(
                        imageVector = WireIcons.Broadcast,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    WireText(
                        text = if (streamLinkCopied) {
                            if (ru) "Ссылка скопирована" else "Link copied to clipboard"
                        } else {
                            if (ru) "Смотреть трансляцию" else "Watch stream"
                        },
                        size = 15.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Exact `session_stream_view.xml` 1:1 Copy button (`#F2F3F5`, `icon_copy_24`, tint `?attr/colorOutline`)
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(MssShapes.Control)
                        .background(SiriusColors.SurfaceContainerHighest)
                        .mssMenuViewPress()
                        .clickable {
                            clipboardManager.setText(AnnotatedString(streamUrl))
                            streamLinkCopied = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (streamLinkCopied) WireIcons.Check else WireIcons.Copy,
                        contentDescription = if (ru) "Копировать ссылку" else "Copy link",
                        tint = if (streamLinkCopied) SiriusColors.Green else SiriusColors.Outline,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        // Section 2: Exact `session_rating_not_rated_view.xml` (#356AFF) / `session_rating_rated_view.xml` (#F2F3F5)
        if (showRatingBanner) {
            if (hasPriorSection) Spacer(Modifier.height(16.dp))
            hasPriorSection = true
            MssSessionRatingBanner(
                ratingSummary = ratingSummary,
                ru = ru,
                onClick = onOpenRatingModal,
            )
        }

        // Section 3: Speakers List (`attendee_item.xml`, `56dp` circular avatar, FIRST bold LAST)
        if (session.speakers.isNotEmpty()) {
            if (hasPriorSection) Spacer(Modifier.height(16.dp))
            hasPriorSection = true
            session.speakers.forEach { speakerName ->
                val person = state.people.firstOrNull {
                    it.name.equals(speakerName.trim(), ignoreCase = true) ||
                        it.name.contains(speakerName.trim(), ignoreCase = true)
                }
                MssSessionInfoSpeakerRow(
                    person = person,
                    fallbackName = speakerName,
                    onClick = { state.openSpeaker(speakerName, person?.id) },
                )
            }
        }

        // Section 4: Tags (`session_tag_item_view.xml`, localized via `localizeTaxonomyTag`)
        if (tags.isNotEmpty()) {
            if (hasPriorSection) Spacer(Modifier.height(16.dp))
            hasPriorSection = true
            tags.forEach { tag ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .mssMenuViewPress()
                        .clickable { onSelectTagFilter(tag) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(MssScheduleSpec.tagColor(canonicalTopicKey(tag))),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = localizeScheduleTag(tag, ru),
                        size = 16.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = WireIcons.ChevronRightSmall,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Section 5: Location (`session_location_item_view.xml`, `Widget.Eventicious.Icon.Round` + `icon_pin_16` -> Floor-2 Map route!)
        if (hasPriorSection) Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .mssMenuViewPress()
                .clickable(onClick = onPlotRoute)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssRoundEventIcon(icon = WireIcons.PinSmall)
            Spacer(Modifier.width(12.dp))
            WireText(
                text = resolvedRoomName,
                size = 16.sp,
                lineHeight = 22.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = WireIcons.ChevronRightSmall,
                contentDescription = null,
                tint = SiriusColors.Muted,
                modifier = Modifier.size(16.dp),
            )
        }

        // Section 6: Time (`session_time_item_view.xml`, `Widget.Eventicious.Icon.Round` + `icon_clock_16`, non-clickable)
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssRoundEventIcon(icon = WireIcons.ClockAlarm)
            Spacer(Modifier.width(12.dp))
            WireText(
                text = listOf(
                    formatDayMonth(session.date),
                    session.timeRange.takeIf { it.isNotBlank() },
                ).filterNotNull().joinToString(", "),
                size = 16.sp,
                lineHeight = 22.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
        }

        // Section 7: Attachments (`session_attachment_link_view.xml`) — shown when attachment links exist
        if (attachmentUrls.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            attachmentUrls.forEach { linkUrl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .mssMenuViewPress()
                        .clickable { runCatching { uriHandler.openUri(linkUrl) } }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MssRoundEventIcon(icon = WireIcons.Attachment)
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = formatAttachmentLinkTitle(linkUrl, ru),
                        size = 16.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = WireIcons.Link,
                        contentDescription = null,
                        tint = SiriusColors.Accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        // Section 8: Description (`xe.i` — 16sp, 24sp lineHeight, 12dp horizontal insets, expandable if long)
        if (session.description.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            val isLong = session.description.length > 260
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow, // exact ExpandableRichText spring(1.0, 400.0)
                        ),
                    ),
            ) {
                WireText(
                    text = session.description,
                    size = 16.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = if (!isLong || descriptionExpanded) Int.MAX_VALUE else 5,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isLong) {
                    Spacer(Modifier.height(8.dp))
                    WireText(
                        text = if (descriptionExpanded) {
                            if (ru) "Свернуть" else "Show less"
                        } else {
                            if (ru) "Показать ещё" else "Show more"
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Accent,
                        letterSpacing = 0.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { descriptionExpanded = !descriptionExpanded }
                            .padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MssRoundEventIcon(icon: ImageVector) {
    // Exact `Widget.Eventicious.Icon.Round`: 24dp x 24dp circle, padding 4dp, eventColor bg, white tint
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(SiriusColors.Accent)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun MssSessionInfoSpeakerRow(
    person: Person?,
    fallbackName: String,
    onClick: () -> Unit,
) {
    val displayName = person?.name ?: fallbackName
    val subtitle = person?.let {
        listOf(it.company, it.position).filter { s -> s.isNotBlank() }.joinToString(", ")
    }.orEmpty()

    // Exact `attendee_item.xml`: 56dp avatar, 8dp gap, FIRST (regular) + LAST (bold), 13sp medium subtitle
    val formattedName = remember(displayName) {
        val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        buildAnnotatedString {
            if (parts.size <= 1) {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(displayName) }
            } else {
                append(parts.dropLast(1).joinToString(" "))
                append(" ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(parts.last()) }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MssAvatar(
            name = displayName,
            avatarUrl = person?.avatarUrl,
            size = 56.dp,
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = formattedName,
                fontFamily = AppFontFamily,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
                color = SiriusColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                WireText(
                    text = subtitle,
                    size = 13.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = WireIcons.ChevronRightSmall,
            contentDescription = null,
            tint = SiriusColors.Muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Rating Banner (`session_rating_not_rated_view.xml` / `session_rating_rated_view.xml`)
// & Live Rating Modal (`poll_question_rating.xml`, `poll_question_text.xml`, `poll_completion.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssSessionRatingBanner(
    ratingSummary: SessionRatingSummary?,
    ru: Boolean,
    onClick: () -> Unit,
) {
    val isRated = ratingSummary?.isRated == true
    val bgColor = if (isRated) SiriusColors.SurfaceContainerHighest else SiriusColors.Accent
    val textColor = if (isRated) SiriusColors.Ink else Color.White
    val iconTint = if (isRated) SiriusColors.Accent else Color.White
    val chevronTint = if (isRated) SiriusColors.Muted else Color.White

    val label = if (isRated) {
        val myStars = ratingSummary?.myStars ?: 0
        if (ru) "Оценка отправлена · $myStars ★" else "Rating sent · $myStars ★"
    } else {
        if (ru) "Оцените выступление" else "Rate this session"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .defaultMinSize(minHeight = 56.dp)
            .clip(MssShapes.Control) // exact cornerRadius="12dp"
            .background(bgColor)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = WireIcons.Todo, // exact @drawable/icon_todo_24
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(10.dp))
        WireText(
            text = label,
            size = 16.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = textColor,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = WireIcons.ChevronRightSmall, // exact @drawable/icon_chevron_16
            contentDescription = null,
            tint = chevronTint,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun MssSessionRatingModal(
    sessionTitle: String,
    ratingSummary: SessionRatingSummary?,
    submitting: Boolean,
    ru: Boolean,
    onSubmit: (stars: Int, comment: String, onResult: (Boolean) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedStars by remember(ratingSummary?.myStars) {
        mutableIntStateOf((ratingSummary?.myStars ?: 0).coerceIn(0, 5))
    }
    var comment by remember(ratingSummary?.myComment) {
        mutableStateOf(ratingSummary?.myComment.orEmpty().take(SESSION_RATING_COMMENT_MAX_LENGTH))
    }
    var completed by remember { mutableStateOf(false) }

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = if (completed) null else if (ru) "Оценка выступления" else "Rate this session",
        showCloseButton = !completed,
        useDialog = true,
    ) {
        AnimatedContent(
            targetState = completed,
            transitionSpec = { mssFadeTransition() },
            label = "RatingModalStage",
        ) { isDone ->
            if (isDone) {
                // Exact `poll_completion.xml` layout
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = WireIcons.PollDone,
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(104.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    WireText(
                        text = if (ru) "Спасибо за оценку!" else "Thank you for rating!",
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    WireText(
                        text = if (ru) "Ваша оценка: $selectedStars из 5" else "Your rating: $selectedStars of 5",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    SiriusButton(
                        text = if (ru) "Продолжить" else "Continue",
                        onClick = onDismiss,
                        kind = SiriusButtonKind.Primary,
                        height = 48.dp,
                    )
                }
            } else {
                // Exact `poll_question_rating.xml` + `poll_question_text.xml`
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    WireText(
                        text = sessionTitle,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val avg = ratingSummary?.takeIf { it.totalRatings > 0 }?.averageStars?.toFloat()
                    if (avg != null) {
                        val tenths = (avg * 10f).roundToInt()
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = WireIcons.RatingStar,
                                contentDescription = null,
                                tint = SiriusColors.SunflowerYellow,
                                modifier = Modifier.size(16.dp),
                            )
                            WireText(
                                text = "${tenths / 10}.${tenths % 10} (${ratingSummary.totalRatings})",
                                size = 13.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    // Exact `RatingView` (`poll_question_rating.xml`): 5 × 40dp stars, dynamic 20dp gap, #FFD900 / #E9EBEF
                    MssInteractiveRatingBar(
                        rating = selectedStars,
                        onRate = { if (!submitting) selectedStars = it },
                    )

                    Spacer(Modifier.height(10.dp))
                    val caption = ratingCaption(selectedStars, ru)
                    WireText(
                        text = caption,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = if (selectedStars > 0) SiriusColors.Ink else SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(Modifier.height(20.dp))

                    // Exact `poll_question_text.xml`: #F2F3F5, 8dp corners, 1.5dp outline on focus, 1000 char counter (P1-50)
                    MssPollCommentField(
                        value = comment,
                        onValueChange = { if (!submitting) comment = it.take(SESSION_RATING_COMMENT_MAX_LENGTH) },
                        placeholder = if (ru) "Введите текст" else "Enter text",
                        maxLength = SESSION_RATING_COMMENT_MAX_LENGTH,
                    )

                    Spacer(Modifier.height(16.dp))
                    SiriusButton(
                        text = if (ru) "Отправить" else "Submit",
                        enabled = selectedStars in 1..5 && !submitting,
                        loading = submitting,
                        onClick = {
                            onSubmit(selectedStars, comment.trim()) { success ->
                                if (success) {
                                    completed = true
                                }
                            }
                        },
                        kind = SiriusButtonKind.Primary,
                        height = 50.dp,
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun MssInteractiveRatingBar(
    rating: Int,
    onRate: (Int) -> Unit,
) {
    val unfilledTint = if (SiriusColors.isDark) SiriusColors.OutlineVariant else Color(0xFFE9EBEF)

    // Exact `RatingView.onMeasure`: 40dp stars, preferred 20dp gap, shrinks automatically if narrow
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val starSize = 40.dp
        val preferredGap = 20.dp
        val neededWidth = starSize * 5 + preferredGap * 4
        val gap = if (maxWidth >= neededWidth) {
            preferredGap
        } else {
            ((maxWidth - starSize * 5) / 4f).coerceAtLeast(4.dp)
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (star in 1..5) {
                val filled = star <= rating
                val tint by animateColorAsState(
                    targetValue = if (filled) SiriusColors.SunflowerYellow else unfilledTint,
                    animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                    label = "RatingStarTint$star",
                )
                val popAnim = remember { Animatable(1f) }
                LaunchedEffect(rating) {
                    if (star == rating && rating > 0) {
                        popAnim.snapTo(0.82f)
                        popAnim.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(starSize)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onRate(star) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.RatingStar,
                        contentDescription = "$star",
                        tint = tint,
                        modifier = Modifier
                            .size(starSize)
                            .graphicsLayer {
                                scaleX = popAnim.value
                                scaleY = popAnim.value
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun MssPollCommentField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    maxLength: Int = SESSION_RATING_COMMENT_MAX_LENGTH,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (focused) SiriusColors.Outline else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "PollCommentBorder",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(maxLength)) },
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                letterSpacing = 0.sp,
                color = SiriusColors.Ink,
            ),
            interactionSource = interaction,
            cursorBrush = SolidColor(SiriusColors.Accent),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 112.dp)
                        .clip(MssShapes.Input) // exact 8dp corners
                        .background(SiriusColors.SurfaceContainerHighest)
                        .then(
                            if (borderColor != Color.Transparent) {
                                Modifier.border(1.5.dp, borderColor, MssShapes.Input)
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    if (value.isEmpty()) {
                        WireText(
                            text = placeholder,
                            size = 15.sp,
                            lineHeight = 22.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                        )
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.height(4.dp))
        WireText(
            text = "${value.length}/$maxLength",
            size = 12.sp,
            lineHeight = 16.sp,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------
// Session Questions Tab (`session_questions_view.xml`)
// ---------------------------------------------------------------------------

private data class SessionQaRowModel(
    val id: String,
    val author: String,
    val text: String,
    val time: String,
    val upvotes: Int,
    val upvoted: Boolean,
    val answered: Boolean,
    val answer: String,
    val answeredBy: String,
)

@Composable
private fun SessionQuestionsTabContent(
    sessionId: String,
    serverItems: List<SessionQaItem>,
    submitting: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
    ru: Boolean,
    onSubmitQuestion: (text: String, anonymous: Boolean, onResult: (Boolean) -> Unit) -> Unit,
    onToggleUpvote: (questionId: String) -> Unit,
) {
    // P1-49: Render authoritatively from AppState.sessionQaMap without fabricating phantom local-q-* rows
    // or mutating local shadow state that cannot roll back on error.
    val ordered = remember(serverItems, ru) {
        serverItems
            .map { item ->
                val resolvedAuthor = when {
                    item.anonymous -> if (ru) "Анонимный участник" else "Anonymous"
                    item.authorName.isNotBlank() -> item.authorName
                    else -> if (ru) "Участник" else "Attendee"
                }
                SessionQaRowModel(
                    id = item.id,
                    author = resolvedAuthor,
                    text = item.text,
                    time = item.createdMoscowClock.ifBlank { if (ru) "Сегодня" else "Today" },
                    upvotes = item.upvotes,
                    upvoted = item.upvoted,
                    answered = item.isAnswered,
                    answer = item.answer.trim(),
                    answeredBy = item.answeredBy.trim(),
                )
            }
            .sortedByDescending { it.upvotes }
    }
    var draft by remember(sessionId) { mutableStateOf("") }
    var anonymous by remember(sessionId) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.SurfaceContainerHigh) // exact session_questions_view.xml #f4f5f7
            .imePadding(),
    ) {
        if (ordered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                MssEmptyState(
                    message = if (ru) "Задайте вопрос или поделитесь мнением" else "Ask questions or share your thoughts",
                    icon = WireIcons.Question,
                    iconSize = 48.dp,
                    iconTint = SiriusColors.Muted,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(ordered, key = { _, q -> q.id }) { _, q ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MssShapes.Badge)
                            .background(SiriusColors.Surface)
                            .border(0.8.dp, SiriusColors.OutlineVariant, MssShapes.Badge)
                            .padding(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WireText(
                                text = q.author,
                                size = 13.sp,
                                lineHeight = 17.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            WireText(
                                text = "· ${q.time}",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                softWrap = false,
                            )
                            if (q.answered) {
                                WireText(
                                    text = if (ru) "Отвечено" else "Answered",
                                    size = 11.sp,
                                    lineHeight = 14.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.OkInk,
                                    letterSpacing = 0.sp,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            val likeTint by animateColorAsState(
                                targetValue = if (q.upvoted) SiriusColors.Accent else SiriusColors.Muted,
                                animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                label = "QaUpvoteTint",
                            )
                            Row(
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .background(if (q.upvoted) SiriusColors.PrimaryContainer else SiriusColors.SurfaceContainerHigh)
                                    .mssMenuViewPress()
                                    .clickable { onToggleUpvote(q.id) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = WireIcons.Like,
                                    contentDescription = null,
                                    tint = likeTint,
                                    modifier = Modifier.size(14.dp),
                                )
                                WireText(
                                    text = "${q.upvotes}",
                                    size = 12.sp,
                                    lineHeight = 15.sp,
                                    weight = FontWeight.Medium,
                                    color = likeTint,
                                    letterSpacing = 0.sp,
                                    softWrap = false,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        WireText(
                            text = q.text,
                            size = 15.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                        )
                        // P1-49: Render speaker/moderator answer text when available
                        if (q.answer.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MssShapes.Badge)
                                    .background(SiriusColors.OkBg)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                WireText(
                                    text = if (q.answeredBy.isNotBlank()) {
                                        if (ru) "Ответ · ${q.answeredBy}" else "Answer · ${q.answeredBy}"
                                    } else {
                                        if (ru) "Ответ спикера" else "Speaker answer"
                                    },
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.OkInk,
                                    letterSpacing = 0.sp,
                                )
                                Spacer(Modifier.height(4.dp))
                                WireText(
                                    text = q.answer,
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom-docked `MessagesInputView` composer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SiriusColors.Surface)
                .navigationBarsPadding(),
        ) {
            MssDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(MssShapes.Badge)
                        .clickable(enabled = !submitting) { anonymous = !anonymous }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(MssShapes.Checkbox)
                            .background(if (anonymous) SiriusColors.Accent else Color.Transparent)
                            .border(1.2.dp, if (anonymous) SiriusColors.Accent else SiriusColors.Outline, MssShapes.Checkbox),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (anonymous) {
                            Icon(
                                imageVector = WireIcons.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    WireText(
                        text = if (ru) "Анонимно" else "Anonymous",
                        size = 13.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (draft.isNotEmpty()) {
                    WireText(
                        text = "${draft.length}/$SESSION_QA_MAX_LENGTH",
                        size = 11.sp,
                        lineHeight = 14.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = { if (!submitting) draft = it.take(SESSION_QA_MAX_LENGTH) },
                    modifier = Modifier.weight(1f),
                    textStyle = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        letterSpacing = 0.sp,
                        color = SiriusColors.Ink,
                    ),
                    cursorBrush = SolidColor(SiriusColors.Accent),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 42.dp, max = 100.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(SiriusColors.SurfaceContainerHigh)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (draft.isEmpty()) {
                                WireText(
                                    text = if (ru) "Задать вопрос спикеру…" else "Ask a question…",
                                    size = 15.sp,
                                    lineHeight = 20.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        }
                    },
                )
                Spacer(Modifier.width(6.dp))
                val canSend = draft.isNotBlank() && !submitting
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .mssMenuViewPress(enabled = canSend)
                        .clickable(enabled = canSend) {
                            val trimmed = draft.trim()
                            if (trimmed.isNotEmpty()) {
                                onSubmitQuestion(trimmed, anonymous) { success ->
                                    if (success) {
                                        draft = ""
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (submitting) {
                        CircularProgressIndicator(
                            color = SiriusColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = WireIcons.SendArrow,
                            contentDescription = if (ru) "Отправить" else "Send",
                            tint = if (canSend) SiriusColors.Accent else SiriusColors.Muted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Session Polls Tab (`session_polls_view.xml`, `session_poll_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun SessionPollsTabContent(
    polls: List<PollItem>,
    scrollState: androidx.compose.foundation.ScrollState,
    ru: Boolean,
    onVote: (pollId: String, optionId: String) -> Unit,
) {
    val expandedPollIds = remember { mutableStateMapOf<String, Boolean>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        polls.forEach { poll ->
            val statusNorm = poll.status.trim().lowercase()
            val isClosed = statusNorm == "closed"
            val isPending = statusNorm == "pending" ||
                (!poll.isVoted && !isClosed && statusNorm !in setOf("available", "active", "live", ""))
            // P1-51: Show results for BOTH voted and closed polls; keep pending polls non-clickable.
            val showResults = (poll.isVoted || isClosed) && poll.showResults
            val canVote = !poll.isVoted && !isClosed && !isPending
            val expanded = expandedPollIds[poll.id] ?: canVote

            val statusBg = when {
                poll.isVoted -> SiriusColors.OkBg
                isClosed || isPending -> SiriusColors.SurfaceContainerHigh
                else -> SiriusColors.PrimaryContainer
            }
            val statusFg = when {
                poll.isVoted -> SiriusColors.OkInk
                isClosed || isPending -> SiriusColors.Muted
                else -> SiriusColors.Accent
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MssShapes.Badge) // exact session_poll_view.xml cornerRadius="8dp"
                    .background(SiriusColors.SurfaceContainerHighest)
                    .mssMenuViewPress()
                    .clickable { expandedPollIds[poll.id] = !expanded }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        WireText(
                            text = poll.title,
                            size = 16.sp,
                            lineHeight = 22.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                        )
                        Spacer(Modifier.height(6.dp))
                        val statusText = when {
                            poll.isVoted -> if (ru) "Пройден" else "Completed"
                            isClosed -> if (ru) "Завершен" else "Ended"
                            isPending -> if (ru) "Еще недоступен" else "Not available yet"
                            else -> if (ru) "Активен" else "Live"
                        }
                        Box(
                            modifier = Modifier
                                .clip(MssShapes.FilterChip)
                                .background(statusBg)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            WireText(
                                text = statusText,
                                size = 13.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = statusFg,
                                letterSpacing = 0.sp,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    MssAnimatedChevron(expanded = expanded, tint = SiriusColors.Muted)
                }

                MssExpandableCardContent(expanded = expanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isPending) {
                            WireText(
                                text = if (ru) {
                                    "Голосование откроется во время сессии"
                                } else {
                                    "Voting will open during the session"
                                },
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                            )
                        }
                        val totalVotes = poll.totalVotes.coerceAtLeast(poll.options.sumOf { it.votes })
                        poll.options.forEach { opt ->
                            val selected = opt.selected || poll.myOptionId == opt.id || opt.id in poll.myOptionIds
                            val fraction = if (showResults && totalVotes > 0) {
                                (opt.votes.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MssShapes.Badge)
                                    .background(SiriusColors.Surface)
                                    .graphicsLayer { alpha = if (isPending) 0.6f else 1f }
                                    .then(
                                        if (canVote) {
                                            Modifier.clickable { onVote(poll.id, opt.id) }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (selected) WireIcons.PollOptionChecked else WireIcons.PollOptionNotChecked,
                                        contentDescription = null,
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    WireText(
                                        text = opt.text,
                                        size = 14.sp,
                                        lineHeight = 19.sp,
                                        weight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        color = SiriusColors.Ink,
                                        letterSpacing = 0.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (showResults) {
                                        Spacer(Modifier.width(8.dp))
                                        WireText(
                                            text = "${(fraction * 100f).roundToInt()}%",
                                            size = 13.sp,
                                            lineHeight = 16.sp,
                                            weight = FontWeight.Medium,
                                            color = if (selected) SiriusColors.Accent else SiriusColors.Muted,
                                            letterSpacing = 0.sp,
                                        )
                                    }
                                }
                                if (showResults) {
                                    Spacer(Modifier.height(6.dp))
                                    MssAnimatedProgressBar(
                                        progress = fraction,
                                        fillColor = if (selected) SiriusColors.Accent else SiriusColors.Outline,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Pure KMP Domain Helpers (Localization, URL Extraction, Enrollment, Grouping)
// ---------------------------------------------------------------------------

private fun localizeScheduleTag(raw: String, ru: Boolean): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    val key = clean.lowercase()
    val scheduleSpecific = when (key) {
        "plenary" -> if (ru) "Пленарная сессия" else "Plenary session"
        "science" -> if (ru) "Научная программа" else "Science track"
        "business" -> if (ru) "Бизнес-программа" else "Business track"
        "tech" -> if (ru) "Технологическая программа" else "Tech track"
        "workshop" -> if (ru) "Практика" else "Workshop"
        "keynote" -> if (ru) "Ключевой доклад" else "Keynote"
        "panel" -> if (ru) "Панельная дискуссия" else "Panel discussion"
        "pitch" -> if (ru) "Питч-сессия" else "Pitch session"
        "networking" -> if (ru) "Нетворкинг" else "Networking"
        "poster" -> if (ru) "Постерная сессия" else "Poster session"
        "roundtable" -> if (ru) "Круглый стол" else "Roundtable"
        "lecture" -> if (ru) "Лекция" else "Lecture"
        "symposium" -> if (ru) "Симпозиум" else "Symposium"
        else -> null
    }
    if (scheduleSpecific != null) return scheduleSpecific
    return localizeTaxonomyTag(clean, ru)
}

private val SESSION_URL_REGEX = Regex("""https?://[^\s<>()"\]]+""", RegexOption.IGNORE_CASE)

private fun extractSessionUrls(description: String): Pair<String?, List<String>> {
    if (description.isBlank()) return null to emptyList()
    val urls = SESSION_URL_REGEX.findAll(description)
        .map { it.value.trimEnd('.', ',', ';', ':', '!', '?') }
        .distinct()
        .toList()
    if (urls.isEmpty()) return null to emptyList()
    val streamKeywords = listOf(
        "youtube.com",
        "youtu.be",
        "vkvideo",
        "vk.com/video",
        "rutube",
        "kinescope",
        "vimeo.com",
        "zoom.us",
        "telemost",
        "stream",
        "broadcast",
        "/live",
    )
    val streamUrl = urls.firstOrNull { url ->
        val low = url.lowercase()
        streamKeywords.any { kw -> low.contains(kw) }
    }
    val attachments = urls.filter { it != streamUrl }
    return streamUrl to attachments
}

private fun formatAttachmentLinkTitle(url: String, ru: Boolean): String {
    val withoutScheme = url.removePrefix("https://").removePrefix("http://").trimEnd('/')
    val lastSegment = withoutScheme.substringAfterLast('/').substringBefore('?').trim()
    return when {
        lastSegment.contains('.') && lastSegment.length in 4..48 -> lastSegment
        withoutScheme.isNotBlank() -> withoutScheme
        else -> if (ru) "Материалы сессии" else "Session materials"
    }
}

private fun classifySessionCardKind(session: SessionItem): SessionCardKind {
    val k = session.kind.trim().lowercase()
    return when {
        k in setOf("filler", "break", "coffee", "lunch") &&
            session.speakers.isEmpty() &&
            session.description.isBlank() -> SessionCardKind.Filler
        k in setOf("registration", "social", "closing", "event") &&
            session.speakers.isEmpty() &&
            session.tags.isEmpty() -> SessionCardKind.Event
        else -> SessionCardKind.Report
    }
}

private fun isSessionLiveNow(session: SessionItem, todayIso: String, nowClock: String): Boolean {
    if (session.date.take(10) != todayIso.take(10)) return false
    val nowMin = clockMinutes(nowClock) ?: return false
    val startMin = clockMinutes(session.startTime) ?: return false
    val endMin = clockMinutes(session.endTime) ?: (startMin + 45)
    return nowMin in startMin until endMin
}

private fun ratingCaption(stars: Int, ru: Boolean): String = when (stars) {
    1 -> if (ru) "Очень слабо" else "Poor"
    2 -> if (ru) "Ниже ожиданий" else "Below expectations"
    3 -> if (ru) "Хорошо" else "Good"
    4 -> if (ru) "Очень хорошо" else "Very good"
    5 -> if (ru) "Отличное выступление!" else "Excellent session!"
    else -> if (ru) "Нажмите на звёзды для оценки" else "Tap stars to rate"
}

private fun formatDaySubLabel(isoDate: String, shortFormat: Boolean, ru: Boolean): String {
    val shortRu = weekdayShort(isoDate).trim()
    if (!ru) {
        return when (shortRu.lowercase()) {
            "пн" -> if (shortFormat) "MON" else "MONDAY"
            "вт" -> if (shortFormat) "TUE" else "TUESDAY"
            "ср" -> if (shortFormat) "WED" else "WEDNESDAY"
            "чт" -> if (shortFormat) "THU" else "THURSDAY"
            "пт" -> if (shortFormat) "FRI" else "FRIDAY"
            "сб" -> if (shortFormat) "SAT" else "SATURDAY"
            "вс" -> if (shortFormat) "SUN" else "SUNDAY"
            else -> shortRu.uppercase()
        }
    }
    if (shortFormat) return shortRu.uppercase()
    return when (shortRu.lowercase()) {
        "пн" -> "ПОНЕДЕЛЬНИК"
        "вт" -> "ВТОРНИК"
        "ср" -> "СРЕДА"
        "чт" -> "ЧЕТВЕРГ"
        "пт" -> "ПЯТНИЦА"
        "сб" -> "СУББОТА"
        "вс" -> "ВОСКРЕСЕНЬЕ"
        else -> shortRu.uppercase()
    }
}

private fun formatDayHeaderLabel(isoDate: String, ru: Boolean): String {
    val dayMonth = formatDayMonth(isoDate)
    val wd = formatDaySubLabel(isoDate, shortFormat = true, ru = ru)
    return if (wd.isNotBlank()) "$dayMonth · $wd" else dayMonth
}

private fun toggleSessionEnrollment(state: AppState, session: SessionItem) {
    val isFavorite = session.id in state.favoriteSessionIds
    val isEnrolled = isFavorite || session.scheduled
    if (!isEnrolled) {
        if (!isFavorite) state.toggleFavorite(session.id)
        if (session.scheduleOverride == false) state.toggleSessionScheduled(session.id)
    } else {
        if (isFavorite) state.toggleFavorite(session.id)
        if (session.scheduled && (!isFavorite || session.matchesDirection || session.scheduleOverride == true)) {
            state.toggleSessionScheduled(session.id)
        }
    }
}

private fun countPersonalItems(state: AppState): Int {
    val me = state.profile?.id.orEmpty()
    val favoriteIds = state.favoriteSessionIds
    val sessionCount = state.sessions.count { it.scheduled || it.id in favoriteIds }
    val meetingCount = state.meetings.count {
        it.status in setOf("accepted", "confirmed") && (it.ownerId == me || it.personId == me)
    }
    return sessionCount + meetingCount
}

private fun clockMinutes(value: String): Int? {
    val parts = value.trim().split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return hour * 60 + minute
}

private fun entriesOverlap(a: PersonalScheduleEntry, b: PersonalScheduleEntry): Boolean {
    val aStart = clockMinutes(a.start) ?: return false
    val bStart = clockMinutes(b.start) ?: return false
    val aEnd = clockMinutes(a.end) ?: (aStart + 30)
    val bEnd = clockMinutes(b.end) ?: (bStart + 30)
    return aStart < bEnd && bStart < aEnd
}

private fun buildPersonalScheduleGroups(
    state: AppState,
    date: String,
    me: String,
): List<PersonalScheduleGroup> {
    val favoriteIds = state.favoriteSessionIds
    val sessionEntries = state.sessions
        .filter { it.date == date && (it.scheduled || it.id in favoriteIds) }
        .map { session ->
            val resolvedPoiId = MapVenueData.resolvePoiForVenue(
                location = session.room,
                fallbackKind = session.kind.ifBlank { "session" },
            )
            PersonalScheduleEntry(
                key = "session-${session.id}",
                date = date,
                start = session.startTime,
                end = session.endTime,
                title = session.title,
                tags = session.tags.ifEmpty { listOfNotNull(session.category.takeIf { it.isNotBlank() }) },
                speakers = session.speakers,
                room = session.room.ifBlank { MapVenueData.poiMetaById(resolvedPoiId)?.shortName.orEmpty() },
                description = session.description,
                isMeeting = false,
                session = session,
                poiId = resolvedPoiId,
            )
        }
    val meetingEntries = state.meetings
        .filter {
            it.status in setOf("accepted", "confirmed") &&
                it.startsAt.take(10) == date &&
                (it.ownerId == me || it.personId == me)
        }
        .map { meeting ->
            val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
            val peerName = state.people.firstOrNull { it.id == otherId }?.name.orEmpty()
            val resolvedPoiId = MapVenueData.resolvePoiForVenue(
                location = meeting.location.ifBlank { meeting.title },
                fallbackKind = "meeting",
            )
            PersonalScheduleEntry(
                key = "meeting-${meeting.id}",
                date = date,
                start = meeting.startClock,
                end = meeting.endClock,
                title = meeting.title,
                tags = emptyList(),
                speakers = emptyList(),
                room = meeting.location.ifBlank { MapVenueData.poiMetaById(resolvedPoiId)?.shortName.orEmpty() },
                description = "",
                isMeeting = true,
                meetingPeerName = peerName,
                meetingId = meeting.id,
                poiId = resolvedPoiId,
            )
        }

    val candidates = (sessionEntries + meetingEntries).sortedWith(
        compareBy<PersonalScheduleEntry> { clockMinutes(it.start) ?: Int.MAX_VALUE }
            .thenBy { if (it.isMeeting) 1 else 0 }
            .thenBy { it.title },
    )
    val clusters = mutableListOf<MutableList<PersonalScheduleEntry>>()
    candidates.forEach { entry ->
        val overlapping = clusters.filter { cluster -> cluster.any { entriesOverlap(it, entry) } }
        if (overlapping.isEmpty()) {
            clusters += mutableListOf(entry)
        } else {
            val target = overlapping.first()
            overlapping.drop(1).forEach { other ->
                target += other
                clusters.remove(other)
            }
            target += entry
        }
    }
    return clusters
        .map { cluster ->
            val sorted = cluster.sortedWith(
                compareBy<PersonalScheduleEntry> { clockMinutes(it.start) ?: Int.MAX_VALUE }
                    .thenBy { if (it.isMeeting) 1 else 0 }
                    .thenBy { it.title },
            )
            PersonalScheduleGroup(
                key = "$date#${sorted.joinToString("|") { it.key }}",
                date = date,
                options = sorted,
            )
        }
        .sortedBy { clockMinutes(it.options.first().start) ?: Int.MAX_VALUE }
}
