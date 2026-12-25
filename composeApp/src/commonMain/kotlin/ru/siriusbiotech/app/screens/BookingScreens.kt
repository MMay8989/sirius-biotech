package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.BOOKING_TIME_SLOTS
import ru.siriusbiotech.app.data.BOOKING_UNAVAILABLE_TABLES
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.MeetingOptions
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.bookingSlotEnabled
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.data.summitBookingDates
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.PhotoPlaceholder
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireStatus
import ru.siriusbiotech.app.design.WireStatusTone
import ru.siriusbiotech.app.design.WireText
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// PPL-05, Новaя встреча (бронирование)
// ---------------------------------------------------------------------------

@Composable
fun BookingScreen(state: AppState, personId: String) {
    val person = state.people.firstOrNull { it.id == personId }
    if (person == null) {
        Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
            DetailTopBar(title = "Новая встреча", onBack = { state.handleBack() })
            EmptyState(title = "Участник не найден", text = "Вернитесь к списку людей и выберите участника.")
        }
        return
    }
    val dates = remember { summitBookingDates() }
    var dateIndex by rememberSaveable(personId) { mutableStateOf(0) }
    var timeIndex by rememberSaveable(personId) { mutableStateOf(6) }
    var table by rememberSaveable(personId) { mutableStateOf(5) }
    var title by rememberSaveable(personId) { mutableStateOf("Обсудить сотрудничество") }
    var message by rememberSaveable(personId) { mutableStateOf("") }
    var confirmOpen by remember { mutableStateOf(false) }
    val options = state.meetingOptions[personId]
    val optionsLoading = state.meetingOptionsLoading[personId] == true
    val date = dates[dateIndex.coerceIn(dates.indices)]
    val slot = BOOKING_TIME_SLOTS[timeIndex.coerceIn(BOOKING_TIME_SLOTS.indices)]
    val slotEnabled = options == null || bookingSlotEnabled(date, slot, options)

    LaunchedEffect(personId) {
        state.clearBookingError()
        state.loadMeetingOptions(personId, force = true)
    }

    Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
        DetailTopBar(title = "Новая встреча", onBack = { state.handleBack() })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 340.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp)
                    .navigationBarsPadding(),
            ) {
                Spacer(Modifier.height(4.dp))
                BookingPersonCard(person = person, compact = compact)
                Spacer(Modifier.height(18.dp))
                BookingSectionTitle("Время")
                Spacer(Modifier.height(2.dp))
                BookingTimeWheelRow(
                    dates = dates,
                    dateIndex = dateIndex,
                    timeIndex = timeIndex,
                    compact = compact,
                    onDate = {
                        dateIndex = it
                        state.clearBookingError()
                    },
                    onTime = {
                        timeIndex = it
                        state.clearBookingError()
                    },
                )
                if (optionsLoading && options == null) {
                    WireText(
                        text = "Проверяем свободные слоты…",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                } else if (!slotEnabled) {
                    Spacer(Modifier.height(4.dp))
                    NoteBox(
                        text = state.bookingError ?: "Это время уже занято. Выберите другой слот.",
                        error = true,
                    )
                }
                Spacer(Modifier.height(16.dp))
                BookingSectionTitle("Стол")
                Spacer(Modifier.height(8.dp))
                BookingTableGrid(selected = table, compact = compact, onSelect = {
                    table = it
                    state.clearBookingError()
                })
                Spacer(Modifier.height(18.dp))
                BookingSectionTitle("Тема встречи")
                Spacer(Modifier.height(8.dp))
                SiriusTextField(
                    label = "Тема",
                    value = title,
                    onValueChange = { title = it.take(80) },
                    placeholder = "Обсудить сотрудничество",
                )
                Spacer(Modifier.height(10.dp))
                SiriusTextField(
                    label = "Сообщение",
                    value = message,
                    onValueChange = { message = it.take(600) },
                    placeholder = "Что хотите обсудить",
                    singleLine = false,
                )
                state.bookingError?.takeIf { slotEnabled }?.let { error ->
                    Spacer(Modifier.height(10.dp))
                    NoteBox(text = error, error = true)
                }
                Spacer(Modifier.height(16.dp))
                SiriusButton(
                    text = "Готово",
                    onClick = { confirmOpen = true },
                    enabled = slotEnabled && title.isNotBlank() && !state.bookingSubmitting,
                    height = 52.dp,
                )
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    if (confirmOpen) {
        BookingCorrectnessModal(
            state = state,
            person = person,
            date = date,
            slotRange = slot,
            table = table,
            topic = title.trim(),
            message = message.trim().takeIf { it.isNotBlank() },
            loading = state.bookingSubmitting,
            error = state.bookingError,
            onDismiss = {
                if (!state.bookingSubmitting) {
                    confirmOpen = false
                    state.clearBookingError()
                }
            },
            onConfirm = {
                state.createBooking(
                    personId = person.id,
                    date = date,
                    slotRange = slot,
                    table = table,
                    title = title,
                    message = message,
                ) { }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// PPL-08, Успешно отправлено
// ---------------------------------------------------------------------------

@Composable
fun BookingSuccessScreen(state: AppState, meetingId: String, isCounter: Boolean) {
    val meeting = state.meetings.firstOrNull { it.id == meetingId }
    if (meeting == null) {
        Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
            DetailTopBar(title = "Успешно отправлено", onBack = { state.backToMeetingsOutgoing() })
            EmptyState(title = "Встреча не найдена", text = "Откройте раздел «Встречи», чтобы посмотреть актуальные заявки.")
        }
        return
    }
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val otherName = personDative(otherId, state.people.firstOrNull { it.id == otherId }?.name.orEmpty())
    val tableNumber = parseTableNumber(meeting.location)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 17.dp),
    ) {
        Spacer(Modifier.height(34.dp))
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(SiriusShape)
                .background(SiriusColors.TealTint)
                .align(Alignment.CenterHorizontally),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.CheckSingle,
                contentDescription = null,
                tint = SiriusColors.TealDark,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        WireText(
            text = "Успешно отправлено",
            size = 26.sp,
            lineHeight = 29.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        WireText(
            text = if (isCounter) {
                "Встречное предложение отправлено $otherName. Он получит уведомление и сможет принять его или отклонить."
            } else {
                "Заявка на встречу отправлена $otherName. Он получит уведомление и сможет принять её или предложить другое время."
            },
            size = 14.sp,
            lineHeight = 20.sp,
            color = SiriusColors.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(18.dp))
        AppCard(padding = PaddingValues(17.dp)) {
            BookingSummaryRow("Дата", formatDayMonthYear(meeting.startsAt.take(10)))
            BookingDivider()
            BookingSummaryRow("Время", "${meeting.startClock}–${meeting.endClock}")
            BookingDivider()
            BookingSummaryRow("Стол", if (tableNumber != null) "Стол $tableNumber" else meeting.location)
            BookingDivider()
            BookingSummaryRow("Тема", meeting.title)
        }
        Spacer(Modifier.height(16.dp))
        SiriusButton(
            text = "Готово",
            onClick = { state.openMeetingFromSuccess(meetingId) },
            height = 52.dp,
        )
        val meetingPoiId = remember(meeting.location, meeting.title) {
            MapVenueData.resolvePoiForVenue(
                location = meeting.location.ifBlank { meeting.title },
                fallbackKind = "meeting",
            )
        }
        Spacer(Modifier.height(10.dp))
        SiriusButton(
            text = "Маршрут к зоне встречи",
            onClick = {
                state.openMapWithRouteTo(
                    poiId = meetingPoiId,
                    title = meeting.title,
                    subtitle = listOf(
                        meeting.dayLabel,
                        "${meeting.startClock}–${meeting.endClock}",
                        meeting.location,
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    tableNumber = tableNumber,
                )
            },
            kind = SiriusButtonKind.Secondary,
            height = 48.dp,
        )
        Spacer(Modifier.height(28.dp))
    }
}

// ---------------------------------------------------------------------------
// PPL-09, Встреча
// ---------------------------------------------------------------------------

@Composable
fun MeetingDetailScreen(state: AppState, meetingId: String, fromSuccess: Boolean) {
    val meeting = state.meetings.firstOrNull { it.id == meetingId }
    if (meeting == null) {
        Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
            DetailTopBar(title = "Встреча", onBack = { state.handleBack() })
            EmptyState(title = "Встреча не найдена", text = "Возможно, она была удалена или недоступна.")
        }
        return
    }
    val me = state.profile?.id.orEmpty()
    val owner = meeting.ownerId == me
    val incoming = meeting.isIncoming(me)
    val otherId = if (owner) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    var cancelOpen by remember { mutableStateOf(false) }
    var acceptOpen by remember { mutableStateOf(false) }
    val statusText = when (meeting.status) {
        "pending" -> "Ожидает"
        "accepted" -> "Принята"
        "declined" -> "Отклонена"
        "cancelled" -> "Отменена"
        else -> meeting.statusLabel
    }
    val statusTone = when (meeting.status) {
        "accepted" -> WireStatusTone.Ok
        "declined", "cancelled" -> WireStatusTone.Bad
        else -> WireStatusTone.Warn
    }
    val actionBusy = state.meetingActionId == meeting.id

    Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
        DetailTopBar(title = "Встреча", onBack = { state.handleBack() })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 340.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp)
                    .navigationBarsPadding(),
            ) {
                Spacer(Modifier.height(4.dp))
                AppCard(padding = PaddingValues(if (compact) 15.dp else 17.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireStatus(statusText, statusTone)
                        Spacer(Modifier.width(8.dp))
                        WireText(
                            text = "${meeting.dayLabel}, ${meeting.timeRangeWithZone}",
                            size = if (compact) 11.5.sp else 12.5.sp,
                            lineHeight = 16.sp,
                            color = SiriusColors.Muted,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    WireText(
                        text = meeting.title,
                        size = if (compact) 19.sp else 20.sp,
                        lineHeight = if (compact) 23.sp else 25.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(SiriusShape)
                                .clickable { state.openPerson(otherId) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PhotoPlaceholder(size = if (compact) 42.dp else 46.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                WireText(
                                    text = other?.name ?: "Участник",
                                    size = if (compact) 15.sp else 16.sp,
                                    lineHeight = 19.sp,
                                    weight = FontWeight.Bold,
                                    color = SiriusColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                WireText(
                                    text = other?.subtitle.orEmpty().ifBlank { other?.position.orEmpty() },
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(SiriusShape)
                                .background(SiriusColors.TealTint)
                                .clickable { state.openMapForMeeting(meeting) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.Map,
                                contentDescription = "Показать стол на карте",
                                tint = SiriusColors.TealDark,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                AppCard(padding = PaddingValues(17.dp)) {
                    BookingSummaryRow("Дата", formatDayMonthYear(meeting.startsAt.take(10)))
                    BookingDivider()
                    BookingSummaryRow("Время", "${meeting.startClock}–${meeting.endClock} МСК")
                    BookingDivider()
                    BookingSummaryRow("Место", meeting.location)
                }
                if (meeting.status in setOf("accepted", "confirmed", "pending")) {
                    val meetingPoiId = remember(meeting.location, meeting.title) {
                        MapVenueData.resolvePoiForVenue(
                            location = meeting.location.ifBlank { meeting.title },
                            fallbackKind = "meeting",
                        )
                    }
                    val meetingPoiTitle = MapVenueData.poiMetaById(meetingPoiId)?.shortName
                        ?: MapVenueData.zoneById(meetingPoiId)?.name
                        ?: "Партнеринг"
                    val tableNumber = parseTableNumber(meeting.location)
                    Spacer(Modifier.height(12.dp))
                    AppCard(
                        background = SiriusColors.TealTint,
                        borderColor = SiriusColors.Teal.copy(alpha = 0.45f),
                        padding = PaddingValues(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(SiriusShape)
                                    .background(SiriusColors.Surface),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = WireIcons.Map,
                                    contentDescription = null,
                                    tint = SiriusColors.TealDark,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                WireText(
                                    text = if (meeting.status == "accepted" || meeting.status == "confirmed") {
                                        "Встреча подтверждена · 2 этаж"
                                    } else {
                                        "Предстоящая встреча · 2 этаж"
                                    },
                                    size = 13.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Bold,
                                    color = SiriusColors.Ink,
                                )
                                WireText(
                                    text = buildString {
                                        append(meetingPoiTitle)
                                        if (tableNumber != null) append(" · Стол $tableNumber")
                                    },
                                    size = 12.sp,
                                    lineHeight = 15.sp,
                                    color = SiriusColors.TealDeep,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        SiriusButton(
                            text = "Маршрут к зоне встречи",
                            onClick = {
                                state.openMapWithRouteTo(
                                    poiId = meetingPoiId,
                                    title = meeting.title,
                                    subtitle = listOf(
                                        meeting.dayLabel,
                                        "${meeting.startClock}–${meeting.endClock}",
                                        meeting.location,
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    tableNumber = tableNumber,
                                )
                            },
                            height = 44.dp,
                        )
                    }
                }
                if (meeting.message.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    AppCard(padding = PaddingValues(17.dp)) {
                        WireText("Сообщение", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted)
                        Spacer(Modifier.height(4.dp))
                        WireText(
                            text = meeting.message,
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Ink,
                        )
                    }
                }
                if (meeting.reason.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    AppCard(padding = PaddingValues(17.dp)) {
                        WireText("Причина", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted)
                        Spacer(Modifier.height(4.dp))
                        WireText(
                            text = meeting.reason,
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Ink,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                when {
                    meeting.status == "pending" && incoming -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SiriusButton(
                                text = "Принять встречу",
                                onClick = { acceptOpen = true },
                                enabled = state.meetingActionId == null,
                                loading = actionBusy,
                                height = 52.dp,
                            )
                            SiriusButton(
                                text = "Предложить другое время",
                                onClick = { state.openCounterOffer(meeting.id) },
                                kind = SiriusButtonKind.Secondary,
                                enabled = state.meetingActionId == null,
                                height = 50.dp,
                            )
                            SiriusButton(
                                text = "Отклонить",
                                onClick = { state.respondMeeting(meeting.id, "declined") },
                                kind = SiriusButtonKind.Danger,
                                enabled = state.meetingActionId == null && !actionBusy,
                                height = 50.dp,
                            )
                        }
                    }
                    meeting.status == "pending" && owner -> {
                        SiriusButton(
                            text = "Отозвать",
                            onClick = { state.respondMeeting(meeting.id, "cancelled") },
                            kind = SiriusButtonKind.Secondary,
                            enabled = state.meetingActionId == null,
                            loading = actionBusy,
                            height = 50.dp,
                        )
                    }
                    meeting.status == "accepted" -> {
                        SiriusButton(
                            text = "Отменить встречу",
                            onClick = { cancelOpen = true },
                            kind = SiriusButtonKind.Danger,
                            enabled = state.meetingActionId == null,
                            height = 50.dp,
                        )
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    if (acceptOpen) {
        AcceptMeetingConfirmModal(
            state = state,
            meeting = meeting,
            onDismiss = { acceptOpen = false },
        )
    }

    if (cancelOpen) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxWidth < 340.dp
            CancelMeetingSheet(
                state = state,
                meeting = meeting,
                compact = compact,
                loading = actionBusy,
                onDismiss = { if (state.meetingActionId == null) cancelOpen = false },
                onConfirm = { reason ->
                    state.cancelScheduledMeeting(meeting.id, reason) { cancelOpen = false }
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// PPL-10, Встречное предложение
// ---------------------------------------------------------------------------

@Composable
fun CounterOfferScreen(state: AppState, meetingId: String) {
    val original = state.meetings.firstOrNull { it.id == meetingId }
    if (original == null) {
        Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
            DetailTopBar(title = "Другое время", onBack = { state.handleBack() })
            EmptyState(title = "Встреча не найдена", text = "Не удалось открыть исходное предложение.")
        }
        return
    }
    val me = state.profile?.id.orEmpty()
    val otherId = if (original.ownerId == me) original.personId else original.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val dates = remember { summitBookingDates() }
    val initialDateIndex = dates.indexOf(original.startsAt.take(10)).coerceAtLeast(0)
    val initialTimeIndex = BOOKING_TIME_SLOTS.indexOfFirst { it.substringBefore('–') == original.startClock }.coerceAtLeast(0)
    val parsedTable = parseTableNumber(original.location)
    val initialTable = when {
        parsedTable != null && parsedTable !in BOOKING_UNAVAILABLE_TABLES -> parsedTable
        5 !in BOOKING_UNAVAILABLE_TABLES -> 5
        else -> 0
    }
    var dateIndex by rememberSaveable(meetingId) { mutableStateOf(initialDateIndex) }
    var timeIndex by rememberSaveable(meetingId) { mutableStateOf(initialTimeIndex) }
    var table by rememberSaveable(meetingId) { mutableStateOf(initialTable) }
    var confirmOpen by remember { mutableStateOf(false) }
    val options = state.meetingOptions[otherId]
    val optionsLoading = state.meetingOptionsLoading[otherId] == true
    val date = dates[dateIndex.coerceIn(dates.indices)]
    val slot = BOOKING_TIME_SLOTS[timeIndex.coerceIn(BOOKING_TIME_SLOTS.indices)]
    val slotEnabled = options == null || bookingSlotEnabled(date, slot, options)
    val canSubmit = slotEnabled && table > 0 && !state.bookingSubmitting

    LaunchedEffect(meetingId, otherId) {
        state.clearBookingError()
        state.loadMeetingOptions(otherId, force = true)
    }

    Column(Modifier.fillMaxSize().background(SiriusColors.Background)) {
        DetailTopBar(title = "Другое время", onBack = { state.handleBack() })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 340.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp)
                    .navigationBarsPadding(),
            ) {
                Spacer(Modifier.height(4.dp))
                AppCard(padding = PaddingValues(if (compact) 14.dp else 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PhotoPlaceholder(size = if (compact) 40.dp else 44.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            WireText(
                                text = other?.name ?: "Участник",
                                size = 15.sp,
                                lineHeight = 19.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            WireText(
                                text = other?.subtitle.orEmpty().ifBlank { other?.position.orEmpty() },
                                size = 12.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(SiriusShape)
                                .background(SiriusColors.SoftBg)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            WireText("встреча", size = 11.5.sp, lineHeight = 14.sp, color = SiriusColors.Muted)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .background(SiriusColors.SoftBg)
                        .border(1.5.dp, SiriusColors.LineStrong, SiriusShape)
                        .padding(horizontal = 15.dp, vertical = 13.dp),
                ) {
                    WireText("Исходное предложение", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted)
                    WireText(
                        text = "${formatDayMonthYear(original.startsAt.take(10))}, ${original.timeRangeWithZone}" +
                            (parsedTable?.let { ", стол $it" } ?: ""),
                        size = 14.sp,
                        lineHeight = 18.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                    WireText(
                        text = original.title,
                        size = 12.5.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(Modifier.height(18.dp))
                BookingSectionTitle("Новое время")
                Spacer(Modifier.height(2.dp))
                BookingTimeWheelRow(
                    dates = dates,
                    dateIndex = dateIndex,
                    timeIndex = timeIndex,
                    compact = compact,
                    onDate = {
                        dateIndex = it
                        state.clearBookingError()
                    },
                    onTime = {
                        timeIndex = it
                        state.clearBookingError()
                    },
                )
                if (optionsLoading && options == null) {
                    WireText(
                        text = "Проверяем свободные слоты…",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                } else if (!slotEnabled) {
                    Spacer(Modifier.height(4.dp))
                    NoteBox(
                        text = state.bookingError
                            ?: "Этот слот уже заняли. Выберите другое время — свободные слоты обновились без автоподмены.",
                        error = true,
                    )
                }
                Spacer(Modifier.height(16.dp))
                BookingSectionTitle("Стол")
                Spacer(Modifier.height(8.dp))
                BookingTableGrid(
                    selected = table.takeIf { it > 0 },
                    compact = compact,
                    onSelect = {
                        table = it
                        state.clearBookingError()
                    },
                )
                state.bookingError?.takeIf { slotEnabled }?.let { error ->
                    Spacer(Modifier.height(8.dp))
                    NoteBox(text = error, error = true)
                }
                Spacer(Modifier.height(16.dp))
                SiriusButton(
                    text = "Предложить",
                    onClick = { confirmOpen = true },
                    enabled = canSubmit,
                    height = 52.dp,
                )
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    if (confirmOpen) {
        BookingCorrectnessModal(
            state = state,
            person = other,
            date = date,
            slotRange = slot,
            table = table.takeIf { it > 0 },
            topic = original.title,
            message = null,
            loading = state.bookingSubmitting,
            error = state.bookingError,
            onDismiss = {
                if (!state.bookingSubmitting) {
                    confirmOpen = false
                    state.clearBookingError()
                }
            },
            onConfirm = {
                val selectedTable = table
                if (selectedTable <= 0) {
                    state.clearBookingError()
                } else {
                    state.submitCounterOffer(
                        meetingId = original.id,
                        date = date,
                        slotRange = slot,
                        table = selectedTable,
                        title = original.title,
                        message = "",
                    ) { }
                }
            },
        )
    }
}

private fun parseTableNumber(location: String): Int? =
    Regex("""стол\s*(\d+)""", RegexOption.IGNORE_CASE).find(location)?.groupValues?.getOrNull(1)?.toIntOrNull()

private fun personDative(personId: String, fallbackName: String): String = when (personId) {
    "anna-petrova" -> "Анне Петровой"
    "mark-levin" -> "Марку Левину"
    "dmitry-volkov" -> "Дмитрию Волкову"
    "maria-kim" -> "Марии Ким"
    "elena-sokolova" -> "Елене Соколовой"
    "igor-smirnov" -> "Игорю Смирнову"
    "olga-kuznetsova" -> "Ольге Кузнецовой"
    else -> fallbackName.ifBlank { "участнику" }
}

// ---------------------------------------------------------------------------
// Shared booking components
// ---------------------------------------------------------------------------

@Composable
private fun BookingPersonCard(person: Person, compact: Boolean) {
    AppCard(padding = PaddingValues(if (compact) 14.dp else 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhotoPlaceholder(size = if (compact) 42.dp else 46.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = person.name,
                    size = if (compact) 15.sp else 16.sp,
                    lineHeight = 19.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WireText(
                    text = person.subtitle,
                    size = 12.5.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun BookingSectionTitle(text: String) {
    WireText(
        text = text,
        size = 16.sp,
        lineHeight = 20.sp,
        weight = FontWeight.Bold,
        color = SiriusColors.Ink,
        letterSpacing = (-0.2).sp,
    )
}

@Composable
private fun BookingTimeWheelRow(
    dates: List<String>,
    dateIndex: Int,
    timeIndex: Int,
    compact: Boolean,
    onDate: (Int) -> Unit,
    onTime: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(96.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        WheelPicker(
            items = dates.map { it.takeLast(2).trimStart('0') },
            selectedIndex = dateIndex,
            onSelected = onDate,
            modifier = Modifier.width(if (compact) 34.dp else 40.dp),
            selectedSize = 20.sp,
            unselectedSize = 13.sp,
        )
        WireText(
            text = "мая,",
            size = if (compact) 16.sp else 18.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            modifier = Modifier.padding(horizontal = if (compact) 5.dp else 8.dp),
            softWrap = false,
        )
        WheelPicker(
            items = BOOKING_TIME_SLOTS,
            selectedIndex = timeIndex,
            onSelected = onTime,
            modifier = Modifier.width(if (compact) 148.dp else 176.dp),
            selectedSize = if (compact) 19.sp else 20.sp,
            unselectedSize = 13.sp,
        )
    }
}

@Composable
private fun BookingTableGrid(
    selected: Int?,
    compact: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp)) {
        (1..20).toList().chunked(5).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp),
            ) {
                row.forEach { number ->
                    val unavailable = number in BOOKING_UNAVAILABLE_TABLES
                    val isSelected = selected == number
                    val shape = SiriusShape
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(if (compact) 40.dp else 43.dp)
                            .clip(shape)
                            .background(
                                when {
                                    isSelected -> SiriusColors.Dark
                                    unavailable -> SiriusColors.SoftBg
                                    else -> SiriusColors.Surface
                                },
                            )
                            .border(
                                1.dp,
                                if (isSelected) SiriusColors.Dark else SiriusColors.Line,
                                shape,
                            )
                            .clickable(enabled = !unavailable) { onSelect(number) },
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = number.toString(),
                            size = if (compact) 13.sp else 14.sp,
                            lineHeight = 16.sp,
                            weight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            color = when {
                                isSelected -> Color.White
                                unavailable -> SiriusColors.LineStrong
                                else -> SiriusColors.Ink
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookingSummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(
            text = label,
            size = 12.5.sp,
            lineHeight = 16.sp,
            color = SiriusColors.Muted,
        )
        Spacer(Modifier.width(12.dp))
        WireText(
            text = value,
            size = 14.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BookingDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(SiriusColors.Line))
}

@Composable
private fun NoteBox(text: String, error: Boolean = false) {
    val shape = SiriusShape
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (error) SiriusColors.DangerTint else SiriusColors.SoftBg)
            .border(1.5.dp, if (error) SiriusColors.DangerLine else SiriusColors.LineStrong, shape)
            .padding(horizontal = 13.dp, vertical = 11.dp),
    ) {
        WireText(
            text = text,
            size = 12.5.sp,
            lineHeight = 17.sp,
            color = if (error) SiriusColors.Danger else SiriusColors.Muted,
        )
    }
}

@Composable
private fun WheelPicker(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    selectedSize: TextUnit = 20.sp,
    unselectedSize: TextUnit = 13.sp,
) {
    if (items.isEmpty()) return
    val safeSelected = selectedIndex.coerceIn(0, items.lastIndex)
    val listState = rememberLazyListState()
    val flingBehavior = rememberSnapFlingBehavior(
        lazyListState = listState,
        snapPosition = SnapPosition.Center,
    )
    val scope = rememberCoroutineScope()
    val itemHeight = 32.dp
    val itemHeightPx = with(LocalDensity.current) { itemHeight.toPx() }
    fun centeredTarget(index: Int): Pair<Int, Int> {
        val safe = index.coerceIn(0, items.lastIndex)
        val first = (safe - 1).coerceAtLeast(0)
        val offset = if (safe > 0) itemHeightPx.roundToInt() else 0
        return first to offset
    }

    val centeredIndex by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
            info.visibleItemsInfo.minByOrNull { item ->
                abs((item.offset + item.size / 2f) - center)
            }?.index ?: 0
        }
    }
    val currentOnSelected by rememberUpdatedState(onSelected)
    val currentSelected by rememberUpdatedState(safeSelected)
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val (first, offset) = centeredTarget(safeSelected)
        listState.scrollToItem(first, offset)
        initialized = true
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && initialized) {
                val index = centeredIndex.coerceIn(0, items.lastIndex)
                if (index != currentSelected) currentOnSelected(index)
            }
        }
    }
    LaunchedEffect(safeSelected, initialized) {
        if (!initialized || listState.isScrollInProgress) return@LaunchedEffect
        val info = listState.layoutInfo
        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
        val current = info.visibleItemsInfo.minByOrNull { item ->
            abs((item.offset + item.size / 2f) - center)
        }?.index
        if (current != safeSelected) {
            val (first, offset) = centeredTarget(safeSelected)
            listState.animateScrollToItem(first, offset)
        }
    }

    Box(modifier = modifier.height(96.dp).clipToBounds()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            flingBehavior = flingBehavior,
            contentPadding = PaddingValues(vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(items) { index, text ->
                val isCentered = index == centeredIndex
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .clickable {
                            onSelected(index)
                            val (first, offset) = centeredTarget(index)
                            scope.launch { listState.animateScrollToItem(first, offset) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        text = text,
                        size = if (isCentered) selectedSize else unselectedSize,
                        lineHeight = if (isCentered) selectedSize * 1.18f else unselectedSize * 1.2f,
                        weight = if (isCentered) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (isCentered) SiriusColors.Ink else SiriusColors.Muted.copy(alpha = 0.52f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(24.dp)
                .background(
                    Brush.verticalGradient(listOf(SiriusColors.Background, SiriusColors.Background.copy(alpha = 0f))),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(24.dp)
                .background(
                    Brush.verticalGradient(listOf(SiriusColors.Background.copy(alpha = 0f), SiriusColors.Background)),
                ),
        )
    }
}
