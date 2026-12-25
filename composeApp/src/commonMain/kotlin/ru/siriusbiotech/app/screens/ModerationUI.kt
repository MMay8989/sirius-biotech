package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssShakeContainer
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress

// =============================================================================
// Exact MSS `res/layout/bottom_sheet_view.xml` + `bottom_sheet_item_view.xml`
// Reusable Action Bottom Sheet
// =============================================================================

data class MssActionSheetOption(
    val title: String,
    val icon: ImageVector? = null,
    val subtitle: String? = null,
    val selected: Boolean = false,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 100% exact Compose replication of `res/layout/bottom_sheet_view.xml` +
 * `res/layout/bottom_sheet_item_view.xml`:
 * - Drag handle (`32dp × 4dp`, `12dp` vertical padding) with swipe-to-dismiss.
 * - Scrollable list of `56dp`-tall rows (`16dp` H padding, `16sp/24sp Regular`,
 *   `24dp` leading icon with `16dp` `drawablePadding`, `colorOnSurface`).
 */
@Composable
fun MssActionBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    options: List<MssActionSheetOption>,
    title: String? = null,
    showCloseButton: Boolean = false,
) {
    MssBottomSheet(
        visible = visible,
        onDismiss = onDismiss,
        title = title,
        showCloseButton = showCloseButton,
    ) {
        options.forEach { option ->
            MssBottomSheetItem(
                text = option.title,
                icon = option.icon,
                subtitle = option.subtitle,
                selected = option.selected,
                destructive = option.destructive,
                onClick = {
                    onDismiss()
                    option.onClick()
                },
            )
        }
    }
}

// =============================================================================
// Authentic MSS Report Sheet (`bottom_sheet_view.xml` + `bottom_sheet_item_view.xml`
// + `@string/report_success`)
// =============================================================================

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
    ru: Boolean = true,
) {
    val reasons = remember(ru) {
        if (ru) {
            listOf("Спам", "Неприемлемое поведение", "Фейковый профиль", "Другое")
        } else {
            listOf("Spam", "Inappropriate behavior", "Fake profile", "Other")
        }
    }
    var selectedReasonIndex by remember { mutableIntStateOf(0) }
    val selectedReason = reasons.getOrElse(selectedReasonIndex) { reasons.first() }
    var comment by remember { mutableStateOf("") }
    var shakeKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(error) {
        if (!error.isNullOrBlank()) shakeKey += 1
    }

    MssBottomSheet(
        visible = true,
        onDismiss = { if (!busy) onDismiss() },
        title = if (sent) null else (if (ru) "Пожаловаться" else "Report"),
        showCloseButton = !sent,
    ) {
        AnimatedContent(
            targetState = sent,
            transitionSpec = {
                fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) togetherWith
                    fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard))
            },
            label = "ReportSheetState",
        ) { isSent ->
            if (isSent) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = WireIcons.CheckFilled,
                        contentDescription = null,
                        tint = SiriusColors.Green,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    WireText(
                        text = if (ru) "Жалоба отправлена" else "Report submitted",
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    WireText(
                        text = if (ru) {
                            "Спасибо за сотрудничество! Ваше обращение будет рассмотрено в ближайшее время."
                        } else {
                            "Thank you! Your report will be reviewed shortly."
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    SiriusButton(
                        text = if (ru) "Готово" else "Done",
                        onClick = onDismiss,
                        height = 48.dp,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    // Subject summary chip inside sheet (`colorSurfaceContainerHigh` #F4F5F7, 12dp radius)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(MssShapes.Control)
                            .background(SiriusColors.SurfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MssAvatar(
                            name = subjectName,
                            avatarUrl = avatarUrl,
                            size = 44.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            WireText(
                                text = subjectName,
                                size = 15.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subjectSubtitle.isNotBlank()) {
                                WireText(
                                    text = subjectSubtitle,
                                    size = 13.sp,
                                    lineHeight = 17.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    WireText(
                        text = if (ru) "Причина" else "Reason",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(Modifier.height(4.dp))

                    // Exact MSS `bottom_sheet_item_view.xml` selectable checklist rows with `q.z` 20dp radio indicator
                    reasons.forEachIndexed { index, item ->
                        val selected = selectedReasonIndex == index
                        ReportReasonRow(
                            label = item,
                            selected = selected,
                            onClick = { selectedReasonIndex = index },
                        )
                        if (index < reasons.lastIndex) {
                            MssDivider(startIndent = 16.dp, endIndent = 16.dp)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        SiriusTextField(
                            label = if (ru) "Комментарий" else "Comment",
                            value = comment,
                            onValueChange = { comment = it.take(1000) },
                            placeholder = if (ru) "Что произошло (необязательно)" else "What happened (optional)",
                            singleLine = false,
                        )
                    }

                    if (!error.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        MssShakeContainer(
                            triggerKey = shakeKey,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        ) {
                            WireText(
                                text = error,
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Danger,
                                letterSpacing = 0.sp,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SiriusButton(
                            text = if (ru) "Отмена" else "Cancel",
                            onClick = onDismiss,
                            kind = SiriusButtonKind.Secondary,
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            height = 48.dp,
                        )
                        SiriusButton(
                            text = if (ru) "Отправить" else "Send",
                            onClick = { onSend(selectedReason, comment) },
                            kind = SiriusButtonKind.Primary,
                            enabled = !busy,
                            loading = busy,
                            modifier = Modifier.weight(1f),
                            height = 48.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportReasonRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val fill by animateColorAsState(
        targetValue = if (selected) SiriusColors.Accent else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "ReportReasonFill",
    )
    val stroke by animateColorAsState(
        targetValue = if (selected) Color.Transparent else SiriusColors.OutlineVariant,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "ReportReasonStroke",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(
            text = label,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        // Exact MSS Compose Radio indicator (`q.z`: 20dp circle, 1dp outlineVariant border -> primary fill + check)
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(fill)
                .border(1.dp, stroke, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = WireIcons.CheckSingle,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

// =============================================================================
// Authentic MSS Block User Alert Dialog (`ThemeOverlay.Eventicious.AlertDialog` +
// `ThemeOverlay.Eventicious.Button.TextButton.Error`)
// =============================================================================

@Composable
fun BlockUserDialog(
    person: Person,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    ru: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            WireText(
                text = if (ru) "Заблокировать пользователя?" else "Block user?",
                size = 20.sp,
                lineHeight = 26.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
            )
        },
        text = {
            WireText(
                text = if (ru) {
                    "${person.name} не сможет писать вам и отправлять заявки. Диалог и заявки будут скрыты."
                } else {
                    "${person.name} won't be able to message you or send meeting requests. Your chat and requests will be hidden."
                },
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
            )
        },
        confirmButton = {
            DialogActionButton(if (ru) "Заблокировать" else "Block", SiriusColors.Danger, onConfirm)
        },
        dismissButton = {
            DialogActionButton(if (ru) "Отмена" else "Cancel", SiriusColors.Accent, onDismiss)
        },
        containerColor = SiriusColors.Surface,
        shape = MssShapes.InfoDialog,
    )
}

// =============================================================================
// Authentic MSS Blocked User Row (`attendee_item.xml` geometry)
// =============================================================================

@Composable
fun BlockedUserRow(
    person: Person,
    onUnblock: () -> Unit,
    ru: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MssAvatar(
            name = person.name,
            avatarUrl = person.avatarUrl,
            size = 56.dp,
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = person.name,
                size = 16.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WireText(
                text = listOf(person.position, person.company)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                    .ifBlank { person.categoryLabel },
                size = 13.sp,
                lineHeight = 17.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        WireText(
            text = if (ru) "Разблокировать" else "Unblock",
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Accent,
            letterSpacing = 0.sp,
            modifier = Modifier
                .clip(MssShapes.Badge)
                .mssMenuViewPress()
                .clickable(onClick = onUnblock)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}
