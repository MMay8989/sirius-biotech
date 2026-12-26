package ru.siriusbiotech.app.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.ChatMessage
import ru.siriusbiotech.app.data.ChatReader
import ru.siriusbiotech.app.data.ChatSummary
import ru.siriusbiotech.app.data.ForwardDraft
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.PendingAttachment
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.PickedFile
import ru.siriusbiotech.app.rememberCameraPicker
import ru.siriusbiotech.app.rememberFileOpener
import ru.siriusbiotech.app.rememberFilePicker
import ru.siriusbiotech.app.rememberImageBitmap
import ru.siriusbiotech.app.rememberPhotoPicker
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.GroupAvatar
import ru.siriusbiotech.app.design.GuestPromptCard
import ru.siriusbiotech.app.design.LoadingBlock
import ru.siriusbiotech.app.design.MainTabBottomSpacer
import ru.siriusbiotech.app.design.OfflineBanner
import ru.siriusbiotech.app.design.PhotoPlaceholder
import ru.siriusbiotech.app.design.PresenceAvatar
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SearchField
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.ScaleInFromOrigin
import ru.siriusbiotech.app.design.appTween
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.rememberImeMirrorModifier
import ru.siriusbiotech.app.design.WireText

@Composable
fun ChatsScreen(state: AppState) {
    var query by rememberSaveable { mutableStateOf("") }
    val unreadTotal = remember(state.chats) { state.chats.sumOf { it.unread } }
    val visibleChats = remember(state.chats, query) {
        val q = query.trim()
        state.chats
            .sortedByDescending { it.updatedAt }
            .filter { chat ->
                q.isBlank() || chat.title.contains(q, ignoreCase = true) ||
                    chat.lastMessage.contains(q, ignoreCase = true) ||
                    chat.lastSenderName.contains(q, ignoreCase = true)
            }
    }
    LaunchedEffect(Unit) {
        if (!state.isGuest) {
            state.refreshChats()
            delay(150)
            state.refreshPresence(state.chats.filterNot { it.isGroup }.map { it.personId })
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
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val compact = maxWidth < 340.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp),
            ) {
                Spacer(Modifier.height(14.dp))
                val titleSize = if (compact) 25.sp else 28.sp
                WireText(
                    text = "Чаты",
                    size = titleSize,
                    lineHeight = (titleSize.value * 1.05f).sp,
                    weight = FontWeight.ExtraBold,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(12.dp))
                if (state.isGuest) {
                    GuestPromptCard(
                        state = state,
                        title = "Чаты доступны после входа",
                        text = "Войдите в аккаунт, чтобы общаться с участниками и создавать группы.",
                    )
                } else {
                SearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Поиск по чатам",
                )
                Spacer(Modifier.height(10.dp))
                WireText(
                    text = unreadChatsLabel(unreadTotal),
                    size = 12.5.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                )
                Spacer(Modifier.height(8.dp))
                when {
                    state.chats.isEmpty() -> EmptyState(
                        title = "Чатов пока нет",
                        text = "Начните диалог из профиля участника — он появится здесь.",
                    )
                    visibleChats.isEmpty() -> EmptyState(
                        title = "Ничего не найдено",
                        text = "Попробуйте изменить запрос.",
                    )
                    else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        visibleChats.forEach { chat ->
                            val online = if (chat.isGroup) null else (state.presence[chat.personId]?.online ?: chat.online)
                            val muted = !chat.isGroup && state.isPersonMuted(chat.personId)
                            ChatListCard(chat, compact, online, muted) {
                                if (chat.isGroup) state.openGroupChat(chat.id) else state.openChat(chat.id)
                            }
                        }
                    }
                }
                }
                MainTabBottomSpacer(extra = 68.dp)
            }
            if (!state.isGuest) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 17.dp, bottom = 90.dp)
                        .size(if (compact) 52.dp else 56.dp)
                        .clip(SiriusShape)
                        .background(SiriusColors.TealDark)
                        .clickable { state.openGroupEditor() },
                    contentAlignment = Alignment.Center,
                ) {
                    WireText("+", size = 29.sp, lineHeight = 30.sp, weight = FontWeight.Normal, color = Color.White, softWrap = false)
                }
            }
        }
        }
    }
}

private fun unreadChatsLabel(count: Int): String {
    if (count <= 0) return "Нет новых сообщений"
    val word = when {
        count % 10 == 1 && count % 100 != 11 -> "новое сообщение"
        count % 10 in 2..4 && count % 100 !in 12..14 -> "новых сообщения"
        else -> "новых сообщений"
    }
    return "$count $word"
}

@Composable
private fun ChatListCard(chat: ChatSummary, compact: Boolean, online: Boolean?, muted: Boolean, onClick: () -> Unit) {
    AppCard(
        onClick = onClick,
        padding = PaddingValues(if (compact) 15.dp else 17.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (chat.isGroup) {
                GroupAvatar(url = chat.avatarUrl, title = chat.title, size = if (compact) 42.dp else 46.dp)
            } else {
                PresenceAvatar(url = chat.avatarUrl, size = if (compact) 42.dp else 46.dp, online = online)
            }
            Spacer(Modifier.width(if (compact) 10.dp else 12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WireText(
                        text = chat.title,
                        size = if (compact) 14.5.sp else 15.5.sp,
                        lineHeight = if (compact) 18.sp else 19.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (muted) {
                        Spacer(Modifier.width(5.dp))
                        Icon(WireIcons.SpeakerOff, contentDescription = "Беззвучный режим", tint = SiriusColors.Muted, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    WireText(
                        text = chatListTime(chat.updatedAt),
                        size = 11.5.sp,
                        lineHeight = 14.sp,
                        color = SiriusColors.Muted,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.height(3.dp))
                WireText(
                    text = chat.lastMessagePreview.ifBlank { "Нет сообщений" },
                    size = if (compact) 12.sp else 12.5.sp,
                    lineHeight = if (compact) 16.sp else 17.sp,
                    color = if (chat.unread > 0) SiriusColors.Ink else SiriusColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (chat.unread > 0) {
                Spacer(Modifier.width(10.dp))
                UnreadCountBadge(chat.unread)
            }
        }
    }
}

@Composable
private fun UnreadCountBadge(count: Int) {
    Box(
        modifier = Modifier
            .heightIn(min = 22.dp)
            .widthIn(min = 22.dp)
            .clip(SiriusShape)
            .background(SiriusColors.SoftBg)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = if (count > 99) "99+" else count.toString(),
            size = 11.sp,
            lineHeight = 13.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Muted,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun chatListTime(iso: String): String {
    if (iso.isBlank()) return ""
    val date = iso.take(10)
    val time = iso.substringAfter('T', "").take(5)
    return if (date == currentMoscowDate()) time else formatDayMonth(date)
}

@Composable
fun ChatDetailScreen(state: AppState, chatId: String) {
    val chat = state.chats.firstOrNull { it.id == chatId }
    val messages = state.threads[chatId].orEmpty()
    val loading = state.threadLoading[chatId] == true
    val sending = state.threadSending[chatId] == true
    val myId = state.profile?.id.orEmpty()
    var draft by rememberSaveable(chatId) { mutableStateOf("") }
    var reportTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var reportSent by remember(chatId) { mutableStateOf(false) }
    var attachSheetOpen by remember(chatId) { mutableStateOf(false) }
    var clearConfirm by remember(chatId) { mutableStateOf(false) }
    var blockConfirm by remember(chatId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var pendingAttachments by remember(chatId) { mutableStateOf<List<PendingAttachment>>(emptyList()) }
    val forwardDraft = state.pendingForwards[chatId]
    LaunchedEffect(forwardDraft != null) {
        if (forwardDraft != null) pendingAttachments = emptyList()
    }
    var fullscreenPhoto by remember(chatId) { mutableStateOf<ByteArray?>(null) }
    var replyTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var forwardTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var deleteTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    fun addPending(attachment: PendingAttachment?) {
        if (attachment == null) return
        if (pendingAttachments.size >= 10) {
            state.showAttachmentLimit()
            return
        }
        pendingAttachments = pendingAttachments + attachment
    }
    val galleryPicker = rememberPhotoPicker { photo ->
        if (photo != null) addPending(PendingAttachment(photo.bytes, "Фото", "image/jpeg"))
        else state.showPhotoPickFailed()
    }
    val cameraPicker = rememberCameraPicker { photo ->
        if (photo != null) addPending(PendingAttachment(photo.bytes, "Фото", "image/jpeg"))
    }
    val filePicker = rememberFilePicker { file ->
        if (file != null) addPending(PendingAttachment(file.bytes, file.name, file.mimeType))
    }

    val meeting = remember(state.meetings, chat?.personId, state.profile, state.people) {
        val me = state.profile?.id.orEmpty()
        val peerId = chat?.personId.orEmpty()
        state.meetings
            .filter {
                it.status in listOf("pending", "accepted") &&
                    ((it.ownerId == me && it.personId == peerId) ||
                        (it.personId == me && it.ownerId == peerId))
            }
            .sortedBy { it.startsAt }
            .firstOrNull()
    }
    val groupedMessages = remember(messages) {
        messages.groupBy { it.createdAt.take(10) }.toSortedMap()
    }
    val todayMoscow = currentMoscowDate()
    val totalLazyItems = groupedMessages.size + messages.size

    LaunchedEffect(chatId) {
        state.loadThread(chatId)
        state.refreshChatActivity(chatId)
    }
    DisposableEffect(chatId) {
        onDispose { state.stopTyping(chatId) }
    }
    LaunchedEffect(messages.size, chatId) {
        if (messages.isNotEmpty() && totalLazyItems > 0) {
            delay(80)
            listState.animateScrollToItem((totalLazyItems - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground()
            .imePadding(),
    ) {
        val activity = state.chatActivities[chatId]
        val peerOnline = state.presence[chat?.personId]?.online ?: activity?.online ?: chat?.online ?: false
        val peerSubtitle = when {
            activity?.typing == true -> "печатает..."
            peerOnline -> "в сети"
            else -> "не в сети"
        }
        ChatHeader(
            title = chat?.title ?: "Диалог",
            avatarUrl = chat?.avatarUrl.orEmpty(),
            subtitle = peerSubtitle,
            online = peerOnline,
            muted = state.isPersonMuted(chat?.personId.orEmpty()),
            onBack = { state.handleBack() },
            onProfile = {
                val person = chat?.personId?.let { id -> state.people.firstOrNull { it.id == id } }
                if (person != null) state.openPerson(person.id)
            },
            onClearChat = { clearConfirm = true },
            onBlockUser = { blockConfirm = true },
        )
        if (state.isOffline) OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
        if (meeting != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 17.dp, end = 17.dp, top = 8.dp, bottom = 2.dp),
            ) {
                ChatMeetingPreview(
                    meeting = meeting,
                    otherName = state.people.firstOrNull { it.id == chat?.personId }?.name ?: "",
                    onClick = { state.openMeeting(meeting.id) },
                )
            }
        }
        if (messages.isEmpty() && loading) {
            LoadingBlock("Загружаем сообщения…", modifier = Modifier.weight(1f))
        } else if (messages.isEmpty()) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                EmptyState(
                    title = "Пока нет сообщений",
                    text = "Напишите первое сообщение — оно появится в этом диалоге.",
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                groupedMessages.forEach { (date, dateMessages) ->
                    item(key = "date-$date") {
                        WireText(
                            text = when (date) {
                                todayMoscow -> "Сегодня"
                                else -> formatDayMonthYear(date)
                            },
                            size = 11.5.sp,
                            lineHeight = 15.sp,
                            color = SiriusColors.Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        )
                    }
                    items(dateMessages, key = { "msg-${it.id}" }) { message ->
                        val own = message.senderId == myId
                        ChatMessageBubble(
                            state = state,
                            chatId = chatId,
                            message = message,
                            own = own,
                            onOpenPhoto = { bytes -> fullscreenPhoto = bytes },
                            onReply = { replyTarget = message },
                            onForward = { forwardTarget = message },
                            onDelete = { deleteTarget = message },
                            onReport = {
                                reportSent = false
                                state.clearReportError()
                                reportTarget = message
                            },
                        )
                    }
                }
            }
        }
        replyTarget?.let { target ->
            ChatReplyBar(
                senderName = if (target.senderId == myId) "Вы" else chat?.title ?: "Участник",
                text = target.text.ifBlank { target.attachments.firstOrNull()?.name ?: target.attachmentName.ifBlank { "Вложение" } },
                onCancel = { replyTarget = null },
            )
        }
        val attachmentBusy = state.chatAttachmentSending[chatId] == true
        ChatComposer(
            draft = draft,
            onDraftChange = {
                draft = it
                state.notifyTyping(chatId, it.isNotBlank())
            },
            pendingAttachments = pendingAttachments,
            onRemoveAttachment = { index -> pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != index } },
            pendingForward = forwardDraft,
            onRemoveForward = { state.clearPendingForward(chatId) },
            sending = sending || attachmentBusy,
            onAttach = { attachSheetOpen = true },
            onSend = {
                state.stopTyping(chatId)
                if (forwardDraft != null) {
                    state.sendForwardAndText(chatId, forwardDraft, draft) {
                        draft = ""
                        replyTarget = null
                    }
                } else if (pendingAttachments.isNotEmpty()) {
                    state.sendChatAttachments(chatId, pendingAttachments, draft, replyTarget?.id) {
                        draft = ""
                        pendingAttachments = emptyList()
                        replyTarget = null
                    }
                } else if (draft.isNotBlank()) {
                    state.sendMessage(chatId, draft, replyTarget?.id) {
                        draft = ""
                        replyTarget = null
                    }
                }
            },
        )
    }

    if (attachSheetOpen) {
        WireBottomSheet(onDismiss = { attachSheetOpen = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    "Прикрепить",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                ru.siriusbiotech.app.design.CloseButton(onClick = { attachSheetOpen = false })
            }
            Spacer(Modifier.height(12.dp))
            listOf(
                Triple("Сделать фото", WireIcons.Camera) {
                    attachSheetOpen = false
                    if (pendingAttachments.size >= 10) state.showAttachmentLimit() else cameraPicker()
                },
                Triple("Фото/видео", WireIcons.Gallery) {
                    attachSheetOpen = false
                    if (pendingAttachments.size >= 10) state.showAttachmentLimit() else galleryPicker()
                },
                Triple("Файл", WireIcons.FileText) {
                    attachSheetOpen = false
                    if (pendingAttachments.size >= 10) state.showAttachmentLimit() else filePicker()
                },
            ).forEach { (label, icon, action) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .clickable { action() }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(SiriusShape)
                            .background(SiriusColors.SoftBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = SiriusColors.TealDark,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    WireText(label, size = 15.sp, lineHeight = 19.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                }
            }
            Spacer(Modifier.height(10.dp))
            WireText(
                text = "Максимальный размер вложения — 10 МБ",
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
        }
    }

    if (clearConfirm) {
        AlertDialog(
            onDismissRequest = { clearConfirm = false },
            title = { WireText("Очистить чат?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("Вся история сообщений будет удалена.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Очистить", SiriusColors.Danger, onClick = {
                    clearConfirm = false
                    state.clearChat(chatId) { }
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { clearConfirm = false }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }

    if (blockConfirm) {
        val chatPerson = chat?.let { c ->
            state.people.firstOrNull { it.id == c.personId } ?: Person(
                id = c.personId, name = c.title, role = "attendee", company = "", position = "", bio = "", avatarUrl = c.avatarUrl,
            )
        }
        if (chatPerson != null) {
            ru.siriusbiotech.app.screens.BlockUserDialog(
                person = chatPerson,
                onConfirm = {
                    blockConfirm = false
                    state.blockPerson(chatPerson) { state.handleBack() }
                },
                onDismiss = { blockConfirm = false },
            )
        }
    }

    fullscreenPhoto?.let { bytes ->
        PhotoFullscreenDialog(bytes = bytes, onDismiss = { fullscreenPhoto = null })
    }

    forwardTarget?.let { target ->
        WireBottomSheet(onDismiss = { forwardTarget = null }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText("Переслать", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                ru.siriusbiotech.app.design.CloseButton(onClick = { forwardTarget = null })
            }
            Spacer(Modifier.height(12.dp))
            val targets = state.chats.filter { it.id != chatId }
            if (targets.isEmpty()) {
                WireText("Нет других чатов для пересылки", size = 13.5.sp, lineHeight = 18.sp, color = SiriusColors.Muted, modifier = Modifier.padding(vertical = 10.dp))
            } else {
                targets.forEach { targetChat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .clickable {
                                forwardTarget = null
                                val senderName = if (target.senderId == myId) {
                                    state.profile?.name.orEmpty().ifBlank { "участник" }
                                } else {
                                    chat?.title ?: "участник"
                                }
                                state.beginForward(chatId, senderName, target, targetChat.id)
                            }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (targetChat.isGroup) GroupAvatar(url = targetChat.avatarUrl, title = targetChat.title, size = 42.dp)
                        else RemotePhoto(url = targetChat.avatarUrl, size = 42.dp)
                        Spacer(Modifier.width(10.dp))
                        WireText(targetChat.title, size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.SemiBold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                        WireText("→", size = 14.sp, lineHeight = 17.sp, color = SiriusColors.Muted)
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { WireText("Удалить сообщение?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("Сообщение будет удалено у вас и у собеседника.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Удалить", SiriusColors.Danger, onClick = {
                    deleteTarget = null
                    state.deleteMessage(chatId, target.id)
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { deleteTarget = null }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }

    reportTarget?.let { message ->
        ReportSheet(
            subjectName = chat?.title ?: "Сообщение",
            subjectSubtitle = message.text.take(90),
            avatarUrl = chat?.avatarUrl.orEmpty(),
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
        )
    }
}

@Composable
private fun ChatHeader(
    title: String,
    avatarUrl: String,
    subtitle: String,
    online: Boolean,
    muted: Boolean,
    onBack: () -> Unit,
    onProfile: () -> Unit,
    onClearChat: () -> Unit,
    onBlockUser: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(SiriusColors.Background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 17.dp, end = 17.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatCircleButton("←", "Назад", onBack)
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier.clickable(onClick = onProfile),
            ) {
                PresenceAvatar(url = avatarUrl, size = 42.dp, online = online)
            }
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f).clickable(onClick = onProfile),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WireText(
                        text = title,
                        size = 15.sp,
                        lineHeight = 18.5.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (muted) {
                        Spacer(Modifier.width(5.dp))
                        Icon(WireIcons.SpeakerOff, contentDescription = "Беззвучный режим", tint = SiriusColors.Muted, modifier = Modifier.size(15.dp))
                    }
                }
                WireText(
                    text = subtitle,
                    size = 11.5.sp,
                    lineHeight = 14.sp,
                    color = if (subtitle == "в сети" || subtitle == "печатает...") SiriusColors.TealDark else SiriusColors.Muted,
                )
            }
            Spacer(Modifier.width(6.dp))
            ChatMenuButton(onClearChat = onClearChat, onBlockUser = onBlockUser)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
    }
}

@Composable
internal fun ChatCircleButton(symbol: String, contentDescription: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(SiriusShape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, SiriusShape)
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WireText(symbol, size = 20.sp, lineHeight = 22.sp, color = SiriusColors.Ink, softWrap = false)
    }
}

@Composable
private fun ChatMeetingPreview(meeting: Meeting, otherName: String, onClick: () -> Unit) {
    val accepted = meeting.status == "accepted"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SiriusShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = WireIcons.Calendar,
            contentDescription = null,
            tint = if (accepted) SiriusColors.OkInk else SiriusColors.Warn,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            WireText(
                text = meeting.title,
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            WireText(
                text = "${meeting.dayLabel}, ${meeting.startClock}, ${meeting.location}",
                size = 11.5.sp,
                lineHeight = 15.sp,
                color = SiriusColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        WireText(
            text = if (accepted) "Принята" else "Ожидает",
            size = 11.5.sp,
            lineHeight = 15.sp,
            weight = FontWeight.SemiBold,
            color = if (accepted) SiriusColors.OkInk else SiriusColors.Warn,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun ImageBitmap.cornerLuminance(): Float {
    val pixels = toPixelMap()
    val width = pixels.width
    val height = pixels.height
    if (width <= 0 || height <= 0) return 1f
    val startX = (width * 58) / 100
    val startY = 0
    val endX = width
    val endY = (height * 42) / 100
    var sum = 0f
    var count = 0
    val stepX = ((endX - startX) / 24).coerceAtLeast(1)
    val stepY = ((endY - startY) / 24).coerceAtLeast(1)
    var y = startY
    while (y < endY) {
        var x = startX
        while (x < endX) {
            val c = pixels[x, y]
            sum += 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
            count += 1
            x += stepX
        }
        y += stepY
    }
    return if (count == 0) 1f else sum / count
}

@Composable
internal fun ChatMessageBubble(
    state: AppState,
    chatId: String,
    message: ChatMessage,
    own: Boolean,
    isGroup: Boolean = false,
    onOpenSender: (() -> Unit)? = null,
    onOpenPhoto: (ByteArray) -> Unit,
    onReply: () -> Unit,
    onForward: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
) {
    var menuOpen by remember(message.id) { mutableStateOf(false) }
    var receiptsOpen by remember(message.id) { mutableStateOf(false) }
    var swipeDragging by remember(message.id) { mutableStateOf(false) }
    var swipeDragX by remember(message.id) { mutableStateOf(0f) }
    val swipeOffset by animateFloatAsState(
        targetValue = if (swipeDragging) swipeDragX else 0f,
        animationSpec = appTween(durationMillis = 140),
        label = "messageSwipe",
    )
    val swipeDensity = LocalDensity.current
    val swipeMaxPx = with(swipeDensity) { 76.dp.toPx() }
    val swipeTriggerPx = with(swipeDensity) { 48.dp.toPx() }
    val compactPopup = LocalConfiguration.current.screenWidthDp < 360
    val menuWidth = 164.dp
    val receiptsWidth = if (compactPopup) 124.dp else 172.dp
    val menuItemHeight = 42.dp
    val menuItemCount = if (isGroup && own) 4 else 3
    val menuHeight = menuItemHeight * menuItemCount + 10.dp
    val bubbleDensity = androidx.compose.ui.platform.LocalDensity.current
    val menuProvider = remember(bubbleDensity) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val inset = with(bubbleDensity) { 16.dp.roundToPx() }
                val margin = with(bubbleDensity) { 10.dp.roundToPx() }
                val gap = with(bubbleDensity) { 6.dp.roundToPx() }
                val cardW = (popupContentSize.width - inset * 2).coerceAtLeast(0)
                val cardH = (popupContentSize.height - inset * 2).coerceAtLeast(0)
                val minX = margin + inset
                val maxX = (windowSize.width - cardW - margin - inset).coerceAtLeast(minX)
                val rawX = if (own) anchorBounds.right - cardW else anchorBounds.left
                val x = rawX.coerceIn(minX, maxX)
                val maxY = (windowSize.height - cardH - margin - inset).coerceAtLeast(margin + inset)
                val below = anchorBounds.bottom + gap
                val cardY = if (below <= maxY) below else (anchorBounds.top - gap - cardH).coerceAtLeast(margin + inset)
                return androidx.compose.ui.unit.IntOffset(x - inset, cardY - inset)
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = if (own) Arrangement.End else Arrangement.Start,
    ) {
        if (isGroup && !own) {
            Box(
                modifier = Modifier
                    .padding(top = 17.dp)
                    .clip(SiriusShape)
                    .clickable(enabled = onOpenSender != null) { onOpenSender?.invoke() },
            ) {
                ru.siriusbiotech.app.design.RemotePhoto(url = message.senderAvatarUrl, size = 28.dp)
            }
            Spacer(Modifier.width(6.dp))
        }
        Column(
            modifier = Modifier.weight(1f, fill = false),
            horizontalAlignment = if (own) Alignment.End else Alignment.Start,
        ) {
            if (isGroup && !own) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
                ) {
                    WireText(
                        text = message.senderName.ifBlank { "Участник" },
                        size = 11.5.sp,
                        lineHeight = 14.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.TealDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.isPersonMuted(message.senderId)) {
                        Spacer(Modifier.width(4.dp))
                        Icon(WireIcons.SpeakerOff, contentDescription = "Беззвучный режим", tint = SiriusColors.Muted, modifier = Modifier.size(12.dp))
                    }
                }
            }
            val shape = SiriusShape
            Box(contentAlignment = Alignment.CenterEnd) {
                if (swipeOffset < -2f) {
                    Box(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.TealTint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Reply,
                            contentDescription = "Ответить",
                            tint = SiriusColors.TealDark,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .graphicsLayer { translationX = swipeOffset }
                        .pointerInput(message.id) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    swipeDragging = true
                                    swipeDragX = 0f
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    if (dragAmount < 0f || swipeDragX < 0f) {
                                        change.consume()
                                        swipeDragX = (swipeDragX + dragAmount).coerceIn(-swipeMaxPx, 0f)
                                    }
                                },
                                onDragEnd = {
                                    val triggered = swipeDragX <= -swipeTriggerPx
                                    swipeDragging = false
                                    swipeDragX = 0f
                                    if (triggered && !message.pending) onReply()
                                },
                                onDragCancel = {
                                    swipeDragging = false
                                    swipeDragX = 0f
                                },
                            )
                        }
                        .clip(shape)
                        .clickable(enabled = !message.pending && message.id > 0) { menuOpen = true }
                        .background(if (own) SiriusColors.Dark else SiriusColors.Surface)
                        .then(if (own) Modifier else Modifier.border(1.5.dp, SiriusColors.Line, shape))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                Column {
                if (message.replyPreview.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .background(if (own) Color.White.copy(alpha = 0.12f) else SiriusColors.SoftBg)
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                    ) {
                        if (message.replySender.isNotBlank()) {
                            WireText(
                                text = message.replySender,
                                size = 11.5.sp,
                                lineHeight = 14.sp,
                                weight = FontWeight.Bold,
                                color = if (own) Color.White.copy(alpha = 0.92f) else SiriusColors.TealDark,
                            )
                        }
                        WireText(
                            text = message.replyPreview,
                            size = 12.sp,
                            lineHeight = 15.sp,
                            color = if (own) Color.White.copy(alpha = 0.72f) else SiriusColors.Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = if (message.replySender.isNotBlank()) 2.dp else 0.dp),
                        )
                    }
                    Spacer(Modifier.height(7.dp))
                }
                if (message.forwardedFrom.isNotBlank()) {
                    WireText(
                        text = "Переслано от ${message.forwardedFrom}",
                        size = 11.5.sp,
                        lineHeight = 14.sp,
                        weight = FontWeight.SemiBold,
                        color = if (own) Color.White.copy(alpha = 0.72f) else SiriusColors.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                }
                val attachmentItems = message.attachments.ifEmpty {
                    if (message.attachmentId.isNotBlank()) listOf(
                        ru.siriusbiotech.app.data.ChatAttachment(
                            id = message.attachmentId,
                            name = message.attachmentName.ifBlank { "Фото" },
                            mime = message.attachmentMime.ifBlank { "image/jpeg" },
                            size = message.attachmentSize,
                        )
                    ) else emptyList()
                }
                if (attachmentItems.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        attachmentItems.forEach { attachment ->
                            val isImage = attachment.mime.startsWith("image/") || attachment.name == "Фото"
                            val bytes = state.attachmentBytes[attachment.id]
                            LaunchedEffect(chatId, attachment.id) {
                                state.loadAttachment(chatId, attachment.id, isImage)
                            }
                            if (isImage) {
                                val bitmap = rememberImageBitmap(bytes)
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap,
                                        contentDescription = attachment.name.ifBlank { "Фото" },
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .widthIn(max = 220.dp)
                                            .heightIn(max = 260.dp)
                                            .clip(SiriusShape)
                                            .clickable { onOpenPhoto(bytes ?: ByteArray(0)) },
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .width(200.dp)
                                            .height(130.dp)
                                            .clip(SiriusShape)
                                            .background(if (own) Color.White.copy(alpha = 0.14f) else SiriusColors.SoftBg),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        WireText("Загрузка фото…", size = 12.sp, lineHeight = 15.sp, color = if (own) Color.White.copy(alpha = 0.75f) else SiriusColors.Muted)
                                    }
                                }
                            } else {
                                val opener = rememberFileOpener()
                                Row(
                                    modifier = Modifier
                                        .widthIn(max = 240.dp)
                                        .clip(SiriusShape)
                                        .background(if (own) Color.White.copy(alpha = 0.14f) else SiriusColors.SoftBg)
                                        .clickable {
                                            if (bytes != null) {
                                                val opened = opener(PickedFile(bytes, attachment.name.ifBlank { "file" }, attachment.mime.ifBlank { "application/octet-stream" }))
                                                if (!opened) state.showShareUnavailable()
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        WireText(
                                            text = attachment.name.ifBlank { "Файл" },
                                            size = 13.sp,
                                            lineHeight = 16.sp,
                                            weight = FontWeight.SemiBold,
                                            color = if (own) Color.White else SiriusColors.Ink,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        WireText(
                                            text = formatFileSize(attachment.size),
                                            size = 11.5.sp,
                                            lineHeight = 14.sp,
                                            color = if (own) Color.White.copy(alpha = 0.7f) else SiriusColors.Muted,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    WireText("↓", size = 17.sp, lineHeight = 18.sp, color = if (own) Color.White else SiriusColors.Ink, softWrap = false)
                                }
                            }
                        }
                    }
                    if (message.text.isNotBlank()) Spacer(Modifier.height(6.dp))
                }
                if (message.text.isNotBlank()) {
                    WireText(
                        text = message.text,
                        size = 14.5.sp,
                        lineHeight = 20.sp,
                        color = if (own) Color.White else SiriusColors.Ink,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    WireText(
                        text = message.timeLabel,
                        size = 11.sp,
                        lineHeight = 14.sp,
                        color = if (own) Color.White.copy(alpha = 0.66f) else SiriusColors.Muted,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (own) {
                        when {
                            message.pending -> Icon(
                                imageVector = WireIcons.ClockSmall,
                                contentDescription = "Отправляется",
                                tint = Color.White.copy(alpha = 0.66f),
                                modifier = Modifier.size(11.5.dp),
                            )
                            message.read -> DoubleCheckIcon(
                                background = SiriusColors.Dark,
                                modifier = Modifier.size(width = 17.dp, height = 14.dp),
                            )
                            else -> Icon(
                                imageVector = WireIcons.CheckSingle,
                                contentDescription = "Отправлено",
                                tint = SiriusColors.TickGreen,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
            }
            if (menuOpen) {
                androidx.compose.ui.window.Popup(
                    popupPositionProvider = menuProvider,
                    onDismissRequest = { menuOpen = false; receiptsOpen = false },
                    properties = androidx.compose.ui.window.PopupProperties(focusable = true),
                ) {
                    Box(Modifier.padding(16.dp)) {
                        ScaleInFromOrigin(
                            origin = if (own) TransformOrigin(1f, 0f) else TransformOrigin(0f, 0f),
                        ) {
                        Row(verticalAlignment = Alignment.Top) {
                            if (isGroup && own) {
                                if (receiptsOpen) {
                                    ReadReceiptsPopupCard(
                                        readers = message.readBy,
                                        modifier = Modifier.width(receiptsWidth).height(menuHeight),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .width(receiptsWidth)
                                            .height(menuHeight)
                                            .clickable { menuOpen = false; receiptsOpen = false },
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                            val shape = SiriusShape
                            Column(
                                modifier = Modifier
                                    .width(menuWidth)
                                    .height(menuHeight)
                                    .shadow(14.dp, shape)
                                    .clip(shape)
                                    .background(SiriusColors.Surface)
                                    .border(1.5.dp, SiriusColors.Line, shape)
                                    .padding(5.dp),
                            ) {
                                MessageMenuItem("Ответить") { menuOpen = false; receiptsOpen = false; onReply() }
                                MessageMenuItem("Переслать") { menuOpen = false; receiptsOpen = false; onForward() }
                                if (isGroup && own) {
                                    val label = "Прочитали (${message.readBy.size})"
                                    MessageMenuItem(label, active = receiptsOpen) { receiptsOpen = !receiptsOpen }
                                }
                                if (own) {
                                    MessageMenuItem("Удалить", danger = true) { menuOpen = false; receiptsOpen = false; onDelete() }
                                } else {
                                    MessageMenuItem("Пожаловаться", danger = true) { menuOpen = false; receiptsOpen = false; onReport() }
                                }
                            }
                        }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun MessageMenuItem(label: String, danger: Boolean = false, active: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(SiriusShape)
            .background(if (active) SiriusColors.TealTint else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        WireText(
            text = label,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = if (danger) SiriusColors.Danger else if (active) SiriusColors.TealDark else SiriusColors.Ink,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ReadReceiptsPopupCard(readers: List<ChatReader>, modifier: Modifier = Modifier) {
    val shape = SiriusShape
    Column(
        modifier = modifier
            .shadow(14.dp, shape)
            .clip(shape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, shape)
            .padding(horizontal = 9.dp, vertical = 9.dp),
    ) {
        WireText(
            text = "Кто прочитал",
            size = 11.5.sp,
            lineHeight = 14.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Muted,
        )
        Spacer(Modifier.height(6.dp))
        if (readers.isEmpty()) {
            WireText(
                text = "Пока никто не прочитал",
                size = 12.sp,
                lineHeight = 15.sp,
                color = SiriusColors.Muted,
            )
        } else {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                readers.forEach { reader ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RemotePhoto(url = reader.avatarUrl, size = 24.dp)
                        Spacer(Modifier.width(6.dp))
                        WireText(
                            text = reader.name,
                            size = 12.sp,
                            lineHeight = 15.sp,
                            weight = FontWeight.SemiBold,
                            color = SiriusColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChatReplyBar(senderName: String, text: String, onCancel: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Background)
            .padding(horizontal = 17.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SiriusShape)
                .background(SiriusColors.Surface)
                .border(1.5.dp, SiriusColors.Line, SiriusShape)
                .padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                WireText(senderName, size = 11.5.sp, lineHeight = 14.sp, weight = FontWeight.Bold, color = SiriusColors.TealDark)
                WireText(
                    text = text,
                    size = 12.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(
                modifier = Modifier.size(34.dp).clip(SiriusShape).clickable(onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                WireText("×", size = 20.sp, lineHeight = 21.sp, color = SiriusColors.Muted, softWrap = false)
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
internal fun PhotoFullscreenDialog(bytes: ByteArray, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val bitmap = rememberImageBitmap(bytes)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Фото",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(vertical = 24.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 10.dp, end = 17.dp)
                    .size(42.dp)
                    .clip(SiriusShape)
                    .background(Color.White.copy(alpha = 0.18f))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                WireText("×", size = 26.sp, lineHeight = 28.sp, color = Color.White, softWrap = false)
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes <= 0L -> "Файл"
    bytes < 1024 -> "$bytes Б"
    bytes < 1024 * 1024 -> "${(bytes / 1024)} КБ"
    else -> {
        val tenths = (bytes * 10L) / (1024L * 1024L)
        "${tenths / 10}.${tenths % 10} МБ"
    }
}

@Composable
private fun ChatMenuButton(onClearChat: () -> Unit, onBlockUser: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val provider = remember(density) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val inset = with(density) { 14.dp.roundToPx() }
                val margin = with(density) { 13.dp.roundToPx() }
                val gap = with(density) { 6.dp.roundToPx() }
                val cardW = (popupContentSize.width - inset * 2).coerceAtLeast(0)
                val cardH = (popupContentSize.height - inset * 2).coerceAtLeast(0)
                val maxX = (windowSize.width - cardW - margin - inset).coerceAtLeast(margin + inset)
                val x = (anchorBounds.right - cardW).coerceIn(margin + inset, maxX)
                val maxY = (windowSize.height - cardH - margin - inset).coerceAtLeast(margin + inset)
                val y = (anchorBounds.bottom + gap).coerceAtMost(maxY)
                return androidx.compose.ui.unit.IntOffset(x - inset, y - inset)
            }
        }
    }
    Box {
        ChatCircleButton("⋯", "Меню чата") { open = true }
        if (open) {
            androidx.compose.ui.window.Popup(
                popupPositionProvider = provider,
                onDismissRequest = { open = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true),
            ) {
                val shape = SiriusShape
                Box(Modifier.padding(14.dp)) {
                    ScaleInFromOrigin(origin = TransformOrigin(1f, 0f)) {
                    Column(
                        modifier = Modifier
                            .width(190.dp)
                            .shadow(12.dp, shape)
                            .clip(shape)
                            .background(SiriusColors.Surface)
                            .border(1.5.dp, SiriusColors.Line, shape)
                            .padding(5.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(SiriusShape).clickable {
                                open = false
                                onClearChat()
                            }.padding(horizontal = 12.dp, vertical = 11.dp),
                        ) {
                            WireText("Очистить чат", size = 13.sp, lineHeight = 16.sp, weight = FontWeight.Medium, color = SiriusColors.Ink)
                        }
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(SiriusShape).clickable {
                                open = false
                                onBlockUser()
                            }.padding(horizontal = 12.dp, vertical = 11.dp),
                        ) {
                            WireText("Заблокировать", size = 13.sp, lineHeight = 16.sp, weight = FontWeight.Medium, color = SiriusColors.Danger)
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun DoubleCheckIcon(background: Color, modifier: Modifier = Modifier) {
    val description = "Прочитано"
    Canvas(
        modifier = modifier.semantics {
            contentDescription = description
        },
    ) {
        // Each tick uses exactly the same geometry, scale and stroke as the single 14 dp check.
        val s = size.height / 24f
        val ox = (size.width - 24f * s) / 2f
        val shift = 4.dp.toPx()
        fun tickPath(shiftX: Float): androidx.compose.ui.graphics.Path {
            return androidx.compose.ui.graphics.Path().apply {
                moveTo(ox + 4.6f * s + shiftX, 12.6f * s)
                lineTo(ox + 9.9f * s + shiftX, 17.9f * s)
                lineTo(ox + 19.6f * s + shiftX, 6.8f * s)
            }
        }
        val back = tickPath(0f)
        val front = tickPath(shift)
        val strokeWidth = 2.5f * s
        drawPath(
            path = back,
            color = SiriusColors.TickGreen,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Background-colored halo cuts the back tick at the overlap.
        drawPath(
            path = front,
            color = background,
            style = Stroke(width = strokeWidth + 2.0f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = front,
            color = SiriusColors.TickGreen,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
internal fun ChatComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    pendingAttachments: List<PendingAttachment>,
    onRemoveAttachment: (Int) -> Unit,
    pendingForward: ForwardDraft?,
    onRemoveForward: () -> Unit,
    sending: Boolean,
    onAttach: () -> Unit,
    onSend: () -> Unit,
) {
    val canSend = (draft.isNotBlank() || pendingAttachments.isNotEmpty() || pendingForward != null) && !sending
    var composerFocused by remember { mutableStateOf(false) }
    val imeMirrorModifier = rememberImeMirrorModifier(
        value = draft,
        isPassword = false,
        focused = composerFocused,
        label = "Сообщение",
        placeholder = "Написать сообщение…",
        onDark = false,
        singleLine = false,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Background)
            .navigationBarsPadding()
            .padding(horizontal = 17.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
        if (pendingForward != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .background(SiriusColors.Surface)
                    .border(1.5.dp, SiriusColors.Line, SiriusShape)
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    WireText(
                        text = "Пересылаемое сообщение",
                        size = 12.sp,
                        lineHeight = 15.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.TealDark,
                    )
                    WireText(
                        text = "от ${pendingForward.senderName}",
                        size = 11.5.sp,
                        lineHeight = 14.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    WireText(
                        text = pendingForward.message.text.ifBlank {
                            val count = pendingForward.message.attachments.size
                            if (count > 0) "Вложений: $count" else "Сообщение"
                        },
                        size = 12.5.sp,
                        lineHeight = 17.sp,
                        color = SiriusColors.Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(SiriusShape)
                        .clickable(enabled = !sending, onClick = onRemoveForward),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText("×", size = 20.sp, lineHeight = 21.sp, color = SiriusColors.Muted, softWrap = false)
                }
            }
        }
        if (pendingAttachments.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pendingAttachments.forEachIndexed { index, attachment ->
                    val isImage = attachment.mime.startsWith("image/")
                    val shape = SiriusShape
                    if (isImage) {
                        val bitmap = rememberImageBitmap(attachment.bytes)
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clip(shape)
                                .background(SiriusColors.SoftBg)
                                .border(1.5.dp, SiriusColors.LineStrong, shape),
                        ) {
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = attachment.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Canvas(Modifier.matchParentSize()) {
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent),
                                        center = Offset(size.width, 0f),
                                        radius = size.width * 0.62f,
                                    ),
                                    size = size,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(26.dp)
                                    .clickable(enabled = !sending) { onRemoveAttachment(index) },
                                contentAlignment = Alignment.Center,
                            ) {
                                WireText(
                                    text = "×",
                                    size = 21.sp,
                                    lineHeight = 22.sp,
                                    weight = FontWeight.Bold,
                                    color = Color.White,
                                    softWrap = false,
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(shape)
                                .background(SiriusColors.SoftBg)
                                .border(1.5.dp, SiriusColors.Line, shape),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = WireIcons.FileText,
                                    contentDescription = null,
                                    tint = SiriusColors.TealDark,
                                    modifier = Modifier.size(23.dp),
                                )
                                WireText(
                                    text = attachment.name,
                                    size = 9.5.sp,
                                    lineHeight = 11.sp,
                                    weight = FontWeight.SemiBold,
                                    color = SiriusColors.Ink,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(24.dp)
                                    .clickable(enabled = !sending) { onRemoveAttachment(index) },
                                contentAlignment = Alignment.Center,
                            ) {
                                WireText(
                                    text = "×",
                                    size = 19.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Bold,
                                    color = Color.Black,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.Surface)
                    .border(1.5.dp, SiriusColors.Line, SiriusShape)
                    .padding(start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(SiriusShape)
                        .clickable(enabled = pendingForward == null && !sending, onClickLabel = "Прикрепить файл", onClick = onAttach),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        "+",
                        size = 22.sp,
                        lineHeight = 24.sp,
                        color = if (pendingForward == null) SiriusColors.Accent else SiriusColors.Soft,
                        softWrap = false,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { composerFocused = it.isFocused }
                        .then(imeMirrorModifier),
                    enabled = !sending,
                    maxLines = 4,
                    textStyle = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        color = SiriusColors.Ink,
                    ),
                    cursorBrush = SolidColor(SiriusColors.Teal),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (draft.isEmpty()) {
                                WireText(
                                    text = "Сообщение…",
                                    size = 14.sp,
                                    lineHeight = 19.sp,
                                    color = SiriusColors.Placeholder,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            inner()
                        }
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(SiriusShape)
                    .background(if (canSend) SiriusColors.Dark else SiriusColors.SoftBg)
                    .clickable(enabled = canSend, onClick = onSend),
                contentAlignment = Alignment.Center,
            ) {
                if (sending) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    WireText(
                        text = "→",
                        size = 20.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Medium,
                        color = if (canSend) Color.White else SiriusColors.Muted,
                        softWrap = false,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}
