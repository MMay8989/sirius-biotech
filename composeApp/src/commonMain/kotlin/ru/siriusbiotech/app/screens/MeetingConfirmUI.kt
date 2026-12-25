package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.ScheduleConflictItem
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssShakeContainer
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText

/**
 * 100% Authentic MSS confirmation bottom sheet (`MssBottomSheet` + `bottom_sheet_view.xml` +
 * `meeting_details_*` field styling + `MssShakeContainer` on error).
 * Zero external screen dependencies — pure KMP `commonMain`.
 */
@Composable
fun MeetingConfirmModal(
    title: String,
    person: Person?,
    details: List<Pair<String, String>>,
    conflicts: List<ScheduleConflictItem>,
    confirmLabel: String,
    secondaryLabel: String,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmKind: SiriusButtonKind = SiriusButtonKind.Primary,
    ru: Boolean = true,
) {
    val fallbackAttendeeName = if (ru) "Участник" else "Attendee"
    var errorShakeCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(error) {
        if (!error.isNullOrBlank()) errorShakeCount += 1
    }

    MssBottomSheet(
        visible = true,
        onDismiss = { if (!loading) onDismiss() },
        title = title,
        showCloseButton = !loading,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            // Attendee summary card (`colorSurfaceDim` #EDEFF2, 8dp radius matching attendee_meeting_item_*)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SiriusColors.SurfaceDim)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MssAvatar(
                    name = person?.name ?: fallbackAttendeeName,
                    avatarUrl = person?.avatarUrl,
                    size = 44.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    WireText(
                        text = person?.name ?: fallbackAttendeeName,
                        size = 15.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = person?.let {
                        listOf(it.position, it.company)
                            .filter { value -> value.isNotBlank() }
                            .joinToString(", ")
                            .ifBlank { it.categoryLabel }
                    }.orEmpty()
                    if (subtitle.isNotBlank()) {
                        WireText(
                            text = subtitle,
                            size = 13.sp,
                            lineHeight = 17.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            // Detail rows (`colorSurfaceDim` body with MSS round field icons & hairline dividers)
            if (details.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SiriusColors.SurfaceDim)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    details.forEachIndexed { index, (label, value) ->
                        if (index > 0) {
                            MssDivider(color = SiriusColors.SecondaryContainer)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MssRoundFieldIcon(
                                icon = detailIconForLabel(label),
                                activated = false,
                            )
                            Spacer(Modifier.width(10.dp))
                            WireText(
                                text = label,
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                modifier = Modifier.width(78.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            WireText(
                                text = value,
                                size = 14.sp,
                                lineHeight = 19.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Schedule conflict warning (`colorSurfaceContainerHighest` #F2F3F5 + `icon_blocked_24` #FB1616)
            if (conflicts.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MssShapes.Badge)
                        .background(SiriusColors.SurfaceContainerHighest)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = WireIcons.Blocked,
                            contentDescription = null,
                            tint = SiriusColors.Danger,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        WireText(
                            text = if (ru) "Пересекается с расписанием" else "Overlaps with your schedule",
                            size = 14.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    conflicts.take(4).forEach { item ->
                        WireText(
                            text = "• ${item.title}, ${item.timeLabel}",
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                    if (conflicts.size > 4) {
                        WireText(
                            text = if (ru) "и ещё ${conflicts.size - 4}" else "and ${conflicts.size - 4} more",
                            size = 12.sp,
                            lineHeight = 16.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                        )
                    }
                }
            }

            // Inline error with MSS shake feedback
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                MssShakeContainer(triggerKey = errorShakeCount) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MssShapes.Badge)
                            .background(SiriusColors.ErrorContainer)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = WireIcons.Blocked,
                            contentDescription = null,
                            tint = SiriusColors.Danger,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        WireText(
                            text = error,
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.OnErrorContainer,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            SiriusButton(
                text = confirmLabel,
                onClick = onConfirm,
                kind = confirmKind,
                enabled = !loading,
                loading = loading,
                height = 52.dp,
            )
            Spacer(Modifier.height(4.dp))
            MssBorderlessMeetingButton(
                text = secondaryLabel,
                onClick = onDismiss,
                enabled = !loading,
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

private fun detailIconForLabel(label: String) = when {
    label.contains("Дат", ignoreCase = true) || label.contains("Date", ignoreCase = true) -> WireIcons.Calendar
    label.contains("Врем", ignoreCase = true) || label.contains("Time", ignoreCase = true) -> WireIcons.ClockAlarm
    label.contains("Стол", ignoreCase = true) ||
        label.contains("Мест", ignoreCase = true) ||
        label.contains("Table", ignoreCase = true) ||
        label.contains("Place", ignoreCase = true) ||
        label.contains("Location", ignoreCase = true) -> WireIcons.PinSmall
    label.contains("Сообщ", ignoreCase = true) || label.contains("Message", ignoreCase = true) -> WireIcons.Message
    else -> MssParagraphIcon
}

@Composable
fun BookingCorrectnessModal(
    state: AppState,
    person: Person?,
    date: String,
    slotRange: String,
    table: Int?,
    topic: String?,
    message: String?,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    customLocation: String? = null,
    excludeMeetingId: String? = null,
) {
    val ru = state.lang != "en"
    val startClock = slotRange.substringBefore('–')
    val endClock = slotRange.substringAfter('–', startClock)
    val conflicts = remember(date, startClock, endClock, excludeMeetingId, state.sessions, state.meetings, state.profile) {
        state.scheduleConflictsFor(date, startClock, endClock, excludeMeetingId = excludeMeetingId)
    }
    val cleanCustomLocation = customLocation?.trim().orEmpty()
    val placeLabel = when {
        cleanCustomLocation.isNotBlank() -> cleanCustomLocation
        table != null && table > 0 -> if (ru) "Партнёринг, Стол $table" else "Partnering, Table $table"
        else -> if (ru) "Не выбрано" else "Not selected"
    }
    val details = buildList {
        add((if (ru) "Дата" else "Date") to formatDayMonthYear(date))
        add((if (ru) "Время" else "Time") to slotRange)
        add((if (ru) "Место" else "Place") to placeLabel)
        if (!topic.isNullOrBlank()) add((if (ru) "Тема" else "Subject") to topic)
        if (!message.isNullOrBlank()) add((if (ru) "Сообщение" else "Message") to message)
    }
    MeetingConfirmModal(
        title = if (ru) "Подтвердите данные встречи" else "Confirm meeting details",
        person = person,
        details = details,
        conflicts = conflicts,
        confirmLabel = if (ru) "Подтвердить" else "Confirm",
        secondaryLabel = if (ru) "Изменить" else "Edit",
        loading = loading,
        error = error,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        ru = ru,
    )
}

@Composable
fun AcceptMeetingConfirmModal(
    state: AppState,
    meeting: Meeting,
    onDismiss: () -> Unit,
) {
    val ru = state.lang != "en"
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val meetingDate = meeting.moscowDate
    val conflicts = remember(meeting, state.sessions, state.meetings, state.profile) {
        state.scheduleConflictsFor(
            date = meetingDate,
            startClock = meeting.startClock,
            endClock = meeting.endClock,
            excludeMeetingId = meeting.id,
        )
    }
    val details = buildList {
        add((if (ru) "Тема" else "Subject") to meeting.title)
        add((if (ru) "Дата" else "Date") to formatDayMonthYear(meetingDate))
        add((if (ru) "Время" else "Time") to "${meeting.startClock}–${meeting.endClock} ${if (ru) "МСК" else "MSK"}")
        if (meeting.location.isNotBlank()) add((if (ru) "Место" else "Place") to meeting.location)
        if (meeting.message.isNotBlank()) add((if (ru) "Сообщение" else "Message") to meeting.message)
    }
    MeetingConfirmModal(
        title = if (ru) "Подтвердить встречу?" else "Confirm meeting?",
        person = other,
        details = details,
        conflicts = conflicts,
        confirmLabel = if (ru) "Подтвердить" else "Confirm meeting",
        secondaryLabel = if (ru) "Отмена" else "Cancel",
        loading = false,
        error = null,
        onDismiss = onDismiss,
        onConfirm = {
            onDismiss()
            state.respondMeeting(meeting.id, "accepted")
        },
        ru = ru,
    )
}

@Composable
fun DeclineMeetingConfirmModal(
    state: AppState,
    meeting: Meeting,
    onDismiss: () -> Unit,
) {
    val ru = state.lang != "en"
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val meetingDate = meeting.moscowDate
    val details = buildList {
        add((if (ru) "Тема" else "Subject") to meeting.title)
        add((if (ru) "Дата" else "Date") to formatDayMonthYear(meetingDate))
        add((if (ru) "Время" else "Time") to "${meeting.startClock}–${meeting.endClock} ${if (ru) "МСК" else "MSK"}")
    }
    MeetingConfirmModal(
        title = if (ru) "Отказаться от встречи?" else "Reject meeting?",
        person = other,
        details = details,
        conflicts = emptyList(),
        confirmLabel = if (ru) "Отказаться от встречи" else "Reject meeting",
        secondaryLabel = if (ru) "Отмена" else "Cancel",
        loading = false,
        error = null,
        confirmKind = SiriusButtonKind.Danger,
        onDismiss = onDismiss,
        onConfirm = {
            onDismiss()
            state.respondMeeting(meeting.id, "declined")
        },
        ru = ru,
    )
}
