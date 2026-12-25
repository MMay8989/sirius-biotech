package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.PickedFile
import ru.siriusbiotech.app.PickedPhoto
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.ChatAttachment
import ru.siriusbiotech.app.data.ChatMessage
import ru.siriusbiotech.app.data.ChatSummary
import ru.siriusbiotech.app.data.ForwardDraft
import ru.siriusbiotech.app.data.GroupMember
import ru.siriusbiotech.app.data.GroupPermissions
import ru.siriusbiotech.app.data.PendingAttachment
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.data.isoMoscowClock
import ru.siriusbiotech.app.data.isoMoscowDate
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.LoadingBlock
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssSearchField
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.rememberCameraPicker
import ru.siriusbiotech.app.rememberFileOpener
import ru.siriusbiotech.app.rememberFilePicker
import ru.siriusbiotech.app.rememberImageBitmap
import ru.siriusbiotech.app.rememberPhotoPicker
import ru.siriusbiotech.app.rememberRemoteBitmap
import kotlin.math.abs

// =============================================================================
// Exact MSS `res/values/arrays.xml` -> `R.array.chat_colors` (24 unique colors)
// =============================================================================

private val MssGroupChatColors: List<Color> = listOf(
    Color(0xFFFF8787), Color(0xFFF783AC), Color(0xFFDA77F2), Color(0xFF9775FA),
    Color(0xFF748FFC), Color(0xFF4DADF7), Color(0xFF3BC9DB), Color(0xFF38D9A9),
    Color(0xFF69DB7C), Color(0xFFA9E34B), Color(0xFFFFD43B), Color(0xFFFFA94D),
    Color(0xFFC92A2A), Color(0xFFA61E4D), Color(0xFF862E9C), Color(0xFF5F3DC4),
    Color(0xFF364FC7), Color(0xFF1862AB), Color(0xFF0B7285), Color(0xFF087F5B),
    Color(0xFF2B8A3E), Color(0xFF5C940D), Color(0xFFE67700), Color(0xFFD9480F),
)

internal fun mssGroupAvatarColor(seed: String): Color {
    val hash = seed.fold(0) { acc, ch -> acc * 31 + ch.code }
    val idx = ((hash % MssGroupChatColors.size) + MssGroupChatColors.size) % MssGroupChatColors.size
    return MssGroupChatColors[idx]
}

// =============================================================================
// Pure KMP Formatting Helpers
// =============================================================================

private fun groupMembersLabel(count: Int, ru: Boolean): String {
    if (!ru) return if (count == 1) "1 member" else "$count members"
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "участников"
        mod10 == 1 -> "участник"
        mod10 in 2..4 -> "участника"
        else -> "участников"
    }
    return "$count $word"
}

private fun roleBadgeText(role: String, ru: Boolean): String = when (role) {
    "owner" -> if (ru) "Владелец" else "Owner"
    "admin" -> if (ru) "Админ" else "Admin"
    else -> if (ru) "Участник" else "Member"
}

private fun accessLevelLabel(level: String, ru: Boolean): String = when (level) {
    "owner" -> if (ru) "Только владелец" else "Owner only"
    "admins" -> if (ru) "Владелец и админы" else "Owner & admins"
    else -> if (ru) "Все участники" else "All members"
}

private fun isoPreviousDay(isoDate: String): String {
    val parts = isoDate.take(10).split("-")
    if (parts.size != 3) return ""
    var year = parts[0].toIntOrNull() ?: return ""
    var month = parts[1].toIntOrNull() ?: return ""
    var day = parts[2].toIntOrNull() ?: return ""
    day -= 1
    if (day < 1) {
        month -= 1
        if (month < 1) {
            month = 12
            year -= 1
        }
        day = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
            else -> 30
        }
    }
    return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

private fun canDeleteGroupMessage(
    myRole: String,
    isOwn: Boolean,
    senderRole: String,
    isSystem: Boolean,
    isReadOnly: Boolean,
): Boolean {
    if (isSystem || isReadOnly) return false
    if (isOwn) return true
    // P1-57: Match backend DELETE /api/v1/chats/{chat_id}/messages/{message_id}:
    // owner may delete any non-system message; admin may delete only regular/former member messages.
    return myRole == "owner" || (myRole == "admin" && senderRole != "owner" && senderRole != "admin")
}

private fun formatGroupDateDivider(isoDate: String, todayIso: String, yesterdayIso: String, ru: Boolean): String {
    val d = isoMoscowDate(isoDate)
    return when {
        d == todayIso -> if (ru) "Сегодня" else "Today"
        d == yesterdayIso -> if (ru) "Вчера" else "Yesterday"
        d.take(4) == todayIso.take(4) -> formatDayMonth(d)
        else -> formatDayMonthYear(d)
    }
}

private fun formatGroupChatListDate(isoTimestamp: String, todayIso: String, yesterdayIso: String, ru: Boolean): String {
    if (isoTimestamp.isBlank()) return ""
    val date = isoMoscowDate(isoTimestamp)
    val time = isoMoscowClock(isoTimestamp)
    return when {
        date == todayIso -> time
        date == yesterdayIso -> if (ru) "Вчера" else "Yesterday"
        date.take(4) == todayIso.take(4) -> formatDayMonth(date)
        else -> formatDayMonthYear(date)
    }
}

private fun formatAttachmentSize(bytes: Long, ru: Boolean): String = when {
    bytes <= 0L -> if (ru) "Файл" else "File"
    bytes < 1024L -> if (ru) "$bytes Б" else "$bytes B"
    bytes < 1024L * 1024L -> if (ru) "${bytes / 1024L} КБ" else "${bytes / 1024L} KB"
    else -> {
        val tenths = (bytes * 10L) / (1024L * 1024L)
        if (ru) "${tenths / 10}.${tenths % 10} МБ" else "${tenths / 10}.${tenths % 10} MB"
    }
}

// =============================================================================
// Authentic MSS Group Avatar & `group_chats_item_view.xml` (`d0`)
// =============================================================================

/**
 * Exact MSS group avatar (`group_chats_item_view.xml` `@id/image` + `@id/titleChar`):
 * - Solid `ColorDrawable` circle selected from `R.array.chat_colors` (24 colors)
 * - Centered single uppercase character (`19sp` at `56dp`, `Medium`, `#FFFFFF`, `letterSpacing = 0sp`)
 * - Smooth `300ms` crossfade to remote photo when `avatarUrl` is set.
 */
@Composable
fun MssGroupAvatar(
    title: String,
    avatarUrl: String? = null,
    seed: String = title,
    size: Dp = 56.dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val bgColor = remember(seed, title) { mssGroupAvatarColor(seed.ifBlank { title }) }
    val titleChar = remember(title) { title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Г" }
    val bitmap = rememberRemoteBitmap(avatarUrl.orEmpty())
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "MssGroupAvatarAlpha",
    )
    val charSp = (size.value * (19f / 56f)).coerceIn(13f, 28f).sp

    var boxModifier = modifier
        .size(size)
        .clip(CircleShape)
        .background(bgColor)
    if (onClick != null) {
        boxModifier = boxModifier
            .mssMenuViewPress()
            .clickable(onClick = onClick)
    }

    Box(
        modifier = boxModifier,
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = titleChar,
            size = charSp,
            lineHeight = charSp,
            weight = FontWeight.Medium,
            color = Color.White,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = title.takeIf { it.isNotBlank() },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = imageAlpha },
            )
        }
    }
}

/**
 * Exact 1:1 replication of `res/layout/group_chats_item_view.xml` (`com.eventicious.chats.ui.chats.d0`):
 * - `@id/image` + `@id/titleChar`: `56dp x 56dp` circle (`marginStart = 12dp`, `marginTop = 10dp`, `marginBottom = 12dp`), `R.array.chat_colors` + `19sp` uppercase initial
 * - `@id/title`: `15sp / 22sp Medium`, `#2A333D`, `marginStart = 12dp`, `marginTop = 10dp`
 * - `@id/notificationIcon`: `12dp` `icon_bell_off_12` tinted `#8F9DAD`, `marginStart = 4dp`, `marginEnd = 8dp`
 * - `@id/date`: `12sp / 18sp`, `#8F9DAD`, `marginEnd = 8dp`
 * - `@id/lastMessageAuthor`: `13sp / 17sp`, `#2A333D`, `maxLines = 1`
 * - `@id/lastMessage`: `13sp / 17sp`, `#8F9DAD`, `maxLines = 1`, `marginBottom = 10dp`
 * - `@id/unreadIndicator`: `8dp x 8dp` circle (`marginEnd = 12dp`), `#0F94F3` unmuted / `#B1BAC6` muted
 */
@Composable
fun MssGroupChatListItem(
    chat: ChatSummary,
    ru: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    todayIso: String = currentMoscowDate(),
) {
    val yesterdayIso = remember(todayIso) { isoPreviousDay(todayIso) }
    val dateLabel = remember(chat.updatedAt, todayIso, yesterdayIso, ru) {
        formatGroupChatListDate(chat.updatedAt, todayIso, yesterdayIso, ru)
    }
    val hasUnread = chat.unread > 0
    val authorLine = chat.lastSenderName.trim()
    val messageLine = chat.lastMessage.trim().ifBlank {
        if (ru) "Сообщений пока нет" else "No messages yet"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        MssGroupAvatar(
            title = chat.title,
            avatarUrl = chat.avatarUrl,
            seed = chat.id.ifBlank { chat.title },
            size = 56.dp,
            modifier = Modifier.padding(top = 10.dp, bottom = 12.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 10.dp, bottom = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        text = chat.title,
                        size = 15.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (muted) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = WireIcons.SpeakerOff,
                            contentDescription = if (ru) "Уведомления отключены" else "Muted",
                            tint = SiriusColors.Muted,
                            modifier = Modifier
                                .padding(top = 2.dp, end = 8.dp)
                                .size(12.dp),
                        )
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }
                }
                if (dateLabel.isNotBlank()) {
                    WireText(
                        text = dateLabel,
                        size = 12.sp,
                        lineHeight = 18.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = if (hasUnread) 4.dp else 8.dp),
                ) {
                    if (authorLine.isNotBlank()) {
                        WireText(
                            text = authorLine,
                            size = 13.sp,
                            lineHeight = 17.sp,
                            weight = FontWeight.Normal,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    WireText(
                        text = messageLine,
                        size = 13.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasUnread) {
                    Box(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (muted) SiriusColors.Outline else SiriusColors.Azure),
                    )
                }
            }
        }
    }
}

// =============================================================================
// Authentic MSS `Widget.Eventicious.ContentCard` Container
// =============================================================================

@Composable
private fun MssGroupContentCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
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
        content = content,
    )
}

// =============================================================================
// Authentic MSS Chat Date & Unread Divider Pill (`Widget.Eventicious.Chat.Divider`)
// =============================================================================

@Composable
private fun MssChatDividerPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 80.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SiriusColors.PrimaryContainer)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = text,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun MssGroupSystemNotice(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(SiriusColors.PrimaryContainer)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = text,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// =============================================================================
// Pure-Compose Two-Slot Bubble Layout (exact ConstraintLayout parity, zero crash risk)
// =============================================================================

@Composable
private fun MssBubbleBodyAndFooterLayout(
    modifier: Modifier = Modifier,
    body: @Composable () -> Unit,
    footer: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            body()
            footer()
        },
    ) { measurables, constraints ->
        val bodyMeasurable = measurables[0]
        val footerMeasurable = measurables[1]
        val bodyPlaceable = bodyMeasurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val footerMinW = footerMeasurable.minIntrinsicWidth(constraints.maxHeight)
            .coerceAtMost(constraints.maxWidth)
        val bubbleW = maxOf(bodyPlaceable.width, footerMinW, constraints.minWidth)
            .coerceAtMost(constraints.maxWidth)
        val footerPlaceable = footerMeasurable.measure(
            constraints.copy(minWidth = bubbleW, maxWidth = bubbleW, minHeight = 0),
        )
        val totalHeight = bodyPlaceable.height + footerPlaceable.height
        layout(bubbleW, totalHeight) {
            bodyPlaceable.placeRelative(0, 0)
            footerPlaceable.placeRelative(0, bodyPlaceable.height)
        }
    }
}

// =============================================================================
// Exact MSS Group Message Bubbles
// `chat_messages_incoming_message_view.xml` (`lb.n`) &
// `chat_messages_outgoing_message_view.xml` (`lb.o`)
// =============================================================================

private fun resolveMessageAttachments(message: ChatMessage, ru: Boolean): List<ChatAttachment> =
    message.attachments.ifEmpty {
        if (message.attachmentId.isNotBlank()) {
            listOf(
                ChatAttachment(
                    id = message.attachmentId,
                    name = message.attachmentName.ifBlank { if (ru) "Изображение" else "Image" },
                    mime = message.attachmentMime.ifBlank { "image/jpeg" },
                    size = message.attachmentSize,
                ),
            )
        } else {
            emptyList()
        }
    }

@Composable
private fun MssGroupMessageBubble(
    state: AppState,
    groupId: String,
    message: ChatMessage,
    own: Boolean,
    ru: Boolean,
    senderRole: String,
    canModerateDelete: Boolean,
    onOpenSender: (() -> Unit)?,
    onOpenPhoto: (ByteArray) -> Unit,
    onOpenReplyDetails: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit,
    onOpenActions: () -> Unit,
) {
    val attachments = remember(message.id, message.attachments, message.attachmentId, ru) {
        resolveMessageAttachments(message, ru)
    }
    val bubbleBg = if (own) {
        SiriusColors.tokens.chatBubbleMineBg
    } else {
        SiriusColors.tokens.chatBubblePeerBg
    }
    val primaryTextColor = if (own) {
        SiriusColors.tokens.chatBubbleMineText
    } else {
        SiriusColors.tokens.chatBubblePeerText
    }
    val secondaryColor = if (own) {
        Color.White.copy(alpha = 0.50f) // @color/on_primary_50 (#80FFFFFF)
    } else {
        SiriusColors.Muted // ?attr/colorOnSurfaceVariant (#8F9DAD)
    }
    val replyBarColor = if (own) {
        Color.White.copy(alpha = 0.50f)
    } else {
        SiriusColors.Accent
    }
    val bubbleShape = if (own) MssShapes.ChatBubbleOutgoing else MssShapes.ChatBubbleIncoming
    val senderName = message.senderName.ifBlank {
        state.people.firstOrNull { it.id == message.senderId }?.name.orEmpty()
    }.ifBlank { if (ru) "Участник" else "Member" }
    val showOrganizerBadge = !own && (senderRole == "owner" || senderRole == "admin")
    val showDeleteIcon = canModerateDelete && !message.pending && message.id > 0

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = if (own) Arrangement.End else Arrangement.Start,
    ) {
        if (!own) {
            // @id/avatar: 34dp x 34dp circle, marginStart=12dp, bottom-aligned beside sharp tail
            MssAvatar(
                name = senderName,
                avatarUrl = message.senderAvatarUrl,
                size = 34.dp,
                borderColor = Color.Transparent,
                onClick = onOpenSender,
                modifier = Modifier.padding(start = 12.dp),
            )
            Spacer(Modifier.width(8.dp))
        } else {
            // Outgoing leading status slot (marginStart=12dp, centered vertically)
            Box(
                modifier = Modifier
                    .padding(start = 12.dp)
                    .align(Alignment.CenterVertically),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (message.pending) {
                    CircularProgressIndicator(
                        color = SiriusColors.Accent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(20.dp),
                    )
                }
            }
        }

        // @id/container
        Box(
            modifier = Modifier
                .padding(end = if (own) 12.dp else 18.dp)
                .widthIn(min = 128.dp, max = 304.dp)
                .clip(bubbleShape)
                .background(bubbleBg)
                .clickable(enabled = !message.pending && message.id > 0L, onClick = onOpenActions),
        ) {
            MssBubbleBodyAndFooterLayout(
                body = {
                    Column(
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp),
                    ) {
                        var hasTopBlock = false

                        // Incoming Author + Organizer/Admin badge row (marginTop=8dp)
                        if (!own) {
                            Row(
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .clickable(enabled = onOpenSender != null) { onOpenSender?.invoke() },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WireText(
                                    text = senderName,
                                    size = 15.sp,
                                    lineHeight = 19.sp,
                                    weight = FontWeight.Medium,
                                    color = primaryTextColor,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (state.isPersonMuted(message.senderId)) {
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = WireIcons.SpeakerOff,
                                        contentDescription = null,
                                        tint = secondaryColor,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                                if (showOrganizerBadge) {
                                    Spacer(Modifier.width(8.dp))
                                    WireText(
                                        text = if (senderRole == "owner") {
                                            if (ru) "Организатор" else "Organizer"
                                        } else {
                                            if (ru) "Админ" else "Admin"
                                        },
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
                            hasTopBlock = true
                        }

                        // Forwarded label
                        if (message.forwardedFrom.isNotBlank()) {
                            WireText(
                                text = if (ru) "Переслано от ${message.forwardedFrom}" else "Forwarded from ${message.forwardedFrom}",
                                size = 13.sp,
                                lineHeight = 17.sp,
                                weight = FontWeight.Medium,
                                color = if (own) Color.White.copy(alpha = 0.82f) else SiriusColors.Accent,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = if (hasTopBlock) 4.dp else 8.dp),
                            )
                            hasTopBlock = true
                        }

                        // Reply preview block (tapping opens `message_details_view.xml` bottom sheet)
                        if (message.replyPreview.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .padding(top = if (hasTopBlock) 4.dp else 8.dp)
                                    .height(IntrinsicSize.Min)
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable(onClick = onOpenReplyDetails),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .padding(vertical = 2.dp)
                                        .background(replyBarColor),
                                )
                                Spacer(Modifier.width(4.dp))
                                Column {
                                    if (message.replySender.isNotBlank()) {
                                        WireText(
                                            text = message.replySender,
                                            size = 14.sp,
                                            lineHeight = 18.sp,
                                            weight = FontWeight.Medium,
                                            color = primaryTextColor,
                                            letterSpacing = 0.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    WireText(
                                        text = message.replyPreview,
                                        size = 14.sp,
                                        lineHeight = 18.sp,
                                        weight = FontWeight.Normal,
                                        color = primaryTextColor,
                                        letterSpacing = 0.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = if (message.replySender.isNotBlank()) 2.dp else 0.dp),
                                    )
                                }
                            }
                            hasTopBlock = true
                        }

                        // Attached images & files
                        if (attachments.isNotEmpty()) {
                            val topGap = when {
                                hasTopBlock -> 4.dp
                                own -> 12.dp
                                else -> 8.dp
                            }
                            Column(
                                modifier = Modifier.padding(top = topGap),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                attachments.forEach { attachment ->
                                    MssBubbleAttachmentItem(
                                        state = state,
                                        chatId = groupId,
                                        attachment = attachment,
                                        own = own,
                                        ru = ru,
                                        enabled = !message.pending,
                                        onOpenPhoto = onOpenPhoto,
                                    )
                                }
                            }
                            hasTopBlock = true
                        }

                        // Message body text (`15sp / 19sp`, `Widget.Eventicious.Chat.Message.Text`)
                        if (message.text.isNotBlank()) {
                            val topGap = when {
                                !hasTopBlock -> 8.dp
                                own -> 4.dp
                                else -> 6.dp
                            }
                            WireText(
                                text = message.text,
                                size = 15.sp,
                                lineHeight = 19.sp,
                                weight = FontWeight.Normal,
                                color = primaryTextColor,
                                letterSpacing = 0.sp,
                                modifier = Modifier.padding(top = topGap),
                            )
                        }
                    }
                },
                footer = {
                    // Exact MSS footer row: replyButton (start) | >=36dp gap | date/status + deleteButton (end)
                    // Note: Per MSS spec §4.4, NO checkmarks are rendered on chat bubbles.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!message.pending) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .mssMenuViewPress()
                                    .clickable(onClick = onReply),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Icon(
                                    imageVector = WireIcons.Reply,
                                    contentDescription = if (ru) "Ответить" else "Reply",
                                    tint = secondaryColor,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            Spacer(Modifier.size(16.dp))
                        }

                        Spacer(Modifier.width(36.dp))
                        Spacer(Modifier.weight(1f))

                        WireText(
                            text = if (own && message.pending) {
                                if (ru) "Отправка" else "Sending"
                            } else {
                                message.timeLabel
                            },
                            size = 13.sp,
                            lineHeight = 14.sp,
                            weight = FontWeight.Medium,
                            color = secondaryColor,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )

                        if (showDeleteIcon) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .mssMenuViewPress()
                                    .clickable(onClick = onDelete),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Icon(
                                    imageVector = WireIcons.Trash,
                                    contentDescription = if (ru) "Удалить" else "Delete",
                                    tint = secondaryColor,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .graphicsLayer {
                                            if (own) scaleX = -1f
                                        },
                                )
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun MssBubbleAttachmentItem(
    state: AppState,
    chatId: String,
    attachment: ChatAttachment,
    own: Boolean,
    ru: Boolean,
    enabled: Boolean,
    onOpenPhoto: (ByteArray) -> Unit,
) {
    val isImage = attachment.mime.startsWith("image/") ||
        attachment.name.equals("Фото", ignoreCase = true) ||
        attachment.name.equals("Изображение", ignoreCase = true) ||
        attachment.name.equals("Image", ignoreCase = true)
    val bytes = state.attachmentBytes[attachment.id]
    val isLoadingAttachment = state.attachmentLoading[attachment.id] == true
    val opener = rememberFileOpener()
    var openAfterLoad by remember(attachment.id) { mutableStateOf(false) }
    var openFailed by remember(attachment.id) { mutableStateOf(false) }

    LaunchedEffect(chatId, attachment.id) {
        state.loadAttachment(chatId, attachment.id, isImage)
    }
    LaunchedEffect(bytes, openAfterLoad) {
        if (openAfterLoad && bytes != null) {
            openAfterLoad = false
            val opened = opener(
                PickedFile(
                    bytes = bytes,
                    name = attachment.name.ifBlank { "file" },
                    mimeType = attachment.mime.ifBlank { "application/octet-stream" },
                ),
            )
            openFailed = !opened
        }
    }

    if (isImage) {
        val bitmap = rememberImageBitmap(bytes)
        val imageShape = RoundedCornerShape(3.dp) // Widget.Eventicious.Chat.Message.Attachment.Image
        val canRetry = bytes == null && !isLoadingAttachment
        val undecodableBytes = bytes != null && bitmap == null
        if (bitmap != null) {
            // Exact MSS `chats/ui/chat/messages/s0.java` clamping: min 120dp x 120dp, max 250dp x 280dp
            val (boxW, boxH) = remember(bitmap.width, bitmap.height) {
                val rawW = bitmap.width.coerceAtLeast(1).toFloat()
                val rawH = bitmap.height.coerceAtLeast(1).toFloat()
                val aspect = rawW / rawH
                var w = 250f
                var h = w / aspect
                if (h > 280f) {
                    h = 280f
                    w = h * aspect
                }
                if (w < 120f) {
                    w = 120f
                    h = (w / aspect).coerceIn(120f, 280f)
                }
                if (h < 120f) {
                    h = 120f
                    w = (h * aspect).coerceIn(120f, 250f)
                }
                w.coerceIn(120f, 250f).dp to h.coerceIn(120f, 280f).dp
            }
            Image(
                bitmap = bitmap,
                contentDescription = attachment.name.ifBlank { if (ru) "Изображение" else "Image" },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(boxW)
                    .height(boxH)
                    .clip(imageShape)
                    .background(SiriusColors.SurfaceDim)
                    .clickable(enabled = enabled && bytes != null) {
                        bytes?.let(onOpenPhoto)
                    },
            )
        } else {
            val placeholderContentColor = if (own) Color.White else SiriusColors.Muted
            Box(
                modifier = Modifier
                    .width(220.dp)
                    .height(140.dp)
                    .clip(imageShape)
                    .background(if (own) Color.White.copy(alpha = 0.16f) else SiriusColors.SurfaceDim)
                    .clickable(enabled = enabled && (canRetry || undecodableBytes)) {
                        openFailed = false
                        if (canRetry) {
                            state.loadAttachment(chatId, attachment.id, isImage = true)
                        } else if (bytes != null) {
                            val opened = opener(
                                PickedFile(
                                    bytes = bytes,
                                    name = attachment.name.ifBlank { "image" },
                                    mimeType = attachment.mime.ifBlank { "image/jpeg" },
                                ),
                            )
                            openFailed = !opened
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isLoadingAttachment -> {
                        CircularProgressIndicator(
                            color = if (own) Color.White else SiriusColors.Accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    undecodableBytes -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Icon(
                                imageVector = WireIcons.FileText,
                                contentDescription = null,
                                tint = if (openFailed) {
                                    if (own) Color(0xFFFFD5D5) else SiriusColors.Danger
                                } else {
                                    placeholderContentColor
                                },
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.height(6.dp))
                            WireText(
                                text = if (openFailed) {
                                    if (ru) "Не удалось открыть файл" else "Unable to open file"
                                } else {
                                    if (ru) "Открыть файл" else "Open file"
                                },
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = if (openFailed) {
                                    if (own) Color(0xFFFFD5D5) else SiriusColors.Danger
                                } else {
                                    if (own) Color.White else SiriusColors.Ink
                                },
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        }
                    }
                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Icon(
                                imageVector = WireIcons.ImageError,
                                contentDescription = null,
                                tint = placeholderContentColor,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.height(6.dp))
                            WireText(
                                text = if (ru) "Нажмите, чтобы повторить" else "Tap to retry",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = placeholderContentColor,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
    } else {
        val fileBg = if (own) {
            Color.White.copy(alpha = 0.14f)
        } else {
            SiriusColors.Ink.copy(alpha = 0.04f)
        }
        val iconBoxBg = if (own) {
            Color.White.copy(alpha = 0.18f)
        } else {
            SiriusColors.Ink.copy(alpha = 0.10f)
        }
        val iconTint = if (own) Color.White else SiriusColors.Ink.copy(alpha = 0.45f)
        val titleColor = if (own) Color.White else SiriusColors.Ink
        val sizeColor = if (own) Color.White.copy(alpha = 0.72f) else SiriusColors.Ink.copy(alpha = 0.40f)

        Row(
            modifier = Modifier
                .widthIn(min = 180.dp, max = 250.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(fileBg)
                .mssMenuViewPress(enabled = enabled)
                .clickable(enabled = enabled) {
                    openFailed = false
                    if (bytes != null) {
                        val opened = opener(
                            PickedFile(
                                bytes = bytes,
                                name = attachment.name.ifBlank { "file" },
                                mimeType = attachment.mime.ifBlank { "application/octet-stream" },
                            ),
                        )
                        openFailed = !opened
                    } else {
                        openAfterLoad = true
                        state.loadAttachment(chatId, attachment.id, isImage = false)
                    }
                }
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(iconBoxBg),
                contentAlignment = Alignment.Center,
            ) {
                if (isLoadingAttachment) {
                    CircularProgressIndicator(
                        color = if (own) Color.White else SiriusColors.Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = WireIcons.FileText,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            ) {
                WireText(
                    text = attachment.name.ifBlank { if (ru) "Файл" else "File" },
                    size = 14.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = titleColor,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val fileSubtitle = when {
                    openFailed -> if (ru) "Не удалось открыть файл" else "Unable to open file"
                    isLoadingAttachment -> if (ru) "Загрузка…" else "Downloading…"
                    bytes == null -> "${formatAttachmentSize(attachment.size, ru)} · ${if (ru) "Повторить" else "Retry"}"
                    else -> formatAttachmentSize(attachment.size, ru)
                }
                WireText(
                    text = fileSubtitle,
                    size = 10.sp,
                    lineHeight = 13.sp,
                    weight = FontWeight.Medium,
                    color = if (openFailed) {
                        if (own) Color(0xFFFFD5D5) else SiriusColors.Danger
                    } else {
                        sizeColor
                    },
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

// =============================================================================
// Exact MSS `messages_input_view.xml` + `picked_media_view.xml`
// =============================================================================

@Composable
private fun MssGroupMessagesInputBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    replySender: String?,
    replyText: String?,
    onCancelReply: () -> Unit,
    pendingAttachments: List<PendingAttachment>,
    onRemoveAttachment: (Int) -> Unit,
    pendingForward: ForwardDraft?,
    onRemoveForward: () -> Unit,
    sending: Boolean,
    ru: Boolean,
    onAttach: () -> Unit,
    onSend: () -> Unit,
) {
    val canSend = (draft.trim().isNotEmpty() || pendingAttachments.isNotEmpty() || pendingForward != null) && !sending

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface)
            .navigationBarsPadding(),
    ) {
        MssDivider()
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // @id/replyGroup (`messages_input_view.xml`)
                if (!replySender.isNullOrBlank() || !replyText.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 48.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
                            .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .padding(vertical = 2.dp)
                                .background(SiriusColors.Accent),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            WireText(
                                text = replySender.orEmpty().ifBlank { if (ru) "Участник" else "Member" },
                                size = 14.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            WireText(
                                text = replyText.orEmpty(),
                                size = 14.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Normal,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress()
                                .clickable(onClick = onCancelReply),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.CloseCircle,
                                contentDescription = if (ru) "Отменить ответ" else "Cancel reply",
                                tint = SiriusColors.Muted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Pending forward preview (aligned with MSS reply indicator style)
                if (pendingForward != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 48.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
                            .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .padding(vertical = 2.dp)
                                .background(SiriusColors.Accent),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            WireText(
                                text = if (ru) "Переслано от ${pendingForward.senderName}" else "Forwarded from ${pendingForward.senderName}",
                                size = 14.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Accent,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            WireText(
                                text = pendingForward.message.text.ifBlank {
                                    val count = pendingForward.message.attachments.size
                                    if (count > 0) {
                                        if (ru) "Вложений: $count" else "Attachments: $count"
                                    } else {
                                        if (ru) "Сообщение" else "Message"
                                    }
                                },
                                size = 14.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Normal,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress(enabled = !sending)
                                .clickable(enabled = !sending, onClick = onRemoveForward),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.CloseCircle,
                                contentDescription = if (ru) "Убрать" else "Remove",
                                tint = SiriusColors.Muted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Main input row (`pickMediaButton` + `EditText` + `sendButton`)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    val attachEnabled = pendingForward == null && !sending
                    Box(
                        modifier = Modifier
                            .size(AppSpacing.touchTarget)
                            .clip(MssShapes.Control)
                            .mssMenuViewPress(enabled = attachEnabled)
                            .clickable(enabled = attachEnabled, onClick = onAttach),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Attachment,
                            contentDescription = if (ru) "Прикрепить" else "Attach",
                            tint = if (attachEnabled) SiriusColors.Outline else SiriusColors.Outline.copy(alpha = 0.4f),
                            modifier = Modifier.size(24.dp),
                        )
                    }

                    BasicTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 12.dp),
                        enabled = !sending,
                        maxLines = 3,
                        textStyle = TextStyle(
                            fontFamily = AppFontFamily,
                            fontSize = 16.sp,
                            lineHeight = 21.sp,
                            fontWeight = FontWeight.Normal,
                            letterSpacing = 0.sp,
                            color = SiriusColors.Ink,
                        ),
                        cursorBrush = SolidColor(SiriusColors.Accent),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (draft.isEmpty()) {
                                    WireText(
                                        text = if (ru) "Ваше сообщение" else "Your message",
                                        size = 16.sp,
                                        lineHeight = 21.sp,
                                        color = SiriusColors.Ink.copy(alpha = 0.40f),
                                        letterSpacing = 0.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                inner()
                            }
                        },
                    )

                    Box(
                        modifier = Modifier
                            .size(AppSpacing.touchTarget)
                            .clip(MssShapes.Control)
                            .mssMenuViewPress(enabled = canSend)
                            .clickable(enabled = canSend, onClick = onSend),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!sending) {
                            Icon(
                                imageVector = WireIcons.SendArrow,
                                contentDescription = if (ru) "Отправить" else "Send",
                                tint = if (canSend) SiriusColors.Accent else SiriusColors.Outline,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }

                // Exact `picked_media_view.xml` below input
                if (pendingAttachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 50.dp, end = 50.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        pendingAttachments.forEachIndexed { index, attachment ->
                            val isImage = attachment.mime.startsWith("image/")
                            if (isImage) {
                                val bitmap = rememberImageBitmap(attachment.bytes)
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SiriusColors.SurfaceDim),
                                ) {
                                    if (bitmap != null) {
                                        Image(
                                            bitmap = bitmap,
                                            contentDescription = attachment.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(2.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .clickable(enabled = !sending) { onRemoveAttachment(index) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = WireIcons.Close,
                                            contentDescription = if (ru) "Удалить" else "Remove",
                                            tint = Color.White,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .widthIn(min = 180.dp, max = 240.dp)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SiriusColors.Ink.copy(alpha = 0.03f))
                                        .padding(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(SiriusColors.Ink.copy(alpha = 0.10f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = WireIcons.FileText,
                                            contentDescription = null,
                                            tint = SiriusColors.Ink.copy(alpha = 0.40f),
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        WireText(
                                            text = attachment.name,
                                            size = 14.sp,
                                            lineHeight = 17.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Ink,
                                            letterSpacing = 0.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        WireText(
                                            text = formatAttachmentSize(attachment.bytes.size.toLong(), ru),
                                            size = 10.sp,
                                            lineHeight = 13.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Ink.copy(alpha = 0.40f),
                                            letterSpacing = 0.sp,
                                            maxLines = 1,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .padding(end = 4.dp)
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !sending) { onRemoveAttachment(index) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = WireIcons.CloseCircle,
                                            contentDescription = if (ru) "Удалить" else "Remove",
                                            tint = SiriusColors.Muted,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Exact `@id/inputProgress` sending overlay scrim (`@color/surface_60` + bottom-end 20dp spinner)
            if (sending) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(SiriusColors.ProgressOverlayScrim)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    CircularProgressIndicator(
                        color = SiriusColors.Accent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier
                            .padding(end = 14.dp, bottom = 14.dp)
                            .size(20.dp),
                    )
                }
            }
        }
        MssDivider()
    }
}

// =============================================================================
// Fullscreen Pinch-to-Zoom Overlay for Local Attachment Bytes
// Mirrors `MssZoomableImageOverlay` (`image_viewer.xml` + `zoom_view.xml`) 1:1
// =============================================================================

@Composable
private fun MssZoomableAttachmentOverlay(
    bytes: ByteArray?,
    onDismiss: () -> Unit,
    ru: Boolean = true,
) {
    val visible = bytes != null && bytes.isNotEmpty()
    var lastBytes by remember { mutableStateOf<ByteArray?>(null) }
    if (visible) {
        lastBytes = bytes
    }

    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible
    if (!transitionState.currentState && !transitionState.targetState && transitionState.isIdle) {
        return
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val dismissThresholdPx = with(density) { 128.dp.toPx() }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var dismissDragY by remember { mutableFloatStateOf(0f) }
    var transformAnimJob by remember { mutableStateOf<Job?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var showChrome by remember { mutableStateOf(true) }

    LaunchedEffect(lastBytes, visible) {
        if (visible) {
            transformAnimJob?.cancel()
            scale = 1f
            offsetX = 0f
            offsetY = 0f
            dismissDragY = 0f
            showChrome = true
        }
    }

    fun clampOffset(x: Float, y: Float, targetScale: Float): Offset {
        if (targetScale <= 1.01f || viewportSize.width == 0 || viewportSize.height == 0) {
            return Offset.Zero
        }
        val maxX = (viewportSize.width * (targetScale - 1f)) / 2f
        val maxY = (viewportSize.height * (targetScale - 1f)) / 2f
        return Offset(x.coerceIn(-maxX, maxX), y.coerceIn(-maxY, maxY))
    }

    fun animateZoomTo(targetScale: Float, focusOffset: Offset? = null) {
        transformAnimJob?.cancel()
        val startScale = scale
        val startX = offsetX
        val startY = offsetY
        val clampedScale = targetScale.coerceIn(1f, MssMotion.ImageMaxScale)
        val targetOffset = if (clampedScale <= 1.01f) {
            Offset.Zero
        } else if (focusOffset != null && viewportSize.width > 0 && viewportSize.height > 0) {
            val centerX = viewportSize.width / 2f
            val centerY = viewportSize.height / 2f
            clampOffset(
                x = (centerX - focusOffset.x) * (clampedScale - 1f),
                y = (centerY - focusOffset.y) * (clampedScale - 1f),
                targetScale = clampedScale,
            )
        } else {
            clampOffset(startX, startY, clampedScale)
        }
        transformAnimJob = scope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MssMotion.ImageDoubleTapZoomMs,
                    easing = MssMotion.FastOutExtraSlowIn,
                ),
            ) { fraction, _ ->
                scale = startScale + (clampedScale - startScale) * fraction
                offsetX = startX + (targetOffset.x - startX) * fraction
                offsetY = startY + (targetOffset.y - startY) * fraction
            }
        }
    }

    val bitmap = rememberImageBitmap(lastBytes)
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "MssAttachmentViewerAlpha",
    )

    AnimatedVisibility(
        visibleState = transitionState,
        enter = fadeIn(tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard)),
        exit = fadeOut(tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard)),
    ) {
        val backdropAlpha = (1f - (abs(dismissDragY) / (dismissThresholdPx * 2.4f))).coerceIn(0.35f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha))
                .onSizeChanged { viewportSize = it }
                .pointerInput(lastBytes) {
                    detectTapGestures(
                        onTap = { showChrome = !showChrome },
                        onDoubleTap = { tapOffset ->
                            if (scale > 1.05f) {
                                animateZoomTo(1f)
                            } else {
                                animateZoomTo(MssMotion.ImageDoubleTapScale, tapOffset)
                            }
                        },
                    )
                }
                .pointerInput(lastBytes, viewportSize) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var totalPanX = 0f
                        var totalPanY = 0f
                        var gestureMode = 0

                        do {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.count { it.pressed }
                            if (activePointers == 0) break

                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            totalPanX += panChange.x
                            totalPanY += panChange.y

                            if (activePointers >= 2) {
                                if (gestureMode != 1) transformAnimJob?.cancel()
                                gestureMode = 1
                                val prevScale = scale
                                val nextScale = (prevScale * zoomChange).coerceIn(1f, MssMotion.ImageMaxScale)
                                val centroid = event.calculateCentroid(useCurrent = false)
                                val centerX = viewportSize.width / 2f
                                val centerY = viewportSize.height / 2f
                                val scaleRatio = if (prevScale > 0f) nextScale / prevScale else 1f
                                val focalShiftX = (centroid.x - centerX) * (1f - scaleRatio)
                                val focalShiftY = (centroid.y - centerY) * (1f - scaleRatio)
                                val clamped = clampOffset(
                                    x = offsetX * scaleRatio + panChange.x + focalShiftX,
                                    y = offsetY * scaleRatio + panChange.y + focalShiftY,
                                    targetScale = nextScale,
                                )
                                scale = nextScale
                                offsetX = clamped.x
                                offsetY = clamped.y
                                dismissDragY = 0f
                                event.changes.forEach { it.consume() }
                            } else if (scale > 1.02f) {
                                if (gestureMode == 0 && (abs(totalPanX) > touchSlop || abs(totalPanY) > touchSlop)) {
                                    transformAnimJob?.cancel()
                                    gestureMode = 1
                                }
                                if (gestureMode == 1) {
                                    val clamped = clampOffset(
                                        x = offsetX + panChange.x,
                                        y = offsetY + panChange.y,
                                        targetScale = scale,
                                    )
                                    offsetX = clamped.x
                                    offsetY = clamped.y
                                    event.changes.forEach { it.consume() }
                                }
                            } else {
                                if (gestureMode == 0 && abs(totalPanY) > touchSlop && abs(totalPanY) > abs(totalPanX)) {
                                    transformAnimJob?.cancel()
                                    gestureMode = 2
                                }
                                if (gestureMode == 2) {
                                    dismissDragY += panChange.y
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (gestureMode == 2 && scale <= 1.02f) {
                            if (abs(dismissDragY) >= dismissThresholdPx) {
                                onDismiss()
                            } else {
                                val startDrag = dismissDragY
                                transformAnimJob?.cancel()
                                transformAnimJob = scope.launch {
                                    animate(
                                        initialValue = startDrag,
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    ) { value, _ ->
                                        dismissDragY = value
                                    }
                                }
                            }
                        } else if (gestureMode == 1 && scale < 1.02f) {
                            animateZoomTo(1f)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = imageAlpha
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY + dismissDragY
                        },
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 36.dp),
                ) {
                    Icon(
                        imageVector = WireIcons.ImageError,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    WireText(
                        text = if (ru) "Не удалось загрузить изображение" else "Failed to load image",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Top gradient toolbar (`toolbar_gradient_background.xml`: #CC000000 -> transparent)
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                exit = fadeOut(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xCC000000), Color.Transparent),
                            ),
                        )
                        .statusBarsPadding()
                        .height(AppSpacing.actionBarSize)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .size(AppSpacing.touchTarget)
                            .clip(CircleShape)
                            .mssMenuViewPress()
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Back,
                            contentDescription = if (ru) "Назад" else "Back",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // Bottom-end `zoom_view.xml` +/- pill (`48dp x 48dp`, `#D9FFFFFF`, `12dp` corners)
            AnimatedVisibility(
                visible = showChrome && bitmap != null,
                enter = fadeIn(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                exit = fadeOut(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 18.dp),
            ) {
                val canZoomIn = scale < MssMotion.ImageMaxScale - 0.05f
                val canZoomOut = scale > 1.05f
                val zoomSurface = Color(0xD9FFFFFF)
                val zoomInk = Color(0xFF2A333D)

                Column(
                    modifier = Modifier
                        .shadow(4.dp, RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(zoomSurface),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .mssMenuViewPress(enabled = canZoomIn)
                            .clickable(enabled = canZoomIn) {
                                animateZoomTo((scale + 0.75f).coerceAtMost(MssMotion.ImageMaxScale))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Plus,
                            contentDescription = "Увеличить",
                            tint = zoomInk,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(0.8.dp)
                            .background(Color(0x1F000000)),
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .mssMenuViewPress(enabled = canZoomOut)
                            .clickable(enabled = canZoomOut) {
                                val next = (scale - 0.75f).coerceAtLeast(1f)
                                animateZoomTo(if (next < 1.1f) 1f else next)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(16.dp)) {
                            val y = size.height / 2f
                            drawLine(
                                color = zoomInk,
                                start = Offset(1.dp.toPx(), y),
                                end = Offset(size.width - 1.dp.toPx(), y),
                                strokeWidth = 1.85.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// Shared Member & Picker Rows + Member Management `MssBottomSheet`
// =============================================================================

@Composable
private fun MssGroupPersonPickRow(
    person: Person,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val boxFill by animateColorAsState(
        targetValue = if (selected) SiriusColors.Accent else SiriusColors.Surface,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "GroupPickCheckFill",
    )
    val boxBorder by animateColorAsState(
        targetValue = if (selected) SiriusColors.Accent else SiriusColors.Outline,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "GroupPickCheckBorder",
    )
    val rowBg by animateColorAsState(
        targetValue = if (selected) SiriusColors.PrimaryContainer.copy(alpha = 0.55f) else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "GroupPickRowBg",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .background(rowBg)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MssAvatar(
            name = person.name,
            avatarUrl = person.avatarUrl,
            size = 44.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = person.name,
                size = 15.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = person.subtitle.ifBlank { person.categoryLabel }
            if (sub.isNotBlank()) {
                WireText(
                    text = sub,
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
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(MssShapes.Checkbox)
                .background(boxFill)
                .border(1.dp, boxBorder, MssShapes.Checkbox),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = WireIcons.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun MssGroupMemberRow(
    member: GroupMember,
    isMe: Boolean,
    ru: Boolean,
    showManageButton: Boolean,
    onClick: () -> Unit,
    onManage: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = if (showManageButton) 6.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MssAvatar(
            name = member.name,
            avatarUrl = member.avatarUrl,
            size = 44.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    text = member.name,
                    size = 15.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (member.role != "member") {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(MssShapes.Badge)
                            .background(SiriusColors.PrimaryContainer)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        WireText(
                            text = roleBadgeText(member.role, ru),
                            size = 11.sp,
                            lineHeight = 14.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Accent,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            val sub = if (isMe) {
                if (ru) "Вы · ${roleBadgeText(member.role, true).lowercase()}"
                else "You · ${roleBadgeText(member.role, false).lowercase()}"
            } else {
                member.subtitle.ifBlank { roleBadgeText(member.role, ru) }
            }
            WireText(
                text = sub,
                size = 13.sp,
                lineHeight = 17.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (showManageButton && onManage != null) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .mssMenuViewPress()
                    .clickable(onClick = onManage),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.MoreOptions,
                    contentDescription = if (ru) "Управление участником" else "Manage member",
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun MssGroupMemberManageSheet(
    member: GroupMember?,
    canChangeRole: Boolean,
    canRemove: Boolean,
    busy: Boolean,
    ru: Boolean,
    onDismiss: () -> Unit,
    onOpenProfile: (GroupMember) -> Unit,
    onToggleAdmin: (GroupMember) -> Unit,
    onRequestRemove: (GroupMember) -> Unit,
) {
    MssBottomSheet(
        visible = member != null,
        onDismiss = onDismiss,
    ) {
        val current = member ?: return@MssBottomSheet
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssAvatar(
                name = current.name,
                avatarUrl = current.avatarUrl,
                size = 48.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                WireText(
                    text = current.name,
                    size = 16.sp,
                    lineHeight = 22.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WireText(
                    text = current.subtitle.ifBlank { roleBadgeText(current.role, ru) },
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
        MssDivider(modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
        MssBottomSheetItem(
            text = if (ru) "Открыть профиль" else "Open profile",
            icon = WireIcons.User,
            onClick = {
                onDismiss()
                onOpenProfile(current)
            },
        )
        if (canChangeRole) {
            MssBottomSheetItem(
                text = if (current.role == "admin") {
                    if (ru) "Снять права администратора" else "Remove admin role"
                } else {
                    if (ru) "Назначить администратором" else "Make admin"
                },
                icon = WireIcons.UserAdmin,
                enabled = !busy,
                onClick = {
                    onDismiss()
                    onToggleAdmin(current)
                },
            )
        }
        if (canRemove) {
            MssBottomSheetItem(
                text = if (ru) "Исключить из группы" else "Remove from group",
                icon = WireIcons.Trash,
                destructive = true,
                enabled = !busy,
                onClick = {
                    onDismiss()
                    onRequestRemove(current)
                },
            )
        }
    }
}

// =============================================================================
// 1. GroupEditorScreen (Create / Edit Group)
// =============================================================================

@Composable
fun GroupEditorScreen(state: AppState, groupId: String?) {
    val ru = state.lang != "en"
    val existing = groupId?.let { state.groupInfo[it] }
    val editing = groupId != null
    LaunchedEffect(groupId) {
        if (groupId != null && state.groupInfo[groupId] == null) state.loadGroup(groupId)
    }

    var title by rememberSaveable(groupId) { mutableStateOf("") }
    var description by rememberSaveable(groupId) { mutableStateOf("") }
    var initialized by remember(groupId) { mutableStateOf(false) }
    var selectedIds by remember(groupId) { mutableStateOf<Set<String>>(emptySet()) }
    var query by rememberSaveable(groupId) { mutableStateOf("") }
    var pickedPhoto by remember(groupId) { mutableStateOf<PickedPhoto?>(null) }
    var zoomAvatarUrl by remember(groupId) { mutableStateOf<String?>(null) }
    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.value > 0 } }

    val picker = rememberPhotoPicker { picked ->
        if (picked != null) pickedPhoto = picked else state.showPhotoPickFailed()
    }
    LaunchedEffect(existing) {
        if (editing && existing != null && !initialized) {
            title = existing.title
            description = existing.description
            initialized = true
        }
    }

    PlatformBackHandler(enabled = zoomAvatarUrl != null) {
        zoomAvatarUrl = null
    }

    val me = state.profile?.id.orEmpty()
    val candidates = remember(state.people, query, me) {
        val q = query.trim()
        state.people.filter {
            it.id != me &&
                it.role != "speaker_archive2026" &&
                (
                    q.isBlank() ||
                        it.name.contains(q, ignoreCase = true) ||
                        it.company.contains(q, ignoreCase = true) ||
                        it.position.contains(q, ignoreCase = true)
                    )
        }
    }
    val canSubmit = title.trim().isNotBlank() && (editing || selectedIds.size >= 2) && !state.groupActionBusy

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background)
                .imePadding(),
        ) {
            MssTopBar(
                title = if (editing) {
                    if (ru) "Редактировать группу" else "Edit group"
                } else {
                    if (ru) "Новая группа" else "New group"
                },
                onBack = { state.handleBack() },
                scrolled = scrolled,
            )
            if (editing && existing == null) {
                MssGroupContentCard(modifier = Modifier.weight(1f)) {
                    if (state.groupLoading[groupId] == true) {
                        LoadingBlock(if (ru) "Загружаем группу…" else "Loading group…", modifier = Modifier.fillMaxSize())
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            MssEmptyState(
                                message = if (ru) "Группа недоступна" else "Group unavailable",
                                icon = WireIcons.ChatBubbles,
                                iconSize = 48.dp,
                                iconTint = SiriusColors.Muted,
                            )
                        }
                    }
                }
            } else {
                MssGroupContentCard(modifier = Modifier.weight(1f)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .navigationBarsPadding(),
                    ) {
                        // Group photo row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val previewBitmap = pickedPhoto?.bytes?.let { rememberImageBitmap(it) }
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap,
                                    contentDescription = if (ru) "Фото группы" else "Group photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(SiriusColors.SurfaceDim),
                                )
                            } else {
                                MssGroupAvatar(
                                    title = title.ifBlank { if (ru) "Группа" else "Group" },
                                    avatarUrl = existing?.avatarUrl,
                                    seed = groupId ?: title,
                                    size = 56.dp,
                                    onClick = existing?.avatarUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                        { zoomAvatarUrl = url }
                                    },
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                WireText(
                                    text = if (ru) "Фото группы" else "Group photo",
                                    size = 15.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                                WireText(
                                    text = if (ru) "JPG / PNG, до 10 МБ" else "JPG / PNG, up to 10 MB",
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(MssShapes.Control)
                                    .background(SiriusColors.PrimaryContainer)
                                    .mssMenuViewPress()
                                    .clickable(onClick = picker)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                WireText(
                                    text = if (pickedPhoto == null && existing?.avatarUrl.isNullOrBlank()) {
                                        if (ru) "Добавить" else "Add"
                                    } else {
                                        if (ru) "Заменить" else "Change"
                                    },
                                    size = 13.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Accent,
                                    letterSpacing = 0.sp,
                                )
                            }
                        }

                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            SiriusTextField(
                                label = if (ru) "Название группы" else "Group name",
                                value = title,
                                onValueChange = { title = it.take(100) },
                                placeholder = if (ru) "Например, Биотех-партнёры" else "e.g. Biotech Partners",
                            )
                            Spacer(Modifier.height(12.dp))
                            SiriusTextField(
                                label = if (ru) "Описание" else "Description",
                                value = description,
                                onValueChange = { description = it.take(1000) },
                                placeholder = if (ru) "О чём группа (необязательно)" else "About the group (optional)",
                                singleLine = false,
                            )
                        }

                        if (!editing) {
                            MssDivider(modifier = Modifier.padding(top = 18.dp, bottom = 14.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WireText(
                                    text = if (ru) "Участники" else "Members",
                                    size = 16.sp,
                                    lineHeight = 22.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                WireText(
                                    text = if (ru) "${selectedIds.size} выбрано" else "${selectedIds.size} selected",
                                    size = 13.sp,
                                    lineHeight = 17.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Accent,
                                    letterSpacing = 0.sp,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            MssSearchField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = if (ru) "Поиск участников" else "Search members",
                                filledStyle = true,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            if (candidates.isEmpty()) {
                                MssEmptyState(
                                    message = if (ru) "Участники не найдены" else "No members found",
                                    icon = null,
                                )
                            } else {
                                candidates.forEachIndexed { idx, person ->
                                    MssGroupPersonPickRow(
                                        person = person,
                                        selected = person.id in selectedIds,
                                        onClick = {
                                            selectedIds = if (person.id in selectedIds) {
                                                selectedIds - person.id
                                            } else {
                                                selectedIds + person.id
                                            }
                                        },
                                    )
                                    if (idx < candidates.lastIndex) {
                                        MssDivider(startIndent = 72.dp, endIndent = 16.dp)
                                    }
                                }
                            }
                            WireText(
                                text = if (ru) "Минимум 2 участника" else "At least 2 members required",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                textAlign = TextAlign.Center,
                                letterSpacing = 0.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, start = 16.dp, end = 16.dp),
                            )
                        }

                        if (!state.groupError.isNullOrBlank()) {
                            WireText(
                                text = state.groupError.orEmpty(),
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Danger,
                                letterSpacing = 0.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }

                        Spacer(Modifier.height(16.dp))
                        SiriusButton(
                            text = if (editing) {
                                if (ru) "Сохранить" else "Save"
                            } else {
                                if (ru) "Создать группу" else "Create group"
                            },
                            onClick = {
                                if (editing) {
                                    groupId?.let { id ->
                                        state.updateGroup(id, title, description, pickedPhoto) { state.handleBack() }
                                    }
                                } else {
                                    state.createGroup(title, description, selectedIds.toList(), pickedPhoto) { }
                                }
                            },
                            enabled = canSubmit,
                            loading = state.groupActionBusy,
                            height = 52.dp,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }

        MssZoomableImageOverlay(
            imageUrl = zoomAvatarUrl,
            onDismiss = { zoomAvatarUrl = null },
        )
    }
}

// =============================================================================
// 2. GroupInfoScreen (Group Overview & `MssBottomSheet` Member Management)
// =============================================================================

@Composable
fun GroupInfoScreen(state: AppState, groupId: String) {
    val ru = state.lang != "en"
    val group = state.groupInfo[groupId]
    val loading = state.groupLoading[groupId] == true
    var menuSheetOpen by remember(groupId) { mutableStateOf(false) }
    var manageMember by remember(groupId) { mutableStateOf<GroupMember?>(null) }
    var removeTarget by remember(groupId) { mutableStateOf<GroupMember?>(null) }
    var leaveConfirm by remember(groupId) { mutableStateOf(false) }
    var deleteConfirm by remember(groupId) { mutableStateOf(false) }
    var reportOpen by remember(groupId) { mutableStateOf(false) }
    var reportSent by remember(groupId) { mutableStateOf(false) }
    var zoomAvatarUrl by remember(groupId) { mutableStateOf<String?>(null) }
    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.value > 0 } }

    LaunchedEffect(groupId) { state.loadGroup(groupId) }

    PlatformBackHandler(enabled = zoomAvatarUrl != null) {
        zoomAvatarUrl = null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background),
        ) {
            MssTopBar(
                title = if (ru) "О группе" else "Group info",
                onBack = { state.handleBack() },
                scrolled = scrolled,
                actions = {
                    if (group != null) {
                        MssTopBarActionButton(
                            icon = WireIcons.MoreOptions,
                            contentDescription = if (ru) "Меню группы" else "Group menu",
                            onClick = { menuSheetOpen = true },
                        )
                    }
                },
            )
            if (group == null) {
                MssGroupContentCard(modifier = Modifier.weight(1f)) {
                    if (loading) {
                        LoadingBlock(if (ru) "Загружаем группу…" else "Loading group…", modifier = Modifier.fillMaxSize())
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            MssEmptyState(
                                message = if (ru) "Группа недоступна" else "Group unavailable",
                                icon = WireIcons.ChatBubbles,
                                iconSize = 48.dp,
                                iconTint = SiriusColors.Muted,
                            )
                        }
                    }
                }
            } else {
                val me = state.profile?.id.orEmpty()
                MssGroupContentCard(modifier = Modifier.weight(1f)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .navigationBarsPadding(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            MssGroupAvatar(
                                title = group.title,
                                avatarUrl = group.avatarUrl,
                                seed = group.id,
                                size = 84.dp,
                                onClick = group.avatarUrl.takeIf { it.isNotBlank() }?.let { url ->
                                    { zoomAvatarUrl = url }
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                            WireText(
                                text = group.title,
                                size = 20.sp,
                                lineHeight = 26.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            WireText(
                                text = groupMembersLabel(group.memberCount, ru),
                                size = 13.sp,
                                lineHeight = 17.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (group.can.addMembers) {
                                    MssGroupActionTile(
                                        label = if (ru) "Добавить" else "Add",
                                        icon = WireIcons.Plus,
                                        modifier = Modifier.weight(1f),
                                        onClick = { state.openGroupAddMembers(groupId) },
                                    )
                                }
                                MssGroupActionTile(
                                    label = if (ru) "Написать" else "Message",
                                    icon = WireIcons.Message,
                                    modifier = Modifier.weight(1f),
                                    onClick = { state.openGroupChat(groupId) },
                                )
                                if (group.canReport) {
                                    MssGroupActionTile(
                                        label = if (ru) "Жалоба" else "Report",
                                        icon = WireIcons.Flag,
                                        modifier = Modifier.weight(1f),
                                        danger = true,
                                        onClick = {
                                            reportSent = false
                                            state.clearReportError()
                                            reportOpen = true
                                        },
                                    )
                                }
                                MssGroupActionTile(
                                    label = if (ru) "Выйти" else "Leave",
                                    icon = WireIcons.Exit,
                                    modifier = Modifier.weight(1f),
                                    onClick = { leaveConfirm = true },
                                )
                            }
                        }

                        if (group.description.isNotBlank()) {
                            MssDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                WireText(
                                    text = if (ru) "Описание" else "Description",
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                )
                                Spacer(Modifier.height(4.dp))
                                WireText(
                                    text = group.description,
                                    size = 15.sp,
                                    lineHeight = 20.sp,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                            }
                        }

                        MssDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WireText(
                                text = if (ru) "Участники" else "Members",
                                size = 16.sp,
                                lineHeight = 22.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                            WireText(
                                text = groupMembersLabel(group.memberCount, ru),
                                size = 13.sp,
                                lineHeight = 17.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                            )
                        }

                        group.members.forEachIndexed { idx, member ->
                            val isMe = member.id == me
                            val canChangeRole = group.can.changeRoles &&
                                member.role != "owner" &&
                                member.id != group.ownerId &&
                                !isMe
                            val canRemove = group.can.removeMembers &&
                                member.role != "owner" &&
                                member.id != group.ownerId &&
                                !isMe &&
                                !(group.myRole == "admin" && member.role == "admin")
                            val canManage = canChangeRole || canRemove

                            MssGroupMemberRow(
                                member = member,
                                isMe = isMe,
                                ru = ru,
                                showManageButton = canManage,
                                onClick = {
                                    if (isMe) state.openProfile() else state.openPerson(member.id)
                                },
                                onManage = if (canManage) {
                                    { manageMember = member }
                                } else {
                                    null
                                },
                            )
                            if (idx < group.members.lastIndex) {
                                MssDivider(startIndent = 72.dp, endIndent = 16.dp)
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }

        MssZoomableImageOverlay(
            imageUrl = zoomAvatarUrl,
            onDismiss = { zoomAvatarUrl = null },
        )
    }

    // Group Info Overflow Menu (`MssBottomSheet`)
    MssBottomSheet(
        visible = menuSheetOpen && group != null,
        onDismiss = { menuSheetOpen = false },
        title = group?.title,
    ) {
        val info = group ?: return@MssBottomSheet
        if (info.canEdit) {
            MssBottomSheetItem(
                text = if (ru) "Редактировать группу" else "Edit group",
                icon = WireIcons.Pencil,
                onClick = {
                    menuSheetOpen = false
                    state.openGroupEditor(groupId)
                },
            )
        }
        if (info.can.addMembers) {
            MssBottomSheetItem(
                text = if (ru) "Добавить участников" else "Add members",
                icon = WireIcons.People,
                onClick = {
                    menuSheetOpen = false
                    state.openGroupAddMembers(groupId)
                },
            )
        }
        MssBottomSheetItem(
            text = if (ru) "Настройки доступа" else "Group settings",
            icon = WireIcons.Settings,
            onClick = {
                menuSheetOpen = false
                state.openGroupSettings(groupId)
            },
        )
        if (info.canDelete) {
            MssDivider(modifier = Modifier.padding(vertical = 4.dp))
            MssBottomSheetItem(
                text = if (ru) "Удалить группу" else "Delete group",
                icon = WireIcons.Trash,
                destructive = true,
                onClick = {
                    menuSheetOpen = false
                    deleteConfirm = true
                },
            )
        }
    }

    // Member Management Sheet (`MssBottomSheet`)
    val activeMember = manageMember
    val currentGroup = group
    val meId = state.profile?.id.orEmpty()
    val memberCanChangeRole = activeMember != null &&
        currentGroup != null &&
        currentGroup.can.changeRoles &&
        activeMember.role != "owner" &&
        activeMember.id != currentGroup.ownerId &&
        activeMember.id != meId
    val memberCanRemove = activeMember != null &&
        currentGroup != null &&
        currentGroup.can.removeMembers &&
        activeMember.role != "owner" &&
        activeMember.id != currentGroup.ownerId &&
        activeMember.id != meId &&
        !(currentGroup.myRole == "admin" && activeMember.role == "admin")

    MssGroupMemberManageSheet(
        member = activeMember,
        canChangeRole = memberCanChangeRole,
        canRemove = memberCanRemove,
        busy = state.groupActionBusy,
        ru = ru,
        onDismiss = { manageMember = null },
        onOpenProfile = { m -> state.openPerson(m.id) },
        onToggleAdmin = { m ->
            state.updateGroupMemberRole(groupId, m.id, if (m.role == "admin") "member" else "admin")
        },
        onRequestRemove = { m -> removeTarget = m },
    )

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = {
                WireText(
                    text = if (ru) "Исключить участника?" else "Remove member?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "${target.name} потеряет доступ к группе и её сообщениям."
                    } else {
                        "${target.name} will lose access to this group and its messages."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Исключить" else "Remove",
                    color = SiriusColors.Danger,
                    onClick = {
                        removeTarget = null
                        state.removeGroupMember(groupId, target.id)
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = SiriusColors.Muted,
                    onClick = { removeTarget = null },
                )
            },
            containerColor = SiriusColors.Surface,
            shape = MssShapes.InfoDialog,
        )
    }

    if (leaveConfirm) {
        AlertDialog(
            onDismissRequest = { leaveConfirm = false },
            title = {
                WireText(
                    text = if (ru) "Покинуть группу?" else "Leave group?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "Вы перестанете получать сообщения из этой группы."
                    } else {
                        "You will no longer receive messages from this group."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Покинуть" else "Leave",
                    color = SiriusColors.Danger,
                    onClick = {
                        leaveConfirm = false
                        state.leaveGroup(groupId)
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = SiriusColors.Muted,
                    onClick = { leaveConfirm = false },
                )
            },
            containerColor = SiriusColors.Surface,
            shape = MssShapes.InfoDialog,
        )
    }

    if (deleteConfirm) {
        AlertDialog(
            onDismissRequest = { deleteConfirm = false },
            title = {
                WireText(
                    text = if (ru) "Удалить группу?" else "Delete group?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "Группа и вся история сообщений будут удалены для всех участников."
                    } else {
                        "The group and its message history will be deleted for everyone."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Удалить" else "Delete",
                    color = SiriusColors.Danger,
                    onClick = {
                        deleteConfirm = false
                        state.deleteGroup(groupId)
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = SiriusColors.Muted,
                    onClick = { deleteConfirm = false },
                )
            },
            containerColor = SiriusColors.Surface,
            shape = MssShapes.InfoDialog,
        )
    }

    if (reportOpen && group != null) {
        ReportSheet(
            subjectName = group.title,
            subjectSubtitle = group.description.take(90),
            avatarUrl = group.avatarUrl,
            busy = state.reportBusy,
            error = state.reportError,
            sent = reportSent,
            onDismiss = {
                reportOpen = false
                state.clearReportError()
            },
            onSend = { reason, comment ->
                state.submitReport("group", groupId, reason, comment) { reportSent = true }
            },
            ru = ru,
        )
    }
}

@Composable
private fun MssGroupActionTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = if (danger) SiriusColors.ErrorContainer else SiriusColors.PrimaryContainer
    val fg = if (danger) SiriusColors.OnErrorContainer else SiriusColors.Accent

    Column(
        modifier = modifier
            .height(64.dp)
            .clip(MssShapes.Control)
            .background(bg)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(5.dp))
        WireText(
            text = label,
            size = 12.sp,
            lineHeight = 14.sp,
            weight = FontWeight.Medium,
            color = fg,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// =============================================================================
// 3. GroupAddMembersScreen
// =============================================================================

@Composable
fun GroupAddMembersScreen(state: AppState, groupId: String) {
    val ru = state.lang != "en"
    val group = state.groupInfo[groupId]
    var query by rememberSaveable(groupId) { mutableStateOf("") }
    var selectedIds by remember(groupId) { mutableStateOf<Set<String>>(emptySet()) }
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }

    LaunchedEffect(groupId) {
        if (state.groupInfo[groupId] == null) state.loadGroup(groupId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background)
            .imePadding(),
    ) {
        MssTopBar(
            title = if (ru) "Добавить участников" else "Add members",
            subtitle = if (selectedIds.isNotEmpty()) {
                if (ru) "Выбрано: ${selectedIds.size}" else "Selected: ${selectedIds.size}"
            } else {
                null
            },
            onBack = { state.handleBack() },
            scrolled = scrolled,
        )
        if (group == null) {
            MssGroupContentCard(modifier = Modifier.weight(1f)) {
                if (state.groupLoading[groupId] == true) {
                    LoadingBlock(if (ru) "Загружаем группу…" else "Loading group…", modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        MssEmptyState(
                            message = if (ru) "Группа недоступна" else "Group unavailable",
                            icon = WireIcons.ChatBubbles,
                            iconSize = 48.dp,
                            iconTint = SiriusColors.Muted,
                        )
                    }
                }
            }
            return@Column
        }

        val me = state.profile?.id.orEmpty()
        val existingIds = remember(group.members) { group.members.map { it.id }.toSet() }
        val candidates = remember(state.people, query, existingIds, me) {
            val q = query.trim()
            state.people.filter { person ->
                person.id != me &&
                    person.id !in existingIds &&
                    person.role != "speaker_archive2026" &&
                    (
                        q.isBlank() ||
                            person.name.contains(q, ignoreCase = true) ||
                            person.company.contains(q, ignoreCase = true) ||
                            person.position.contains(q, ignoreCase = true)
                        )
            }
        }

        MssGroupContentCard(modifier = Modifier.weight(1f)) {
            MssSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = if (ru) "Поиск участников" else "Search members",
                filledStyle = false,
                showDivider = true,
            )
            if (candidates.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    MssEmptyState(
                        message = if (ru) "Нет доступных участников" else "No available members",
                        icon = WireIcons.EmptyAttendees,
                        iconSize = 72.dp,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    itemsIndexed(candidates, key = { _, p -> p.id }) { idx, person ->
                        MssGroupPersonPickRow(
                            person = person,
                            selected = person.id in selectedIds,
                            onClick = {
                                selectedIds = if (person.id in selectedIds) {
                                    selectedIds - person.id
                                } else {
                                    selectedIds + person.id
                                }
                            },
                        )
                        if (idx < candidates.lastIndex) {
                            MssDivider(startIndent = 72.dp, endIndent = 16.dp)
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SiriusColors.Surface),
        ) {
            MssDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (!state.groupError.isNullOrBlank()) {
                    WireText(
                        text = state.groupError.orEmpty(),
                        size = 13.sp,
                        lineHeight = 18.sp,
                        color = SiriusColors.Danger,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                SiriusButton(
                    text = if (ru) "Добавить (${selectedIds.size})" else "Add (${selectedIds.size})",
                    onClick = {
                        state.addGroupMembers(groupId, selectedIds.toList()) { state.handleBack() }
                    },
                    enabled = selectedIds.isNotEmpty() && !state.groupActionBusy,
                    loading = state.groupActionBusy,
                    height = 52.dp,
                )
            }
        }
    }
}

// =============================================================================
// 4. GroupSettingsScreen (Permissions & `MssBottomSheet` Member Management)
// =============================================================================

private enum class GroupPermissionField { EditInfo, AddMembers, RemoveMembers, ChangeRoles }

@Composable
private fun MssGroupPermissionRow(
    title: String,
    valueLabel: String,
    editable: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .alpha(if (editable) 1f else 0.65f)
            .then(
                if (editable) {
                    Modifier
                        .mssMenuViewPress()
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 15.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
            )
            WireText(
                text = valueLabel,
                size = 13.sp,
                lineHeight = 17.sp,
                color = if (editable) SiriusColors.Accent else SiriusColors.Muted,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (editable) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = WireIcons.ChevronRight,
                contentDescription = null,
                tint = SiriusColors.Muted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun GroupSettingsScreen(state: AppState, groupId: String) {
    val ru = state.lang != "en"
    val group = state.groupInfo[groupId]
    var activePermissionField by remember(groupId) { mutableStateOf<GroupPermissionField?>(null) }
    var manageMember by remember(groupId) { mutableStateOf<GroupMember?>(null) }
    var removeTarget by remember(groupId) { mutableStateOf<GroupMember?>(null) }
    var savedPermissions by remember(groupId) { mutableStateOf(group?.permissions) }
    var draftEditInfo by remember(groupId) { mutableStateOf(group?.permissions?.editInfo ?: "admins") }
    var draftAddMembers by remember(groupId) { mutableStateOf(group?.permissions?.addMembers ?: "all") }
    var draftRemoveMembers by remember(groupId) { mutableStateOf(group?.permissions?.removeMembers ?: "admins") }
    var draftChangeRoles by remember(groupId) { mutableStateOf(group?.permissions?.changeRoles ?: "owner") }
    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.value > 0 } }

    LaunchedEffect(group?.permissions) {
        val p = group?.permissions
        if (p != null && p != savedPermissions) {
            savedPermissions = p
            draftEditInfo = p.editInfo
            draftAddMembers = p.addMembers
            draftRemoveMembers = p.removeMembers
            draftChangeRoles = p.changeRoles
        }
    }
    LaunchedEffect(groupId) {
        if (state.groupInfo[groupId] == null) state.loadGroup(groupId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Настройки группы" else "Group settings",
            onBack = { state.handleBack() },
            scrolled = scrolled,
            actions = {
                if (group?.can?.addMembers == true) {
                    MssTopBarActionButton(
                        icon = WireIcons.Plus,
                        contentDescription = if (ru) "Добавить участников" else "Add members",
                        onClick = { state.openGroupAddMembers(groupId) },
                    )
                }
            },
        )
        if (group == null) {
            MssGroupContentCard(modifier = Modifier.weight(1f)) {
                if (state.groupLoading[groupId] == true) {
                    LoadingBlock(if (ru) "Загружаем группу…" else "Loading group…", modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        MssEmptyState(
                            message = if (ru) "Группа недоступна" else "Group unavailable",
                            icon = WireIcons.ChatBubbles,
                            iconSize = 48.dp,
                            iconTint = SiriusColors.Muted,
                        )
                    }
                }
            }
            return@Column
        }

        val canEditAccess = group.can.editAccess
        val dirty = draftEditInfo != savedPermissions?.editInfo ||
            draftAddMembers != savedPermissions?.addMembers ||
            draftRemoveMembers != savedPermissions?.removeMembers ||
            draftChangeRoles != savedPermissions?.changeRoles

        MssGroupContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                WireText(
                    text = if (ru) "Права доступа" else "Permissions",
                    size = 16.sp,
                    lineHeight = 22.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )

                MssGroupPermissionRow(
                    title = if (ru) "Название, описание и фото" else "Name, description & photo",
                    valueLabel = accessLevelLabel(draftEditInfo, ru),
                    editable = canEditAccess,
                    onClick = { activePermissionField = GroupPermissionField.EditInfo },
                )
                MssDivider(startIndent = 16.dp, endIndent = 16.dp)
                MssGroupPermissionRow(
                    title = if (ru) "Добавление участников" else "Adding members",
                    valueLabel = accessLevelLabel(draftAddMembers, ru),
                    editable = canEditAccess,
                    onClick = { activePermissionField = GroupPermissionField.AddMembers },
                )
                MssDivider(startIndent = 16.dp, endIndent = 16.dp)
                MssGroupPermissionRow(
                    title = if (ru) "Исключение участников" else "Removing members",
                    valueLabel = accessLevelLabel(draftRemoveMembers, ru),
                    editable = canEditAccess,
                    onClick = { activePermissionField = GroupPermissionField.RemoveMembers },
                )
                MssDivider(startIndent = 16.dp, endIndent = 16.dp)
                MssGroupPermissionRow(
                    title = if (ru) "Назначение ролей" else "Changing roles",
                    valueLabel = accessLevelLabel(draftChangeRoles, ru),
                    editable = canEditAccess,
                    onClick = { activePermissionField = GroupPermissionField.ChangeRoles },
                )

                if (canEditAccess) {
                    Spacer(Modifier.height(12.dp))
                    SiriusButton(
                        text = if (ru) "Сохранить" else "Save",
                        onClick = {
                            state.updateGroupPermissions(
                                groupId,
                                GroupPermissions(
                                    editInfo = draftEditInfo,
                                    addMembers = draftAddMembers,
                                    removeMembers = draftRemoveMembers,
                                    changeRoles = draftChangeRoles,
                                ),
                            )
                        },
                        enabled = dirty && !state.groupActionBusy,
                        loading = state.groupActionBusy,
                        height = 52.dp,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                } else {
                    WireText(
                        text = if (ru) {
                            "Изменять права доступа может только владелец группы."
                        } else {
                            "Only the group owner can change permissions."
                        },
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }

                MssDivider(modifier = Modifier.padding(top = 18.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        text = if (ru) "Участники" else "Members",
                        size = 16.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    WireText(
                        text = groupMembersLabel(group.memberCount, ru),
                        size = 13.sp,
                        lineHeight = 17.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                }

                val me = state.profile?.id.orEmpty()
                group.members.forEachIndexed { idx, member ->
                    val isMe = member.id == me
                    val canChangeRole = group.can.changeRoles &&
                        member.role != "owner" &&
                        member.id != group.ownerId &&
                        !isMe
                    val canRemove = group.can.removeMembers &&
                        member.role != "owner" &&
                        member.id != group.ownerId &&
                        !isMe &&
                        !(group.myRole == "admin" && member.role == "admin")
                    val canManage = canChangeRole || canRemove

                    MssGroupMemberRow(
                        member = member,
                        isMe = isMe,
                        ru = ru,
                        showManageButton = canManage,
                        onClick = {
                            if (canManage) {
                                manageMember = member
                            } else if (isMe) {
                                state.openProfile()
                            } else {
                                state.openPerson(member.id)
                            }
                        },
                        onManage = if (canManage) {
                            { manageMember = member }
                        } else {
                            null
                        },
                    )
                    if (idx < group.members.lastIndex) {
                        MssDivider(startIndent = 72.dp, endIndent = 16.dp)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // Permission Selector `MssBottomSheet`
    MssBottomSheet(
        visible = activePermissionField != null,
        onDismiss = { activePermissionField = null },
        title = when (activePermissionField) {
            GroupPermissionField.EditInfo -> if (ru) "Название, описание и фото" else "Name, description & photo"
            GroupPermissionField.AddMembers -> if (ru) "Добавление участников" else "Adding members"
            GroupPermissionField.RemoveMembers -> if (ru) "Исключение участников" else "Removing members"
            GroupPermissionField.ChangeRoles -> if (ru) "Назначение ролей" else "Changing roles"
            null -> null
        },
    ) {
        val field = activePermissionField ?: return@MssBottomSheet
        val options = when (field) {
            GroupPermissionField.EditInfo, GroupPermissionField.AddMembers -> listOf("all", "admins", "owner")
            GroupPermissionField.RemoveMembers, GroupPermissionField.ChangeRoles -> listOf("admins", "owner")
        }
        val currentVal = when (field) {
            GroupPermissionField.EditInfo -> draftEditInfo
            GroupPermissionField.AddMembers -> draftAddMembers
            GroupPermissionField.RemoveMembers -> draftRemoveMembers
            GroupPermissionField.ChangeRoles -> draftChangeRoles
        }
        options.forEach { level ->
            MssBottomSheetItem(
                text = accessLevelLabel(level, ru),
                selected = currentVal == level,
                onClick = {
                    when (field) {
                        GroupPermissionField.EditInfo -> draftEditInfo = level
                        GroupPermissionField.AddMembers -> draftAddMembers = level
                        GroupPermissionField.RemoveMembers -> draftRemoveMembers = level
                        GroupPermissionField.ChangeRoles -> draftChangeRoles = level
                    }
                    activePermissionField = null
                },
            )
        }
    }

    // Member Management `MssBottomSheet`
    val activeMember = manageMember
    val meId = state.profile?.id.orEmpty()
    val memberCanChangeRole = activeMember != null &&
        group != null &&
        group.can.changeRoles &&
        activeMember.role != "owner" &&
        activeMember.id != group.ownerId &&
        activeMember.id != meId
    val memberCanRemove = activeMember != null &&
        group != null &&
        group.can.removeMembers &&
        activeMember.role != "owner" &&
        activeMember.id != group.ownerId &&
        activeMember.id != meId &&
        !(group.myRole == "admin" && activeMember.role == "admin")

    MssGroupMemberManageSheet(
        member = activeMember,
        canChangeRole = memberCanChangeRole,
        canRemove = memberCanRemove,
        busy = state.groupActionBusy,
        ru = ru,
        onDismiss = { manageMember = null },
        onOpenProfile = { m -> state.openPerson(m.id) },
        onToggleAdmin = { m ->
            state.updateGroupMemberRole(groupId, m.id, if (m.role == "admin") "member" else "admin")
        },
        onRequestRemove = { m -> removeTarget = m },
    )

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = {
                WireText(
                    text = if (ru) "Исключить участника?" else "Remove member?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "${target.name} потеряет доступ к группе и её сообщениям."
                    } else {
                        "${target.name} will lose access to this group and its messages."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Исключить" else "Remove",
                    color = SiriusColors.Danger,
                    onClick = {
                        removeTarget = null
                        state.removeGroupMember(groupId, target.id)
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = SiriusColors.Muted,
                    onClick = { removeTarget = null },
                )
            },
            containerColor = SiriusColors.Surface,
            shape = MssShapes.InfoDialog,
        )
    }
}

// =============================================================================
// 5. GroupChatScreen (`chat_view.xml` + `chat_messages_view.xml`)
// =============================================================================

@Composable
fun GroupChatScreen(state: AppState, groupId: String) {
    val ru = state.lang != "en"
    val chat = state.chats.firstOrNull { it.id == groupId }
    val details = state.groupInfo[groupId]
    val messages = state.threads[groupId].orEmpty()
    val loading = state.threadLoading[groupId] == true
    val sending = state.threadSending[groupId] == true
    val myId = state.profile?.id.orEmpty()
    val title = details?.title ?: chat?.title ?: if (ru) "Группа" else "Group"
    val avatarUrl = details?.avatarUrl?.ifBlank { chat?.avatarUrl.orEmpty() } ?: chat?.avatarUrl.orEmpty()

    var draft by rememberSaveable(groupId) { mutableStateOf("") }
    var reportTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var reportGroupOpen by remember(groupId) { mutableStateOf(false) }
    var reportSent by remember(groupId) { mutableStateOf(false) }
    var attachSheetOpen by remember(groupId) { mutableStateOf(false) }
    var menuSheetOpen by remember(groupId) { mutableStateOf(false) }
    var clearConfirm by remember(groupId) { mutableStateOf(false) }
    var leaveConfirm by remember(groupId) { mutableStateOf(false) }
    var actionMessage by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var showReadReceipts by remember(groupId) { mutableStateOf(false) }
    var replyDetailsMessage by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var replyTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var forwardTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var deleteTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var pendingAttachments by remember(groupId) { mutableStateOf<List<PendingAttachment>>(emptyList()) }
    var zoomPhotoBytes by remember(groupId) { mutableStateOf<ByteArray?>(null) }
    var zoomAvatarUrl by remember(groupId) { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val forwardDraft = state.pendingForwards[groupId]
    LaunchedEffect(forwardDraft != null) {
        if (forwardDraft != null) pendingAttachments = emptyList()
    }

    // Snapshot initial unread count on chat open so the MSS "Новые сообщения" divider anchors cleanly
    val initialUnread = remember(groupId) { chat?.unread ?: 0 }
    var firstUnreadMessageId by remember(groupId) { mutableStateOf<Long?>(null) }
    LaunchedEffect(messages.size, initialUnread, groupId) {
        if (firstUnreadMessageId == null && initialUnread > 0 && messages.isNotEmpty()) {
            val incoming = messages.filter { it.kind != "system" && it.senderId != myId }
            firstUnreadMessageId = incoming.takeLast(initialUnread).firstOrNull()?.id
        }
    }

    fun addPending(attachment: PendingAttachment?) {
        if (attachment == null) return
        if (pendingAttachments.size >= 10) {
            state.showAttachmentLimit()
            return
        }
        pendingAttachments = pendingAttachments + attachment
    }

    val galleryPicker = rememberPhotoPicker { photo ->
        if (photo != null) {
            addPending(PendingAttachment(photo.bytes, if (ru) "Изображение" else "Image", "image/jpeg"))
        } else {
            state.showPhotoPickFailed()
        }
    }
    val cameraPicker = rememberCameraPicker { photo ->
        if (photo != null) {
            addPending(PendingAttachment(photo.bytes, if (ru) "Изображение" else "Image", "image/jpeg"))
        }
    }
    val filePicker = rememberFilePicker { file ->
        if (file != null) {
            addPending(PendingAttachment(file.bytes, file.name, file.mimeType))
        }
    }

    // Pure KMP chronological date grouping (ZERO java.util.SortedMap)
    val groupedMessages = remember(messages) {
        messages.groupBy { it.moscowDate }.entries.sortedBy { it.key }
    }
    val todayMoscow = currentMoscowDate()
    val yesterdayMoscow = remember(todayMoscow) { isoPreviousDay(todayMoscow) }
    val totalLazyItems = groupedMessages.size + messages.size + (if (firstUnreadMessageId != null) 1 else 0)

    val listScrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val showScrollDownFab by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val total = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible < total - 2
        }
    }

    val activity = state.chatActivities[groupId]
    val typingLabel = activity?.typingUsers.orEmpty().takeIf { it.isNotEmpty() }?.let { users ->
        when {
            users.size == 1 -> if (ru) "${users[0].name} печатает…" else "${users[0].name} is typing…"
            users.size <= 3 -> {
                val names = users.joinToString(", ") { it.name }
                if (ru) "$names печатают…" else "$names are typing…"
            }
            else -> if (ru) "Несколько участников печатают…" else "Several people are typing…"
        }
    }

    LaunchedEffect(groupId) {
        state.loadGroup(groupId)
        state.loadThread(groupId)
        state.refreshChatActivity(groupId)
    }
    DisposableEffect(groupId) {
        onDispose { state.stopTyping(groupId) }
    }
    LaunchedEffect(messages.size, groupId) {
        if (messages.isNotEmpty() && totalLazyItems > 0) {
            delay(80)
            listState.animateScrollToItem((totalLazyItems - 1).coerceAtLeast(0))
        }
    }

    PlatformBackHandler(enabled = zoomPhotoBytes != null || zoomAvatarUrl != null) {
        zoomPhotoBytes = null
        zoomAvatarUrl = null
    }

    fun senderLabel(message: ChatMessage): String = message.senderName.ifBlank {
        state.people.firstOrNull { it.id == message.senderId }?.name.orEmpty()
    }.ifBlank { if (ru) "Участник" else "Member" }

    val myRole = details?.myRole.orEmpty()
    val isReadOnly = state.isChatReadOnly(groupId)

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background)
                .imePadding(),
        ) {
            // Authentic MSS Group Chat Top Bar + `MssScrollElevationShadow`
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(2f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Surface)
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
                    MssGroupAvatar(
                        title = title,
                        avatarUrl = avatarUrl,
                        seed = groupId,
                        size = 38.dp,
                        onClick = { state.openGroupInfo(groupId) },
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MssShapes.Badge)
                            .clickable { state.openGroupInfo(groupId) }
                            .padding(vertical = 4.dp),
                    ) {
                        WireText(
                            text = title,
                            size = 16.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        WireText(
                            text = typingLabel ?: groupMembersLabel(details?.memberCount ?: chat?.memberCount ?: 0, ru),
                            size = 12.sp,
                            lineHeight = 16.sp,
                            color = if (typingLabel != null) SiriusColors.Accent else SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    MssTopBarActionButton(
                        icon = WireIcons.MoreOptions,
                        contentDescription = if (ru) "Меню группы" else "Group menu",
                        onClick = { menuSheetOpen = true },
                    )
                }
                if (!listScrolled) {
                    MssDivider()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints.copy(minHeight = 0))
                            layout(placeable.width, 0) {
                                placeable.place(0, 0)
                            }
                        },
                ) {
                    MssScrollElevationShadow(scrolled = listScrolled)
                }
            }

            // `Widget.Eventicious.ContentCard` + `chat_messages_view.xml`
            MssGroupContentCard(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    when {
                        messages.isEmpty() && loading -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                LoadingBlock(if (ru) "Загружаем сообщения…" else "Loading messages…")
                            }
                        }
                        messages.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                MssEmptyState(
                                    message = if (ru) "Сообщений пока нет" else "No messages yet",
                                    icon = WireIcons.ChatBubbles,
                                    iconSize = 48.dp,
                                    iconTint = SiriusColors.Muted,
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                groupedMessages.forEachIndexed { groupIndex, (date, dateMessages) ->
                                    item(key = "date-$date") {
                                        MssChatDividerPill(
                                            text = formatGroupDateDivider(date, todayMoscow, yesterdayMoscow, ru),
                                            modifier = Modifier.padding(
                                                top = if (groupIndex == 0) 0.dp else 8.dp,
                                                bottom = 8.dp,
                                            ),
                                        )
                                    }
                                    items(dateMessages, key = { "msg-${it.id}" }) { message ->
                                        Column {
                                            if (firstUnreadMessageId != null && message.id == firstUnreadMessageId) {
                                                MssChatDividerPill(
                                                    text = if (ru) "Новые сообщения" else "New messages",
                                                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                                                )
                                            }
                                            if (message.kind == "system") {
                                                MssGroupSystemNotice(text = message.text)
                                            } else {
                                                val own = message.senderId == myId
                                                val senderRole = details?.roleOf(message.senderId).orEmpty()
                                                val canDeleteThisMessage = canDeleteGroupMessage(
                                                    myRole = myRole,
                                                    isOwn = own,
                                                    senderRole = senderRole,
                                                    isSystem = message.kind == "system",
                                                    isReadOnly = isReadOnly,
                                                )
                                                MssGroupMessageBubble(
                                                    state = state,
                                                    groupId = groupId,
                                                    message = message,
                                                    own = own,
                                                    ru = ru,
                                                    senderRole = senderRole,
                                                    canModerateDelete = canDeleteThisMessage,
                                                    onOpenSender = if (!own) {
                                                        {
                                                            if (state.people.any { it.id == message.senderId }) {
                                                                state.openPerson(message.senderId)
                                                            }
                                                        }
                                                    } else {
                                                        null
                                                    },
                                                    onOpenPhoto = { bytes -> zoomPhotoBytes = bytes },
                                                    onOpenReplyDetails = { replyDetailsMessage = message },
                                                    onReply = { replyTarget = message },
                                                    onDelete = { deleteTarget = message },
                                                    onOpenActions = {
                                                        showReadReceipts = false
                                                        actionMessage = message
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Exact `@id/noConnectionView` offline pill (`chat_messages_view.xml`)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.isOffline,
                        enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
                        exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 16.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(SiriusColors.Muted)
                                .mssMenuViewPress()
                                .clickable { state.refreshAll() }
                                .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = WireIcons.NoConnection,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            WireText(
                                text = if (ru) "Нет интернет соединения" else "No internet connection",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = Color.White,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // Exact `@id/scrollDownView` mini FAB (`chat_messages_view.xml`: scale 0.8->1.0 + fade 300ms)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showScrollDownFab,
                        enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) +
                            scaleIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard), initialScale = 0.8f),
                        exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) +
                            scaleOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard), targetScale = 0.8f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .shadow(4.dp, CircleShape)
                                .clip(CircleShape)
                                .background(SiriusColors.Surface)
                                .border(1.dp, SiriusColors.OutlineVariant, CircleShape)
                                .mssMenuViewPress()
                                .clickable {
                                    scope.launch {
                                        val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                        listState.animateScrollToItem(lastIdx)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.ArrowDown,
                                contentDescription = if (ru) "Вниз" else "Scroll down",
                                tint = SiriusColors.Ink,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                val attachmentBusy = state.chatAttachmentSending[groupId] == true
                if (isReadOnly) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SiriusColors.Surface)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = if (ru) "Вы больше не участник этой группы" else "You are no longer a member of this group",
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    MssGroupMessagesInputBar(
                        draft = draft,
                        onDraftChange = {
                            draft = it
                            state.notifyTyping(groupId, it.isNotBlank())
                        },
                        replySender = replyTarget?.let { t ->
                            if (t.senderId == myId) (if (ru) "Вы" else "You") else senderLabel(t)
                        },
                        replyText = replyTarget?.let { t ->
                            t.text.ifBlank {
                                t.attachments.firstOrNull()?.name
                                    ?: t.attachmentName.ifBlank { if (ru) "Вложение" else "Attachment" }
                            }
                        },
                        onCancelReply = { replyTarget = null },
                        pendingAttachments = pendingAttachments,
                        onRemoveAttachment = { index ->
                            pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != index }
                        },
                        pendingForward = forwardDraft,
                        onRemoveForward = { state.clearPendingForward(groupId) },
                        sending = sending || attachmentBusy,
                        ru = ru,
                        onAttach = { attachSheetOpen = true },
                        onSend = {
                            state.stopTyping(groupId)
                            if (forwardDraft != null) {
                                state.sendForwardAndText(groupId, forwardDraft, draft) {
                                    draft = ""
                                    replyTarget = null
                                }
                            } else if (pendingAttachments.isNotEmpty()) {
                                state.sendChatAttachments(groupId, pendingAttachments, draft, replyTarget?.id) {
                                    draft = ""
                                    pendingAttachments = emptyList()
                                    replyTarget = null
                                }
                            } else if (draft.isNotBlank()) {
                                state.sendMessage(groupId, draft, replyTarget?.id) {
                                    draft = ""
                                    replyTarget = null
                                }
                            }
                        },
                    )
                }
            }
        }

        // Fullscreen pinch-zoom image viewers (`image_viewer.xml` + `zoom_view.xml`)
        MssZoomableImageOverlay(
            imageUrl = zoomAvatarUrl,
            onDismiss = { zoomAvatarUrl = null },
        )
        MssZoomableAttachmentOverlay(
            bytes = zoomPhotoBytes,
            onDismiss = { zoomPhotoBytes = null },
            ru = ru,
        )
    }

    // Group Chat Overflow Menu (`MssBottomSheet`)
    MssBottomSheet(
        visible = menuSheetOpen,
        onDismiss = { menuSheetOpen = false },
        title = title,
    ) {
        MssBottomSheetItem(
            text = if (ru) "О группе" else "Group info",
            icon = WireIcons.Info,
            onClick = {
                menuSheetOpen = false
                state.openGroupInfo(groupId)
            },
        )
        if (avatarUrl.isNotBlank()) {
            MssBottomSheetItem(
                text = if (ru) "Фото группы" else "Group photo",
                icon = WireIcons.Gallery,
                onClick = {
                    menuSheetOpen = false
                    zoomAvatarUrl = avatarUrl
                },
            )
        }
        if (details?.can?.addMembers == true) {
            MssBottomSheetItem(
                text = if (ru) "Добавить участников" else "Add members",
                icon = WireIcons.People,
                onClick = {
                    menuSheetOpen = false
                    state.openGroupAddMembers(groupId)
                },
            )
        }
        MssBottomSheetItem(
            text = if (ru) "Очистить чат" else "Clear chat",
            icon = WireIcons.Trash,
            onClick = {
                menuSheetOpen = false
                clearConfirm = true
            },
        )
        if (details?.canReport != false) {
            MssBottomSheetItem(
                text = if (ru) "Пожаловаться" else "Report",
                icon = WireIcons.Flag,
                onClick = {
                    menuSheetOpen = false
                    reportSent = false
                    state.clearReportError()
                    reportGroupOpen = true
                },
            )
        }
        MssDivider(modifier = Modifier.padding(vertical = 4.dp))
        MssBottomSheetItem(
            text = if (ru) "Покинуть группу" else "Leave group",
            icon = WireIcons.Exit,
            destructive = true,
            onClick = {
                menuSheetOpen = false
                leaveConfirm = true
            },
        )
    }

    // Attachment Picker (`MssBottomSheet`)
    MssBottomSheet(
        visible = attachSheetOpen,
        onDismiss = { attachSheetOpen = false },
        title = if (ru) "Прикрепить" else "Attach",
    ) {
        MssBottomSheetItem(
            text = if (ru) "Сделать фото" else "Take photo",
            icon = WireIcons.Camera,
            onClick = {
                attachSheetOpen = false
                if (pendingAttachments.size >= 10) state.showAttachmentLimit() else cameraPicker()
            },
        )
        MssBottomSheetItem(
            text = if (ru) "Выбрать фото" else "Choose photo",
            icon = WireIcons.Gallery,
            onClick = {
                attachSheetOpen = false
                if (pendingAttachments.size >= 10) state.showAttachmentLimit() else galleryPicker()
            },
        )
        MssBottomSheetItem(
            text = if (ru) "Файл" else "File",
            icon = WireIcons.PickFile,
            subtitle = if (ru) "До 10 МБ" else "Up to 10 MB",
            onClick = {
                attachSheetOpen = false
                if (pendingAttachments.size >= 10) state.showAttachmentLimit() else filePicker()
            },
        )
    }

    // Message Actions & Read Receipts (`MssBottomSheet`)
    MssBottomSheet(
        visible = actionMessage != null,
        onDismiss = {
            actionMessage = null
            showReadReceipts = false
        },
        title = actionMessage?.let { m ->
            if (m.senderId == myId) (if (ru) "Ваше сообщение" else "Your message") else senderLabel(m)
        },
    ) {
        val msg = actionMessage ?: return@MssBottomSheet
        val isOwn = msg.senderId == myId

        if (showReadReceipts && isOwn) {
            MssBottomSheetItem(
                text = if (ru) "Назад к действиям" else "Back to actions",
                icon = WireIcons.Back,
                onClick = { showReadReceipts = false },
            )
            MssDivider(modifier = Modifier.padding(vertical = 4.dp))
            if (msg.readBy.isEmpty()) {
                MssEmptyState(
                    message = if (ru) "Пока никто не прочитал" else "No one has read this yet",
                    icon = null,
                )
            } else {
                msg.readBy.forEachIndexed { idx, reader ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clickable {
                                actionMessage = null
                                showReadReceipts = false
                                if (state.people.any { it.id == reader.id }) {
                                    state.openPerson(reader.id)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MssAvatar(
                            name = reader.name,
                            avatarUrl = reader.avatarUrl,
                            size = 36.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        WireText(
                            text = reader.name,
                            size = 15.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (idx < msg.readBy.lastIndex) {
                        MssDivider(startIndent = 64.dp, endIndent = 16.dp)
                    }
                }
            }
        } else {
            MssBottomSheetItem(
                text = if (ru) "Ответить" else "Reply",
                icon = WireIcons.Reply,
                onClick = {
                    actionMessage = null
                    replyTarget = msg
                },
            )
            MssBottomSheetItem(
                text = if (ru) "Переслать" else "Forward",
                icon = WireIcons.ArrowForward,
                onClick = {
                    actionMessage = null
                    forwardTarget = msg
                },
            )
            if (isOwn) {
                MssBottomSheetItem(
                    text = if (ru) "Прочитали (${msg.readBy.size})" else "Read by (${msg.readBy.size})",
                    icon = WireIcons.Eye,
                    onClick = { showReadReceipts = true },
                )
            }
            val msgSenderRole = details?.roleOf(msg.senderId).orEmpty()
            val canDeleteActionMsg = !msg.pending && msg.id > 0 && canDeleteGroupMessage(
                myRole = myRole,
                isOwn = isOwn,
                senderRole = msgSenderRole,
                isSystem = msg.kind == "system",
                isReadOnly = isReadOnly,
            )
            if (canDeleteActionMsg) {
                MssBottomSheetItem(
                    text = if (ru) "Удалить" else "Delete",
                    icon = WireIcons.Trash,
                    destructive = true,
                    onClick = {
                        actionMessage = null
                        deleteTarget = msg
                    },
                )
            }
            if (!isOwn) {
                MssBottomSheetItem(
                    text = if (ru) "Пожаловаться" else "Report",
                    icon = WireIcons.Flag,
                    destructive = true,
                    onClick = {
                        actionMessage = null
                        reportSent = false
                        state.clearReportError()
                        reportTarget = msg
                    },
                )
            }
        }
    }

    // Replied Message Details (`message_details_view.xml` in `MssBottomSheet`)
    MssBottomSheet(
        visible = replyDetailsMessage != null,
        onDismiss = { replyDetailsMessage = null },
    ) {
        val parentMsg = replyDetailsMessage ?: return@MssBottomSheet
        val original = parentMsg.replyToId?.let { rid -> messages.firstOrNull { it.id == rid } }
        val authorText = original?.let { senderLabel(it) }
            ?: parentMsg.replySender.ifBlank { if (ru) "Участник" else "Member" }
        val bodyText = original?.text?.ifBlank { parentMsg.replyPreview } ?: parentMsg.replyPreview
        val timeText = original?.timeLabel ?: parentMsg.timeLabel

        WireText(
            text = authorText,
            size = 16.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        MssDivider(modifier = Modifier.padding(top = 16.dp))
        Spacer(Modifier.height(12.dp))
        WireText(
            text = bodyText,
            size = 15.sp,
            lineHeight = 19.sp,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (original != null) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .mssMenuViewPress()
                        .clickable {
                            replyDetailsMessage = null
                            replyTarget = original
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Reply,
                        contentDescription = if (ru) "Ответить" else "Reply",
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            WireText(
                text = timeText,
                size = 13.sp,
                lineHeight = 14.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
        }
    }

    // Forward Target Sheet (`MssBottomSheet` using exact `MssGroupChatListItem` for groups)
    MssBottomSheet(
        visible = forwardTarget != null,
        onDismiss = { forwardTarget = null },
        title = if (ru) "Переслать" else "Forward",
    ) {
        val target = forwardTarget ?: return@MssBottomSheet
        val targets = state.chats.filter { it.id != groupId }
        if (targets.isEmpty()) {
            MssEmptyState(
                message = if (ru) "Нет других чатов" else "No other chats",
                icon = null,
            )
        } else {
            targets.forEachIndexed { idx, targetChat ->
                val performForward = {
                    forwardTarget = null
                    val fwdSenderName = if (target.senderId == myId) {
                        state.profile?.name.orEmpty().ifBlank { if (ru) "Участник" else "Member" }
                    } else {
                        senderLabel(target)
                    }
                    state.beginForward(groupId, fwdSenderName, target, targetChat.id)
                }
                if (targetChat.isGroup) {
                    MssGroupChatListItem(
                        chat = targetChat,
                        ru = ru,
                        todayIso = todayMoscow,
                        onClick = performForward,
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .mssMenuViewPress()
                            .clickable(onClick = performForward)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MssAvatar(
                            name = targetChat.title,
                            avatarUrl = targetChat.avatarUrl,
                            size = 56.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            WireText(
                                text = targetChat.title,
                                size = 15.sp,
                                lineHeight = 22.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (targetChat.lastMessage.isNotBlank()) {
                                WireText(
                                    text = targetChat.lastMessage,
                                    size = 13.sp,
                                    lineHeight = 17.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (idx < targets.lastIndex) {
                    MssDivider(startIndent = 80.dp, endIndent = 12.dp)
                }
            }
        }
    }

    if (clearConfirm) {
        AlertDialog(
            onDismissRequest = { clearConfirm = false },
            title = {
                WireText(
                    text = if (ru) "Очистить чат?" else "Clear chat?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "История чата будет скрыта только у вас."
                    } else {
                        "Chat history will be cleared only for you."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Очистить" else "Clear",
                    color = SiriusColors.Danger,
                    onClick = {
                        clearConfirm = false
                        state.clearChat(groupId) { }
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = SiriusColors.Muted,
                    onClick = { clearConfirm = false },
                )
            },
            containerColor = SiriusColors.Surface,
            shape = MssShapes.InfoDialog,
        )
    }

    if (leaveConfirm) {
        AlertDialog(
            onDismissRequest = { leaveConfirm = false },
            title = {
                WireText(
                    text = if (ru) "Покинуть группу?" else "Leave group?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "Вы перестанете получать сообщения из этой группы."
                    } else {
                        "You will no longer receive messages from this group."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Покинуть" else "Leave",
                    color = SiriusColors.Danger,
                    onClick = {
                        leaveConfirm = false
                        state.leaveGroup(groupId)
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = SiriusColors.Muted,
                    onClick = { leaveConfirm = false },
                )
            },
            containerColor = SiriusColors.Surface,
            shape = MssShapes.InfoDialog,
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = {
                WireText(
                    text = if (ru) "Удалить это сообщение?" else "Delete this message?",
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                )
            },
            text = {
                WireText(
                    text = if (ru) {
                        "Сообщение будет удалено у всех участников группы."
                    } else {
                        "This message will be deleted for all group members."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Удалить" else "Delete",
                    color = SiriusColors.Danger,
                    onClick = {
                        deleteTarget = null
                        state.deleteMessage(groupId, target.id)
                    },
                )
            },
            dismissButton = {
                DialogActionButton(
                    text = if (ru) "Отмена" else "Cancel",
                    color = SiriusColors.Muted,
                    onClick = { deleteTarget = null },
                )
            },
            containerColor = SiriusColors.Surface,
            shape = MssShapes.InfoDialog,
        )
    }

    reportTarget?.let { message ->
        ReportSheet(
            subjectName = title,
            subjectSubtitle = message.text.ifBlank { if (ru) "Сообщение" else "Message" }.take(90),
            avatarUrl = avatarUrl,
            busy = state.reportBusy,
            error = state.reportError,
            sent = reportSent,
            onDismiss = {
                reportTarget = null
                state.clearReportError()
            },
            onSend = { reason, comment ->
                state.submitReport("message", message.id.toString(), reason, comment) { reportSent = true }
            },
            ru = ru,
        )
    }

    if (reportGroupOpen) {
        ReportSheet(
            subjectName = title,
            subjectSubtitle = details?.description.orEmpty().take(90),
            avatarUrl = avatarUrl,
            busy = state.reportBusy,
            error = state.reportError,
            sent = reportSent,
            onDismiss = {
                reportGroupOpen = false
                state.clearReportError()
            },
            onSend = { reason, comment ->
                state.submitReport("group", groupId, reason, comment) { reportSent = true }
            },
            ru = ru,
        )
    }
}
