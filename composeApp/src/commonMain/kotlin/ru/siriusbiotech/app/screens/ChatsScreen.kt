package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.PickedFile
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.ChatAttachment
import ru.siriusbiotech.app.data.ChatMessage
import ru.siriusbiotech.app.data.ChatReader
import ru.siriusbiotech.app.data.ChatSummary
import ru.siriusbiotech.app.data.ForwardDraft
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.PendingAttachment
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.data.isoMoscowClock
import ru.siriusbiotech.app.data.isoMoscowDate
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssScrollElevationShadow
import ru.siriusbiotech.app.design.MssSearchField
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssUnauthorizedState
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.OfflineBanner
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SwipeRefreshBox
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

// ---------------------------------------------------------------------------
// Authentic MSS Chat Palette & Constants
// Directly mapped from decompiled MSS res/values/colors.xml, res/values/arrays.xml,
// res/layout/chats_view.xml, chats_item_view.xml, group_chats_item_view.xml,
// chat_view.xml, chat_messages_*.xml, messages_input_view.xml, image_viewer.xml.
// ---------------------------------------------------------------------------

private object MssChatSpec {
    // Exact 24-color palette from MSS res/values/arrays.xml (R.array.chat_colors)
    val GroupAvatarColors: List<Color> = listOf(
        Color(0xFFFF8787),
        Color(0xFFF783AC),
        Color(0xFFDA77F2),
        Color(0xFF9775FA),
        Color(0xFF748FFC),
        Color(0xFF4DADF7),
        Color(0xFF3BC9DB),
        Color(0xFF38D9A9),
        Color(0xFF69DB7C),
        Color(0xFFA9E34B),
        Color(0xFFFFD43B),
        Color(0xFFFFA94D),
        Color(0xFFC92A2A),
        Color(0xFFA61E4D),
        Color(0xFF862E9C),
        Color(0xFF5F3DC4),
        Color(0xFF364FC7),
        Color(0xFF1862AB),
        Color(0xFF0B7285),
        Color(0xFF087F5B),
        Color(0xFF2B8A3E),
        Color(0xFF5C940D),
        Color(0xFFE67700),
        Color(0xFFD9480F),
    )

    val AttachedImageShape = RoundedCornerShape(3.dp)
    val PickedMediaShape = RoundedCornerShape(8.dp)
    val DividerPillShape = RoundedCornerShape(16.dp)
    val StatusCardShape = RoundedCornerShape(16.dp)
    val InvitationButtonShape = RoundedCornerShape(12.dp)
    val EventIconShape = RoundedCornerShape(5.dp)

    val OnPrimary50: Color = Color(0x80FFFFFF)
    val OnPrimary30: Color = Color(0x4DFFFFFF)
    val ViewerCaptionBg: Color = Color(0x66000000)
    val ViewerToolbarGradientStart: Color = Color(0xCC000000)
    val ZoomPillSurface: Color = Color(0xD9FFFFFF)
    val ZoomPillInk: Color = Color(0xFF2A333D)

    fun groupColorFor(seed: String): Color {
        val hash = seed.fold(0) { acc, ch -> (acc * 31 + ch.code) }
        val index = ((hash % GroupAvatarColors.size) + GroupAvatarColors.size) % GroupAvatarColors.size
        return GroupAvatarColors[index]
    }
}

internal enum class MssChatInvitationStatus {
    Accepted,
    Waiting,
    Pending,
    Blocked,
    Declined,
}

private data class HiddenChatSnapshot(
    val lastMessageId: Long,
    val updatedAt: String,
)

private object HiddenChatsSessionStore {
    // P1-61: Account-scoped store that survives navigating away from ChatsScreen and auto-reopens on new messages.
    val hiddenByAccount: SnapshotStateMap<String, Map<String, HiddenChatSnapshot>> = mutableStateMapOf()

    fun hiddenMap(accountId: String): Map<String, HiddenChatSnapshot> =
        if (accountId.isBlank()) emptyMap() else hiddenByAccount[accountId].orEmpty()

    fun isHidden(accountId: String, chat: ChatSummary): Boolean {
        val snap = hiddenMap(accountId)[chat.id] ?: return false
        val hasNewerActivity = chat.lastMessageId > snap.lastMessageId ||
            (chat.updatedAt.isNotBlank() && snap.updatedAt.isNotBlank() && chat.updatedAt > snap.updatedAt)
        return !hasNewerActivity
    }

    fun hide(accountId: String, chat: ChatSummary) {
        if (accountId.isBlank()) return
        val current = hiddenByAccount[accountId].orEmpty()
        hiddenByAccount[accountId] = current + (chat.id to HiddenChatSnapshot(chat.lastMessageId, chat.updatedAt))
    }

    fun unhide(accountId: String, chatId: String) {
        if (accountId.isBlank() || chatId.isBlank()) return
        val current = hiddenByAccount[accountId] ?: return
        if (chatId in current) {
            hiddenByAccount[accountId] = current - chatId
        }
    }

    fun unhideAll(accountId: String) {
        if (accountId.isBlank()) return
        hiddenByAccount.remove(accountId)
    }

    fun pruneReopened(accountId: String, chats: List<ChatSummary>) {
        if (accountId.isBlank()) return
        val current = hiddenByAccount[accountId] ?: return
        if (current.isEmpty()) return
        val reopenedIds = chats.filter { chat ->
            val snap = current[chat.id] ?: return@filter false
            chat.lastMessageId > snap.lastMessageId ||
                (chat.updatedAt.isNotBlank() && snap.updatedAt.isNotBlank() && chat.updatedAt > snap.updatedAt)
        }.map { it.id }
        if (reopenedIds.isNotEmpty()) {
            hiddenByAccount[accountId] = current - reopenedIds.toSet()
        }
    }
}

private data class PendingSendAfterUnblock(
    val forwardDraft: ForwardDraft?,
    val attachments: List<PendingAttachment>,
    val text: String,
    val replyToId: Long?,
)

// ---------------------------------------------------------------------------
// 1. Authentic MSS Chats List Screen (`chats_view.xml`)
// ---------------------------------------------------------------------------

@Composable
fun ChatsScreen(state: AppState) {
    val ru = state.lang != "en"
    val accountId = if (state.isGuest) "" else state.profile?.id.orEmpty()
    var newChatSheetOpen by remember { mutableStateOf(false) }
    var initialLoading by remember { mutableStateOf(!state.isGuest && state.chats.isEmpty()) }
    var hiddenSnackbarChat by remember { mutableStateOf<ChatSummary?>(null) }
    val listState = rememberLazyListState()
    val listScrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 4 }
    }

    val hiddenMap = HiddenChatsSessionStore.hiddenMap(accountId)
    LaunchedEffect(accountId, state.chats) {
        HiddenChatsSessionStore.pruneReopened(accountId, state.chats)
    }
    val visibleChats = remember(state.chats, accountId, hiddenMap) {
        state.chats
            .filterNot { HiddenChatsSessionStore.isHidden(accountId, it) }
            .sortedByDescending { it.updatedAt }
    }
    val hiddenCount = (state.chats.size - visibleChats.size).coerceAtLeast(0)

    LaunchedEffect(Unit) {
        if (!state.isGuest) {
            state.refreshChats()
            delay(220)
            initialLoading = false
            state.refreshPresence(state.chats.filterNot { it.isGroup }.map { it.personId })
        } else {
            initialLoading = false
        }
    }

    LaunchedEffect(state.chats.size) {
        if (state.chats.isNotEmpty()) {
            initialLoading = false
        }
    }

    LaunchedEffect(hiddenSnackbarChat?.id) {
        val target = hiddenSnackbarChat ?: return@LaunchedEffect
        delay(4200)
        if (hiddenSnackbarChat?.id == target.id) {
            hiddenSnackbarChat = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            MssTopBar(
                title = if (ru) "Чаты" else "Chats",
                onBack = { state.handleBack() },
                scrolled = listScrolled,
                backgroundColor = SiriusColors.Background,
                actions = {
                    AnimatedVisibility(
                        visible = !initialLoading,
                        enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
                        exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
                    ) {
                        MssTopBarActionButton(
                            icon = WireIcons.Plus,
                            contentDescription = if (ru) "Найти собеседника" else "Invite someone",
                            onClick = {
                                if (state.isGuest) state.openGuestLogin() else newChatSheetOpen = true
                            },
                        )
                    }
                },
            )
            if (state.isOffline) {
                OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
            }
            SwipeRefreshBox(
                refreshing = state.refreshing,
                onRefresh = { state.refreshAll() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                // Exact Widget.Eventicious.ContentCard (10dp horizontal margin, 6dp top corners, 1dp elevation)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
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
                ) {
                    val contentState = when {
                        state.isGuest -> 0
                        initialLoading && visibleChats.isEmpty() -> 1
                        visibleChats.isEmpty() -> 2
                        else -> 3
                    }
                    AnimatedContent(
                        targetState = contentState,
                        transitionSpec = {
                            fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) togetherWith
                                fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard))
                        },
                        label = "ChatsContentState",
                    ) { mode ->
                        when (mode) {
                            0 -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    MssUnauthorizedState(
                                        message = if (ru) "Авторизуйтесь, чтобы общаться в чате." else "Sign in to chat.",
                                        loginText = if (ru) "Войти" else "Sign in",
                                        onLogin = { state.openGuestLogin() },
                                    )
                                }
                            }
                            1 -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(
                                        color = SiriusColors.Accent,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(36.dp),
                                    )
                                }
                            }
                            2 -> {
                                // Exact chats_view.xml @id/emptyView with vertical_bias=0.405 + ONE crisp MSS sentence
                                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                    val topBiasSpace = (maxHeight * 0.28f).coerceAtLeast(36.dp)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Spacer(Modifier.height(topBiasSpace))
                                        Icon(
                                            imageVector = WireIcons.ChatBubbles,
                                            contentDescription = null,
                                            tint = SiriusColors.Muted,
                                            modifier = Modifier.size(48.dp),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        WireText(
                                            text = if (ru) "У вас пока нет сообщений" else "You don't have any chats yet",
                                            size = 14.sp,
                                            lineHeight = 20.sp,
                                            weight = FontWeight.Normal,
                                            color = SiriusColors.Muted,
                                            letterSpacing = 0.sp,
                                            textAlign = TextAlign.Center,
                                        )
                                        Spacer(Modifier.height(14.dp))
                                        Box(
                                            modifier = Modifier
                                                .padding(horizontal = 16.dp)
                                                .defaultMinSize(minHeight = 52.dp)
                                                .clip(MssShapes.Control)
                                                .background(SiriusColors.Accent)
                                                .mssMenuViewPress()
                                                .clickable { newChatSheetOpen = true }
                                                .padding(horizontal = 24.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            WireText(
                                                text = if (ru) "Найти собеседника" else "Invite someone",
                                                size = 14.sp,
                                                lineHeight = 20.sp,
                                                weight = FontWeight.Medium,
                                                color = Color.White,
                                                letterSpacing = 0.sp,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                        if (hiddenCount > 0) {
                                            Spacer(Modifier.height(10.dp))
                                            WireText(
                                                text = if (ru) "Показать скрытые ($hiddenCount)" else "Show hidden ($hiddenCount)",
                                                size = 14.sp,
                                                lineHeight = 20.sp,
                                                weight = FontWeight.Medium,
                                                color = SiriusColors.Accent,
                                                letterSpacing = 0.sp,
                                                modifier = Modifier
                                                    .clip(MssShapes.Badge)
                                                    .mssMenuViewPress()
                                                    .clickable {
                                                        HiddenChatsSessionStore.unhideAll(accountId)
                                                        hiddenSnackbarChat = null
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            else -> {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .navigationBarsPadding(),
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                                ) {
                                    itemsIndexed(visibleChats, key = { _, item -> item.id }) { index, chat ->
                                        val muted = !chat.isGroup && state.isPersonMuted(chat.personId)
                                        if (chat.isGroup) {
                                            MssGroupChatListItem(
                                                chat = chat,
                                                muted = muted,
                                                ru = ru,
                                                onClick = { state.openGroupChat(chat.id) },
                                            )
                                        } else {
                                            val online = state.presence[chat.personId]?.online ?: chat.online
                                            MssSwipeToHideChatItem(
                                                chatId = chat.id,
                                                hideLabel = if (ru) "Скрыть" else "Hide",
                                                onHide = {
                                                    HiddenChatsSessionStore.hide(accountId, chat)
                                                    hiddenSnackbarChat = chat
                                                },
                                            ) {
                                                MssDirectChatListItem(
                                                    chat = chat,
                                                    online = online,
                                                    muted = muted,
                                                    ru = ru,
                                                    onClick = { state.openChat(chat.id) },
                                                )
                                            }
                                        }
                                        if (index < visibleChats.lastIndex) {
                                            MssDivider(startIndent = 78.dp, endIndent = 12.dp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Authentic MSS Swipe-to-Hide Undo Snackbar (`chat_hidden_snackbar` + `chat_hidden_undo`)
        AnimatedVisibility(
            visible = hiddenSnackbarChat != null,
            enter = slideInVertically(
                animationSpec = tween(250, easing = MssMotion.FastOutSlowIn),
                initialOffsetY = { it },
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                animationSpec = tween(200, easing = MssMotion.FastOutSlowIn),
                targetOffsetY = { it },
            ) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            val hidden = hiddenSnackbarChat
            if (hidden != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(6.dp, MssShapes.Control)
                        .clip(MssShapes.Control)
                        .background(if (SiriusColors.isDark) Color(0xFF2D324A) else Color(0xFF2A333D))
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        text = if (ru) "Чат с участником ${hidden.title} скрыт" else "Chat with ${hidden.title} hidden",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(MssShapes.Badge)
                            .mssMenuViewPress()
                            .clickable {
                                HiddenChatsSessionStore.unhide(accountId, hidden.id)
                                hiddenSnackbarChat = null
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = if (ru) "Отменить" else "Undo",
                            size = 14.sp,
                            lineHeight = 18.sp,
                            weight = FontWeight.Medium,
                            color = Color(0xFF8AB4FF),
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }

    if (newChatSheetOpen) {
        NewConversationSheet(
            state = state,
            onDismiss = { newChatSheetOpen = false },
            onCreateGroup = {
                newChatSheetOpen = false
                state.openGroupEditor()
            },
            onSelectPerson = { person ->
                newChatSheetOpen = false
                state.startChatWithPerson(person)
            },
        )
    }
}

/**
 * Exact `com.eventicious.chats.ui.chats.e` (`ItemTouchHelper` swipe-to-hide):
 * - Enabled LEFT | RIGHT on direct chats.
 * - Background solid `?attr/colorPrimary` (`#356AFF`).
 * - White `16sp Medium` `"Скрыть"` / `"Hide"` inset `32dp` from the swiped edge, vertically centered.
 */
@Composable
private fun MssSwipeToHideChatItem(
    chatId: String,
    hideLabel: String,
    onHide: () -> Unit,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 108.dp.toPx() }
    val offsetX = remember(chatId) { Animatable(0f) }
    var rowWidthPx by remember { mutableFloatStateOf(0f) }
    var dismissing by remember(chatId) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidthPx = it.width.toFloat() },
    ) {
        // Primary-blue swipe backdrop (`?attr/colorPrimary` `#356AFF` + `32dp` inset white `16sp Medium` label)
        if (abs(offsetX.value) > 1f) {
            val swipingRight = offsetX.value > 0f
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(SiriusColors.Accent)
                    .padding(horizontal = 32.dp),
                contentAlignment = if (swipingRight) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                WireText(
                    text = hideLabel,
                    size = 16.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offsetX.value }
                .background(SiriusColors.Surface)
                .pointerInput(chatId, dismissThresholdPx, rowWidthPx) {
                    detectHorizontalDragGestures(
                        onDragCancel = {
                            if (!dismissing) {
                                scope.launch {
                                    offsetX.animateTo(
                                        0f,
                                        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                                    )
                                }
                            }
                        },
                        onDragEnd = {
                            if (dismissing) return@detectHorizontalDragGestures
                            val current = offsetX.value
                            val trigger = maxOf(dismissThresholdPx, rowWidthPx * 0.34f)
                            if (abs(current) >= trigger && rowWidthPx > 0f) {
                                dismissing = true
                                val target = if (current > 0f) rowWidthPx else -rowWidthPx
                                scope.launch {
                                    offsetX.animateTo(
                                        targetValue = target,
                                        animationSpec = tween(200, easing = MssMotion.FastOutLinearIn),
                                    )
                                    onHide()
                                }
                            } else {
                                scope.launch {
                                    offsetX.animateTo(
                                        0f,
                                        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                                    )
                                }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!dismissing) {
                                change.consume()
                                scope.launch {
                                    val limit = if (rowWidthPx > 0f) rowWidthPx else 1000f
                                    offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-limit, limit))
                                }
                            }
                        },
                    )
                },
        ) {
            content()
        }
    }
}

/**
 * Exact `chats_item_view.xml` (`com.eventicious.chats.ui.chats.b0`):
 * - `56dp` circular avatar (`marginStart=10dp`, `marginVertical=10dp`), optional `16dp` green online badge
 * - Title `15sp/22sp Medium` `#2A333D` (`marginStart=12dp`) + `12dp` muted bell (`icon_bell_off_12`)
 * - Date `12sp/18sp` `#8F9DAD` (`marginEnd=12dp`, baseline-aligned to title)
 * - Message preview `13sp/17sp` `#8F9DAD`, `maxLines=2` (italic for attachment-only messages)
 * - Unread dot `8dp` circle (`#0F94F3` unmuted / `#B1BAC6` muted, `marginTop=16dp` below date, `marginEnd=12dp`)
 */
@Composable
private fun MssDirectChatListItem(
    chat: ChatSummary,
    online: Boolean,
    muted: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
) {
    val rawPreview = chat.lastMessage.trim()
    val attachmentOnly = isAttachmentPlaceholder(rawPreview)
    val previewText = when {
        rawPreview.isBlank() -> if (ru) "Нет сообщений" else "No messages"
        else -> rawPreview
    }
    val dateLabel = formatMssChatListDate(chat.updatedAt, ru = ru)
    val hasUnread = chat.unread > 0
    val unreadColor = if (muted) SiriusColors.Outline else SiriusColors.Azure

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        MssChatAvatar(
            name = chat.title,
            avatarUrl = chat.avatarUrl,
            size = 56.dp,
            showOnlineIndicator = online,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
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
                                .padding(top = 2.dp)
                                .size(12.dp),
                        )
                    }
                }
                if (dateLabel.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    WireText(
                        text = dateLabel,
                        size = 12.sp,
                        lineHeight = 18.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                androidx.compose.material3.Text(
                    text = previewText,
                    fontFamily = AppFontFamily,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Normal,
                    fontStyle = if (attachmentOnly) FontStyle.Italic else FontStyle.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = if (hasUnread) 8.dp else 0.dp),
                )
                if (hasUnread) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(unreadColor),
                    )
                }
            }
        }
    }
}

/**
 * Exact `group_chats_item_view.xml` (`com.eventicious.chats.ui.chats.d0`):
 * - `56dp` circle (`marginStart=12dp`, `marginTop=10dp`, `marginBottom=12dp`) colored via
 *   MSS `R.array.chat_colors` with `19sp Medium` uppercase white initial (`@id/titleChar`) when no photo
 * - Title `15sp/22sp Medium` + optional `12dp` muted bell + date `12sp/18sp`
 * - `@id/lastMessageAuthor`: `13sp/17sp` `#2A333D`, single line
 * - `@id/lastMessage`: `13sp/17sp` `#8F9DAD`, single line (italic if attachment-only)
 * - Unread dot `8dp` circle (`#0F94F3` unmuted / `#B1BAC6` muted)
 */
@Composable
private fun MssGroupChatListItem(
    chat: ChatSummary,
    muted: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
) {
    val dateLabel = formatMssChatListDate(chat.updatedAt, ru = ru)
    val hasUnread = chat.unread > 0
    val unreadColor = if (muted) SiriusColors.Outline else SiriusColors.Azure
    val rawMessage = chat.lastMessage.trim()
    val attachmentOnly = isAttachmentPlaceholder(rawMessage)
    val messageText = rawMessage.ifBlank { if (ru) "Нет сообщений" else "No messages" }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        MssGroupInitialAvatar(
            title = chat.title,
            seed = chat.id.ifBlank { chat.title },
            avatarUrl = chat.avatarUrl,
            size = 56.dp,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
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
                                .padding(top = 2.dp)
                                .size(12.dp),
                        )
                    }
                }
                if (dateLabel.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    WireText(
                        text = dateLabel,
                        size = 12.sp,
                        lineHeight = 18.sp,
                        weight = FontWeight.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = if (hasUnread) 8.dp else 0.dp),
                ) {
                    if (chat.lastSenderName.isNotBlank()) {
                        WireText(
                            text = chat.lastSenderName,
                            size = 13.sp,
                            lineHeight = 17.sp,
                            weight = FontWeight.Normal,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    androidx.compose.material3.Text(
                        text = messageText,
                        fontFamily = AppFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.Normal,
                        fontStyle = if (attachmentOnly) FontStyle.Italic else FontStyle.Normal,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasUnread) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(unreadColor),
                    )
                }
            }
        }
    }
}

@Composable
private fun MssChatAvatar(
    name: String,
    avatarUrl: String?,
    size: Dp,
    showOnlineIndicator: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(avatarUrl.orEmpty())
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "MssChatAvatarAlpha",
    )

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg)
                .then(
                    if (onClick != null) {
                        Modifier
                            .mssMenuViewPress()
                            .clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.User,
                contentDescription = name.takeIf { it.isNotBlank() },
                tint = SiriusColors.Muted.copy(alpha = 0.7f),
                modifier = Modifier.size(size * 0.46f),
            )
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = name.takeIf { it.isNotBlank() },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = imageAlpha },
                )
            }
        }
        // Exact `attendee_item_auth_indicator.xml`: 16dp slot -> 12dp white border -> 8dp #0FC42E dot
        if (showOnlineIndicator) {
            val badgeOuter = if (size >= 48.dp) 16.dp else 13.dp
            val ringSize = if (size >= 48.dp) 12.dp else 10.dp
            val innerDot = if (size >= 48.dp) 8.dp else 6.5.dp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(badgeOuter),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(ringSize)
                        .clip(CircleShape)
                        .background(SiriusColors.Surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(innerDot)
                            .clip(CircleShape)
                            .background(SiriusColors.Green),
                    )
                }
            }
        }
    }
}

@Composable
private fun MssGroupInitialAvatar(
    title: String,
    seed: String,
    avatarUrl: String?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(avatarUrl.orEmpty())
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "MssGroupAvatarAlpha",
    )
    val initial = remember(title) {
        title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "G"
    }
    val swatch = remember(seed) { MssChatSpec.groupColorFor(seed) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(swatch),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = initial,
            size = 19.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Medium,
            color = Color.White,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = imageAlpha },
            )
        }
    }
}

@Composable
private fun NewConversationSheet(
    state: AppState,
    onDismiss: () -> Unit,
    onCreateGroup: () -> Unit,
    onSelectPerson: (Person) -> Unit,
) {
    val ru = state.lang != "en"
    var query by remember { mutableStateOf("") }
    val me = state.profile?.id.orEmpty()
    val candidates = remember(state.people, query, me) {
        val q = query.trim()
        state.people.filter { person ->
            person.id != me &&
                person.role != "speaker_archive2026" &&
                (
                    q.isBlank() ||
                        person.name.contains(q, ignoreCase = true) ||
                        person.company.contains(q, ignoreCase = true) ||
                        person.position.contains(q, ignoreCase = true)
                    )
        }
    }

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = if (ru) "Найти собеседника" else "Invite someone",
        showCloseButton = true,
    ) {
        MssBottomSheetItem(
            text = if (ru) "Создать групповой чат" else "Create group chat",
            icon = WireIcons.People,
            iconTint = SiriusColors.Accent,
            trailing = {
                Icon(
                    imageVector = WireIcons.ChevronRight,
                    contentDescription = null,
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = onCreateGroup,
        )
        MssDivider()
        MssSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = if (ru) "Поиск участника" else "Search attendee",
            filledStyle = true,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        if (candidates.isEmpty()) {
            WireText(
                text = if (ru) "Участники не найдены" else "No attendees found",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            )
        } else {
            val limited = candidates.take(40)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                limited.forEachIndexed { index, person ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .mssMenuViewPress()
                            .clickable { onSelectPerson(person) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MssAvatar(
                            name = person.name,
                            avatarUrl = person.avatarUrl,
                            size = 44.dp,
                            borderColor = Color.Transparent,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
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
                                    modifier = Modifier.padding(top = 1.dp),
                                )
                            }
                        }
                    }
                    if (index < limited.lastIndex) {
                        MssDivider(startIndent = 72.dp, endIndent = 16.dp)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Authentic MSS Direct Chat Screen (`chat_view.xml` + `chat_messages_view.xml`)
// ---------------------------------------------------------------------------

private sealed interface MssChatFeedRow {
    val key: String

    data class DateDivider(val dateIso: String) : MssChatFeedRow {
        override val key: String = "date-$dateIso"
    }

    data object UnreadDivider : MssChatFeedRow {
        override val key: String = "unread-divider"
    }

    data class MessageRow(val message: ChatMessage) : MssChatFeedRow {
        override val key: String = "msg-${message.id}"
    }

    data class StatusRow(
        val status: MssChatInvitationStatus,
        val customText: String? = null,
    ) : MssChatFeedRow {
        override val key: String = "status-${status.name}"
    }
}

@Composable
fun ChatDetailScreen(state: AppState, chatId: String) {
    val ru = state.lang != "en"
    val scope = rememberCoroutineScope()
    val chat = state.chats.firstOrNull { it.id == chatId }
    val messages = state.threads[chatId].orEmpty()
    val loading = state.threadLoading[chatId] == true
    val sending = state.threadSending[chatId] == true
    val myId = state.profile?.id.orEmpty()
    val peerId = chat?.personId.orEmpty()
    val peerMuted = peerId.isNotBlank() && state.isPersonMuted(peerId)
    val peerBlocked = peerId.isNotBlank() && state.blockedUsers.any { it.id == peerId }

    var draft by rememberSaveable(chatId) { mutableStateOf("") }
    var reportTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var reportSent by remember(chatId) { mutableStateOf(false) }
    var attachSheetOpen by remember(chatId) { mutableStateOf(false) }
    var clearConfirm by remember(chatId) { mutableStateOf(false) }
    var blockConfirm by remember(chatId) { mutableStateOf(false) }
    var pendingAttachments by remember(chatId) { mutableStateOf<List<PendingAttachment>>(emptyList()) }
    var fullscreenPhoto by remember(chatId) { mutableStateOf<Pair<ByteArray, String>?>(null) }
    var zoomRemoteImageUrl by remember(chatId) { mutableStateOf<String?>(null) }
    var replyTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var replyDetailsTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var forwardTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var deleteTarget by remember(chatId) { mutableStateOf<ChatMessage?>(null) }
    var initialUnreadSnapshot by remember(chatId) { mutableStateOf(chat?.unread ?: 0) }
    var firstUnreadMessageId by remember(chatId) { mutableStateOf<Long?>(null) }
    var pendingSendAfterUnblock by remember(chatId) { mutableStateOf<PendingSendAfterUnblock?>(null) }
    var unblockingToSend by remember(chatId) { mutableStateOf(false) }
    var unblockToastSnapshot by remember(chatId) { mutableLongStateOf(0L) }

    LaunchedEffect(chatId, myId) {
        HiddenChatsSessionStore.unhide(myId, chatId)
    }

    fun dispatchSend(payload: PendingSendAfterUnblock) {
        if (payload.forwardDraft != null) {
            state.sendForwardAndText(chatId, payload.forwardDraft, payload.text) {
                draft = ""
                replyTarget = null
            }
        } else if (payload.attachments.isNotEmpty()) {
            state.sendChatAttachments(chatId, payload.attachments, payload.text, payload.replyToId) {
                draft = ""
                pendingAttachments = emptyList()
                replyTarget = null
            }
        } else if (payload.text.isNotBlank()) {
            state.sendMessage(chatId, payload.text, payload.replyToId) {
                draft = ""
                replyTarget = null
            }
        }
    }

    // P1-66: Serialize message send strictly AFTER repo.unblockPerson completes to avoid 403 race.
    LaunchedEffect(peerBlocked, pendingSendAfterUnblock, state.toastId) {
        val queued = pendingSendAfterUnblock ?: return@LaunchedEffect
        if (!peerBlocked) {
            pendingSendAfterUnblock = null
            unblockingToSend = false
            dispatchSend(queued)
        } else if (unblockingToSend && state.toastId != unblockToastSnapshot && !state.toastMessage.isNullOrBlank()) {
            pendingSendAfterUnblock = null
            unblockingToSend = false
        }
    }
    LaunchedEffect(unblockingToSend) {
        if (!unblockingToSend) return@LaunchedEffect
        delay(15_000)
        if (unblockingToSend) {
            pendingSendAfterUnblock = null
            unblockingToSend = false
        }
    }

    val listState = rememberLazyListState()
    val forwardDraft = state.pendingForwards[chatId]
    LaunchedEffect(forwardDraft != null) {
        if (forwardDraft != null) pendingAttachments = emptyList()
    }

    // Capture the first unread incoming message id on initial open so the MSS "Новые сообщения"
    // divider appears right above the unread block while viewing the thread.
    LaunchedEffect(messages.size, chatId) {
        if (firstUnreadMessageId == null && initialUnreadSnapshot > 0 && messages.isNotEmpty()) {
            val incoming = messages.filter { it.senderId != myId }
            val targetIndex = (incoming.size - initialUnreadSnapshot).coerceAtLeast(0)
            firstUnreadMessageId = incoming.getOrNull(targetIndex)?.id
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
        if (photo != null) addPending(PendingAttachment(photo.bytes, if (ru) "Изображение" else "Image", "image/jpeg"))
        else state.showPhotoPickFailed()
    }
    val cameraPicker = rememberCameraPicker { photo ->
        if (photo != null) addPending(PendingAttachment(photo.bytes, if (ru) "Изображение" else "Image", "image/jpeg"))
    }
    val filePicker = rememberFilePicker { file ->
        if (file != null) addPending(PendingAttachment(file.bytes, file.name, file.mimeType))
    }

    val meeting = remember(state.meetings, peerId, myId) {
        if (peerId.isBlank()) null
        else state.meetings
            .filter {
                it.status in listOf("pending", "accepted") &&
                    ((it.ownerId == myId && it.personId == peerId) ||
                        (it.personId == myId && it.ownerId == peerId))
            }
            .sortedBy { it.startsAt }
            .firstOrNull()
    }
    val incomingPendingMeeting = remember(meeting, myId) {
        meeting?.takeIf { it.status == "pending" && it.isIncoming(myId) }
    }
    val outgoingPendingMeeting = remember(meeting, myId) {
        meeting?.takeIf { it.status == "pending" && it.isOutgoing(myId) }
    }

    val todayMoscow = currentMoscowDate()
    val yesterdayMoscow = remember(todayMoscow) { previousIsoDate(todayMoscow) }

    // Pure Kotlin chronological grouping (NO JVM .toSortedMap())
    val feedRows = remember(
        messages,
        firstUnreadMessageId,
        peerBlocked,
        incomingPendingMeeting,
        outgoingPendingMeeting,
        ru,
    ) {
        val groupedEntries = messages
            .groupBy { it.moscowDate }
            .entries
            .sortedBy { it.key }
        buildList<MssChatFeedRow> {
            groupedEntries.forEach { (dateIso, dayMessages) ->
                if (dateIso.isNotBlank()) {
                    add(MssChatFeedRow.DateDivider(dateIso))
                }
                dayMessages.forEach { msg ->
                    if (firstUnreadMessageId != null && msg.id == firstUnreadMessageId) {
                        add(MssChatFeedRow.UnreadDivider)
                    }
                    add(MssChatFeedRow.MessageRow(msg))
                }
            }
            when {
                peerBlocked -> add(MssChatFeedRow.StatusRow(MssChatInvitationStatus.Declined))
                incomingPendingMeeting != null -> {
                    val prompt = if (ru) {
                        "Приглашение на встречу: ${incomingPendingMeeting.dayLabel}, ${incomingPendingMeeting.startClock} · ${incomingPendingMeeting.location}. Нажмите «Ответить», чтобы принять, или «Отказаться»."
                    } else {
                        "Meeting invitation: ${incomingPendingMeeting.dayLabel}, ${incomingPendingMeeting.startClock} · ${incomingPendingMeeting.location}. Press 'Reply' to accept or 'Decline'."
                    }
                    add(MssChatFeedRow.StatusRow(MssChatInvitationStatus.Pending, customText = prompt))
                }
                outgoingPendingMeeting != null -> {
                    val waitText = if (ru) {
                        "Приглашение на встречу отправлено (${outgoingPendingMeeting.dayLabel}, ${outgoingPendingMeeting.startClock}). Ожидаем ответа собеседника."
                    } else {
                        "Meeting invitation sent (${outgoingPendingMeeting.dayLabel}, ${outgoingPendingMeeting.startClock}). Waiting for attendee response."
                    }
                    add(MssChatFeedRow.StatusRow(MssChatInvitationStatus.Waiting, customText = waitText))
                }
            }
        }
    }

    val isScrolledUp by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            if (total == 0) false
            else {
                val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible < total - 2
            }
        }
    }
    val listScrolledFromTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 4 }
    }

    LaunchedEffect(chatId) {
        state.loadThread(chatId)
        state.refreshChatActivity(chatId)
    }
    DisposableEffect(chatId) {
        onDispose { state.stopTyping(chatId) }
    }
    LaunchedEffect(feedRows.size, chatId) {
        if (feedRows.isNotEmpty() && !isScrolledUp) {
            delay(60)
            listState.animateScrollToItem((feedRows.size - 1).coerceAtLeast(0))
        }
    }

    val activity = state.chatActivities[chatId]
    val peerOnline = state.presence[peerId]?.online ?: activity?.online ?: chat?.online ?: false
    val peerSubtitle = when {
        activity?.typing == true -> if (ru) "печатает…" else "typing…"
        peerOnline -> if (ru) "в сети" else "online"
        else -> if (ru) "не в сети" else "offline"
    }
    val peerTitle = chat?.title ?: if (ru) "Чат" else "Chat"
    val peerAvatarUrl = chat?.avatarUrl.orEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background)
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            MssChatDetailToolbar(
                title = peerTitle,
                avatarUrl = peerAvatarUrl,
                subtitle = peerSubtitle,
                online = peerOnline,
                muted = peerMuted,
                blocked = peerBlocked,
                scrolled = listScrolledFromTop,
                ru = ru,
                onBack = { state.handleBack() },
                onProfile = {
                    if (peerId.isNotBlank() && state.people.any { it.id == peerId }) {
                        state.openPerson(peerId)
                    }
                },
                onPreviewAvatar = if (peerAvatarUrl.isNotBlank()) {
                    { zoomRemoteImageUrl = peerAvatarUrl }
                } else {
                    null
                },
                onToggleMute = if (peerId.isNotBlank()) {
                    { state.toggleMutePerson(peerId) }
                } else {
                    null
                },
                onClearChat = { clearConfirm = true },
                onBlockOrUnblock = {
                    if (peerBlocked && peerId.isNotBlank()) {
                        state.unblockPerson(peerId)
                    } else {
                        blockConfirm = true
                    }
                },
            )

            // Exact chat_view.xml ContentCard (10dp horizontal margins, 6dp top corners, 1dp elevation)
            Column(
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
                            Modifier.shadow(MssElevation.ContentCard, MssShapes.ContentCardTop)
                        } else {
                            Modifier
                        },
                    )
                    .clip(MssShapes.ContentCardTop)
                    .background(SiriusColors.Surface),
            ) {
                // Exact chat_view.xml @id/eventHeaderView (48dp elevated context bar for active meeting)
                if (meeting != null) {
                    MssChatEventHeaderStrip(
                        meeting = meeting,
                        ru = ru,
                        onClick = { state.openMeeting(meeting.id) },
                    )
                }

                // Messages Feed Area (`chat_messages_view.xml`)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    when {
                        messages.isEmpty() && loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    color = SiriusColors.Accent,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                        }
                        feedRows.isEmpty() -> {
                            // Clean empty chat — NO starter templates (Rule 5), ONE crisp MSS sentence (Rule 7)
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = WireIcons.ChatBubbles,
                                    contentDescription = null,
                                    tint = SiriusColors.Muted,
                                    modifier = Modifier.size(48.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                WireText(
                                    text = if (ru) "Сообщений пока нет" else "No messages yet",
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp),
                            ) {
                                itemsIndexed(feedRows, key = { _, row -> row.key }) { index, row ->
                                    val prev = feedRows.getOrNull(index - 1)
                                    val topGap = when {
                                        index == 0 -> 0.dp
                                        row is MssChatFeedRow.DateDivider ||
                                            row is MssChatFeedRow.UnreadDivider ||
                                            prev is MssChatFeedRow.DateDivider ||
                                            prev is MssChatFeedRow.UnreadDivider ||
                                            row is MssChatFeedRow.StatusRow -> 16.dp
                                        else -> 8.dp
                                    }
                                    if (topGap > 0.dp) {
                                        Spacer(Modifier.height(topGap))
                                    }
                                    when (row) {
                                        is MssChatFeedRow.DateDivider -> {
                                            MssChatDateDivider(
                                                label = formatMssDateDivider(
                                                    dateIso = row.dateIso,
                                                    todayIso = todayMoscow,
                                                    yesterdayIso = yesterdayMoscow,
                                                    ru = ru,
                                                ),
                                            )
                                        }
                                        is MssChatFeedRow.UnreadDivider -> {
                                            MssChatUnreadDivider(ru = ru)
                                        }
                                        is MssChatFeedRow.StatusRow -> {
                                            MssChatStatusItem(
                                                status = row.status,
                                                ru = ru,
                                                customMessage = row.customText,
                                            )
                                        }
                                        is MssChatFeedRow.MessageRow -> {
                                            val message = row.message
                                            val own = message.senderId == myId
                                            ChatMessageBubble(
                                                state = state,
                                                chatId = chatId,
                                                message = message,
                                                own = own,
                                                isGroup = false,
                                                peerAvatarUrl = peerAvatarUrl,
                                                peerName = peerTitle,
                                                ru = ru,
                                                applyOuterHorizontalPadding = true,
                                                onOpenSender = if (!own && peerId.isNotBlank()) {
                                                    {
                                                        if (state.people.any { it.id == peerId }) {
                                                            state.openPerson(peerId)
                                                        }
                                                    }
                                                } else {
                                                    null
                                                },
                                                onOpenPhoto = { bytes ->
                                                    fullscreenPhoto = bytes to message.text
                                                },
                                                onOpenReplyDetails = {
                                                    replyDetailsTarget = message
                                                },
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
                        }
                    }

                    // Exact chat_messages_view.xml @id/noConnectionView offline pill (`300ms` fade)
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
                                .clip(MssChatSpec.DividerPillShape)
                                .background(SiriusColors.Muted)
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

                    // Exact chat_messages_view.xml @id/scrollDownView (mini 40dp FAB + unread badge, 300ms scale 0.8->1.0 + alpha)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isScrolledUp && feedRows.isNotEmpty(),
                        enter = scaleIn(
                            animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
                            initialScale = 0.8f,
                        ) + fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
                        exit = scaleOut(
                            animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
                            targetScale = 0.8f,
                        ) + fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
                        modifier = Modifier.align(Alignment.BottomEnd),
                    ) {
                        val unreadBadgeCount = chat?.unread ?: 0
                        Box(modifier = Modifier.padding(end = 2.dp, bottom = 2.dp)) {
                            Box(
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(40.dp)
                                    .shadow(6.dp, CircleShape)
                                    .clip(CircleShape)
                                    .background(SiriusColors.Surface)
                                    .border(0.75.dp, SiriusColors.OutlineVariant, CircleShape)
                                    .mssMenuViewPress()
                                    .clickable {
                                        scope.launch {
                                            if (feedRows.isNotEmpty()) {
                                                listState.animateScrollToItem((feedRows.size - 1).coerceAtLeast(0))
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = WireIcons.ArrowDown,
                                    contentDescription = if (ru) "Вниз" else "Scroll down",
                                    tint = SiriusColors.Ink,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            if (unreadBadgeCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 5.dp, end = 5.dp)
                                        .shadow(6.dp, RoundedCornerShape(10.dp))
                                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SiriusColors.Accent)
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WireText(
                                        text = if (unreadBadgeCount > 99) "99+" else unreadBadgeCount.toString(),
                                        size = 10.sp,
                                        lineHeight = 12.sp,
                                        weight = FontWeight.Bold,
                                        color = Color.White,
                                        letterSpacing = 0.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                // Reply preview banner inside composer stack (`messages_input_view.xml` @id/replyGroup)
                replyTarget?.let { target ->
                    val targetAttachment = target.attachments.firstOrNull()
                    val isImg = targetAttachment?.mime?.startsWith("image/") == true || target.attachmentMime.startsWith("image/")
                    val isFile = !isImg && (targetAttachment != null || target.attachmentId.isNotBlank())
                    ChatReplyBar(
                        senderName = if (target.senderId == myId) (if (ru) "Вы" else "You") else peerTitle,
                        text = target.text.ifBlank {
                            when {
                                isImg -> if (ru) "Изображение" else "Image"
                                isFile -> targetAttachment?.name?.ifBlank { if (ru) "Файл" else "File" }
                                    ?: target.attachmentName.ifBlank { if (ru) "Файл" else "File" }
                                else -> if (ru) "Вложение" else "Attachment"
                            }
                        },
                        onCancel = { replyTarget = null },
                        isAttachmentItalic = target.text.isBlank() && (isImg || isFile),
                        isFileAttachment = isFile,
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
                    onRemoveAttachment = { index ->
                        pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != index }
                    },
                    pendingForward = forwardDraft,
                    onRemoveForward = { state.clearPendingForward(chatId) },
                    sending = sending || attachmentBusy || unblockingToSend,
                    onAttach = { attachSheetOpen = true },
                    onSend = {
                        state.stopTyping(chatId)
                        val payload = PendingSendAfterUnblock(
                            forwardDraft = forwardDraft,
                            attachments = pendingAttachments,
                            text = draft,
                            replyToId = replyTarget?.id,
                        )
                        val hasPayload = payload.forwardDraft != null ||
                            payload.attachments.isNotEmpty() ||
                            payload.text.isNotBlank()
                        if (hasPayload) {
                            if (peerBlocked && peerId.isNotBlank()) {
                                if (!unblockingToSend) {
                                    pendingSendAfterUnblock = payload
                                    unblockingToSend = true
                                    unblockToastSnapshot = state.toastId
                                    state.unblockPerson(peerId)
                                }
                            } else {
                                dispatchSend(payload)
                            }
                        }
                    },
                    ru = ru,
                    applyNavigationBarsPadding = incomingPendingMeeting == null,
                )

                // Exact `chat_messages_invitation_view.xml` anchored beneath input when incoming pending invite exists
                if (incomingPendingMeeting != null) {
                    MssChatInvitationBar(
                        accentColor = SiriusColors.Accent,
                        loading = state.meetingActionId == incomingPendingMeeting.id,
                        declineLabel = if (ru) "Отказаться" else "Decline",
                        acceptLabel = if (ru) "Ответить" else "Reply",
                        onDecline = { state.respondMeeting(incomingPendingMeeting.id, "declined") },
                        onAccept = { state.respondMeeting(incomingPendingMeeting.id, "accepted") },
                    )
                }
            }
        }

        // Exact MSS pinch-zoom overlay for remote URLs (`MssZoomableImageOverlay` from `MssMotion.kt`)
        MssZoomableImageOverlay(
            imageUrl = zoomRemoteImageUrl,
            onDismiss = { zoomRemoteImageUrl = null },
        )
    }

    // Authentic MSS Attachment Picker Bottom Sheet (`bottom_sheet_view.xml` + `bottom_sheet_item_view.xml`)
    if (attachSheetOpen) {
        MssBottomSheet(
            visible = true,
            onDismiss = { attachSheetOpen = false },
            title = if (ru) "Прикрепить" else "Attach",
            showCloseButton = true,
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
                text = if (ru) "Выбрать файл" else "Choose file",
                icon = WireIcons.PickFile,
                onClick = {
                    attachSheetOpen = false
                    if (pendingAttachments.size >= 10) state.showAttachmentLimit() else filePicker()
                },
            )
        }
    }

    // Authentic MSS Replied Message Details Bottom Sheet (`message_details_view.xml`)
    replyDetailsTarget?.let { parentMsg ->
        val originalReplied = parentMsg.replyToId?.let { targetId ->
            messages.firstOrNull { it.id == targetId }
        }
        val authorLabel = parentMsg.replySender.ifBlank {
            originalReplied?.let {
                if (it.senderId == myId) (if (ru) "Вы" else "You") else peerTitle
            } ?: if (ru) "Неизвестный пользователь" else "Anonymous"
        }
        val bodyText = originalReplied?.text?.ifBlank { parentMsg.replyPreview } ?: parentMsg.replyPreview
        val dateText = originalReplied?.let {
            val d = it.moscowDate
            val datePart = formatMssDateDivider(d, todayMoscow, yesterdayMoscow, ru)
            "$datePart, ${it.timeLabel}"
        } ?: parentMsg.timeLabel
        val originalImageAttachment = originalReplied?.let { msg ->
            msg.attachments.firstOrNull { it.mime.startsWith("image/") }
                ?: if (msg.attachmentId.isNotBlank() && msg.attachmentMime.startsWith("image/")) {
                    ChatAttachment(msg.attachmentId, msg.attachmentName, msg.attachmentMime, msg.attachmentSize)
                } else null
        }

        MssMessageDetailsSheet(
            authorName = authorLabel,
            messageText = bodyText,
            dateText = dateText,
            imageBytes = originalImageAttachment?.let { state.attachmentBytes[it.id] },
            imageName = originalImageAttachment?.name.orEmpty(),
            imageMime = originalImageAttachment?.mime.orEmpty(),
            ru = ru,
            onOpenPhoto = { bytes ->
                replyDetailsTarget = null
                fullscreenPhoto = bytes to bodyText
            },
            onReply = {
                val targetToReply = originalReplied ?: parentMsg
                replyDetailsTarget = null
                replyTarget = targetToReply
            },
            onDismiss = { replyDetailsTarget = null },
        )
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
                    letterSpacing = 0.sp,
                )
            },
            text = {
                WireText(
                    text = if (ru) "Вся история сообщений будет удалена." else "All message history will be removed.",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Очистить" else "Clear",
                    color = SiriusColors.Danger,
                    onClick = {
                        clearConfirm = false
                        state.clearChat(chatId) { }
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

    if (blockConfirm) {
        val chatPerson = chat?.let { c ->
            state.people.firstOrNull { it.id == c.personId } ?: Person(
                id = c.personId,
                name = c.title,
                role = "attendee",
                company = "",
                position = "",
                bio = "",
                avatarUrl = c.avatarUrl,
            )
        }
        if (chatPerson != null) {
            BlockUserDialog(
                person = chatPerson,
                onConfirm = {
                    blockConfirm = false
                    state.blockPerson(chatPerson) { state.handleBack() }
                },
                onDismiss = { blockConfirm = false },
                ru = ru,
            )
        }
    }

    fullscreenPhoto?.let { (bytes, caption) ->
        PhotoFullscreenDialog(
            bytes = bytes,
            onDismiss = { fullscreenPhoto = null },
            caption = caption,
            ru = ru,
        )
    }

    forwardTarget?.let { target ->
        MssBottomSheet(
            visible = true,
            onDismiss = { forwardTarget = null },
            title = if (ru) "Переслать" else "Forward",
            showCloseButton = true,
        ) {
            val targets = state.chats.filter { it.id != chatId }
            if (targets.isEmpty()) {
                WireText(
                    text = if (ru) "Нет других чатов" else "No other chats available",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                )
            } else {
                targets.forEachIndexed { idx, targetChat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .mssMenuViewPress()
                            .clickable {
                                forwardTarget = null
                                val senderName = if (target.senderId == myId) {
                                    state.profile?.name.orEmpty().ifBlank { if (ru) "Участник" else "Attendee" }
                                } else {
                                    peerTitle
                                }
                                state.beginForward(chatId, senderName, target, targetChat.id)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (targetChat.isGroup) {
                            MssGroupInitialAvatar(
                                title = targetChat.title,
                                seed = targetChat.id,
                                avatarUrl = targetChat.avatarUrl,
                                size = 42.dp,
                            )
                        } else {
                            MssChatAvatar(
                                name = targetChat.title,
                                avatarUrl = targetChat.avatarUrl,
                                size = 42.dp,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        WireText(
                            text = targetChat.title,
                            size = 15.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = WireIcons.ChevronRight,
                            contentDescription = null,
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (idx < targets.lastIndex) MssDivider(startIndent = 70.dp, endIndent = 16.dp)
                }
            }
        }
    }

    // Exact MSS `messages_delete` confirmation dialog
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
                    letterSpacing = 0.sp,
                )
            },
            confirmButton = {
                DialogActionButton(
                    text = if (ru) "Удалить" else "Delete",
                    color = SiriusColors.Danger,
                    onClick = {
                        deleteTarget = null
                        state.deleteMessage(chatId, target.id)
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
            subjectName = peerTitle,
            subjectSubtitle = message.text.take(90),
            avatarUrl = peerAvatarUrl,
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
}

// ---------------------------------------------------------------------------
// 3. Chat Detail Top Bar & Event Context Strip (`chat_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssChatDetailToolbar(
    title: String,
    avatarUrl: String,
    subtitle: String,
    online: Boolean,
    muted: Boolean,
    blocked: Boolean,
    scrolled: Boolean,
    ru: Boolean,
    onBack: () -> Unit,
    onProfile: () -> Unit,
    onPreviewAvatar: (() -> Unit)?,
    onToggleMute: (() -> Unit)?,
    onClearChat: () -> Unit,
    onBlockOrUnblock: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SiriusColors.Background)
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
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Back,
                    contentDescription = if (ru) "Назад" else "Back",
                    tint = SiriusColors.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(2.dp))
            MssChatAvatar(
                name = title,
                avatarUrl = avatarUrl,
                size = 38.dp,
                showOnlineIndicator = online,
                onClick = onPreviewAvatar ?: onProfile,
            )
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .mssMenuViewPress()
                    .clickable(onClick = onProfile),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WireText(
                        text = title,
                        size = 16.sp,
                        lineHeight = 20.sp,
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
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                WireText(
                    text = subtitle,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = if (subtitle.startsWith("в сети") || subtitle.startsWith("печата") || subtitle == "online" || subtitle.startsWith("typing")) {
                        SiriusColors.Accent
                    } else {
                        SiriusColors.Muted
                    },
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ChatMenuButton(
                muted = muted,
                blocked = blocked,
                ru = ru,
                onToggleMute = onToggleMute,
                onClearChat = onClearChat,
                onBlockOrUnblock = onBlockOrUnblock,
            )
        }
        MssScrollElevationShadow(scrolled = scrolled)
    }
}

/**
 * Exact `chat_view.xml` `@id/eventHeaderView`:
 * `height=48dp`, `background=?attr/colorSurface`, `elevation=4dp`,
 * `23dp x 23dp` `cornerRadius=5dp` icon + `14sp Medium` `#8F9DAD` single-line label.
 */
@Composable
private fun MssChatEventHeaderStrip(
    meeting: Meeting,
    ru: Boolean,
    onClick: () -> Unit,
) {
    val accepted = meeting.status == "accepted" || meeting.status == "confirmed"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .mssMenuViewPress()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(23.dp)
                    .clip(MssChatSpec.EventIconShape)
                    .background(if (accepted) SiriusColors.OkBg else SiriusColors.SurfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Calendar,
                    contentDescription = null,
                    tint = if (accepted) SiriusColors.OkInk else SiriusColors.Accent,
                    modifier = Modifier.size(14.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            WireText(
                text = "${meeting.dayLabel}, ${meeting.startClock} · ${meeting.location}",
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            WireText(
                text = if (accepted) (if (ru) "Принята" else "Accepted") else (if (ru) "Ожидает" else "Pending"),
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = if (accepted) SiriusColors.OkInk else SiriusColors.Accent,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
        MssDivider()
    }
}

@Composable
internal fun ChatCircleButton(symbol: String, contentDescription: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .mssMenuViewPress()
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (symbol) {
            "←" -> Icon(
                imageVector = WireIcons.Back,
                contentDescription = contentDescription,
                tint = SiriusColors.Ink,
                modifier = Modifier.size(24.dp),
            )
            "⋯", "..." -> Icon(
                imageVector = WireIcons.MoreOptions,
                contentDescription = contentDescription,
                tint = SiriusColors.Ink,
                modifier = Modifier.size(24.dp),
            )
            else -> WireText(
                text = symbol,
                size = 20.sp,
                lineHeight = 22.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                softWrap = false,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 4. Date Divider, Unread Divider, Status Card & Invitation Bar
//    (`chat_messages_date_divider_view.xml`, `chat_messages_unread_divider_view.xml`,
//     `chat_messages_status_item_view.xml`, `chat_messages_invitation_view.xml`)
// ---------------------------------------------------------------------------

@Composable
internal fun MssChatDateDivider(label: String, modifier: Modifier = Modifier) {
    MssChatDividerPill(text = label, modifier = modifier)
}

@Composable
internal fun MssChatUnreadDivider(ru: Boolean = true, modifier: Modifier = Modifier) {
    MssChatDividerPill(
        text = if (ru) "Новые сообщения" else "New messages",
        modifier = modifier,
    )
}

/**
 * Exact `Widget.Eventicious.Chat.Divider`:
 * Centered pill, `#E9EEF5` (`colorPrimaryContainer`), `cornerRadius=16dp`,
 * `paddingHorizontal=12dp`, `paddingVertical=4dp`, `minWidth=80dp`,
 * `12sp Medium`, `lineSpacingExtra=4sp`, `#8F9DAD` (`colorOnSurfaceVariant`).
 */
@Composable
private fun MssChatDividerPill(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 80.dp)
                .clip(MssChatSpec.DividerPillShape)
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

/**
 * Exact `chat_messages_status_item_view.xml` (`lb.s` / `lb.t`):
 * - `marginHorizontal=12dp`, `cornerRadius=16dp`, tinted `statusColor` @ `10%` alpha
 * - Centered `24dp` icon (`marginTop=16dp`, `icon_email_24` for Waiting/Pending, `icon_delete_24` for Blocked/Declined)
 * - Centered `14sp/20sp` text (`marginTop=6dp`, `paddingHorizontal=32dp`, `paddingBottom=12dp`) in `statusColor` @ 100% alpha
 */
@Composable
internal fun MssChatStatusItem(
    status: MssChatInvitationStatus,
    ru: Boolean = true,
    customMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    if (status == MssChatInvitationStatus.Accepted) return

    val statusColor = when (status) {
        MssChatInvitationStatus.Waiting,
        MssChatInvitationStatus.Pending,
        -> SiriusColors.Azure
        MssChatInvitationStatus.Blocked,
        MssChatInvitationStatus.Declined,
        -> SiriusColors.Danger
        MssChatInvitationStatus.Accepted -> return
    }
    val icon = when (status) {
        MssChatInvitationStatus.Waiting,
        MssChatInvitationStatus.Pending,
        -> WireIcons.Email
        MssChatInvitationStatus.Blocked,
        MssChatInvitationStatus.Declined,
        -> WireIcons.DeleteCircle
        MssChatInvitationStatus.Accepted -> return
    }
    val message = customMessage?.takeIf { it.isNotBlank() } ?: when (status) {
        MssChatInvitationStatus.Waiting -> if (ru) {
            "Собеседник еще не присоединился к чату, но мы выслали уведомление"
        } else {
            "Attendee hasn't joined this chat yet, but we've sent a notification"
        }
        MssChatInvitationStatus.Pending -> if (ru) {
            "Вас приглашают в чат. Нажмите «Ответить», чтобы начать диалог или «Отказаться», если не хотите общаться."
        } else {
            "Attendee wants to chat with you. Press 'Reply' to join the chat or 'Decline' if you don't want to talk."
        }
        MssChatInvitationStatus.Blocked -> if (ru) {
            "Собеседник отказался общаться"
        } else {
            "Attendee refused to communicate"
        }
        MssChatInvitationStatus.Declined -> if (ru) {
            "Пользователь заблокирован. Чтобы возобновить беседу, напишите любое сообщение."
        } else {
            "You've blocked this user. To resume the conversation, send them a message."
        }
        MssChatInvitationStatus.Accepted -> ""
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(MssChatSpec.StatusCardShape)
            .background(statusColor.copy(alpha = 0.10f))
            .padding(top = 16.dp, bottom = 12.dp, start = 32.dp, end = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(6.dp))
        WireText(
            text = message,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = statusColor,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Exact `chat_messages_invitation_view.xml` (`ChatInvitationView`):
 * - Solid `eventColor` (`#356AFF`) bottom action bar with `navigationBarsPadding()`
 * - Two equal-width `52dp` `12dp`-radius buttons:
 *   1. Left Decline (`#4DFFFFFF` bg, `#FFFFFF` text, `marginStart=10dp, marginEnd=5dp`)
 *   2. Right Accept/Reply (`#FFFFFF` bg, `eventColor` text, `marginStart=5dp, marginEnd=10dp`)
 * - Loading state: fades buttons to `alpha=0.2f` (`300ms`) and centers white spinner (`300ms`)
 */
@Composable
internal fun MssChatInvitationBar(
    accentColor: Color = SiriusColors.Accent,
    loading: Boolean = false,
    declineLabel: String = "Отказаться",
    acceptLabel: String = "Ответить",
    onDecline: () -> Unit,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttonsAlpha by animateFloatAsState(
        targetValue = if (loading) 0.2f else 1.0f,
        animationSpec = tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard),
        label = "InvitationButtonsAlpha",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(accentColor)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(buttonsAlpha)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(MssChatSpec.InvitationButtonShape)
                    .background(MssChatSpec.OnPrimary30)
                    .mssMenuViewPress(enabled = !loading)
                    .clickable(enabled = !loading, onClick = onDecline)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = declineLabel,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(MssChatSpec.InvitationButtonShape)
                    .background(Color.White)
                    .mssMenuViewPress(enabled = !loading)
                    .clickable(enabled = !loading, onClick = onAccept)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = acceptLabel,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = accentColor,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        AnimatedVisibility(
            visible = loading,
            enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
            exit = fadeOut(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
        ) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 5. Authentic MSS Incoming & Outgoing Message Bubbles
//    (`chat_messages_incoming_message_view.xml` + `chat_messages_outgoing_message_view.xml`)
// ---------------------------------------------------------------------------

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
    peerAvatarUrl: String = "",
    peerName: String = "",
    ru: Boolean = state.lang != "en",
    isOrganizer: Boolean = false,
    applyOuterHorizontalPadding: Boolean = !isGroup,
    onOpenReplyDetails: (() -> Unit)? = null,
) {
    var menuOpen by remember(message.id) { mutableStateOf(false) }
    var receiptsOpen by remember(message.id) { mutableStateOf(false) }
    val menuWidth = 172.dp
    val menuItemHeight = 42.dp
    val menuItemCount = if (isGroup && own) 4 else 3
    val menuHeight = menuItemHeight * menuItemCount + 10.dp
    val bubbleDensity = LocalDensity.current
    val menuProvider = remember(bubbleDensity, own) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val margin = with(bubbleDensity) { 10.dp.roundToPx() }
                val gap = with(bubbleDensity) { 6.dp.roundToPx() }
                val minX = margin
                val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(minX)
                val rawX = if (own) anchorBounds.right - popupContentSize.width else anchorBounds.left
                val x = rawX.coerceIn(minX, maxX)
                val maxY = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
                val below = anchorBounds.bottom + gap
                val y = if (below <= maxY) below else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(margin)
                return IntOffset(x, y)
            }
        }
    }

    // Exact MSS ThemeOverlay.Eventicious.Chat.Message.Incoming vs Outgoing
    val bubbleBg = if (own) SiriusColors.tokens.chatBubbleMineBg else SiriusColors.tokens.chatBubblePeerBg
    val primaryTextColor = if (own) Color.White else SiriusColors.tokens.chatBubblePeerText
    val secondaryColor = if (own) MssChatSpec.OnPrimary50 else SiriusColors.Muted
    val replyBarColor = if (own) MssChatSpec.OnPrimary50 else SiriusColors.Accent
    val bubbleShape = if (own) MssShapes.ChatBubbleOutgoing else MssShapes.ChatBubbleIncoming

    val startMargin = if (applyOuterHorizontalPadding) 12.dp else 0.dp
    val endMargin = if (applyOuterHorizontalPadding) {
        if (own) 12.dp else 18.dp
    } else {
        0.dp
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compactReceipts = maxWidth < 360.dp
        val receiptsWidth = if (compactReceipts) 132.dp else 174.dp
        val maxBubbleWidth = (maxWidth - 74.dp).coerceIn(210.dp, 312.dp)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startMargin, end = endMargin),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = if (own) Arrangement.End else Arrangement.Start,
        ) {
            // Incoming: 34dp bottom-aligned circular avatar beside sharp bottom-left tail (`marginStart=12dp`, `gap=8dp`)
            if (!own) {
                val avatarUrl = if (isGroup) message.senderAvatarUrl else peerAvatarUrl.ifBlank { message.senderAvatarUrl }
                val avatarName = if (isGroup) {
                    message.senderName.ifBlank { if (ru) "Участник" else "Attendee" }
                } else {
                    peerName.ifBlank { message.senderName }
                }
                MssChatAvatar(
                    name = avatarName,
                    avatarUrl = avatarUrl,
                    size = 34.dp,
                    onClick = onOpenSender,
                )
                Spacer(Modifier.width(8.dp))
            }

            // Outgoing leading status slot (`FrameLayout`, ExtraSmall 20dp CircularProgressIndicator while pending)
            if (own && message.pending) {
                Box(
                    modifier = Modifier.padding(end = 6.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = SiriusColors.Accent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Bubble Container (`@id/container`)
            Box(
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(bubbleShape)
                    .background(bubbleBg)
                    .clickable(enabled = !message.pending && message.id > 0) { menuOpen = true },
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    var hasTopElement = false

                    // Group incoming author & optional organizer badge (`15sp Medium`, `marginTop=8dp`)
                    if (isGroup && !own) {
                        Spacer(Modifier.height(8.dp))
                        hasTopElement = true
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WireText(
                                text = message.senderName.ifBlank { if (ru) "Участник" else "Attendee" },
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
                                Icon(
                                    imageVector = WireIcons.SpeakerOff,
                                    contentDescription = if (ru) "Уведомления отключены" else "Muted",
                                    tint = secondaryColor,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                            if (isOrganizer) {
                                WireText(
                                    text = if (ru) "Организатор" else "Organizer",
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
                    }

                    // Reply Preview Block (`@id/replyIndicator`, `@id/replyAuthor`, `@id/replyText`)
                    if (message.replyPreview.isNotBlank()) {
                        Spacer(Modifier.height(if (hasTopElement) 4.dp else 8.dp))
                        hasTopElement = true
                        Row(
                            modifier = Modifier
                                .height(IntrinsicSize.Min)
                                .clip(RoundedCornerShape(4.dp))
                                .then(
                                    if (onOpenReplyDetails != null) {
                                        Modifier.clickable(onClick = onOpenReplyDetails)
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .padding(vertical = 2.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(replyBarColor),
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f, fill = false)) {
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
                                val replyIsAttachment = isAttachmentPlaceholder(message.replyPreview)
                                androidx.compose.material3.Text(
                                    text = message.replyPreview,
                                    fontFamily = AppFontFamily,
                                    fontSize = 14.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.Normal,
                                    fontStyle = if (replyIsAttachment) FontStyle.Italic else FontStyle.Normal,
                                    color = primaryTextColor,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Forwarded attribution header
                    if (message.forwardedFrom.isNotBlank()) {
                        Spacer(Modifier.height(if (hasTopElement) 4.dp else 8.dp))
                        hasTopElement = true
                        WireText(
                            text = if (ru) "Переслано от ${message.forwardedFrom}" else "Forwarded from ${message.forwardedFrom}",
                            size = 13.sp,
                            lineHeight = 17.sp,
                            weight = FontWeight.Medium,
                            color = if (own) Color.White.copy(alpha = 0.85f) else SiriusColors.Accent,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Attachments (clamped 120..250dp x 120..280dp images with 3dp corners per MSS s0.java)
                    val attachmentItems = message.attachments.ifEmpty {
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
                    if (attachmentItems.isNotEmpty()) {
                        Spacer(Modifier.height(if (hasTopElement) 4.dp else if (own) 12.dp else 8.dp))
                        hasTopElement = true
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            attachmentItems.forEach { attachment ->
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
                                    MssBubbleImageAttachment(
                                        bytes = bytes,
                                        loading = isLoadingAttachment,
                                        openFailed = openFailed,
                                        contentDescription = attachment.name.ifBlank { if (ru) "Изображение" else "Image" },
                                        enabled = !message.pending,
                                        ru = ru,
                                        onClick = { onOpenPhoto(bytes ?: ByteArray(0)) },
                                        onRetry = {
                                            openFailed = false
                                            state.loadAttachment(chatId, attachment.id, isImage = true)
                                        },
                                        onOpenAsFile = {
                                            if (bytes != null) {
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
                                    )
                                } else {
                                    val fileCardBg = if (own) {
                                        Color.White.copy(alpha = 0.14f)
                                    } else {
                                        SiriusColors.Ink.copy(alpha = 0.05f)
                                    }
                                    val fileIconBg = if (own) {
                                        Color.White.copy(alpha = 0.18f)
                                    } else {
                                        SiriusColors.Ink.copy(alpha = 0.10f)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .widthIn(min = 170.dp, max = 244.dp)
                                            .clip(MssChatSpec.PickedMediaShape)
                                            .background(fileCardBg)
                                            .clickable(enabled = !message.pending) {
                                                openFailed = false
                                                if (bytes != null) {
                                                    val opened = opener(
                                                        PickedFile(
                                                            bytes,
                                                            attachment.name.ifBlank { "file" },
                                                            attachment.mime.ifBlank { "application/octet-stream" },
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
                                                .clip(MssChatSpec.PickedMediaShape)
                                                .background(fileIconBg),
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
                                                    tint = if (own) Color.White else SiriusColors.Ink.copy(alpha = 0.55f),
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp),
                                        ) {
                                            WireText(
                                                text = attachment.name.ifBlank { if (ru) "Файл" else "File" },
                                                size = 14.sp,
                                                lineHeight = 18.sp,
                                                weight = FontWeight.Medium,
                                                color = primaryTextColor,
                                                letterSpacing = 0.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val fileStatusText = when {
                                                openFailed -> if (ru) "Не удалось открыть файл" else "Unable to open file"
                                                isLoadingAttachment -> if (ru) "Загрузка…" else "Downloading…"
                                                bytes == null -> "${formatFileSize(attachment.size, ru = ru)} · ${if (ru) "Повторить" else "Retry"}"
                                                else -> formatFileSize(attachment.size, ru = ru)
                                            }
                                            WireText(
                                                text = fileStatusText,
                                                size = 10.sp,
                                                lineHeight = 13.sp,
                                                weight = FontWeight.Medium,
                                                color = if (openFailed) {
                                                    if (own) Color(0xFFFFD5D5) else SiriusColors.Danger
                                                } else {
                                                    secondaryColor
                                                },
                                                letterSpacing = 0.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Message Text (`15sp`, `lineSpacingExtra=4sp` -> `lineHeight=19sp`)
                    if (message.text.isNotBlank()) {
                        Spacer(Modifier.height(if (hasTopElement) 6.dp else 8.dp))
                        WireText(
                            text = message.text,
                            size = 15.sp,
                            lineHeight = 19.sp,
                            weight = FontWeight.Normal,
                            color = primaryTextColor,
                            letterSpacing = 0.sp,
                        )
                    }

                    // Footer Action Row (`@id/replyButton`, `36dp` min gap, `@id/date` / `@id/status`, mirrored `@id/deleteButton`)
                    // Note: Authentic MSS renders NO single/double checkmarks on bubbles.
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val synced = !message.pending && message.id > 0
                        if (synced) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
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
                            Spacer(Modifier.width(32.dp))
                        }
                        Spacer(Modifier.weight(1f, fill = false))
                        WireText(
                            text = if (message.pending) {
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
                        if (own && synced) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onDelete),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Icon(
                                    imageVector = WireIcons.Trash,
                                    contentDescription = if (ru) "Удалить" else "Delete",
                                    tint = secondaryColor,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .graphicsLayer { scaleX = -1f }, // exact XML `scaleX="-1"` on outgoing
                                )
                            }
                        }
                    }
                }

                // Message context popup menu (Reply, Forward, Read By [group own], Delete/Report)
                if (menuOpen) {
                    Popup(
                        popupPositionProvider = menuProvider,
                        onDismissRequest = {
                            menuOpen = false
                            receiptsOpen = false
                        },
                        properties = PopupProperties(focusable = true),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            if (isGroup && own && receiptsOpen) {
                                ReadReceiptsPopupCard(
                                    readers = message.readBy,
                                    ru = ru,
                                    modifier = Modifier
                                        .width(receiptsWidth)
                                        .height(menuHeight),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Column(
                                modifier = Modifier
                                    .width(menuWidth)
                                    .height(menuHeight)
                                    .shadow(10.dp, MssShapes.Control)
                                    .clip(MssShapes.Control)
                                    .background(SiriusColors.Surface)
                                    .border(1.dp, SiriusColors.OutlineVariant, MssShapes.Control)
                                    .padding(5.dp),
                            ) {
                                MessageMenuItem(if (ru) "Ответить" else "Reply") {
                                    menuOpen = false
                                    receiptsOpen = false
                                    onReply()
                                }
                                MessageMenuItem(if (ru) "Переслать" else "Forward") {
                                    menuOpen = false
                                    receiptsOpen = false
                                    onForward()
                                }
                                if (isGroup && own) {
                                    MessageMenuItem(
                                        label = if (ru) "Прочитали (${message.readBy.size})" else "Read by (${message.readBy.size})",
                                        active = receiptsOpen,
                                    ) {
                                        receiptsOpen = !receiptsOpen
                                    }
                                }
                                if (own) {
                                    MessageMenuItem(if (ru) "Удалить" else "Delete", danger = true) {
                                        menuOpen = false
                                        receiptsOpen = false
                                        onDelete()
                                    }
                                } else {
                                    MessageMenuItem(if (ru) "Пожаловаться" else "Report", danger = true) {
                                        menuOpen = false
                                        receiptsOpen = false
                                        onReport()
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

/**
 * Exact MSS `chats/ui/chat/messages/s0.java` image sizing:
 * Preserves aspect ratio clamped between `minSize = 120dp x 120dp` and `maxSize = 250dp x 280dp`,
 * `cornerRadius = 3dp`, background `#EDEFF2` (`colorSurfaceDim`), `300ms` fade-in.
 */
@Composable
private fun MssBubbleImageAttachment(
    bytes: ByteArray?,
    loading: Boolean,
    openFailed: Boolean,
    contentDescription: String,
    enabled: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onOpenAsFile: () -> Unit,
) {
    val bitmap = rememberImageBitmap(bytes)
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "BubbleImageAlpha",
    )
    val (boxWidth, boxHeight) = remember(bitmap?.width, bitmap?.height) {
        computeMssAttachmentSize(bitmap?.width, bitmap?.height)
    }
    val canRetry = bytes == null && !loading
    val undecodableBytes = bytes != null && bitmap == null

    Box(
        modifier = Modifier
            .size(width = boxWidth, height = boxHeight)
            .clip(MssChatSpec.AttachedImageShape)
            .background(SiriusColors.SurfaceDim)
            .clickable(enabled = enabled && (bitmap != null || canRetry || undecodableBytes)) {
                when {
                    bitmap != null -> onClick()
                    canRetry -> onRetry()
                    undecodableBytes -> onOpenAsFile()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> {
                Image(
                    bitmap = bitmap,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = imageAlpha },
                )
            }
            loading -> {
                CircularProgressIndicator(
                    color = SiriusColors.Muted,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp),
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
                        tint = if (openFailed) SiriusColors.Danger else SiriusColors.Muted,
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
                        color = if (openFailed) SiriusColors.Danger else SiriusColors.Ink,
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
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    WireText(
                        text = if (ru) "Нажмите, чтобы повторить" else "Tap to retry",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

private fun computeMssAttachmentSize(rawWidth: Int?, rawHeight: Int?): Pair<Dp, Dp> {
    val minW = 120f
    val minH = 120f
    val maxW = 250f
    val maxH = 280f
    if (rawWidth == null || rawHeight == null || rawWidth <= 0 || rawHeight <= 0) {
        return 220.dp to 160.dp
    }
    val ratio = rawWidth.toFloat() / rawHeight.toFloat()
    var w = maxW
    var h = w / ratio
    if (h > maxH) {
        h = maxH
        w = h * ratio
    }
    if (w < minW) {
        w = minW
        h = (w / ratio).coerceIn(minH, maxH)
    }
    if (h < minH) {
        h = minH
        w = (h * ratio).coerceIn(minW, maxW)
    }
    return w.coerceIn(minW, maxW).dp to h.coerceIn(minH, maxH).dp
}

@Composable
private fun MessageMenuItem(label: String, danger: Boolean = false, active: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) SiriusColors.PrimaryContainer else Color.Transparent)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        WireText(
            text = label,
            size = 14.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Medium,
            color = when {
                danger -> SiriusColors.Danger
                active -> SiriusColors.Accent
                else -> SiriusColors.Ink
            },
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ReadReceiptsPopupCard(
    readers: List<ChatReader>,
    ru: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .shadow(10.dp, MssShapes.Control)
            .clip(MssShapes.Control)
            .background(SiriusColors.Surface)
            .border(1.dp, SiriusColors.OutlineVariant, MssShapes.Control)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        WireText(
            text = if (ru) "Кто прочитал" else "Read by",
            size = 12.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
        )
        Spacer(Modifier.height(6.dp))
        if (readers.isEmpty()) {
            WireText(
                text = if (ru) "Пока никто" else "Nobody yet",
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                readers.forEach { reader ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MssChatAvatar(name = reader.name, avatarUrl = reader.avatarUrl, size = 24.dp)
                        Spacer(Modifier.width(7.dp))
                        WireText(
                            text = reader.name,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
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

// ---------------------------------------------------------------------------
// 6. Replied Message Details Bottom Sheet (`message_details_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun MssMessageDetailsSheet(
    authorName: String,
    messageText: String,
    dateText: String,
    imageBytes: ByteArray?,
    imageName: String = "",
    imageMime: String = "",
    ru: Boolean = true,
    onOpenPhoto: (ByteArray) -> Unit,
    onReply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val opener = rememberFileOpener()
    var openFailed by remember(imageBytes) { mutableStateOf(false) }
    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
    ) {
        WireText(
            text = authorName,
            size = 16.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(16.dp))
        MssDivider()
        Spacer(Modifier.height(12.dp))
        if (imageBytes != null && imageBytes.isNotEmpty()) {
            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                MssBubbleImageAttachment(
                    bytes = imageBytes,
                    loading = false,
                    openFailed = openFailed,
                    contentDescription = authorName,
                    enabled = true,
                    ru = ru,
                    onClick = { onOpenPhoto(imageBytes) },
                    onRetry = {},
                    onOpenAsFile = {
                        val opened = opener(
                            PickedFile(
                                bytes = imageBytes,
                                name = imageName.ifBlank { "image" },
                                mimeType = imageMime.ifBlank { "image/jpeg" },
                            ),
                        )
                        openFailed = !opened
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        WireText(
            text = messageText,
            size = 15.sp,
            lineHeight = 19.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 42.dp)
                .padding(horizontal = 16.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .mssMenuViewPress()
                    .clickable(onClick = onReply),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Reply,
                    contentDescription = "Ответить",
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(16.dp),
                )
            }
            WireText(
                text = dateText,
                size = 13.sp,
                lineHeight = 14.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 7. Authentic MSS Message Input Bar & Picked Media Preview
//    (`messages_input_view.xml` + `picked_media_view.xml`)
// ---------------------------------------------------------------------------

@Composable
internal fun ChatReplyBar(
    senderName: String,
    text: String,
    onCancel: () -> Unit,
    isAttachmentItalic: Boolean = false,
    isFileAttachment: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface),
    ) {
        MssDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(start = 50.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(SiriusColors.Accent),
            )
            if (isFileAttachment) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SiriusColors.Ink.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.FileText,
                        contentDescription = null,
                        tint = SiriusColors.Ink.copy(alpha = 0.40f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                WireText(
                    text = senderName,
                    size = 14.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                androidx.compose.material3.Text(
                    text = text,
                    fontFamily = AppFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Normal,
                    fontStyle = if (isAttachmentItalic) FontStyle.Italic else FontStyle.Normal,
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
                    .size(32.dp)
                    .clip(CircleShape)
                    .mssMenuViewPress()
                    .clickable(onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.CloseFilled,
                    contentDescription = "Отменить ответ",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Exact `messages_input_view.xml` (`MessagesInputView`) + `picked_media_view.xml` (`PickedMediaView`):
 * - Top & bottom `MaterialDivider` (`1dp` `#E9EBEF`)
 * - Left `@id/pickMediaButton` (`icon_attachment_24` `24dp` paperclip, tint `#B1BAC6`)
 * - Borderless `@id/input` (`16sp/21sp`, `maxLines=3`, `paddingVertical=12dp`, hint `"Ваше сообщение"` @ `40%` ink)
 * - Right `@id/sendButton` (`icon_send_24` `24dp`, tinted `#356AFF` enabled / `#B1BAC6` disabled)
 * - Picked media strip (`56dp` `8dp`-radius image with `16dp` close badge, or `on_surface_02` `8dp` file card)
 * - Sending scrim overlay (`@id/inputProgress`: `#99FFFFFF` scrim + bottom-end `ExtraSmall` `20dp` spinner)
 */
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
    ru: Boolean = true,
    applyNavigationBarsPadding: Boolean = true,
) {
    val canSend = (draft.isNotBlank() || pendingAttachments.isNotEmpty() || pendingForward != null) && !sending
    val sendIconTint by animateColorAsState(
        targetValue = if (canSend) SiriusColors.Accent else SiriusColors.Outline,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "SendButtonTint",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SiriusColors.Surface)
            .then(if (applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier),
    ) {
        MssDivider()
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Pending Forward Preview (styled to match `messages_input_view.xml` reply banner)
                if (pendingForward != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(start = 50.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(SiriusColors.Accent),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            WireText(
                                text = if (ru) "Переслано от ${pendingForward.senderName}" else "Forwarded from ${pendingForward.senderName}",
                                size = 14.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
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
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress(enabled = !sending)
                                .clickable(enabled = !sending, onClick = onRemoveForward),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.CloseFilled,
                                contentDescription = if (ru) "Убрать" else "Remove",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Main Input Row (`@id/pickMediaButton` + borderless `@id/input` + `@id/sendButton`)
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
                            .clickable(
                                enabled = attachEnabled,
                                onClickLabel = if (ru) "Прикрепить файл" else "Attach media",
                                onClick = onAttach,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Attachment,
                            contentDescription = if (ru) "Прикрепить" else "Attach",
                            tint = if (attachEnabled) SiriusColors.Outline else SiriusColors.Outline.copy(alpha = 0.45f),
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
                                        color = SiriusColors.Ink.copy(alpha = 0.40f), // exact @color/on_surface_40
                                        letterSpacing = 0.sp,
                                        maxLines = 1,
                                        softWrap = false,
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
                            .alpha(if (sending) 0f else 1f)
                            .mssMenuViewPress(enabled = canSend)
                            .clickable(enabled = canSend, onClick = onSend),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.SendArrow,
                            contentDescription = if (ru) "Отправить" else "Send",
                            tint = sendIconTint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                // Exact `picked_media_view.xml` slot below `@id/input`
                if (pendingAttachments.isNotEmpty()) {
                    val onlySingleFile = pendingAttachments.size == 1 && !pendingAttachments.first().mime.startsWith("image/")
                    if (onlySingleFile) {
                        val file = pendingAttachments.first()
                        MssPickedFilePreviewCard(
                            attachment = file,
                            sending = sending,
                            ru = ru,
                            onRemove = { onRemoveAttachment(0) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 50.dp, end = 50.dp, bottom = 12.dp),
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 50.dp, end = 50.dp, bottom = 12.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            pendingAttachments.forEachIndexed { index, attachment ->
                                if (attachment.mime.startsWith("image/")) {
                                    val bitmap = rememberImageBitmap(attachment.bytes)
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(MssChatSpec.PickedMediaShape)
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
                                                .size(26.dp)
                                                .clickable(enabled = !sending) { onRemoveAttachment(index) }
                                                .padding(top = 2.dp, end = 2.dp),
                                            contentAlignment = Alignment.TopEnd,
                                        ) {
                                            Icon(
                                                imageVector = WireIcons.CloseFilled,
                                                contentDescription = if (ru) "Удалить" else "Remove",
                                                tint = Color.Unspecified,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                } else {
                                    MssPickedFilePreviewCard(
                                        attachment = attachment,
                                        sending = sending,
                                        ru = ru,
                                        onRemove = { onRemoveAttachment(index) },
                                        modifier = Modifier.width(204.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Exact `@id/inputProgress` overlay scrim (`#99FFFFFF` + bottom-end `ExtraSmall` `20dp` spinner)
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
                            .padding(end = 14.dp, bottom = 12.dp)
                            .size(20.dp),
                    )
                }
            }
        }
        MssDivider()
    }
}

@Composable
private fun MssPickedFilePreviewCard(
    attachment: PendingAttachment,
    sending: Boolean,
    ru: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(MssChatSpec.PickedMediaShape)
            .background(SiriusColors.Ink.copy(alpha = 0.02f)) // exact @color/on_surface_02
            .border(0.75.dp, SiriusColors.OutlineVariant, MssChatSpec.PickedMediaShape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(MssChatSpec.PickedMediaShape)
                .background(SiriusColors.Ink.copy(alpha = 0.10f)), // exact @color/on_surface_10
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.FileText,
                contentDescription = null,
                tint = SiriusColors.Ink.copy(alpha = 0.40f), // exact @color/on_surface_40
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            WireText(
                text = attachment.name.ifBlank { if (ru) "Файл" else "File" },
                size = 14.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WireText(
                text = formatFileSize(attachment.bytes.size.toLong(), ru = ru),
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
                .size(30.dp)
                .clip(CircleShape)
                .mssMenuViewPress(enabled = !sending)
                .clickable(enabled = !sending, onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.CloseCircle,
                contentDescription = if (ru) "Удалить" else "Remove",
                tint = Color.Unspecified,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 8. Authentic MSS Fullscreen Pinch-Zoom Image Viewer (`image_viewer.xml` + `MssZoomableImageOverlay`)
// ---------------------------------------------------------------------------

/**
 * Exact MSS fullscreen pinch-zoom image viewer (`image_viewer.xml` + `zoom_view.xml` + `MssZoomableImageOverlay`)
 * for `ByteArray` chat attachments (used by both `ChatDetailScreen` and `GroupChatScreen`):
 * - Pure `#000000` backdrop (`Theme.Eventicious.Viewer`) with `300ms` fade in/out.
 * - Pinch-to-zoom (`1x..4x`), pan clamped while zoomed, double-tap `2x` zoom (`500ms` `FastOutExtraSlowIn`),
 *   single-tap chrome toggle (`250ms`), and vertical swipe-to-dismiss when at `1x`.
 * - Top gradient bar (`#CC000000 -> transparent`) with Back (`←`), optional `#66000000` `12dp` caption pill,
 *   and bottom-end MSS `48dp` `+`/`-` zoom pill (`#D9FFFFFF`, `12dp` corners).
 */
@Composable
internal fun PhotoFullscreenDialog(
    bytes: ByteArray,
    onDismiss: () -> Unit,
    caption: String = "",
    ru: Boolean = true,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val touchSlop = LocalViewConfiguration.current.touchSlop
        val dismissThresholdPx = with(density) { 128.dp.toPx() }

        val transitionState = remember { MutableTransitionState(false) }
        LaunchedEffect(Unit) { transitionState.targetState = true }

        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        var dismissDragY by remember { mutableFloatStateOf(0f) }
        var transformAnimJob by remember { mutableStateOf<Job?>(null) }
        var viewportSize by remember { mutableStateOf(IntSize.Zero) }
        var showChrome by remember { mutableStateOf(true) }

        val bitmap = rememberImageBitmap(bytes)
        val imageAlpha by animateFloatAsState(
            targetValue = if (bitmap != null) 1f else 0f,
            animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
            label = "PhotoViewerBitmapAlpha",
        )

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
                val rawX = (centerX - focusOffset.x) * (clampedScale - 1f)
                val rawY = (centerY - focusOffset.y) * (clampedScale - 1f)
                clampOffset(rawX, rawY, clampedScale)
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
                    .pointerInput(bytes) {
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
                    .pointerInput(bytes, viewportSize) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var totalPanX = 0f
                            var totalPanY = 0f
                            var gestureMode = 0 // 0 = undecided, 1 = zoom/pan, 2 = vertical dismiss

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
                        contentDescription = if (ru) "Изображение" else "Image",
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

                // Exact `image_viewer.xml` @id/appbar (`toolbar_gradient_background.xml`: #CC000000 -> transparent)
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
                                    colors = listOf(MssChatSpec.ViewerToolbarGradientStart, Color.Transparent),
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

                // Exact `image_viewer.xml` @id/description pill (`#66000000`, `cornerRadius=12dp`)
                AnimatedVisibility(
                    visible = showChrome && caption.isNotBlank(),
                    enter = fadeIn(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                    exit = fadeOut(tween(MssMotion.ImageChromeFadeMs, easing = MssMotion.Standard)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 76.dp, bottom = 16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(MssShapes.Control)
                            .background(MssChatSpec.ViewerCaptionBg)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        WireText(
                            text = caption,
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = Color.White,
                            letterSpacing = 0.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Exact `zoom_view.xml` bottom-end 48dp +/- pill (`#D9FFFFFF`, `12dp` outer radii)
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
                    Column(
                        modifier = Modifier
                            .shadow(4.dp, MssShapes.Control)
                            .clip(MssShapes.Control)
                            .background(MssChatSpec.ZoomPillSurface),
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
                                contentDescription = if (ru) "Увеличить" else "Zoom in",
                                tint = MssChatSpec.ZoomPillInk,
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
                                    color = MssChatSpec.ZoomPillInk,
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
}

// ---------------------------------------------------------------------------
// 9. Overflow Menu & Pure-KMP Date / Formatting Helpers
// ---------------------------------------------------------------------------

@Composable
private fun ChatMenuButton(
    muted: Boolean,
    blocked: Boolean,
    ru: Boolean,
    onToggleMute: (() -> Unit)?,
    onClearChat: () -> Unit,
    onBlockOrUnblock: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val provider = remember(density) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val margin = with(density) { 12.dp.roundToPx() }
                val gap = with(density) { 6.dp.roundToPx() }
                val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
                val x = (anchorBounds.right - popupContentSize.width).coerceIn(margin, maxX)
                val maxY = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
                val y = (anchorBounds.bottom + gap).coerceAtMost(maxY)
                return IntOffset(x, y)
            }
        }
    }
    Box {
        MssTopBarActionButton(
            icon = WireIcons.MoreOptions,
            contentDescription = if (ru) "Меню чата" else "Chat menu",
            onClick = { open = true },
        )
        if (open) {
            Popup(
                popupPositionProvider = provider,
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    modifier = Modifier
                        .width(228.dp)
                        .shadow(10.dp, MssShapes.Control)
                        .clip(MssShapes.Control)
                        .background(SiriusColors.Surface)
                        .border(1.dp, SiriusColors.OutlineVariant, MssShapes.Control)
                        .padding(5.dp),
                ) {
                    if (onToggleMute != null) {
                        MessageMenuItem(
                            label = if (muted) {
                                if (ru) "Включить уведомления" else "Enable notifications"
                            } else {
                                if (ru) "Выключить уведомления" else "Disable notifications"
                            },
                        ) {
                            open = false
                            onToggleMute()
                        }
                    }
                    MessageMenuItem(if (ru) "Очистить чат" else "Clear chat") {
                        open = false
                        onClearChat()
                    }
                    MessageMenuItem(
                        label = if (blocked) {
                            if (ru) "Разблокировать" else "Unblock"
                        } else {
                            if (ru) "Заблокировать" else "Block"
                        },
                        danger = !blocked,
                    ) {
                        open = false
                        onBlockOrUnblock()
                    }
                }
            }
        }
    }
}

private fun isAttachmentPlaceholder(text: String): Boolean {
    val clean = text.trim().lowercase()
    return clean == "фото" ||
        clean == "изображение" ||
        clean == "файл" ||
        clean == "image" ||
        clean == "photo" ||
        clean == "file" ||
        clean == "вложение"
}

private fun formatFileSize(bytes: Long, ru: Boolean = true): String = when {
    bytes <= 0L -> if (ru) "Файл" else "File"
    bytes < 1024L -> if (ru) "$bytes Б" else "$bytes B"
    bytes < 1024L * 1024L -> if (ru) "${bytes / 1024L} КБ" else "${bytes / 1024L} KB"
    else -> {
        val tenths = (bytes * 10L) / (1024L * 1024L)
        if (ru) "${tenths / 10}.${tenths % 10} МБ" else "${tenths / 10}.${tenths % 10} MB"
    }
}

private fun formatMssChatListDate(iso: String, ru: Boolean): String {
    if (iso.isBlank()) return ""
    val date = isoMoscowDate(iso)
    val time = isoMoscowClock(iso)
    val today = currentMoscowDate()
    val yesterday = previousIsoDate(today)
    return when {
        date == today -> time
        date == yesterday -> if (ru) "Вчера" else "Yesterday"
        date.take(4) == today.take(4) -> formatDayMonth(date)
        else -> formatDayMonthYear(date)
    }
}

private fun formatMssDateDivider(
    dateIso: String,
    todayIso: String,
    yesterdayIso: String,
    ru: Boolean,
): String = when {
    dateIso == todayIso -> if (ru) "Сегодня" else "Today"
    dateIso == yesterdayIso -> if (ru) "Вчера" else "Yesterday"
    dateIso.take(4) == todayIso.take(4) -> formatDayMonth(dateIso)
    else -> formatDayMonthYear(dateIso)
}

/** Pure-Kotlin ISO date decrementer (`YYYY-MM-DD`) — zero `java.time` dependency. */
private fun previousIsoDate(isoDate: String): String {
    val parts = isoDate.take(10).split("-")
    if (parts.size != 3) return ""
    val year = parts[0].toIntOrNull() ?: return ""
    val month = parts[1].toIntOrNull() ?: return ""
    val day = parts[2].toIntOrNull() ?: return ""
    if (day > 1) {
        return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${(day - 1).toString().padStart(2, '0')}"
    }
    val prevYear = if (month == 1) year - 1 else year
    val prevMonth = if (month == 1) 12 else month - 1
    val daysInPrevMonth = when (prevMonth) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((prevYear % 4 == 0 && prevYear % 100 != 0) || (prevYear % 400 == 0)) 29 else 28
        else -> 30
    }
    return "${prevYear.toString().padStart(4, '0')}-${prevMonth.toString().padStart(2, '0')}-${daysInPrevMonth.toString().padStart(2, '0')}"
}
