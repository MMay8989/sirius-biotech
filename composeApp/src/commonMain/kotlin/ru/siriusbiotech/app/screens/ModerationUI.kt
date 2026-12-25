package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ReportSheet(
    subjectName: String,
    subjectSubtitle: String,
    avatarUrl: String,
    busy: Boolean,
    error: String?,
    sent: Boolean,
    onDismiss: () -> Unit,
    onSend: (reason: String, comment: String) -> Unit,
) {
    var reason by remember { mutableStateOf("Спам") }
    var comment by remember { mutableStateOf("") }
    val reasons = listOf("Спам", "Неприемлемое поведение", "Фейковый профиль", "Другое")

    WireBottomSheet(onDismiss = { if (!busy) onDismiss() }) {
        if (sent) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier.size(58.dp).clip(SiriusShape).background(SiriusColors.TealTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(WireIcons.Check, contentDescription = null, tint = SiriusColors.TealDark, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(14.dp))
            WireText("Жалоба отправлена", size = 20.sp, lineHeight = 24.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
            Spacer(Modifier.height(6.dp))
            WireText(
                "Мы получили обращение и передадим его модерации.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(18.dp))
            SiriusButton("Готово", onDismiss, height = 50.dp)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    "Пожаловаться",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { if (!busy) onDismiss() })
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemotePhoto(url = avatarUrl, size = 42.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    WireText(subjectName, size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                    if (subjectSubtitle.isNotBlank()) {
                        WireText(subjectSubtitle, size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            WireText("Причина", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                reasons.forEach { item ->
                    WireChip(text = item, selected = reason == item, onClick = { reason = item })
                }
            }
            Spacer(Modifier.height(14.dp))
            SiriusTextField(
                label = "Комментарий",
                value = comment,
                onValueChange = { comment = it.take(1000) },
                placeholder = "Что произошло (необязательно)",
                singleLine = false,
            )
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                WireText(error, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SiriusButton(
                    text = "Отмена",
                    onClick = onDismiss,
                    kind = SiriusButtonKind.Secondary,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
                SiriusButton(
                    text = "Отправить",
                    onClick = { onSend(reason, comment) },
                    enabled = !busy,
                    loading = busy,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            }
        }
    }
}

@Composable
fun BlockUserDialog(
    person: Person,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            WireText("Заблокировать пользователя?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
        },
        text = {
            WireText(
                "${person.name} не сможет писать вам и отправлять заявки. Диалог и заявки будут скрыты.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
        },
        confirmButton = {
            DialogActionButton("Заблокировать", SiriusColors.Danger, onConfirm)
        },
        dismissButton = {
            DialogActionButton("Отмена", SiriusColors.Muted, onDismiss)
        },
        containerColor = SiriusColors.Surface,
        shape = SiriusShape,
    )
}

@Composable
fun BlockedUserRow(
    person: Person,
    onUnblock: () -> Unit,
) {
    AppCard(padding = androidx.compose.foundation.layout.PaddingValues(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemotePhoto(url = person.avatarUrl, size = 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                WireText(person.name, size = 15.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                WireText(
                    listOf(person.position, person.company).filter { it.isNotBlank() }.joinToString(", ").ifBlank { person.categoryLabel },
                    size = 12.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            ru.siriusbiotech.app.design.PillButton(
                text = "Разблокировать",
                onClick = onUnblock,
                primary = false,
                height = 36.dp,
                horizontalPadding = 11.dp,
                fontSize = 11.5.sp,
            )
        }
    }
}
