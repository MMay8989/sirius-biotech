package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.DividerLine
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText

// ---------------------------------------------------------------------------
// Self-contained Models for 3-Day (20–22 May 2027) Meeting Availability Grid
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
)

val SUMMIT_AVAILABILITY_DAYS: List<SummitAvailabilityDay> = listOf(
    SummitAvailabilityDay("2027-05-20", "20 мая", "Чт, 20 мая 2027"),
    SummitAvailabilityDay("2027-05-21", "21 мая", "Пт, 21 мая 2027"),
    SummitAvailabilityDay("2027-05-22", "22 мая", "Сб, 22 мая 2027"),
)

/**
 * 18 thirty-minute meeting slots spanning 09:30..18:30 МСК.
 */
val AVAILABILITY_30_MIN_SLOTS: List<String> = (0 until 18).map { index ->
    val startMins = 9 * 60 + 30 + index * 30
    formatClockMins(startMins)
}

private val MORNING_SLOTS: Set<String> = AVAILABILITY_30_MIN_SLOTS.filter { it < "13:00" }.toSet() // 09:30..12:30 (ends 13:00)
private val AFTERNOON_SLOTS: Set<String> = AVAILABILITY_30_MIN_SLOTS.filter { it >= "13:00" }.toSet() // 13:00..18:00 (ends 18:30)
private val ALL_DAY_SLOTS: Set<String> = AVAILABILITY_30_MIN_SLOTS.toSet()
private val DAILY_CAP_OPTIONS: List<Int> = listOf(4, 6, 8)

private fun formatClockMins(totalMins: Int): String =
    "${(totalMins / 60).toString().padStart(2, '0')}:${(totalMins % 60).toString().padStart(2, '0')}"

private fun slotEndClock(startClock: String): String {
    val parts = startClock.split(':')
    val h = parts.getOrNull(0)?.toIntOrNull() ?: 9
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 30
    return formatClockMins(h * 60 + m + 30)
}

/**
 * Merges contiguous 30-min slot start clocks per date into clean intervals for backend sync.
 */
fun mergeAvailabilitySlotsToIntervals(
    slotsByDate: Map<String, Set<String>>,
): List<AvailabilityIntervalUi> {
    val result = ArrayList<AvailabilityIntervalUi>()
    for (day in SUMMIT_AVAILABILITY_DAYS) {
        val selected = slotsByDate[day.dateIso].orEmpty()
        var rangeStart: String? = null
        var rangeEnd: String? = null
        for (slot in AVAILABILITY_30_MIN_SLOTS) {
            if (slot in selected) {
                if (rangeStart == null) {
                    rangeStart = slot
                }
                rangeEnd = slotEndClock(slot)
            } else if (rangeStart != null && rangeEnd != null) {
                result.add(AvailabilityIntervalUi(day.dateIso, rangeStart, rangeEnd))
                rangeStart = null
                rangeEnd = null
            }
        }
        if (rangeStart != null && rangeEnd != null) {
            result.add(AvailabilityIntervalUi(day.dateIso, rangeStart, rangeEnd))
        }
    }
    return result
}

// ---------------------------------------------------------------------------
// Interactive 3-Day Meeting Availability Screen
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
) {
    var selectedDayIndex by remember { mutableIntStateOf(0) }
    var slotsByDate by remember(initialSlotsByDate) {
        mutableStateOf(
            SUMMIT_AVAILABILITY_DAYS.associate { day ->
                val busy = busySlotsByDate[day.dateIso].orEmpty()
                day.dateIso to (initialSlotsByDate[day.dateIso].orEmpty() - busy)
            },
        )
    }
    var dailyCap by remember(initialDailyCap) {
        mutableIntStateOf(if (initialDailyCap in DAILY_CAP_OPTIONS) initialDailyCap else 6)
    }
    var savedBanner by remember { mutableStateOf(false) }

    val activeDay = SUMMIT_AVAILABILITY_DAYS[selectedDayIndex.coerceIn(SUMMIT_AVAILABILITY_DAYS.indices)]
    val activeDaySelected = slotsByDate[activeDay.dateIso].orEmpty()
    val activeDayBusy = busySlotsByDate[activeDay.dateIso].orEmpty()
    val totalSelectedAllDays = slotsByDate.values.sumOf { it.size }

    fun updateDaySlots(newSlots: Set<String>) {
        savedBanner = false
        slotsByDate = slotsByDate + (activeDay.dateIso to (newSlots - activeDayBusy))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        DetailTopBar(
            title = "Моё время для встреч",
            onBack = onBack,
            trailing = {
                Tag(
                    text = "$totalSelectedAllDays сл.",
                    background = SiriusColors.TealTint,
                    color = SiriusColors.TealDeep,
                )
            },
        )

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 340.dp
            val columns = if (compact) 2 else 3

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp),
            ) {
                Spacer(Modifier.height(4.dp))

                // 3-day selector: 20 мая / 21 мая / 22 мая 2027
                SegmentedTabs(
                    options = SUMMIT_AVAILABILITY_DAYS.map { day ->
                        val cnt = slotsByDate[day.dateIso].orEmpty().size
                        "${day.shortLabel} ($cnt)"
                    },
                    selectedIndex = selectedDayIndex,
                    onSelect = { selectedDayIndex = it },
                )

                Spacer(Modifier.height(12.dp))

                // 1-Tap Presets Card: Утро / День / Весь день / Очистить
                AppCard(padding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = activeDay.fullLabel,
                            size = 15.sp,
                            lineHeight = 19.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                            modifier = Modifier.weight(1f),
                        )
                        val hours = (activeDaySelected.size * 30) / 60
                        val mins = (activeDaySelected.size * 30) % 60
                        val durLabel = when {
                            activeDaySelected.isEmpty() -> "Нет окон"
                            mins == 0 -> "$hours ч"
                            hours == 0 -> "$mins мин"
                            else -> "$hours ч $mins мин"
                        }
                        Tag(
                            text = durLabel,
                            background = SiriusColors.TealTint,
                            color = SiriusColors.TealDeep,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    WireText(
                        text = "Быстрый выбор на день",
                        size = 11.5.sp,
                        lineHeight = 14.sp,
                        color = SiriusColors.Muted,
                    )
                    Spacer(Modifier.height(7.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PresetButton(
                            label = "Утро",
                            active = activeDaySelected == (MORNING_SLOTS - activeDayBusy) && activeDaySelected.isNotEmpty(),
                            onClick = { updateDaySlots(MORNING_SLOTS) },
                            modifier = Modifier.weight(1f),
                        )
                        PresetButton(
                            label = "День",
                            active = activeDaySelected == (AFTERNOON_SLOTS - activeDayBusy) && activeDaySelected.isNotEmpty(),
                            onClick = { updateDaySlots(AFTERNOON_SLOTS) },
                            modifier = Modifier.weight(1f),
                        )
                        PresetButton(
                            label = "Весь день",
                            active = activeDaySelected == (ALL_DAY_SLOTS - activeDayBusy) && activeDaySelected.isNotEmpty(),
                            onClick = { updateDaySlots(ALL_DAY_SLOTS) },
                            modifier = Modifier.weight(1f),
                        )
                        PresetButton(
                            label = "Очистить",
                            active = false,
                            danger = true,
                            onClick = { updateDaySlots(emptySet()) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(Modifier.height(9.dp))
                    Row(
                        modifier = Modifier
                            .clip(SiriusShape)
                            .clickable {
                                savedBanner = false
                                slotsByDate = SUMMIT_AVAILABILITY_DAYS.associate { day ->
                                    val busy = busySlotsByDate[day.dateIso].orEmpty()
                                    day.dateIso to (activeDaySelected - busy)
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = "Скопировать этот график на все 3 дня (20–22 мая)",
                            size = 12.sp,
                            lineHeight = 15.sp,
                            weight = FontWeight.SemiBold,
                            color = SiriusColors.TealDark,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Interactive 30-minute time-slot grid (09:30..18:30)
                AppCard(padding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = "Слоты по 30 минут (09:30–18:30 МСК)",
                            size = 14.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    WireText(
                        text = "Отметьте окна, когда готовы принимать 1:1 встречи. Занятые слоты скрываются автоматически.",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                    )
                    Spacer(Modifier.height(12.dp))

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
                                    AvailabilitySlotCell(
                                        startClock = slot,
                                        endClock = slotEndClock(slot),
                                        selected = isSelected,
                                        busy = isBusy,
                                        onClick = {
                                            if (!isBusy) {
                                                val next = if (isSelected) activeDaySelected - slot else activeDaySelected + slot
                                                updateDaySlots(next)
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

                    Spacer(Modifier.height(12.dp))
                    DividerLine()
                    Spacer(Modifier.height(9.dp))
                    // Compact legend
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SlotLegendDot(color = SiriusColors.TealTint, border = SiriusColors.TealDark, label = "Свободно")
                        SlotLegendDot(color = SiriusColors.Surface, border = SiriusColors.Line, label = "Недоступно")
                        if (activeDayBusy.isNotEmpty()) {
                            SlotLegendDot(color = SiriusColors.WarnBg, border = SiriusColors.Warn, label = "Занято")
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Daily Meeting Cap Selector (4 / 6 / 8 встреч в день)
                AppCard(padding = PaddingValues(15.dp)) {
                    WireText(
                        text = "Дневной лимит встреч",
                        size = 15.sp,
                        lineHeight = 19.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                    )
                    Spacer(Modifier.height(4.dp))
                    WireText(
                        text = "Когда подтверждённых встреч за день станет столько, алгоритм автоматически снизит поток входящих заявок.",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                    )
                    Spacer(Modifier.height(11.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DAILY_CAP_OPTIONS.forEach { cap ->
                            val selected = dailyCap == cap
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(SiriusShape)
                                    .background(if (selected) SiriusColors.Dark else SiriusColors.Surface)
                                    .border(
                                        width = 1.5.dp,
                                        color = if (selected) SiriusColors.Dark else SiriusColors.LineStrong,
                                        shape = SiriusShape,
                                    )
                                    .clickable {
                                        dailyCap = cap
                                        savedBanner = false
                                    }
                                    .padding(vertical = 11.dp, horizontal = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                WireText(
                                    text = "$cap",
                                    size = 18.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.ExtraBold,
                                    color = if (selected) Color.White else SiriusColors.Ink,
                                )
                                Spacer(Modifier.height(2.dp))
                                WireText(
                                    text = if (cap == 4) "встречи / день" else "встреч / день",
                                    size = 10.5.sp,
                                    lineHeight = 13.sp,
                                    color = if (selected) Color.White.copy(alpha = 0.85f) else SiriusColors.Muted,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                if (savedBanner) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .background(SiriusColors.OkBg)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = WireIcons.Check,
                            contentDescription = null,
                            tint = SiriusColors.OkInk,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        WireText(
                            text = "Доступность обновлена: $totalSelectedAllDays слотов · лимит $dailyCap встреч/день",
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.SemiBold,
                            color = SiriusColors.OkInk,
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }

        // Sticky bottom save bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SiriusColors.Surface)
                .border(1.dp, SiriusColors.Line)
                .navigationBarsPadding()
                .padding(horizontal = 17.dp, vertical = 12.dp),
        ) {
            SiriusButton(
                text = "Сохранить расписание ($totalSelectedAllDays сл. · до $dailyCap/день)",
                onClick = {
                    savedBanner = true
                    onSave(
                        MeetingAvailabilityResult(
                            slotsByDate = slotsByDate,
                            mergedIntervals = mergeAvailabilitySlotsToIntervals(slotsByDate),
                            dailyMeetingCap = dailyCap,
                        ),
                    )
                },
                loading = saving,
                height = 50.dp,
            )
        }
    }
}

@Composable
private fun PresetButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    val bg = when {
        active -> SiriusColors.Dark
        danger -> SiriusColors.DangerBg
        else -> SiriusColors.SoftBg
    }
    val border = when {
        active -> SiriusColors.Dark
        danger -> SiriusColors.DangerLine
        else -> SiriusColors.Line
    }
    val fg = when {
        active -> Color.White
        danger -> SiriusColors.Danger
        else -> SiriusColors.Ink
    }
    Box(
        modifier = modifier
            .clip(SiriusShape)
            .background(bg)
            .border(1.dp, border, SiriusShape)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = label,
            size = 11.5.sp,
            lineHeight = 14.sp,
            weight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun AvailabilitySlotCell(
    startClock: String,
    endClock: String,
    selected: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        busy -> SiriusColors.WarnBg
        selected -> SiriusColors.TealTint
        else -> SiriusColors.Surface
    }
    val border = when {
        busy -> SiriusColors.Warn.copy(alpha = 0.55f)
        selected -> SiriusColors.TealDark
        else -> SiriusColors.Line
    }
    val textColor = when {
        busy -> SiriusColors.Warn
        selected -> SiriusColors.TealDeep
        else -> SiriusColors.Ink
    }

    Column(
        modifier = modifier
            .clip(SiriusShape)
            .background(bg)
            .border(1.5.dp, border, SiriusShape)
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WireText(
            text = "$startClock–$endClock",
            size = 11.5.sp,
            lineHeight = 14.sp,
            weight = if (selected || busy) FontWeight.Bold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.height(2.dp))
        WireText(
            text = when {
                busy -> "Занято"
                selected -> "✓ Свободно"
                else -> "—"
            },
            size = 10.sp,
            lineHeight = 12.sp,
            color = if (selected) SiriusColors.TealDark else SiriusColors.Muted,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SlotLegendDot(color: Color, border: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(SiriusShape)
                .background(color)
                .border(1.5.dp, border, SiriusShape),
        )
        Spacer(Modifier.width(5.dp))
        WireText(text = label, size = 11.5.sp, lineHeight = 14.sp, color = SiriusColors.Muted)
    }
}
