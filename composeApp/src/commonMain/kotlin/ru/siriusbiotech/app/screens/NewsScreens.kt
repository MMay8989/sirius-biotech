package ru.siriusbiotech.app.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import ru.siriusbiotech.app.currentMoscowClock
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.data.AppNotification
import ru.siriusbiotech.app.data.AppNotificationKind
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.PostItem
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.parseMoscowDateTimeMillis
import ru.siriusbiotech.app.rememberShareAction
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.appTween
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText

@Composable
fun PostDetailScreen(state: AppState, postId: String) {
    val post = state.posts.firstOrNull { it.id == postId }
    val share = rememberShareAction()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        SharedHeader(state)
        DetailTopBar(title = "Новости", onBack = { state.handleBack() }, applyStatusBarsPadding = false)
        if (post == null) {
            EmptyState(title = "Новость не найдена", text = "Возможно, публикация была удалена.")
            return@Column
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tag(post.category.ifBlank { "Новости форума" }.uppercase())
                Spacer(Modifier.weight(1f))
                WireText(post.date, size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, maxLines = 1, softWrap = false)
            }
            WireText(
                text = post.title,
                size = 28.sp,
                lineHeight = 30.sp,
                weight = FontWeight.ExtraBold,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(top = 12.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .height(180.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.HeroGradient),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = "ФОТО ПОСТА",
                    size = 12.sp,
                    lineHeight = 15.sp,
                    weight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.78f),
                    letterSpacing = 0.9.sp,
                )
            }
            if (post.summary.isNotBlank()) {
                WireText(
                    text = post.summary,
                    size = 15.sp,
                    lineHeight = 22.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
            val bodyParagraphs = post.paragraphs.filterNot { it == post.summary.trim() }
            bodyParagraphs.forEach { paragraph ->
                WireText(
                    text = paragraph,
                    size = 15.sp,
                    lineHeight = 22.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            val tags = listOf("Сириус.Биотех", "2027", post.tag).filter { it.isNotBlank() }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tags.forEach { Tag(it) }
            }
            SiriusButton(
                text = "Поделиться",
                onClick = {
                    val text = buildString {
                        append(post.title)
                        if (post.summary.isNotBlank()) append("\n\n").append(post.summary)
                    }
                    if (!share(post.title, text)) state.showShareUnavailable()
                },
                kind = SiriusButtonKind.Secondary,
                modifier = Modifier.padding(top = 18.dp),
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun NotificationsScreen(state: AppState) {
    val items = state.notifications
    val today = items.filter { it.isToday }
    val earlier = items.filterNot { it.isToday }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        SharedHeader(state)
        DetailTopBar(
            title = "Уведомления",
            onBack = { state.handleBack() },
            applyStatusBarsPadding = false,
            trailing = {
                WireText(
                    text = "Прочитать все",
                    size = 13.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.SemiBold,
                    color = SiriusColors.Accent,
                    modifier = Modifier
                        .clip(SiriusShape)
                        .clickable { state.markAllNotificationsRead() }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    maxLines = 1,
                    softWrap = false,
                )
            },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText("Сегодня", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, letterSpacing = 0.sp)
            Spacer(Modifier.height(10.dp))
            if (today.isEmpty()) {
                EmptyState(title = "Пока нет уведомлений", text = "Здесь появятся встречи, сообщения и новости.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    today.forEach { notification ->
                        key(notification.id) {
                            SwipeDeleteNotificationCard(
                                item = notification,
                                onDismiss = { state.dismissNotification(notification) },
                                onClick = { state.openNotification(notification) },
                            )
                        }
                    }
                }
            }
            if (earlier.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                WireText("Ранее", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, letterSpacing = 0.sp)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    earlier.forEach { notification ->
                        key(notification.id) {
                            SwipeDeleteNotificationCard(
                                item = notification,
                                onDismiss = { state.dismissNotification(notification) },
                                onClick = { state.openNotification(notification) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun SwipeDeleteNotificationCard(
    item: AppNotification,
    onDismiss: () -> Unit,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
    var deleting by remember(item.id) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val revealWidth = with(density) { 76.dp.toPx() }
        val rowWidth = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val progress = (-offsetX / revealWidth).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(SiriusShape)
                .background(SiriusColors.DangerBg),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (!deleting) {
                Box(
                    modifier = Modifier.width(76.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Trash,
                        contentDescription = "Удалить уведомление",
                        tint = SiriusColors.Danger,
                        modifier = Modifier
                            .size(24.dp)
                            .alpha((progress * 1.4f).coerceIn(0f, 1f)),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .pointerInput(item.id, rowWidth, revealWidth) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            if (deleting) return@detectHorizontalDragGestures
                            change.consume()
                            offsetX = (offsetX + dragAmount).coerceIn(-revealWidth, 0f)
                        },
                        onDragEnd = {
                            if (deleting) return@detectHorizontalDragGestures
                            scope.launch {
                                if (offsetX <= -revealWidth * 0.35f) {
                                    deleting = true
                                    val start = offsetX
                                    val duration = (180f * (rowWidth - start) / rowWidth).toInt().coerceIn(140, 220)
                                    animate(
                                        initialValue = start,
                                        targetValue = -rowWidth,
                                        animationSpec = appTween(durationMillis = duration),
                                    ) { value, _ -> offsetX = value }
                                    onDismiss()
                                } else {
                                    animate(offsetX, 0f, animationSpec = appTween(durationMillis = 140)) { value, _ -> offsetX = value }
                                }
                            }
                        },
                        onDragCancel = {
                            if (!deleting) {
                                scope.launch {
                                    animate(offsetX, 0f, animationSpec = appTween(durationMillis = 140)) { value, _ -> offsetX = value }
                                }
                            }
                        },
                    )
                },
        ) {
            NotificationCard(item, onClick)
        }
    }
}

@Composable
private fun NotificationCard(item: AppNotification, onClick: () -> Unit) {
    val icon = when (item.kind) {
        AppNotificationKind.Meeting -> WireIcons.Calendar
        AppNotificationKind.Chat -> WireIcons.Chat
        AppNotificationKind.Program -> WireIcons.Calendar
        AppNotificationKind.News -> WireIcons.News
    }
    AppCard(onClick = onClick, padding = PaddingValues(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.TealTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = SiriusColors.TealDark,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = item.title,
                    size = 15.sp,
                    lineHeight = 19.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                WireText(
                    text = item.body,
                    size = 12.5.sp,
                    lineHeight = 17.sp,
                    color = SiriusColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Spacer(Modifier.width(9.dp))
            WireText(
                text = item.timeLabel,
                size = 11.5.sp,
                lineHeight = 15.sp,
                color = SiriusColors.Muted,
                maxLines = 1,
                softWrap = false,
            )
            if (item.unread) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(SiriusShape)
                        .background(SiriusColors.Teal),
                )
            }
        }
    }
}

private fun clockOfLocal(isoDateTime: String): String =
    isoDateTime.substringAfter('T', "").take(5).ifBlank { "12:00" }
