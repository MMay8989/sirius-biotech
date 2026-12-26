package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.ScheduleConflictItem
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.ScaleInFromOrigin
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.WireText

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
) {
    Dialog(
        onDismissRequest = { if (!loading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x660F1F21))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (!loading) onDismiss() },
                )
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            ScaleInFromOrigin(origin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .background(SiriusColors.Surface)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WireText(
                        text = title,
                        size = 20.sp,
                        lineHeight = 24.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    CloseButton(onClick = onDismiss)
                }
                Spacer(Modifier.height(12.dp))

                AppCard(
                    background = SiriusColors.Background,
                    borderColor = SiriusColors.Line,
                    padding = PaddingValues(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RemotePhoto(url = person?.avatarUrl, size = 44.dp)
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            WireText(
                                text = person?.name ?: "Участник",
                                size = 14.5.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                                maxLines = 2,
                            )
                            val subtitle = person?.let {
                                listOf(it.position, it.company).filter { value -> value.isNotBlank() }.joinToString(", ")
                                    .ifBlank { it.categoryLabel }
                            }.orEmpty()
                            if (subtitle.isNotBlank()) {
                                WireText(
                                    text = subtitle,
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    modifier = Modifier.padding(top = 2.dp),
                                    maxLines = 2,
                                )
                            }
                        }
                    }
                }

                if (details.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    AppCard(padding = PaddingValues(horizontal = 15.dp, vertical = 4.dp)) {
                        details.forEachIndexed { index, (label, value) ->
                            if (index > 0) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                WireText(
                                    text = label,
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    modifier = Modifier.width(84.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                WireText(
                                    text = value,
                                    size = 13.5.sp,
                                    lineHeight = 18.sp,
                                    weight = FontWeight.SemiBold,
                                    color = SiriusColors.Ink,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                if (conflicts.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    AppCard(
                        background = SiriusColors.WarnBg,
                        borderColor = Color(0xFFE2D1B5),
                        padding = PaddingValues(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(SiriusShape)
                                    .background(Color(0xFFF1E3C9)),
                                contentAlignment = Alignment.Center,
                            ) {
                                WireText("!", size = 15.sp, lineHeight = 16.sp, weight = FontWeight.ExtraBold, color = SiriusColors.Warn)
                            }
                            Spacer(Modifier.width(9.dp))
                            WireText(
                                text = "Время пересекается с вашим расписанием",
                                size = 13.5.sp,
                                lineHeight = 17.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        conflicts.take(4).forEach { item ->
                            WireText(
                                text = "• ${item.title}, ${item.timeLabel}",
                                size = 12.5.sp,
                                lineHeight = 17.sp,
                                color = SiriusColors.Ink,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                        if (conflicts.size > 4) {
                            WireText(
                                text = "и ещё ${conflicts.size - 4}",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                            )
                        }
                    }
                }

                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    AppCard(
                        background = SiriusColors.DangerBg,
                        borderColor = SiriusColors.DangerLine,
                        padding = PaddingValues(13.dp),
                    ) {
                        WireText(error, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
                    }
                }

                Spacer(Modifier.height(16.dp))
                SiriusButton(
                    text = confirmLabel,
                    onClick = onConfirm,
                    kind = confirmKind,
                    enabled = !loading,
                    loading = loading,
                    height = 50.dp,
                )
                Spacer(Modifier.height(8.dp))
                SiriusButton(
                    text = secondaryLabel,
                    onClick = onDismiss,
                    kind = SiriusButtonKind.Secondary,
                    enabled = !loading,
                    height = 50.dp,
                )
            }
            }
        }
    }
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
) {
    val startClock = slotRange.substringBefore('–')
    val endClock = slotRange.substringAfter('–', startClock)
    val conflicts = remember(date, startClock, endClock, state.sessions, state.meetings, state.profile) {
        state.scheduleConflictsFor(date, startClock, endClock)
    }
    val details = buildList {
        add("Дата" to formatDayMonthYear(date))
        add("Время" to slotRange)
        add("Стол" to (table?.let { "Стол $it" } ?: "Не выбран"))
        if (!topic.isNullOrBlank()) add("Тема" to topic)
        if (!message.isNullOrBlank()) add("Сообщение" to message)
    }
    MeetingConfirmModal(
        title = "Подтвердите корректность данных",
        person = person,
        details = details,
        conflicts = conflicts,
        confirmLabel = "Подтвердить",
        secondaryLabel = "Изменить",
        loading = loading,
        error = error,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

@Composable
fun AcceptMeetingConfirmModal(
    state: AppState,
    meeting: Meeting,
    onDismiss: () -> Unit,
) {
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val conflicts = remember(meeting, state.sessions, state.meetings, state.profile) {
        state.scheduleConflictsFor(
            date = meeting.startsAt.take(10),
            startClock = meeting.startClock,
            endClock = meeting.endClock,
            excludeMeetingId = meeting.id,
        )
    }
    val details = buildList {
        add("Встреча" to meeting.title)
        add("Дата" to formatDayMonthYear(meeting.startsAt.take(10)))
        add("Время" to "${meeting.startClock}–${meeting.endClock} МСК")
        if (meeting.location.isNotBlank()) add("Место" to meeting.location)
        if (meeting.message.isNotBlank()) add("Сообщение" to meeting.message)
    }
    MeetingConfirmModal(
        title = "Подтвердите встречу",
        person = other,
        details = details,
        conflicts = conflicts,
        confirmLabel = "Подтвердить",
        secondaryLabel = "Отмена",
        loading = false,
        error = null,
        onDismiss = onDismiss,
        onConfirm = {
            onDismiss()
            state.respondMeeting(meeting.id, "accepted")
        },
    )
}

@Composable
fun DeclineMeetingConfirmModal(
    state: AppState,
    meeting: Meeting,
    onDismiss: () -> Unit,
) {
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val details = buildList {
        add("Встреча" to meeting.title)
        add("Дата" to formatDayMonthYear(meeting.startsAt.take(10)))
        add("Время" to "${meeting.startClock}–${meeting.endClock} МСК")
    }
    MeetingConfirmModal(
        title = "Отклонить встречу?",
        person = other,
        details = details,
        conflicts = emptyList(),
        confirmLabel = "Отклонить",
        secondaryLabel = "Отмена",
        loading = false,
        error = null,
        confirmKind = SiriusButtonKind.Danger,
        onDismiss = onDismiss,
        onConfirm = {
            onDismiss()
            state.respondMeeting(meeting.id, "declined")
        },
    )
}
