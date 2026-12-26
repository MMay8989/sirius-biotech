package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import ru.siriusbiotech.app.design.AppEaseInOut
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.parseMoscowDateTimeMillis
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.MapZone
import ru.siriusbiotech.app.data.MainTab
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.data.initialSummitDay
import ru.siriusbiotech.app.data.summitDayDates
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.GuestPromptCard
import ru.siriusbiotech.app.design.FilterChipFlow
import ru.siriusbiotech.app.design.MainTabBottomSpacer
import ru.siriusbiotech.app.design.PhotoPlaceholder
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.ScheduleTimeBlock
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SearchField
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.appTween
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireStatus
import ru.siriusbiotech.app.design.WireStatusTone
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.horizontalSwipe
import ru.siriusbiotech.app.design.tabIcon
import ru.siriusbiotech.app.weekdayShort

private data class ScheduleEntry(
    val key: String,
    val start: String,
    val end: String,
    val title: String,
    val tag: String,
    val meta: String,
    val isMeeting: Boolean,
    val meetingStatus: String?,
    val personName: String?,
    val sessionId: String?,
    val meetingId: String?,
    val avatarUrl: String? = null,
)

@Composable
fun ScheduleScreen(state: AppState) {
    val today = currentMoscowDate()
    val dates = remember(state.sessions) { summitDayDates(state.sessions) }
    val defaultDate = initialSummitDay(dates, today)
    val selectedDate = state.scheduleDate.takeIf { it.isNotBlank() && it in dates } ?: defaultDate
    LaunchedEffect(dates) {
        if (state.scheduleDate.isBlank() || (dates.isNotEmpty() && state.scheduleDate !in dates)) {
            state.scheduleDate = defaultDate
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        SharedHeader(state)
        SwipeRefreshBox(
            refreshing = state.refreshing,
            onRefresh = { state.refreshAll() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .horizontalSwipe(
                    threshold = 60.dp,
                    onSwipeLeft = {
                        val index = dates.indexOf(selectedDate)
                        if (index >= 0 && index < dates.lastIndex) state.scheduleDate = dates[index + 1]
                    },
                    onSwipeRight = {
                        val index = dates.indexOf(selectedDate)
                        if (index > 0) state.scheduleDate = dates[index - 1]
                    },
                ),
        ) {
            val compact = maxWidth < 340.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 15.dp),
            ) {
                Spacer(Modifier.height(14.dp))
                val titleSize = if (compact) 25.sp else 28.sp
                WireText(
                    text = "Расписание",
                    size = titleSize,
                    lineHeight = (titleSize.value * 1.05f).sp,
                    weight = FontWeight.ExtraBold,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(12.dp))
                SegmentedTabs(
                    options = listOf("Персональное", "Общая программа"),
                    selectedIndex = state.scheduleTab,
                    onSelect = { state.scheduleTab = it },
                )
                Spacer(Modifier.height(12.dp))
                DaySelector(
                    dates = dates,
                    selectedDate = selectedDate,
                    compact = compact,
                    onSelect = { state.scheduleDate = it },
                )
                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
                when {
                    state.isGuest && state.scheduleTab == 0 -> GuestPromptCard(
                        state = state,
                        title = "Персональное расписание доступно после входа",
                        text = "Войдите в аккаунт, чтобы выбрать интересы, избранные сессии и встречи.",
                    )
                    else -> ScheduleBody(state, selectedDate, compact)
                }
                MainTabBottomSpacer(extra = 28.dp)
            }
        }
        }
    }
}

@Composable
private fun DaySelector(
    dates: List<String>,
    selectedDate: String,
    compact: Boolean,
    onSelect: (String) -> Unit,
) {
    val visibleDates = dates.take(5)
    val count = visibleDates.size.coerceAtLeast(1)
    val gap = if (compact) 5.dp else 7.dp
    val shape = SiriusShape
    val height = if (compact) 48.dp else 52.dp
    val selectedIndex = visibleDates.indexOf(selectedDate).coerceAtLeast(0)
    val animatedIndex = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = appTween(durationMillis = 170),
        label = "dayIndicator",
    )
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(height)) {
        val cellWidth = ((maxWidth - gap * (count - 1)).coerceAtLeast(0.dp)) / count
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            visibleDates.forEach { _ ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(shape)
                        .background(SiriusColors.Surface)
                        .border(1.5.dp, SiriusColors.Line, shape),
                )
            }
        }
        val cellStepPx = with(LocalDensity.current) { (cellWidth + gap).toPx() }
        Box(
            modifier = Modifier
                .width(cellWidth)
                .fillMaxHeight()
                .graphicsLayer { translationX = animatedIndex.value * cellStepPx }
                .clip(shape)
                .background(SiriusColors.Dark)
                .border(1.5.dp, SiriusColors.Dark, shape),
        )
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            visibleDates.forEachIndexed { index, date ->
                val selected = index == selectedIndex
                val weekdayColor by animateColorAsState(
                    targetValue = if (selected) Color.White.copy(alpha = 0.68f) else SiriusColors.Muted,
                    animationSpec = appTween(durationMillis = 150),
                    label = "dayWeekdayColor",
                )
                val dayColor by animateColorAsState(
                    targetValue = if (selected) Color.White else SiriusColors.Ink,
                    animationSpec = appTween(durationMillis = 150),
                    label = "dayNumberColor",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { onSelect(date) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    WireText(
                        text = weekdayShort(date),
                        size = if (compact) 10.5.sp else 11.5.sp,
                        lineHeight = if (compact) 12.5.sp else 13.5.sp,
                        weight = FontWeight.Medium,
                        color = weekdayColor,
                    )
                    Spacer(Modifier.height(1.dp))
                    WireText(
                        text = date.takeLast(2).trimStart('0'),
                        size = if (compact) 17.sp else 19.sp,
                        lineHeight = if (compact) 19.sp else 21.sp,
                        weight = FontWeight.Bold,
                        color = dayColor,
                    )
                }
            }
        }
    }
}

private data class ScheduleRowModel(
    val entry: ScheduleEntry,
    val hasSwitch: Boolean = false,
    val choiceGroupKey: String? = null,
    val ratingSession: SessionItem? = null,
)

private sealed interface CascadeCell<out T> {
    data class Item<T>(val value: T) : CascadeCell<T>
    data object Empty : CascadeCell<Nothing>
}

private data class CascadeSlotTarget<T>(
    val contentKey: Any,
    val index: Int,
    val cell: CascadeCell<T>?,
)

@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
private fun <T> ScheduleCascadeList(
    items: List<T>,
    contentKey: Any,
    spacing: Dp,
    emptyTitle: String,
    content: @Composable (T) -> Unit,
) {
    val density = LocalDensity.current
    val liftPx = with(density) { 9.dp.roundToPx() }
    val exitMs = 130
    val enterMs = 140
    val staggerMs = 20
    val capacity = maxOf(16, items.size)
    val targetCells: List<CascadeCell<T>?> = if (items.isEmpty()) {
        listOf(CascadeCell.Empty)
    } else {
        items.map { CascadeCell.Item(it) }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        for (index in 0 until capacity) {
            key(index) {
                val target = CascadeSlotTarget(
                    contentKey = contentKey,
                    index = index,
                    cell = targetCells.getOrNull(index),
                )
                AnimatedContent(
                    targetState = target,
                    contentKey = { slot -> if (slot.cell == null) "empty" else slot.contentKey },
                    transitionSpec = {
                        val exitDelay = index * staggerMs
                        val hasOld = initialState.cell != null
                        val enterDelay = exitDelay + if (hasOld) exitMs else 0
                        val enterSpec = tween<IntOffset>(
                            durationMillis = enterMs,
                            delayMillis = enterDelay,
                            easing = AppEaseInOut,
                        )
                        val exitSpec = tween<IntOffset>(
                            durationMillis = exitMs,
                            delayMillis = exitDelay,
                            easing = AppEaseInOut,
                        )
                        (
                            fadeIn(tween(enterMs, enterDelay, AppEaseInOut)) +
                                slideInVertically(enterSpec) { liftPx }
                            ) togetherWith (
                            fadeOut(tween(exitMs, exitDelay, AppEaseInOut)) +
                                slideOutVertically(exitSpec) { -liftPx }
                            )
                    },
                    label = "scheduleCascadeSlot$index",
                ) { slot ->
                    when (val cell = slot.cell) {
                        is CascadeCell.Item -> Box(
                            modifier = Modifier.fillMaxWidth().padding(bottom = spacing),
                        ) {
                            content(cell.value)
                        }
                        CascadeCell.Empty -> Box(
                            modifier = Modifier.fillMaxWidth().padding(bottom = spacing),
                        ) {
                            EmptyState(title = emptyTitle)
                        }
                        null -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleBody(state: AppState, date: String, compact: Boolean) {
    val isProgram = state.scheduleTab != 0
    val me = state.profile?.id.orEmpty()
    val personalGroups = if (!isProgram) {
        remember(state.sessions, state.favorites, state.meetings, state.people, date, me) {
            buildPersonalScheduleGroups(state, date, me)
        }
    } else {
        emptyList()
    }
    val personalDisplayed = if (!isProgram) {
        personalGroups.map { group ->
            val selectedKey = state.scheduleChoices[group.key]
            group to (group.options.firstOrNull { it.key == selectedKey } ?: group.options.first())
        }
    } else {
        emptyList()
    }
    var nowMs by remember { mutableStateOf(currentMoscowMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            nowMs = currentMoscowMillis()
        }
    }
    var choiceGroupKey by remember { mutableStateOf<String?>(null) }
    var filtersOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.scheduleTab) {
        choiceGroupKey = null
        filtersOpen = false
    }

    val query = state.scheduleProgramQuery
    val filterCategory = state.scheduleProgramCategory
    val filterRoom = state.scheduleProgramRoom
    val favoritesOnly = state.scheduleProgramFavoritesOnly
    val favoriteIds = state.favoriteSessionIds
    val categories = remember(state.sessions) {
        state.sessions.map { it.category }.filter { it.isNotBlank() }.distinct()
    }
    val rooms = remember(state.sessions) {
        state.sessions
            .map { MapVenueData.zoneForRoom(it.room, it.kind, it.category) }
            .distinctBy { it.id }
            .sortedWith(compareBy<MapZone>({ it.number ?: 999 }, { it.name }))
            .map { it.name }
    }
    val programSessions = if (isProgram) {
        remember(
            state.sessions,
            date,
            state.scheduleProgramQuery,
            state.scheduleProgramCategory,
            state.scheduleProgramRoom,
            favoritesOnly,
            favoriteIds,
        ) {
            val q = query.trim()
            state.sessions
                .filter { it.date == date }
                .filter { filterCategory == null || it.category == filterCategory }
                .filter { filterRoom == null || MapVenueData.zoneForRoom(it.room, it.kind, it.category).name == filterRoom }
                .filter { !favoritesOnly || it.id in favoriteIds }
                .filter {
                    q.isBlank() || listOf(it.title, it.room, it.speakerLine, it.category, it.description)
                        .any { value -> value.contains(q, ignoreCase = true) }
                }
                .sortedWith(compareBy<SessionItem> { it.startTime }.thenBy { it.title })
        }
    } else {
        emptyList()
    }

    if (isProgram) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchField(
                value = query,
                onValueChange = { state.scheduleProgramQuery = it },
                placeholder = if (compact) "Тема или спикер" else "Тема, зал или спикер",
                modifier = Modifier.weight(1f),
                minHeight = 44.dp,
            )
            val activeFilters = (if (filterCategory != null) 1 else 0) +
                (if (filterRoom != null) 1 else 0) +
                (if (favoritesOnly) 1 else 0)
            PillButton(
                text = if (activeFilters > 0) "Фильтр ($activeFilters)" else "Фильтр",
                onClick = { filtersOpen = true },
                modifier = Modifier.width(
                    if (compact) (if (activeFilters > 0) 92.dp else 76.dp)
                    else (if (activeFilters > 0) 100.dp else 82.dp),
                ),
                height = 44.dp,
                horizontalPadding = 10.dp,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(if (compact) 11.dp else 13.dp))
    }

    val rows: List<ScheduleRowModel> = if (isProgram) {
        programSessions.map { session ->
            ScheduleRowModel(
                entry = ScheduleEntry(
                    key = session.id,
                    start = session.startTime,
                    end = session.endTime,
                    title = session.title,
                    tag = session.primaryDirection,
                    meta = listOf(
                        session.room.takeIf { it.isNotBlank() },
                        session.speakerLine.takeIf { it.isNotBlank() },
                    ).filterNotNull().joinToString(", "),
                    isMeeting = false,
                    meetingStatus = null,
                    personName = null,
                    sessionId = session.id,
                    meetingId = null,
                ),
            )
        }
    } else {
        personalDisplayed.map { (group, entry) ->
            val session = entry.sessionId?.let { id -> state.sessions.firstOrNull { it.id == id } }
            val ended = !entry.isMeeting && session != null &&
                (parseMoscowDateTimeMillis(session.date, session.endTime)?.let { it <= nowMs } == true)
            ScheduleRowModel(
                entry = entry,
                hasSwitch = group.options.size > 1,
                choiceGroupKey = group.key,
                ratingSession = if (ended) session else null,
            )
        }
    }
    val emptyTitle = if (isProgram) {
        val hasDaySessions = state.sessions.any { it.date == date }
        if (hasDaySessions) "Ничего не найдено" else "На этот день событий нет"
    } else {
        "На этот день событий нет"
    }
    val scheduleKey = "tab=${state.scheduleTab}:date=$date"

    ScheduleCascadeList(
        items = rows,
        contentKey = scheduleKey,
        spacing = if (compact) 12.dp else 14.dp,
        emptyTitle = emptyTitle,
    ) { row ->
        ScheduleTimelineRow(
            state = state,
            entry = row.entry,
            compact = compact,
            hasSwitch = row.hasSwitch,
            ratingSession = row.ratingSession,
            onClick = {
                if (row.entry.isMeeting) row.entry.meetingId?.let(state::openMeeting)
                else row.entry.sessionId?.let(state::openSession)
            },
            onSwitch = { row.choiceGroupKey?.let { choiceGroupKey = it } },
        )
    }

    val choiceGroup = choiceGroupKey?.let { keyValue ->
        personalGroups.firstOrNull { it.key == keyValue }
    }
    choiceGroup?.let { group ->
        val selectedKey = state.scheduleChoices[group.key] ?: group.options.first().key
        WireBottomSheet(onDismiss = { choiceGroupKey = null }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    WireText(
                        text = "Мероприятие на ${group.options.first().start}",
                        size = 19.sp,
                        lineHeight = 23.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                    )
                    WireText(
                        text = "Выберите одно событие на это время",
                        size = 12.5.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                CloseButton(onClick = { choiceGroupKey = null })
            }
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                group.options.forEach { option ->
                    val selected = option.key == selectedKey
                    val shape = SiriusShape
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (selected) SiriusColors.TealTint else SiriusColors.Surface)
                            .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.Line, shape)
                            .clickable {
                                state.scheduleChoices[group.key] = option.key
                                choiceGroupKey = null
                                state.showEventSelected(option.isMeeting)
                            }
                            .padding(13.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(SiriusShape)
                                .background(if (selected) SiriusColors.TealDark else SiriusColors.Surface)
                                .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.LineStrong, SiriusShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = WireIcons.Check,
                                    contentDescription = "Выбрано",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            WireText(
                                text = option.title,
                                size = 14.5.sp,
                                lineHeight = 18.5.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (option.meta.isNotBlank()) {
                                WireText(
                                    text = option.meta,
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (filtersOpen) {
        WireBottomSheet(onDismiss = { filtersOpen = false }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Фильтры программы",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { filtersOpen = false })
            }
            Spacer(Modifier.height(18.dp))
            WireText("Тип", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChips(
                options = listOf<String?>(null) + categories,
                selected = filterCategory,
                allLabel = "Все",
                onSelect = { state.scheduleProgramCategory = it },
            )
            Spacer(Modifier.height(14.dp))
            WireText("Зал", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChips(
                options = listOf<String?>(null) + rooms,
                selected = filterRoom,
                allLabel = "Все",
                onSelect = { state.scheduleProgramRoom = it },
            )
            Spacer(Modifier.height(14.dp))
            WireText("Избранное", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChips(
                options = listOf<String?>(null, "В избранном"),
                selected = if (favoritesOnly) "В избранном" else null,
                allLabel = "Все",
                onSelect = { state.scheduleProgramFavoritesOnly = it != null },
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiriusButton(
                    text = "Сбросить",
                    onClick = {
                        state.scheduleProgramCategory = null
                        state.scheduleProgramRoom = null
                        state.scheduleProgramFavoritesOnly = false
                    },
                    kind = SiriusButtonKind.Secondary,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
                SiriusButton(
                    text = "Применить",
                    onClick = { filtersOpen = false },
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            }
        }
    }
}

@Composable
private fun PersonalSchedule(state: AppState, date: String, compact: Boolean) {
    val me = state.profile?.id.orEmpty()
    val groups = remember(state.sessions, state.favorites, state.meetings, state.people, date, me) {
        buildPersonalScheduleGroups(state, date, me)
    }
    var nowMs by remember { mutableStateOf(currentMoscowMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            nowMs = currentMoscowMillis()
        }
    }
    var choiceGroup by remember { mutableStateOf<ScheduleGroup?>(null) }
    val displayed = groups.map { group ->
        val selectedKey = state.scheduleChoices[group.key]
        group to (group.options.firstOrNull { it.key == selectedKey } ?: group.options.first())
    }

    if (displayed.isEmpty()) {
        EmptyState(
            title = "На этот день событий нет",
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 14.dp)) {
            displayed.forEach { (group, entry) ->
                val session = entry.sessionId?.let { id -> state.sessions.firstOrNull { it.id == id } }
                val ended = !entry.isMeeting && session != null &&
                    (parseMoscowDateTimeMillis(session.date, session.endTime)?.let { it <= nowMs } == true)
                ScheduleTimelineRow(
                    state = state,
                    entry = entry,
                    compact = compact,
                    hasSwitch = group.options.size > 1,
                    ratingSession = if (ended) session else null,
                    onClick = {
                        if (entry.isMeeting) entry.meetingId?.let(state::openMeeting)
                        else entry.sessionId?.let(state::openSession)
                    },
                    onSwitch = { choiceGroup = group },
                )
            }
        }
    }

    choiceGroup?.let { group ->
        val selectedKey = state.scheduleChoices[group.key] ?: group.options.first().key
        WireBottomSheet(onDismiss = { choiceGroup = null }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    WireText(
                        text = "Мероприятие на ${group.options.first().start}",
                        size = 19.sp,
                        lineHeight = 23.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                    )
                    WireText(
                        text = "Выберите одно событие на это время",
                        size = 12.5.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                CloseButton(onClick = { choiceGroup = null })
            }
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                group.options.forEach { option ->
                    val selected = option.key == selectedKey
                    val shape = SiriusShape
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (selected) SiriusColors.TealTint else SiriusColors.Surface)
                            .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.Line, shape)
                            .clickable {
                                state.scheduleChoices[group.key] = option.key
                                choiceGroup = null
                                state.showEventSelected(option.isMeeting)
                            }
                            .padding(13.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(SiriusShape)
                                .background(if (selected) SiriusColors.TealDark else SiriusColors.Surface)
                                .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.LineStrong, SiriusShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = WireIcons.Check,
                                    contentDescription = "Выбрано",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            WireText(
                                text = option.title,
                                size = 14.5.sp,
                                lineHeight = 18.5.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (option.meta.isNotBlank()) {
                                WireText(
                                    text = option.meta,
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class ScheduleGroup(val key: String, val options: List<ScheduleEntry>)

private fun clockMinutes(value: String): Int? {
    val parts = value.trim().split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return hour * 60 + minute
}

private fun entriesOverlap(a: ScheduleEntry, b: ScheduleEntry): Boolean {
    val aStart = clockMinutes(a.start) ?: return false
    val bStart = clockMinutes(b.start) ?: return false
    val aEnd = clockMinutes(a.end) ?: (aStart + 30)
    val bEnd = clockMinutes(b.end) ?: (bStart + 30)
    return aStart < bEnd && bStart < aEnd
}

private fun buildPersonalScheduleGroups(state: AppState, date: String, me: String): List<ScheduleGroup> {
    val sessionEntries = state.sessions
        .filter { it.date == date && it.scheduled }
        .map { session ->
            ScheduleEntry(
                key = "session-" + session.id,
                start = session.startTime,
                end = session.endTime,
                title = session.title,
                tag = session.primaryDirection,
                meta = listOf(
                    session.room.takeIf { it.isNotBlank() },
                    session.speakerLine.takeIf { it.isNotBlank() },
                ).filterNotNull().joinToString(", "),
                isMeeting = false,
                meetingStatus = null,
                personName = null,
                sessionId = session.id,
                meetingId = null,
            )
        }
    val meetingEntries = state.meetings
        .filter {
            it.status == "accepted" && it.startsAt.take(10) == date &&
                (it.ownerId == me || it.personId == me)
        }
        .map { meeting ->
            val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
            val other = state.people.firstOrNull { it.id == otherId }
            ScheduleEntry(
                key = "meeting-" + meeting.id,
                start = meeting.startClock,
                end = meeting.endClock,
                title = meeting.title,
                tag = "",
                meta = listOf(
                    other?.name,
                    meeting.location.takeIf { it.isNotBlank() },
                ).filterNotNull().joinToString(", "),
                isMeeting = true,
                meetingStatus = meeting.status,
                personName = other?.name,
                sessionId = null,
                meetingId = meeting.id,
                avatarUrl = other?.avatarUrl,
            )
        }
    val candidates = (sessionEntries + meetingEntries).sortedWith(
        compareBy<ScheduleEntry> { clockMinutes(it.start) ?: Int.MAX_VALUE }
            .thenBy { if (it.isMeeting) 1 else 0 }
            .thenBy { it.title },
    )
    val clusters = mutableListOf<MutableList<ScheduleEntry>>()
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
                compareBy<ScheduleEntry> { clockMinutes(it.start) ?: Int.MAX_VALUE }
                    .thenBy { if (it.isMeeting) 1 else 0 }
                    .thenBy { it.title },
            )
            ScheduleGroup(
                key = date + "#" + sorted.joinToString("|") { it.key },
                options = sorted,
            )
        }
        .sortedBy { clockMinutes(it.options.first().start) ?: Int.MAX_VALUE }
}

@Composable
private fun ProgramSchedule(state: AppState, date: String, compact: Boolean) {
    var filtersOpen by remember { mutableStateOf(false) }
    val query = state.scheduleProgramQuery
    val filterCategory = state.scheduleProgramCategory
    val filterRoom = state.scheduleProgramRoom
    val favoritesOnly = state.scheduleProgramFavoritesOnly
    val favoriteIds = state.favoriteSessionIds

    val categories = remember(state.sessions) {
        state.sessions.map { it.category }.filter { it.isNotBlank() }.distinct()
    }
    val rooms = remember(state.sessions) {
        state.sessions
            .map { MapVenueData.zoneForRoom(it.room, it.kind, it.category) }
            .distinctBy { it.id }
            .sortedWith(compareBy<MapZone>({ it.number ?: 999 }, { it.name }))
            .map { it.name }
    }
    val sessions = remember(
        state.sessions,
        date,
        state.scheduleProgramQuery,
        state.scheduleProgramCategory,
        state.scheduleProgramRoom,
        favoritesOnly,
        favoriteIds,
    ) {
        val q = query.trim()
        state.sessions
            .filter { it.date == date }
            .filter { filterCategory == null || it.category == filterCategory }
            .filter { filterRoom == null || MapVenueData.zoneForRoom(it.room, it.kind, it.category).name == filterRoom }
            .filter { !favoritesOnly || it.id in favoriteIds }
            .filter {
                q.isBlank() || listOf(it.title, it.room, it.speakerLine, it.category, it.description)
                    .any { value -> value.contains(q, ignoreCase = true) }
            }
            .sortedWith(compareBy<SessionItem> { it.startTime }.thenBy { it.title })
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchField(
            value = query,
            onValueChange = { state.scheduleProgramQuery = it },
            placeholder = if (compact) "Тема или спикер" else "Тема, зал или спикер",
            modifier = Modifier.weight(1f),
            minHeight = 44.dp,
        )
        val activeFilters = (if (filterCategory != null) 1 else 0) +
            (if (filterRoom != null) 1 else 0) +
            (if (favoritesOnly) 1 else 0)
        PillButton(
            text = if (activeFilters > 0) "Фильтр ($activeFilters)" else "Фильтр",
            onClick = { filtersOpen = true },
            modifier = Modifier.width(
                if (compact) (if (activeFilters > 0) 92.dp else 76.dp)
                else (if (activeFilters > 0) 100.dp else 82.dp),
            ),
            height = 44.dp,
            horizontalPadding = 10.dp,
            fontSize = 12.sp,
        )
    }
    Spacer(Modifier.height(if (compact) 11.dp else 13.dp))
    if (sessions.isEmpty()) {
        val hasDaySessions = state.sessions.any { it.date == date }
        EmptyState(
            title = if (hasDaySessions) "Ничего не найдено" else "На этот день событий нет",
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 14.dp)) {
            sessions.forEach { session ->
                val entry = ScheduleEntry(
                    key = session.id,
                    start = session.startTime,
                    end = session.endTime,
                    title = session.title,
                    tag = session.primaryDirection,
                    meta = listOf(
                        session.room.takeIf { it.isNotBlank() },
                        session.speakerLine.takeIf { it.isNotBlank() },
                    ).filterNotNull().joinToString(", "),
                    isMeeting = false,
                    meetingStatus = null,
                    personName = null,
                    sessionId = session.id,
                    meetingId = null,
                )
                ScheduleTimelineRow(
                    state = state,
                    entry = entry,
                    compact = compact,
                    hasSwitch = false,
                    onClick = { state.openSession(session.id) },
                    onSwitch = {},
                )
            }
        }
    }

    if (filtersOpen) {
        WireBottomSheet(onDismiss = { filtersOpen = false }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Фильтры программы",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { filtersOpen = false })
            }
            Spacer(Modifier.height(18.dp))
            WireText("Тип", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChips(
                options = listOf<String?>(null) + categories,
                selected = filterCategory,
                allLabel = "Все",
                onSelect = { state.scheduleProgramCategory = it },
            )
            Spacer(Modifier.height(14.dp))
            WireText("Зал", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChips(
                options = listOf<String?>(null) + rooms,
                selected = filterRoom,
                allLabel = "Все",
                onSelect = { state.scheduleProgramRoom = it },
            )
            Spacer(Modifier.height(14.dp))
            WireText("Избранное", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChips(
                options = listOf<String?>(null, "В избранном"),
                selected = if (favoritesOnly) "В избранном" else null,
                allLabel = "Все",
                onSelect = { state.scheduleProgramFavoritesOnly = it != null },
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiriusButton(
                    text = "Сбросить",
                    onClick = {
                        state.scheduleProgramCategory = null
                        state.scheduleProgramRoom = null
                        state.scheduleProgramFavoritesOnly = false
                    },
                    kind = SiriusButtonKind.Secondary,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
                SiriusButton(
                    text = "Применить",
                    onClick = { filtersOpen = false },
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            }
        }
    }
}

@Composable
private fun FilterChips(
    options: List<String?>,
    selected: String?,
    allLabel: String,
    onSelect: (String?) -> Unit,
) {
    FilterChipFlow(options = options, selected = selected, allLabel = allLabel, onSelect = onSelect)
}

@Composable
private fun ScheduleTimelineRow(
    state: AppState,
    entry: ScheduleEntry,
    compact: Boolean,
    hasSwitch: Boolean,
    ratingSession: SessionItem? = null,
    onClick: () -> Unit,
    onSwitch: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScheduleTimeBlock(
            start = entry.start,
            end = entry.end,
            compact = compact,
        )
        Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
        Box(
            modifier = Modifier
                .width(if (compact) 3.dp else 4.dp)
                .fillMaxHeight()
                .clip(SiriusShape)
                .background(SiriusColors.Accent),
        )
        Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
        AppCard(
            onClick = onClick,
            modifier = Modifier.weight(1f),
            padding = PaddingValues(if (compact) 14.dp else 17.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (entry.isMeeting) {
                        WireStatus(text = "Принята", tone = WireStatusTone.Ok)
                        Spacer(Modifier.height(5.dp))
                    }
                    WireText(
                        text = entry.title,
                        size = if (compact) 14.5.sp else 15.5.sp,
                        lineHeight = if (compact) 18.sp else 19.5.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                    if (entry.isMeeting) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!entry.avatarUrl.isNullOrBlank()) {
                                RemotePhoto(url = entry.avatarUrl, size = 32.dp)
                            } else {
                                Avatar(
                                    name = entry.personName.orEmpty().ifBlank { "Участник" },
                                    size = 32.dp,
                                    fontSize = 11,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            WireText(
                                text = entry.meta,
                                size = if (compact) 11.5.sp else 12.sp,
                                lineHeight = if (compact) 15.sp else 16.sp,
                                color = SiriusColors.Muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        WireText(
                            text = entry.meta,
                            size = if (compact) 11.5.sp else 12.sp,
                            lineHeight = if (compact) 15.sp else 16.sp,
                            color = SiriusColors.Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (hasSwitch) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(if (compact) 34.dp else 36.dp)
                            .clip(SiriusShape)
                            .background(SiriusColors.Surface)
                            .border(1.5.dp, SiriusColors.Line, SiriusShape)
                            .clickable(onClick = onSwitch),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.ChevronDown,
                            contentDescription = "Выбрать мероприятие",
                            tint = SiriusColors.TealDark,
                            modifier = Modifier.size(18.dp).rotate(-90f),
                        )
                    }
                }
            }
            if (ratingSession != null) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                Spacer(Modifier.height(10.dp))
                PastSessionRatingBlock(state = state, session = ratingSession, compact = compact)
            }
        }
    }
}

@Composable
private fun PastSessionRatingBlock(
    state: AppState,
    session: SessionItem,
    compact: Boolean,
) {
    val summary = state.sessionRatingsMap[session.id]
    LaunchedEffect(session.id) { state.loadSessionRating(session.id) }
    var draftStars by remember(session.id) { mutableStateOf(0) }
    var draftComment by remember(session.id) { mutableStateOf("") }
    var edited by remember(session.id) { mutableStateOf(false) }
    LaunchedEffect(summary?.myStars, summary?.myComment) {
        if (!edited && summary != null) {
            draftStars = summary.myStars ?: 0
            draftComment = summary.myComment
        }
    }
    val activeStars = if (edited) draftStars else (summary?.myStars ?: 0)
    val activeComment = if (edited) draftComment else (summary?.myComment ?: "")
    Column(Modifier.fillMaxWidth()) {
        WireText(
            text = "Оцените прошедшую сессию",
            size = if (compact) 12.sp else 12.5.sp,
            lineHeight = if (compact) 15.sp else 16.sp,
            weight = FontWeight.SemiBold,
            color = SiriusColors.Ink,
        )
        Spacer(Modifier.height(5.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            (1..5).forEach { value ->
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(SiriusShape)
                        .clickable {
                            if (!edited) draftComment = summary?.myComment.orEmpty()
                            edited = true
                            draftStars = value
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (value <= activeStars) WireIcons.StarFilled else WireIcons.Star,
                        contentDescription = "Оценка $value из 5",
                        tint = if (value <= activeStars) SiriusColors.TealDark else SiriusColors.LineStrong,
                        modifier = Modifier.size(23.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp, max = 70.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.SoftBg)
                    .border(1.5.dp, SiriusColors.Line, SiriusShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (activeComment.isEmpty()) {
                    WireText(
                        text = "Комментарий (по желанию)",
                        size = 12.5.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Placeholder,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                BasicTextField(
                    value = activeComment,
                    onValueChange = { text ->
                        if (!edited) draftStars = summary?.myStars ?: 0
                        edited = true
                        draftComment = text.take(600)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                    textStyle = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        color = SiriusColors.Ink,
                    ),
                    cursorBrush = SolidColor(SiriusColors.Teal),
                )
            }
            Spacer(Modifier.width(8.dp))
            val canSend = activeStars in 1..5
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(SiriusShape)
                    .background(if (canSend) SiriusColors.Dark else SiriusColors.SoftBg)
                    .border(
                        1.5.dp,
                        if (canSend) SiriusColors.Dark else SiriusColors.Line,
                        SiriusShape,
                    )
                    .clickable(enabled = canSend) {
                        state.rateSession(session.id, activeStars, activeComment)
                        edited = false
                        draftStars = activeStars
                        draftComment = activeComment
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Check,
                    contentDescription = "Отправить оценку",
                    tint = if (canSend) Color.White else SiriusColors.Muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionDetailScreen(state: AppState, sessionId: String) {
    val session = state.sessions.firstOrNull { it.id == sessionId }
    val favorite = sessionId in state.favoriteSessionIds
    val scheduled = session?.scheduled == true
    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        SharedHeader(state)
        DetailTopBar(
            title = "Сессия",
            onBack = { state.handleBack() },
            applyStatusBarsPadding = false,
        )
        if (session == null) {
            EmptyState(title = "Сессия не найдена", text = "Возможно, она была удалена из программы.")
            return@Column
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            val directions = session.tags.ifEmpty { listOfNotNull(session.category.takeIf { it.isNotBlank() }) }
            if (directions.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    directions.forEach { Tag(it.uppercase()) }
                }
            }
            WireText(
                text = session.title,
                size = 28.sp,
                lineHeight = 30.sp,
                weight = FontWeight.ExtraBold,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
            WireText(
                text = listOf(
                    formatDayMonth(session.date),
                    session.timeRange.takeIf { it.isNotBlank() },
                    session.room.takeIf { it.isNotBlank() },
                ).filterNotNull().joinToString(", "),
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SiriusButton(
                    text = "На карте",
                    onClick = { state.openMapForSession(session) },
                    kind = SiriusButtonKind.Secondary,
                    height = 48.dp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(SiriusShape)
                        .background(if (favorite) SiriusColors.Dark else SiriusColors.Surface)
                        .border(
                            1.5.dp,
                            if (favorite) SiriusColors.Dark else SiriusColors.LineStrong,
                            SiriusShape,
                        )
                        .clickable { state.toggleFavorite(session.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Heart,
                        contentDescription = if (favorite) "Убрать из избранного" else "В избранное",
                        tint = if (favorite) Color.White else SiriusColors.Ink,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(SiriusShape)
                        .background(if (scheduled) SiriusColors.TealTint else SiriusColors.Surface)
                        .border(
                            1.5.dp,
                            if (scheduled) SiriusColors.TealDark else SiriusColors.LineStrong,
                            SiriusShape,
                        )
                        .clickable { state.toggleSessionScheduled(session.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (scheduled) WireIcons.CalendarCross else WireIcons.CalendarPlus,
                        contentDescription = if (scheduled) "Убрать из расписания" else "Добавить в расписание",
                        tint = if (scheduled) SiriusColors.TealDark else SiriusColors.Ink,
                        modifier = Modifier.size(23.dp),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            WireText("О сессии", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
            Spacer(Modifier.height(7.dp))
            WireText(
                text = session.description.ifBlank { "Описание сессии появится позже." },
                size = 14.5.sp,
                lineHeight = 21.sp,
                color = SiriusColors.Muted,
            )
            if (session.speakers.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                WireText("Спикеры", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                Spacer(Modifier.height(9.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    session.speakers.forEach { speakerName ->
                        val person = state.people.firstOrNull {
                            it.name.equals(speakerName.trim(), ignoreCase = true) ||
                                it.name.contains(speakerName.trim(), ignoreCase = true)
                        }
                        SpeakerRow(person = person, fallbackName = speakerName) {
                            state.openSpeaker(speakerName, person?.id)
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun SpeakerRow(person: Person?, fallbackName: String, onClick: () -> Unit) {
    AppCard(
        onClick = if (person != null) onClick else null,
        padding = PaddingValues(if (person != null) 13.dp else 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (person != null) {
                if (person.avatarUrl.isNotBlank()) {
                    RemotePhoto(url = person.avatarUrl, size = 48.dp)
                } else {
                    Avatar(person.name, size = 48.dp, fontSize = 14)
                }
            } else {
                Avatar(fallbackName, size = 48.dp, fontSize = 14)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = person?.name ?: fallbackName,
                    size = 15.5.sp,
                    lineHeight = 19.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (person != null) {
                    val subtitle = listOf(person.position, person.company).filter { it.isNotBlank() }.joinToString(", ")
                    if (subtitle.isNotBlank()) {
                        WireText(
                            text = subtitle,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            color = SiriusColors.Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            if (person != null) {
                Spacer(Modifier.width(8.dp))
                WireText("→", size = 14.sp, lineHeight = 17.sp, color = SiriusColors.Muted, softWrap = false)
            }
        }
    }
}
