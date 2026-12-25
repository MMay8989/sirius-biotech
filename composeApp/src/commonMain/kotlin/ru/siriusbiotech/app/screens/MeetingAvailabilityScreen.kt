package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.MssAnimatedChevron
import ru.siriusbiotech.app.design.MssBottomSheetScrimAndPanel
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssExpandableCardContent
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Public Models for 3-Day (20–22 May 2027) Meeting Availability
// ---------------------------------------------------------------------------

data class SummitAvailabilityDay(
    val dateIso: String,
    val shortLabel: String,
    val fullLabel: String,
)

data class AvailabilityIntervalUi(
    val dateIso: String,
    val startClock: String,
    val endClock: String,
)

data class MeetingAvailabilityResult(
    val slotsByDate: Map<String, Set<String>>,
    val mergedIntervals: List<AvailabilityIntervalUi>,
    val dailyMeetingCap: Int,
    val unavailableAll: Boolean = mergedIntervals.isEmpty(),
)

val SUMMIT_AVAILABILITY_DAYS: List<SummitAvailabilityDay> = listOf(
    SummitAvailabilityDay("2027-05-20", "20 мая", "Чт, 20 мая 2027"),
    SummitAvailabilityDay("2027-05-21", "21 мая", "Пт, 21 мая 2027"),
    SummitAvailabilityDay("2027-05-22", "22 мая", "Сб, 22 мая 2027"),
)

private val SUMMIT_AVAILABILITY_DAYS_EN: List<SummitAvailabilityDay> = listOf(
    SummitAvailabilityDay("2027-05-20", "May 20", "Thu, May 20, 2027"),
    SummitAvailabilityDay("2027-05-21", "May 21", "Fri, May 21, 2027"),
    SummitAvailabilityDay("2027-05-22", "May 22", "Sat, May 22, 2027"),
)

/**
 * 20 thirty-minute meeting slots spanning 09:00..18:30 МСК (ending 19:00),
 * aligned 1:1 with `BOOKING_TIME_SLOTS`.
 */
val AVAILABILITY_30_MIN_SLOTS: List<String> = (0 until 20).map { index ->
    val startMins = 9 * 60 + index * 30
    formatClockMins(startMins)
}

/**
 * 21 boundary ticks (09:00 .. 19:00 in 30-min steps) for MSS dual-wheel IntervalPicker.
 */
private val INTERVAL_BOUNDARY_TIMES: List<String> = AVAILABILITY_30_MIN_SLOTS + "19:00"
private val DAY_WEEKDAYS_RU: List<String> = listOf("Чт", "Пт", "Сб")
private val DAY_WEEKDAYS_EN: List<String> = listOf("Thu", "Fri", "Sat")
private val MORNING_SLOTS: Set<String> = AVAILABILITY_30_MIN_SLOTS.filter { it < "13:00" }.toSet()
private val AFTERNOON_SLOTS: Set<String> = AVAILABILITY_30_MIN_SLOTS.filter { it >= "13:00" }.toSet()
private val LUNCH_BREAK_SLOTS: Set<String> = setOf("13:00", "13:30")
private val ALL_DAY_SLOTS: Set<String> = AVAILABILITY_30_MIN_SLOTS.toSet()
private val DAILY_CAP_OPTIONS: List<Int> = listOf(4, 6, 8)

/**
 * Exact `MeetingsIntervalsSettings$Status` states from decompiled MSS (`MeetingsIntervalsSettingsModel.kt`).
 */
private enum class DayAvailabilityStatus {
    EMPTY,
    FULL,
    DEFAULT_FULL,
    CUSTOM,
}

private enum class AvailabilityAlertKind {
    DISCARD_CHANGES,
    APPLY_TO_ALL_DAYS,
    TOO_LITTLE_TIME,
}

private data class IntervalPickerEditorState(
    val dateIso: String,
    val dayTitle: String,
    val editingInterval: AvailabilityIntervalUi?,
    val initialStartClock: String,
    val initialEndClock: String,
)

private fun formatClockMins(totalMins: Int): String =
    "${(totalMins / 60).toString().padStart(2, '0')}:${(totalMins % 60).toString().padStart(2, '0')}"

private fun slotEndClock(startClock: String): String {
    val parts = startClock.split(':')
    val h = parts.getOrNull(0)?.toIntOrNull() ?: 9
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return formatClockMins(h * 60 + m + 30)
}

private fun slotsInRange(startClock: String, endClock: String): Set<String> {
    val from = if (startClock <= endClock) startClock else endClock
    val to = if (startClock <= endClock) endClock else startClock
    if (from == to) return emptySet()
    return AVAILABILITY_30_MIN_SLOTS.filter { slot -> slot >= from && slot < to }.toSet()
}

private fun mergeDaySlotsToIntervals(
    dateIso: String,
    selectedSlots: Set<String>,
): List<AvailabilityIntervalUi> {
    val result = ArrayList<AvailabilityIntervalUi>()
    var rangeStart: String? = null
    var rangeEnd: String? = null
    for (slot in AVAILABILITY_30_MIN_SLOTS) {
        if (slot in selectedSlots) {
            if (rangeStart == null) {
                rangeStart = slot
            }
            rangeEnd = slotEndClock(slot)
        } else if (rangeStart != null && rangeEnd != null) {
            result.add(AvailabilityIntervalUi(dateIso, rangeStart, rangeEnd))
            rangeStart = null
            rangeEnd = null
        }
    }
    if (rangeStart != null && rangeEnd != null) {
        result.add(AvailabilityIntervalUi(dateIso, rangeStart, rangeEnd))
    }
    return result
}

/**
 * Merges contiguous 30-min slot start clocks per date into clean intervals for backend sync.
 */
fun mergeAvailabilitySlotsToIntervals(
    slotsByDate: Map<String, Set<String>>,
): List<AvailabilityIntervalUi> {
    val result = ArrayList<AvailabilityIntervalUi>()
    for (day in SUMMIT_AVAILABILITY_DAYS) {
        result.addAll(mergeDaySlotsToIntervals(day.dateIso, slotsByDate[day.dateIso].orEmpty()))
    }
    return result
}

private fun computeDayStatus(
    selectedSlots: Set<String>,
    busySlots: Set<String>,
    userCustomized: Boolean,
): DayAvailabilityStatus {
    if (selectedSlots.isEmpty()) return DayAvailabilityStatus.EMPTY
    val fullPossible = ALL_DAY_SLOTS - busySlots
    val coversFullDay = fullPossible.isNotEmpty() && selectedSlots.containsAll(fullPossible)
    return when {
        coversFullDay && !userCustomized -> DayAvailabilityStatus.DEFAULT_FULL
        coversFullDay -> DayAvailabilityStatus.FULL
        else -> DayAvailabilityStatus.CUSTOM
    }
}

private fun suggestNewIntervalRange(
    selectedSlots: Set<String>,
    busySlots: Set<String>,
): Pair<String, String> {
    val taken = selectedSlots + busySlots
    val firstFreeIdx = AVAILABILITY_30_MIN_SLOTS.indexOfFirst { it !in taken }
    if (firstFreeIdx < 0) return "09:00" to "13:00"
    var endIdx = firstFreeIdx
    while (endIdx + 1 < AVAILABILITY_30_MIN_SLOTS.size &&
        (endIdx - firstFreeIdx + 1) < 4 &&
        AVAILABILITY_30_MIN_SLOTS[endIdx + 1] !in taken
    ) {
        endIdx++
    }
    val startClock = AVAILABILITY_30_MIN_SLOTS[firstFreeIdx]
    val endClock = slotEndClock(AVAILABILITY_30_MIN_SLOTS[endIdx])
    return startClock to endClock
}

private fun formatDuration(totalMinutes: Int, ru: Boolean): String {
    if (totalMinutes <= 0) return if (ru) "Нет интервалов" else "No intervals"
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return if (ru) {
        when {
            mins == 0 -> "$hours ч"
            hours == 0 -> "$mins мин"
            else -> "$hours ч $mins мин"
        }
    } else {
        when {
            mins == 0 -> "${hours}h"
            hours == 0 -> "${mins}m"
            else -> "${hours}h ${mins}m"
        }
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS `meetings_intervals_settings_*.xml` Screen
// ---------------------------------------------------------------------------

@Composable
fun MeetingAvailabilityScreen(
    initialSlotsByDate: Map<String, Set<String>> = mapOf(
        "2027-05-20" to MORNING_SLOTS,
        "2027-05-21" to ALL_DAY_SLOTS,
        "2027-05-22" to MORNING_SLOTS,
    ),
    busySlotsByDate: Map<String, Set<String>> = emptyMap(),
    initialDailyCap: Int = 6,
    saving: Boolean = false,
    onSave: (MeetingAvailabilityResult) -> Unit = {},
    onBack: () -> Unit = {},
    ru: Boolean = true,
    initialUnavailableAll: Boolean = false,
) {
    val localizedDays = if (ru) SUMMIT_AVAILABILITY_DAYS else SUMMIT_AVAILABILITY_DAYS_EN
    val dayWeekdays = if (ru) DAY_WEEKDAYS_RU else DAY_WEEKDAYS_EN
    val baselineSlots = remember(initialSlotsByDate, busySlotsByDate, initialUnavailableAll) {
        SUMMIT_AVAILABILITY_DAYS.associate { day ->
            if (initialUnavailableAll) {
                day.dateIso to emptySet()
            } else {
                val busy = busySlotsByDate[day.dateIso].orEmpty()
                day.dateIso to (initialSlotsByDate[day.dateIso].orEmpty() - busy)
            }
        }
    }
    val capOptions = remember(initialDailyCap) {
        if (initialDailyCap in DAILY_CAP_OPTIONS || initialDailyCap !in 1..50) {
            DAILY_CAP_OPTIONS
        } else {
            (DAILY_CAP_OPTIONS + initialDailyCap).sorted()
        }
    }
    val baselineDailyCap = remember(initialDailyCap) {
        initialDailyCap.coerceIn(1, 50).takeIf { initialDailyCap in 1..50 } ?: 6
    }

    var selectedDayIndex by remember { mutableIntStateOf(0) }
    var slotsByDate by remember(baselineSlots) { mutableStateOf(baselineSlots) }
    var savedBaselineSlots by remember(baselineSlots) { mutableStateOf(baselineSlots) }
    var dailyCap by remember(baselineDailyCap) { mutableIntStateOf(baselineDailyCap) }
    var savedBaselineDailyCap by remember(baselineDailyCap) { mutableIntStateOf(baselineDailyCap) }
    var hasConfiguredIntervals by remember(baselineSlots, initialUnavailableAll) {
        mutableStateOf(initialUnavailableAll || baselineSlots.values.all { it.isEmpty() })
    }

    // Remember last non-empty selection per day so toggling the MSS day switch OFF -> ON restores cleanly
    val lastNonEmptyByDay = remember(baselineSlots) {
        mutableStateMapOf<String, Set<String>>().apply {
            baselineSlots.forEach { (iso, slots) ->
                if (slots.isNotEmpty()) put(iso, slots)
            }
        }
    }

    // Expandable MSS cards state
    var slotsExpanded by remember { mutableStateOf(false) }
    var paramsExpanded by remember { mutableStateOf(false) }

    // Modal editors & dialogs matching MSS `d0.java` / `v.java`
    var intervalEditor by remember { mutableStateOf<IntervalPickerEditorState?>(null) }
    var activeAlert by remember { mutableStateOf<AvailabilityAlertKind?>(null) }
    var pendingSaveSlots by remember { mutableStateOf<Map<String, Set<String>>?>(null) }

    val daysListState = rememberLazyListState()
    val intervalsScrollState = rememberScrollState()
    val intervalsScrolled by remember {
        derivedStateOf { intervalsScrollState.value > 0 }
    }

    LaunchedEffect(selectedDayIndex) {
        daysListState.animateScrollToItem(selectedDayIndex.coerceIn(SUMMIT_AVAILABILITY_DAYS.indices))
    }

    val activeDay = localizedDays[selectedDayIndex.coerceIn(localizedDays.indices)]
    val activeDaySelected = slotsByDate[activeDay.dateIso].orEmpty()
    val activeDayBusy = busySlotsByDate[activeDay.dateIso].orEmpty()
    val activeDayIntervals = remember(activeDay.dateIso, activeDaySelected) {
        mergeDaySlotsToIntervals(activeDay.dateIso, activeDaySelected)
    }
    val activeDayStatus = remember(activeDaySelected, activeDayBusy, hasConfiguredIntervals) {
        computeDayStatus(activeDaySelected, activeDayBusy, hasConfiguredIntervals)
    }

    val hasUnsavedChanges = slotsByDate != savedBaselineSlots || dailyCap != savedBaselineDailyCap

    val sameScheduleAllDays = remember(slotsByDate, busySlotsByDate, activeDaySelected) {
        SUMMIT_AVAILABILITY_DAYS.all { day ->
            val busy = busySlotsByDate[day.dateIso].orEmpty()
            slotsByDate[day.dateIso].orEmpty() == (activeDaySelected - busy)
        }
    }

    val lunchBreakExcluded = remember(activeDaySelected) {
        activeDaySelected.isNotEmpty() && LUNCH_BREAK_SLOTS.none { it in activeDaySelected }
    }

    fun updateDaySlots(dateIso: String, newSlots: Set<String>) {
        val busy = busySlotsByDate[dateIso].orEmpty()
        val sanitized = newSlots - busy
        if (sanitized.isNotEmpty()) {
            lastNonEmptyByDay[dateIso] = sanitized
        }
        hasConfiguredIntervals = true
        slotsByDate = slotsByDate + (dateIso to sanitized)
    }

    fun applyActiveDayToAllDays(targetSlots: Set<String> = activeDaySelected): Map<String, Set<String>> {
        val updated = SUMMIT_AVAILABILITY_DAYS.associate { day ->
            val busy = busySlotsByDate[day.dateIso].orEmpty()
            val sanitized = targetSlots - busy
            if (sanitized.isNotEmpty()) {
                lastNonEmptyByDay[day.dateIso] = sanitized
            }
            day.dateIso to sanitized
        }
        hasConfiguredIntervals = true
        slotsByDate = updated
        return updated
    }

    fun commitSave(finalSlots: Map<String, Set<String>>) {
        savedBaselineSlots = finalSlots
        savedBaselineDailyCap = dailyCap
        hasConfiguredIntervals = true
        pendingSaveSlots = null
        activeAlert = null
        onSave(
            MeetingAvailabilityResult(
                slotsByDate = finalSlots,
                mergedIntervals = mergeAvailabilitySlotsToIntervals(finalSlots),
                dailyMeetingCap = dailyCap,
                unavailableAll = finalSlots.values.all { it.isEmpty() },
            ),
        )
    }

    fun checkCoverageAndCommit(candidateSlots: Map<String, Set<String>>) {
        val totalAvailable = candidateSlots.values.sumOf { it.size }
        val totalCapacity = SUMMIT_AVAILABILITY_DAYS.size * AVAILABILITY_30_MIN_SLOTS.size
        // Exact MSS `v.a()` threshold: warn if totalAvailable / totalCapacity <= 0.25f
        if (totalCapacity > 0 && (totalAvailable.toFloat() / totalCapacity.toFloat()) <= 0.25f) {
            pendingSaveSlots = candidateSlots
            activeAlert = AvailabilityAlertKind.TOO_LITTLE_TIME
        } else {
            commitSave(candidateSlots)
        }
    }

    fun onSaveClicked() {
        // Exact MSS `MeetingsIntervalsSettingsModel$isIntervalsSuitableForAllDays$2` check:
        // If only the active day changed compared to saved baseline and other days differ, offer apply-to-all.
        val otherDaysUnchanged = SUMMIT_AVAILABILITY_DAYS
            .filter { it.dateIso != activeDay.dateIso }
            .all { day -> slotsByDate[day.dateIso] == savedBaselineSlots[day.dateIso] }
        val activeDayChanged = slotsByDate[activeDay.dateIso] != savedBaselineSlots[activeDay.dateIso]
        if (activeDayChanged && otherDaysUnchanged && !sameScheduleAllDays && activeDaySelected.isNotEmpty()) {
            activeAlert = AvailabilityAlertKind.APPLY_TO_ALL_DAYS
        } else {
            checkCoverageAndCommit(slotsByDate)
        }
    }

    fun requestBack() {
        when {
            activeAlert != null -> activeAlert = null
            intervalEditor != null -> intervalEditor = null
            hasUnsavedChanges -> activeAlert = AvailabilityAlertKind.DISCARD_CHANGES
            else -> onBack()
        }
    }

    PlatformBackHandler(enabled = activeAlert != null || intervalEditor != null || hasUnsavedChanges) {
        requestBack()
    }

    // Root screen matching `meetings_intervals_settings_view.xml`
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        // Authentic MSS Top Bar with Back button (`←`)
        MssTopBar(
            title = if (ru) "Время для встреч" else "Meeting availability",
            onBack = { requestBack() },
            backContentDescription = if (ru) "Назад" else "Back",
            backgroundColor = SiriusColors.Background,
            scrolled = false,
        )

        // Exact `Widget.Eventicious.ContentCard` (`marginH=10dp`, `marginTop=1dp`, `topRadius=6dp`, `elevation=1dp`)
        val cardShape = MssShapes.ContentCardTop
        Box(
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
                        Modifier.shadow(MssElevation.ContentCard, cardShape)
                    } else {
                        Modifier
                    },
                )
                .clip(cardShape)
                .background(SiriusColors.Surface)
                .then(
                    if (SiriusColors.isDark) {
                        Modifier.border(1.dp, SiriusColors.OutlineVariant, cardShape)
                    } else {
                        Modifier
                    },
                ),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // ---------------------------------------------------------
                // Pinned Event Days Strip (`daysTitleView` + `daysView` + `headerShadowView`)
                // ---------------------------------------------------------
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        text = if (ru) "Дни события" else "Event days",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    WireText(
                        text = if (ru) "20–22 мая 2027" else "May 20–22, 2027",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                }

                Spacer(Modifier.height(16.dp))

                // Exact `daysView` horizontal RecyclerView (`16dp` outer padding, `12dp` gap)
                LazyRow(
                    state = daysListState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        items = localizedDays,
                        key = { _, day -> day.dateIso },
                    ) { index, day ->
                        val daySlots = slotsByDate[day.dateIso].orEmpty()
                        val dayBusy = busySlotsByDate[day.dateIso].orEmpty()
                        val status = computeDayStatus(daySlots, dayBusy, hasConfiguredIntervals)
                        val selected = index == selectedDayIndex
                        MssAvailabilityDayTile(
                            weekday = dayWeekdays.getOrElse(index) { "" },
                            dayDigit = day.dateIso.takeLast(2),
                            status = status,
                            selected = selected,
                            onClick = { selectedDayIndex = index },
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Exact `headerShadowView` MaterialDivider
                MssDivider()

                // ---------------------------------------------------------
                // Scrollable Intervals Area + `MssScrollElevationShadow` + Floating Bottom Save Bar
                // ---------------------------------------------------------
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(intervalsScrollState)
                            .padding(bottom = 96.dp),
                    ) {
                        // 1. Exact `meetings_intervals_settings_header_view.xml` + MSS Day Availability Switch
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                WireText(
                                    text = if (activeDayStatus == DayAvailabilityStatus.EMPTY) {
                                        if (ru) "Недоступен для встреч" else "Unavailable for meetings"
                                    } else {
                                        if (ru) "Доступен для встреч" else "Available for meetings"
                                    },
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                                WireText(
                                    text = "${activeDay.fullLabel} · ${formatDuration(activeDaySelected.size * 30, ru)}",
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Normal,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            MssAvailabilitySwitch(
                                checked = activeDayStatus != DayAvailabilityStatus.EMPTY,
                                onCheckedChange = { enableDay ->
                                    if (enableDay) {
                                        val restored = lastNonEmptyByDay[activeDay.dateIso]
                                            ?.takeIf { it.isNotEmpty() }
                                            ?: ALL_DAY_SLOTS
                                        updateDaySlots(activeDay.dateIso, restored)
                                    } else {
                                        updateDaySlots(activeDay.dateIso, emptySet())
                                    }
                                },
                            )
                        }

                        // 2. Exact `meetings_intervals_settings_hint_view.xml` (shown for EMPTY and DEFAULT_FULL)
                        val showHint = activeDayStatus == DayAvailabilityStatus.EMPTY ||
                            activeDayStatus == DayAvailabilityStatus.DEFAULT_FULL
                        AnimatedVisibility(
                            visible = showHint,
                            enter = expandVertically(
                                animationSpec = tween(MssMotion.ExpandDurationMs, easing = MssMotion.FastOutExtraSlowIn),
                            ) + fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                            exit = shrinkVertically(
                                animationSpec = tween(MssMotion.CollapseDurationMs, easing = MssMotion.Standard),
                            ) + fadeOut(tween(150, easing = MssMotion.Standard)),
                        ) {
                            val isEmpty = activeDayStatus == DayAvailabilityStatus.EMPTY
                            MssAvailabilityHintRow(
                                text = if (isEmpty) {
                                    if (ru) {
                                        "У вас не выбраны интервалы для встреч. Вам не смогут назначить встречу в этот день."
                                    } else {
                                        "You have no meeting intervals selected. Others won't be able to schedule meetings on this day."
                                    }
                                } else {
                                    if (ru) {
                                        "Все время выбрано как доступное. Если в какое-то время вы не доступны для встреч, измените интервалы"
                                    } else {
                                        "All time is marked as available. If you are unavailable at any time, adjust the intervals."
                                    }
                                },
                                iconTint = if (isEmpty) SiriusColors.Danger else SiriusColors.Muted,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }

                        // 3. Exact `meetings_intervals_settings_item_view.xml` interval pill rows
                        activeDayIntervals.forEachIndexed { idx, interval ->
                            Spacer(Modifier.height(if (idx == 0) 16.dp else 8.dp))
                            MssIntervalPillRow(
                                label = "${interval.startClock} – ${interval.endClock}",
                                onClick = {
                                    intervalEditor = IntervalPickerEditorState(
                                        dateIso = activeDay.dateIso,
                                        dayTitle = activeDay.fullLabel,
                                        editingInterval = interval,
                                        initialStartClock = interval.startClock,
                                        initialEndClock = interval.endClock,
                                    )
                                },
                            )
                        }

                        // 4. Exact `meetings_intervals_settings_add_item_view.xml` borderless Add button
                        // Hidden when FULL or DEFAULT_FULL (exact `MeetingsIntervalsSettingsModel$bind$1$3` rule)
                        val showAddButton = activeDayStatus != DayAvailabilityStatus.FULL &&
                            activeDayStatus != DayAvailabilityStatus.DEFAULT_FULL
                        AnimatedVisibility(
                            visible = showAddButton,
                            enter = expandVertically(
                                animationSpec = tween(MssMotion.ExpandDurationMs, easing = MssMotion.FastOutExtraSlowIn),
                            ) + fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                            exit = shrinkVertically(
                                animationSpec = tween(MssMotion.CollapseDurationMs, easing = MssMotion.Standard),
                            ) + fadeOut(tween(150, easing = MssMotion.Standard)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(MssShapes.Control)
                                    .mssMenuViewPress()
                                    .clickable {
                                        val (startSuggestion, endSuggestion) = suggestNewIntervalRange(
                                            selectedSlots = activeDaySelected,
                                            busySlots = activeDayBusy,
                                        )
                                        intervalEditor = IntervalPickerEditorState(
                                            dateIso = activeDay.dateIso,
                                            dayTitle = activeDay.fullLabel,
                                            editingInterval = null,
                                            initialStartClock = startSuggestion,
                                            initialEndClock = endSuggestion,
                                        )
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                WireText(
                                    text = if (ru) "Добавить интервал" else "Add interval",
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Accent,
                                    letterSpacing = 0.sp,
                                )
                            }
                        }

                        // ---------------------------------------------------------
                        // Expandable MSS Cards (`MssExpandableCardContent` + `MssAnimatedChevron`)
                        // ---------------------------------------------------------
                        Spacer(Modifier.height(20.dp))
                        MssDivider(startIndent = 16.dp, endIndent = 16.dp)

                        // Expandable Card 1: Fine-grained 30-min Slots + Quick Day Presets
                        MssExpandableSectionHeader(
                            icon = WireIcons.ClockAlarm,
                            title = if (ru) "Слоты по 30 минут" else "30-minute slots",
                            subtitle = if (ru) {
                                "${activeDaySelected.size} из ${AVAILABILITY_30_MIN_SLOTS.size} слотов · ${activeDay.shortLabel}"
                            } else {
                                "${activeDaySelected.size} of ${AVAILABILITY_30_MIN_SLOTS.size} slots · ${activeDay.shortLabel}"
                            },
                            expanded = slotsExpanded,
                            onToggle = { slotsExpanded = !slotsExpanded },
                        )
                        MssExpandableCardContent(expanded = slotsExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            ) {
                                // Lightweight 1-tap MSS day presets
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    AvailabilityPresetChip(
                                        label = if (ru) "Утро" else "Morning",
                                        active = activeDaySelected.isNotEmpty() &&
                                            activeDaySelected == (MORNING_SLOTS - activeDayBusy),
                                        onClick = { updateDaySlots(activeDay.dateIso, MORNING_SLOTS) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    AvailabilityPresetChip(
                                        label = if (ru) "День" else "Afternoon",
                                        active = activeDaySelected.isNotEmpty() &&
                                            activeDaySelected == (AFTERNOON_SLOTS - activeDayBusy),
                                        onClick = { updateDaySlots(activeDay.dateIso, AFTERNOON_SLOTS) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    AvailabilityPresetChip(
                                        label = if (ru) "Весь день" else "All day",
                                        active = activeDaySelected.isNotEmpty() &&
                                            activeDaySelected == (ALL_DAY_SLOTS - activeDayBusy),
                                        onClick = { updateDaySlots(activeDay.dateIso, ALL_DAY_SLOTS) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    AvailabilityPresetChip(
                                        label = if (ru) "Сброс" else "Clear",
                                        active = false,
                                        danger = true,
                                        onClick = { updateDaySlots(activeDay.dateIso, emptySet()) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                Spacer(Modifier.height(12.dp))

                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val columns = if (maxWidth < 310.dp) 2 else 3
                                    val rows = remember(columns) { AVAILABILITY_30_MIN_SLOTS.chunked(columns) }
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rows.forEach { rowSlots ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                rowSlots.forEach { slot ->
                                                    val isBusy = slot in activeDayBusy
                                                    val isSelected = slot in activeDaySelected
                                                    MssSlotGridButton(
                                                        startClock = slot,
                                                        endClock = slotEndClock(slot),
                                                        selected = isSelected,
                                                        busy = isBusy,
                                                        busyLabel = if (ru) "Занято" else "Busy",
                                                        onClick = {
                                                            if (!isBusy) {
                                                                val next = if (isSelected) {
                                                                    activeDaySelected - slot
                                                                } else {
                                                                    activeDaySelected + slot
                                                                }
                                                                updateDaySlots(activeDay.dateIso, next)
                                                            }
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                }
                                                repeat(columns - rowSlots.size) {
                                                    Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        MssDivider(startIndent = 16.dp, endIndent = 16.dp)

                        // Expandable Card 2: Schedule Preferences (MSS Switches + Daily Cap)
                        MssExpandableSectionHeader(
                            icon = WireIcons.Hourglass,
                            title = if (ru) "Параметры расписания" else "Schedule preferences",
                            subtitle = if (ru) "До $dailyCap встреч в день" else "Up to $dailyCap meetings/day",
                            expanded = paramsExpanded,
                            onToggle = { paramsExpanded = !paramsExpanded },
                        )
                        MssExpandableCardContent(expanded = paramsExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            ) {
                                MssSwitchSettingRow(
                                    title = if (ru) "Перерыв на обед (13:00–14:00)" else "Lunch break (13:00–14:00)",
                                    subtitle = if (ru) "Исключить обеденный час в выбранный день" else "Exclude lunch hour on the selected day",
                                    checked = lunchBreakExcluded,
                                    enabled = activeDaySelected.isNotEmpty(),
                                    onCheckedChange = { excludeLunch ->
                                        val next = if (excludeLunch) {
                                            activeDaySelected - LUNCH_BREAK_SLOTS
                                        } else {
                                            activeDaySelected + LUNCH_BREAK_SLOTS
                                        }
                                        updateDaySlots(activeDay.dateIso, next)
                                    },
                                )

                                MssDivider(modifier = Modifier.padding(vertical = 10.dp))

                                MssSwitchSettingRow(
                                    title = if (ru) "Одинаково на все дни" else "Same for all days",
                                    subtitle = if (ru) "Применить расписание дня ко всем 3 дням саммита" else "Apply this day's schedule to all 3 summit days",
                                    checked = sameScheduleAllDays,
                                    enabled = true,
                                    onCheckedChange = { enableSync ->
                                        if (enableSync) {
                                            applyActiveDayToAllDays(activeDaySelected)
                                        } else {
                                            // Reset non-active days back to baseline if different
                                            slotsByDate = SUMMIT_AVAILABILITY_DAYS.associate { day ->
                                                if (day.dateIso == activeDay.dateIso) {
                                                    day.dateIso to activeDaySelected
                                                } else {
                                                    day.dateIso to savedBaselineSlots[day.dateIso].orEmpty()
                                                }
                                            }
                                        }
                                    },
                                )

                                MssDivider(modifier = Modifier.padding(vertical = 10.dp))

                                WireText(
                                    text = if (ru) "Лимит встреч в день" else "Daily meeting limit",
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                                WireText(
                                    text = if (ru) "Максимум подтверждённых встреч" else "Maximum confirmed meetings",
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Normal,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                                )
                                SegmentedTabs(
                                    options = remember(capOptions, ru) {
                                        capOptions.map { if (ru) "$it встреч" else "$it meetings" }
                                    },
                                    selectedIndex = capOptions.indexOf(dailyCap).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        dailyCap = capOptions.getOrElse(idx) { 6 }
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                    }

                    // Exact MSS 17dp scroll-driven shadow (`toolbar_shadow_animator.xml`: 150ms in / 50ms out)
                    MssScrollElevationShadow(
                        scrolled = intervalsScrolled,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )

                    // Exact floating translucent bottom Save bar (`meetings_intervals_settings_view.xml`:
                    // `background=?attr/colorSurface`, `backgroundTint=@color/surface_60`, `paddingH=10dp`, `paddingV=6dp`)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(SiriusColors.Surface.copy(alpha = 0.60f))
                            .navigationBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        SiriusButton(
                            text = if (ru) "Сохранить" else "Save",
                            onClick = { onSaveClicked() },
                            loading = saving,
                            height = 52.dp,
                        )
                    }
                }
            }

            // Exact `progressView` overlay (`colorSurface` + `@color/surface_60` tint + centered spinner)
            androidx.compose.animation.AnimatedVisibility(
                visible = saving,
                enter = fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                exit = fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SiriusColors.ProgressOverlayScrim)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = SiriusColors.Accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // Authentic MSS Interval Picker Modal (`meetings_interval_selection_view.xml`
    // + `meetings_interval_picker.xml` with BulletDivider & Dual WheelPicker)
    // -----------------------------------------------------------------------
    val editor = intervalEditor
    if (editor != null) {
        MssIntervalPickerBottomSheet(
            editor = editor,
            ru = ru,
            onDismiss = { intervalEditor = null },
            onDelete = if (editor.editingInterval != null) {
                {
                    val toRemove = slotsInRange(
                        editor.editingInterval.startClock,
                        editor.editingInterval.endClock,
                    )
                    val current = slotsByDate[editor.dateIso].orEmpty()
                    updateDaySlots(editor.dateIso, current - toRemove)
                    intervalEditor = null
                }
            } else {
                null
            },
            onConfirm = { newStart, newEnd ->
                val current = slotsByDate[editor.dateIso].orEmpty()
                val withoutOld = if (editor.editingInterval != null) {
                    current - slotsInRange(
                        editor.editingInterval.startClock,
                        editor.editingInterval.endClock,
                    )
                } else {
                    current
                }
                val added = slotsInRange(newStart, newEnd)
                updateDaySlots(editor.dateIso, withoutOld + added)
                intervalEditor = null
            },
        )
    }

    // -----------------------------------------------------------------------
    // Authentic MSS Validation & Discard Dialogs (`d0.java` / `v.java`)
    // -----------------------------------------------------------------------
    when (activeAlert) {
        AvailabilityAlertKind.DISCARD_CHANGES -> {
            AlertDialog(
                onDismissRequest = { activeAlert = null },
                text = {
                    WireText(
                        text = if (ru) "Выйти без сохранения?" else "Exit without saving?",
                        size = 15.sp,
                        lineHeight = 22.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    )
                },
                confirmButton = {
                    DialogActionButton(
                        text = if (ru) "Да" else "Yes",
                        color = SiriusColors.Accent,
                        onClick = {
                            activeAlert = null
                            onBack()
                        },
                    )
                },
                dismissButton = {
                    DialogActionButton(
                        text = if (ru) "Отмена" else "Cancel",
                        color = SiriusColors.Muted,
                        onClick = { activeAlert = null },
                    )
                },
                containerColor = SiriusColors.Surface,
                shape = MssShapes.InfoDialog,
            )
        }

        AvailabilityAlertKind.APPLY_TO_ALL_DAYS -> {
            AlertDialog(
                onDismissRequest = { activeAlert = null },
                text = {
                    WireText(
                        text = if (ru) {
                            "Указать такое же время для встреч для остальных дней?"
                        } else {
                            "Apply the same meeting availability to all other days?"
                        },
                        size = 15.sp,
                        lineHeight = 22.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    )
                },
                confirmButton = {
                    DialogActionButton(
                        text = if (ru) "Да" else "Yes",
                        color = SiriusColors.Accent,
                        onClick = {
                            val synced = applyActiveDayToAllDays(activeDaySelected)
                            activeAlert = null
                            checkCoverageAndCommit(synced)
                        },
                    )
                },
                dismissButton = {
                    DialogActionButton(
                        text = if (ru) "Нет" else "No",
                        color = SiriusColors.Muted,
                        onClick = {
                            activeAlert = null
                            checkCoverageAndCommit(slotsByDate)
                        },
                    )
                },
                containerColor = SiriusColors.Surface,
                shape = MssShapes.InfoDialog,
            )
        }

        AvailabilityAlertKind.TOO_LITTLE_TIME -> {
            val allDisabled = (pendingSaveSlots ?: slotsByDate).values.all { it.isEmpty() }
            AlertDialog(
                onDismissRequest = {
                    activeAlert = null
                    pendingSaveSlots = null
                },
                text = {
                    WireText(
                        text = when {
                            allDisabled && ru -> "Вы отключили все дни — другие участники не смогут назначать вам новые встречи."
                            allDisabled -> "All days are disabled — other participants won't be able to schedule new meetings with you."
                            ru -> "Вы указали мало времени для встреч. Другим участникам будет сложно подобрать время для встречи с вами."
                            else -> "You specified very little time for meetings. Other participants may find it hard to pick a time with you."
                        },
                        size = 15.sp,
                        lineHeight = 22.sp,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    )
                },
                confirmButton = {
                    DialogActionButton(
                        text = if (ru) "Продолжить" else "Continue",
                        color = SiriusColors.Accent,
                        onClick = {
                            commitSave(pendingSaveSlots ?: slotsByDate)
                        },
                    )
                },
                dismissButton = {
                    DialogActionButton(
                        text = if (ru) "Вернуться к выбору" else "Back to selection",
                        color = SiriusColors.Muted,
                        onClick = {
                            activeAlert = null
                            pendingSaveSlots = null
                        },
                    )
                },
                containerColor = SiriusColors.Surface,
                shape = MssShapes.InfoDialog,
            )
        }

        null -> Unit
    }
}

// ---------------------------------------------------------------------------
// Exact `meetings_intervals_settings_day_item_view.xml` (`dd/b.java`)
// ---------------------------------------------------------------------------

@Composable
private fun MssAvailabilityDayTile(
    weekday: String,
    dayDigit: String,
    status: DayAvailabilityStatus,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val targetBg = when {
        status == DayAvailabilityStatus.EMPTY && selected -> SiriusColors.Danger
        status == DayAvailabilityStatus.EMPTY -> SiriusColors.Danger.copy(alpha = 0.10f)
        selected -> SiriusColors.Accent
        else -> SiriusColors.SurfaceDim
    }
    val targetText = if (selected) Color.White else SiriusColors.Ink
    val bgColor by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssDayTileBg",
    )
    val textColor by animateColorAsState(
        targetValue = targetText,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssDayTileText",
    )
    val dividerAlpha by animateFloatAsState(
        targetValue = if (selected) 0.30f else 1.0f,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssDayTileDividerAlpha",
    )

    Column(
        modifier = Modifier
            .size(60.dp)
            .clip(shape)
            .background(bgColor)
            .mssMenuViewPress()
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .weight(4.5f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = weekday,
                size = 13.sp,
                lineHeight = 15.sp,
                weight = FontWeight.Normal,
                color = textColor,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(SiriusColors.Surface.copy(alpha = 0.60f * dividerAlpha)),
        )
        Box(
            modifier = Modifier
                .weight(5.5f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = dayDigit,
                size = 24.sp,
                lineHeight = 26.sp,
                weight = FontWeight.Normal,
                color = textColor,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Exact `meetings_intervals_settings_hint_view.xml` (`dd/g.java`)
// ---------------------------------------------------------------------------

@Composable
private fun MssAvailabilityHintRow(
    text: String,
    iconTint: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = WireIcons.Info,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(8.dp))
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------------------------
// Exact `meetings_intervals_settings_item_view.xml` (`dd/c.java`)
// ---------------------------------------------------------------------------

@Composable
private fun MssIntervalPillRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clip(MssShapes.Control)
            .background(SiriusColors.SurfaceDim)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = label,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS MaterialSwitch (`Widget.Material3.CompoundButton.MaterialSwitch`)
// ---------------------------------------------------------------------------

@Composable
private fun MssAvailabilitySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val trackWidth = 50.dp
    val trackHeight = 28.dp
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> SiriusColors.Accent.copy(alpha = MssMotion.DisabledAlpha)
            !enabled -> SiriusColors.SurfaceDim.copy(alpha = 0.65f)
            checked -> SiriusColors.Accent
            else -> SiriusColors.SurfaceContainerHighest
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssSwitchTrackColor",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            checked -> Color.Transparent
            !enabled -> SiriusColors.Outline.copy(alpha = MssMotion.DisabledAlpha)
            else -> SiriusColors.Outline
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssSwitchBorderColor",
    )
    val thumbSize by animateDpAsState(
        targetValue = if (checked) 22.dp else 16.dp,
        animationSpec = tween(250, easing = MssMotion.FastOutExtraSlowIn),
        label = "MssSwitchThumbSize",
    )
    val thumbOffsetX by animateDpAsState(
        targetValue = if (checked) (trackWidth - 22.dp - 3.dp) else 6.dp,
        animationSpec = tween(250, easing = MssMotion.FastOutExtraSlowIn),
        label = "MssSwitchThumbOffset",
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            checked -> Color.White
            !enabled -> SiriusColors.Outline.copy(alpha = MssMotion.DisabledAlpha)
            else -> SiriusColors.Outline
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssSwitchThumbColor",
    )

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .clip(CircleShape)
            .background(trackColor)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(1.5.dp, borderColor, CircleShape)
                } else {
                    Modifier
                },
            )
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffsetX)
                .size(thumbSize)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
private fun MssSwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = if (enabled) SiriusColors.Ink else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha),
                letterSpacing = 0.sp,
            )
            WireText(
                text = subtitle,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        MssAvailabilitySwitch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

// ---------------------------------------------------------------------------
// Expandable Card Header with `MssAnimatedChevron`
// ---------------------------------------------------------------------------

@Composable
private fun MssExpandableSectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .mssMenuViewPress()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SiriusColors.Accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WireText(
                text = subtitle,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        MssAnimatedChevron(
            expanded = expanded,
            tint = SiriusColors.Muted,
        )
    }
}

// ---------------------------------------------------------------------------
// Preset & 30-Min Slot Grid Buttons (100% MSS Palette)
// ---------------------------------------------------------------------------

@Composable
private fun AvailabilityPresetChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    val shape = MssShapes.SegmentPill
    val bgColor by animateColorAsState(
        targetValue = when {
            active -> SiriusColors.Accent
            danger -> SiriusColors.Danger.copy(alpha = 0.10f)
            else -> SiriusColors.SurfaceDim
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "PresetChipBg",
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            active -> Color.White
            danger -> SiriusColors.Danger
            else -> SiriusColors.Ink
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "PresetChipFg",
    )

    Box(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .background(bgColor)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = label,
            size = 12.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = fgColor,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun MssSlotGridButton(
    startClock: String,
    endClock: String,
    selected: Boolean,
    busy: Boolean,
    busyLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MssShapes.SegmentPill
    val bgColor by animateColorAsState(
        targetValue = when {
            busy -> SiriusColors.WarnBg
            selected -> SiriusColors.AvatarPlaceholderBg
            else -> SiriusColors.Surface
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "SlotBg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            busy -> Color.Transparent
            selected -> SiriusColors.Accent
            else -> SiriusColors.OutlineVariant
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "SlotBorder",
    )
    val textColor by animateColorAsState(
        targetValue = when {
            busy -> SiriusColors.Warn
            selected -> SiriusColors.Accent
            else -> SiriusColors.Ink
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "SlotText",
    )

    Column(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(bgColor)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(1.dp, borderColor, shape)
                } else {
                    Modifier
                },
            )
            .mssMenuViewPress(enabled = !busy)
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WireText(
            text = "$startClock–$endClock",
            size = 12.sp,
            lineHeight = 15.sp,
            weight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = textColor,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
        if (busy) {
            WireText(
                text = busyLabel,
                size = 10.sp,
                lineHeight = 12.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Warn,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS Interval Picker Modal (`meetings_interval_selection_view.xml`
// + `meetings_interval_picker.xml` + `BulletDivider.java`)
// ---------------------------------------------------------------------------

@Composable
private fun MssIntervalPickerBottomSheet(
    editor: IntervalPickerEditorState,
    ru: Boolean,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onConfirm: (startClock: String, endClock: String) -> Unit,
) {
    val startItems = remember { INTERVAL_BOUNDARY_TIMES.dropLast(1) }
    val endItems = remember { INTERVAL_BOUNDARY_TIMES.drop(1) }

    val initialStartIdx = remember(editor.initialStartClock) {
        startItems.indexOf(editor.initialStartClock).coerceAtLeast(0)
    }
    val initialEndIdx = remember(editor.initialEndClock) {
        endItems.indexOf(editor.initialEndClock).coerceAtLeast(0)
    }

    var selectedStartIdx by remember(editor) { mutableIntStateOf(initialStartIdx) }
    var selectedEndIdx by remember(editor) { mutableIntStateOf(initialEndIdx) }

    val selectedStart = startItems[selectedStartIdx.coerceIn(startItems.indices)]
    val selectedEnd = endItems[selectedEndIdx.coerceIn(endItems.indices)]
    val canSave = selectedStart != selectedEnd

    var panelVisible by remember { mutableStateOf(false) }
    val dismissScope = rememberCoroutineScope()
    LaunchedEffect(editor) {
        panelVisible = true
    }

    fun dismissAnimated(afterDismiss: () -> Unit = onDismiss) {
        if (!panelVisible) return
        panelVisible = false
        dismissScope.launch {
            delay(MssMotion.BottomSheetExitMs.toLong() + 20L)
            afterDismiss()
        }
    }

    Dialog(
        onDismissRequest = { dismissAnimated() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        MssBottomSheetScrimAndPanel(
            visible = panelVisible,
            onDismiss = { dismissAnimated() },
        ) {
            // Sheet top bar matching `meetings_interval_selection_view.xml` + `res/menu/mettings_interval_selection.xml`
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpacing.actionBarSize)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(AppSpacing.touchTarget)
                        .clip(CircleShape)
                        .mssMenuViewPress()
                        .clickable { dismissAnimated() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Close,
                        contentDescription = if (ru) "Закрыть" else "Close",
                        tint = SiriusColors.Ink,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                WireText(
                    text = editor.dayTitle,
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onDelete != null) {
                    Box(
                        modifier = Modifier
                            .size(AppSpacing.touchTarget)
                            .clip(CircleShape)
                            .mssMenuViewPress()
                            .clickable { dismissAnimated(onDelete) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Trash,
                            contentDescription = if (ru) "Удалить" else "Delete",
                            tint = SiriusColors.Danger,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            MssDivider()

            // Exact `meetings_interval_picker.xml` dual-wheel container (`marginVertical=24dp`, `wheel_item_height=48dp`)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
                    .height(240.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Exact `BulletDivider` centered behind the wheels (`7` big ticks 12x3dp, `2` small ticks 6x3dp, `48dp` step)
                MssBulletDivider(
                    tint = SiriusColors.OutlineVariant,
                    modifier = Modifier.align(Alignment.Center),
                )

                // Exact `selectedBackgroundLayout` (`48dp` height, `16dp` horizontal margin, `24dp` pill radius, `#356AFF`)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(SiriusColors.Accent),
                )

                // Dual atmospheric snapping wheels (`startTimePicker` & `endTimePicker`)
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MssTimeWheelColumn(
                        items = startItems,
                        initialIndex = initialStartIdx,
                        onSelectedIndexChange = { selectedStartIdx = it },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 24.dp),
                    )
                    MssTimeWheelColumn(
                        items = endItems,
                        initialIndex = initialEndIdx,
                        onSelectedIndexChange = { selectedEndIdx = it },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 24.dp),
                    )
                }
            }

            // Exact `meetings_interval_selection_view.xml` bottom borderless `saveButton` (`marginH=12dp`, `marginBottom=8dp`)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(MssShapes.Control)
                    .mssMenuViewPress(enabled = canSave)
                    .clickable(enabled = canSave) {
                        val normalizedStart = if (selectedStart <= selectedEnd) selectedStart else selectedEnd
                        val normalizedEnd = if (selectedStart <= selectedEnd) selectedEnd else selectedStart
                        dismissAnimated { onConfirm(normalizedStart, normalizedEnd) }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = if (ru) "Сохранить" else "Save",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = if (canSave) SiriusColors.Accent else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha),
                    letterSpacing = 0.sp,
                )
            }
        }
    }
}

/**
 * Exact Compose Canvas port of `com.eventicious.meetings.ui.common.BulletDivider`
 * configured as in `meetings_interval_picker.xml`:
 * `bullet_big_count=7`, `bullet_big_width=12dp`, `bullet_small_count=2`,
 * `bullet_small_width=6dp`, `bullet_distance=48dp`, `bullet_height=3dp`, centered alignment.
 */
@Composable
private fun MssBulletDivider(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .width(12.dp)
            .height(240.dp)
            .clipToBounds(),
    ) {
        val bulletH = 3.dp.toPx()
        val radius = CornerRadius(bulletH / 2f, bulletH / 2f)
        val bigW = 12.dp.toPx()
        val smallW = 6.dp.toPx()
        val step = 48.dp.toPx()
        val bigCount = 7
        val smallCount = 2
        val totalHeight = step * (bigCount - 1) + bulletH
        val startY = (size.height - totalHeight) / 2f
        val smallX = (bigW - smallW) / 2f
        val gapBetweenBig = step - bulletH
        val smallGap = (gapBetweenBig - smallCount * bulletH) / (smallCount + 1)

        for (i in 0 until bigCount) {
            val y = startY + i * step
            drawRoundRect(
                color = tint,
                topLeft = Offset(0f, y),
                size = Size(bigW, bulletH),
                cornerRadius = radius,
            )
            if (i < bigCount - 1) {
                for (j in 0 until smallCount) {
                    val sy = y + bulletH + smallGap + j * (bulletH + smallGap)
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(smallX, sy),
                        size = Size(smallW, bulletH),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}

/**
 * Atmospheric snapping time wheel matching `com.aigestudio.wheelpicker.WheelPicker`
 * in `meetings_interval_picker.xml` (`18sp`, `48dp` row height, `#FFFFFF` selected,
 * `#B1BAC6` unselected, distance-based atmospheric alpha fade).
 */
@Composable
private fun MssTimeWheelColumn(
    items: List<String>,
    initialIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemHeight = 48.dp
    val itemHeightPx = with(LocalDensity.current) { itemHeight.toPx() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex.coerceIn(items.indices))
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val scope = rememberCoroutineScope()

    val centeredIndex by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val visible = layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                listState.firstVisibleItemIndex
            } else {
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
                visible.minByOrNull { item ->
                    abs((item.offset + item.size / 2f) - viewportCenter)
                }?.index ?: listState.firstVisibleItemIndex
            }
        }
    }

    LaunchedEffect(centeredIndex) {
        onSelectedIndexChange(centeredIndex.coerceIn(items.indices))
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight * 2),
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(
            items = items,
            key = { _, value -> value },
        ) { index, label ->
            val distance by remember(index) {
                derivedStateOf {
                    val layoutInfo = listState.layoutInfo
                    val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                    if (itemInfo == null || itemHeightPx <= 0f) {
                        abs(index - centeredIndex).toFloat()
                    } else {
                        val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
                        abs((itemInfo.offset + itemInfo.size / 2f) - viewportCenter) / itemHeightPx
                    }
                }
            }
            val isCentered = distance < 0.5f
            val atmosphericAlpha = if (isCentered) 1f else (1f - distance * 0.28f).coerceIn(0.28f, 0.92f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        scope.launch {
                            listState.animateScrollToItem(index)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = label,
                    size = 18.sp,
                    lineHeight = 22.sp,
                    weight = if (isCentered) FontWeight.Medium else FontWeight.Normal,
                    color = if (isCentered) Color.White else SiriusColors.Outline,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.graphicsLayer { alpha = atmosphericAlpha },
                )
            }
        }
    }
}
