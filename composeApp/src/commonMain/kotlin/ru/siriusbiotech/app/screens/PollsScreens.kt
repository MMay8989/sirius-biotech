package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAnimatedProgressBar
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssHourglassAnimation
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssRadii
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTabItem
import ru.siriusbiotech.app.design.MssTabRow
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.design.mssPopTransition
import ru.siriusbiotech.app.design.mssPushTransition
import ru.siriusbiotech.app.rememberRemoteBitmap
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// UI Models for Polls
// ---------------------------------------------------------------------------

data class PollOptionUi(
    val id: String,
    val label: String,
    val votes: Int,
    val isCorrect: Boolean? = null,
    val imageUrl: String? = null,
)

data class PollItemUi(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val sessionTitle: String? = null,
    val isLive: Boolean = false,
    val isClosed: Boolean = false,
    val options: List<PollOptionUi>,
    val selectedOptionId: String? = null,
    val isPending: Boolean = false,
    val allowRetake: Boolean = false,
    val imageUrl: String? = null,
    val isGraded: Boolean = false,
) {
    val totalVotes: Int get() = options.sumOf { it.votes.coerceAtLeast(0) }
    val hasVoted: Boolean get() = !selectedOptionId.isNullOrBlank()
    val isPendingState: Boolean get() = !hasVoted && !isClosed && (isPending || !isLive)
}

/**
 * P1-44: Never inject hardcoded demo polls with fabricated vote counts (whose IDs 404 on vote).
 * Kept for source compatibility with callers; always returns an empty list so live/empty states
 * reflect real backend polls.
 */
fun defaultSummitPolls(): List<PollItemUi> = emptyList()

// ---------------------------------------------------------------------------
// Exact MSS Poll Color Tokens & Vector Helpers (`res/values/colors.xml`, `td/`, `vd/`)
// ---------------------------------------------------------------------------

private object MssPollTokens {
    val canvas: Color get() = SiriusColors.Background
    val surface: Color get() = SiriusColors.Surface
    val onSurface: Color get() = SiriusColors.Ink
    val onSurfaceVariant: Color get() = SiriusColors.Muted
    val outline: Color get() = SiriusColors.Outline
    val outlineVariant: Color get() = SiriusColors.OutlineVariant
    val primary: Color get() = SiriusColors.Primary
    val tertiary: Color get() = SiriusColors.Green
    val tertiaryContainer: Color get() = SiriusColors.TertiaryContainer
    val onTertiaryContainer: Color get() = SiriusColors.OnTertiaryContainer
    val error: Color get() = SiriusColors.Danger
    val errorContainer: Color get() = SiriusColors.ErrorContainer
    val onErrorContainer: Color get() = SiriusColors.OnErrorContainer
    val sunflowerYellow: Color get() = SiriusColors.SunflowerYellow

    // `colorSurfaceContainerHighest` (#F2F3F5 light) / elevated pill surface in dark mode
    val optionIdleBg: Color
        get() = if (SiriusColors.isDark) SiriusColors.SurfaceContainerHigh else Color(0xFFF2F3F5)

    // `colorSurfaceVariant` (#E9EBEF light) — sticky headers, checked option bg, unselected bar fill
    val surfaceVariant: Color
        get() = if (SiriusColors.isDark) Color(0xFF2B3249) else Color(0xFFE9EBEF)

    val fullscreenScrim: Color = Color(0x40000000)

    val contentCardShape = MssShapes.ContentCardTop
    val resultCardShape = RoundedCornerShape(MssRadii.ContentCard)
    val optionShape = RoundedCornerShape(8.dp)
    val fullscreenBtnShape = RoundedCornerShape(6.dp)
}

/** Exact `res/drawable/icon_check_16.xml` (16x16 viewport). */
private val MssPollCheck16Icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "mss_poll_icon_check_16",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 16f,
        viewportHeight = 16f,
    ).apply {
        addPath(
            pathData = PathParser()
                .parsePathString(
                    "M14.943,3.724c0.52,0.52 0.52,1.365 0,1.885l-7.334,7.334" +
                        "c-0.52,0.52 -1.365,0.52 -1.885,0l-4,-4a1.333,1.333 0,1 1,1.885 -1.886" +
                        "l3.057,3.057 6.39,-6.39c0.522,-0.52 1.366,-0.52 1.887,0Z",
                )
                .toNodes(),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.White),
        )
    }.build()
}

/** Exact 5-state MSS option visual matrix (`GetQuestionsStateUseCase$OptionState`, `poll/state/d.java`). */
private enum class MssPollOptionState {
    NOT_CHECKED,
    CHECKED,
    CHECKED_RIGHT,
    CHECKED_WRONG,
    NOT_CHECKED_RIGHT,
}

private sealed interface PollRouteState {
    data object Directory : PollRouteState
    data class Taking(val pollId: String) : PollRouteState
    data class Pending(val pollId: String) : PollRouteState
    data class Completion(val pollId: String, val submittedOptionId: String) : PollRouteState
    data class Results(val pollId: String) : PollRouteState
}

private data class PendingVoteSubmission(
    val pollId: String,
    val optionId: String,
    val nonce: Int,
)

// ---------------------------------------------------------------------------
// Authentic MSS Polls Screen (`polls_view.xml` -> `poll_view.xml` ->
// `poll_completion.xml` -> `poll_results_view.xml`)
// ---------------------------------------------------------------------------

@Composable
fun PollsScreen(
    polls: List<PollItemUi> = emptyList(),
    onVote: (pollId: String, optionId: String) -> Unit = { _, _ -> },
    onBack: () -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    ru: Boolean = true,
    onVoteSubmit: (suspend (pollId: String, optionId: String) -> Boolean)? = null,
) {
    val latestPollsState = rememberUpdatedState(polls)
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Активные / Active, 1 = Завершенные / Completed
    var route by remember { mutableStateOf<PollRouteState>(PollRouteState.Directory) }
    var fullscreenImageUrl by remember { mutableStateOf<String?>(null) }
    var pendingVote by remember { mutableStateOf<PendingVoteSubmission?>(null) }
    var voteNonce by remember { mutableIntStateOf(0) }

    val navigateBackFromSubscreen = {
        pendingVote = null
        route = PollRouteState.Directory
    }

    PlatformBackHandler(enabled = fullscreenImageUrl != null || route !is PollRouteState.Directory) {
        if (fullscreenImageUrl != null) {
            fullscreenImageUrl = null
        } else {
            navigateBackFromSubscreen()
        }
    }

    // P1-55: Never jump directly to Completion before verifying that the authoritative polls state
    // accepted the vote (and did not immediately reject/roll back due to guest/offline/409/404/500).
    LaunchedEffect(pendingVote) {
        val pending = pendingVote ?: return@LaunchedEffect
        if (onVoteSubmit != null) return@LaunchedEffect
        delay(450L)
        val currentPoll = latestPollsState.value.firstOrNull { it.id == pending.pollId }
        if (currentPoll != null && currentPoll.hasVoted && currentPoll.selectedOptionId == pending.optionId) {
            pendingVote = null
            route = PollRouteState.Completion(
                pollId = pending.pollId,
                submittedOptionId = pending.optionId,
            )
        } else {
            pendingVote = null
        }
    }

    // P1-55: If a slow server failure (409/404/500) rolls back AppState.polls AFTER entering Completion,
    // immediately leave Completion so a false "Thank you for participating!" screen never persists.
    LaunchedEffect(route, polls) {
        val currentRoute = route
        if (currentRoute is PollRouteState.Completion) {
            val currentPoll = polls.firstOrNull { it.id == currentRoute.pollId }
            val confirmed = currentPoll != null &&
                currentPoll.hasVoted &&
                currentPoll.selectedOptionId == currentRoute.submittedOptionId
            if (!confirmed) {
                route = when {
                    currentPoll == null -> PollRouteState.Directory
                    currentPoll.isClosed -> PollRouteState.Results(currentPoll.id)
                    else -> PollRouteState.Taking(currentPoll.id)
                }
            }
        }
    }

    fun submitVote(pollId: String, optionId: String) {
        if (pendingVote != null) return
        val nextNonce = voteNonce + 1
        voteNonce = nextNonce
        pendingVote = PendingVoteSubmission(pollId = pollId, optionId = optionId, nonce = nextNonce)
        if (onVoteSubmit != null) {
            scope.launch {
                val ok = runCatching { onVoteSubmit(pollId, optionId) }.getOrDefault(false)
                if (pendingVote?.nonce == nextNonce) {
                    pendingVote = null
                    if (ok) {
                        route = PollRouteState.Completion(
                            pollId = pollId,
                            submittedOptionId = optionId,
                        )
                    }
                }
            }
        } else {
            onVote(pollId, optionId)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                when {
                    initialState is PollRouteState.Directory && targetState !is PollRouteState.Directory ->
                        mssPushTransition()
                    initialState !is PollRouteState.Directory && targetState is PollRouteState.Directory ->
                        mssPopTransition()
                    initialState is PollRouteState.Completion && targetState is PollRouteState.Results ->
                        mssPushTransition()
                    else ->
                        mssFadeTransition()
                }
            },
            label = "MssPollsRouteTransition",
        ) { currentRoute ->
            when (currentRoute) {
                PollRouteState.Directory -> {
                    PollsDirectoryView(
                        polls = polls,
                        selectedTab = selectedTab,
                        ru = ru,
                        onSelectTab = { selectedTab = it },
                        onOpenPoll = { poll ->
                            route = when {
                                poll.hasVoted || poll.isClosed -> PollRouteState.Results(poll.id)
                                poll.isPendingState -> PollRouteState.Pending(poll.id)
                                else -> PollRouteState.Taking(poll.id)
                            }
                        },
                        onBack = onBack,
                        refreshing = refreshing,
                        onRefresh = onRefresh,
                    )
                }

                is PollRouteState.Pending -> {
                    val poll = polls.firstOrNull { it.id == currentRoute.pollId }
                    PollPendingView(
                        title = poll?.title ?: if (ru) "Опрос" else "Poll",
                        ru = ru,
                        onBack = navigateBackFromSubscreen,
                    )
                }

                is PollRouteState.Taking -> {
                    val poll = polls.firstOrNull { it.id == currentRoute.pollId }
                    if (poll == null) {
                        PollEmptyUnavailableView(ru = ru, onBack = navigateBackFromSubscreen)
                    } else {
                        PollTakingView(
                            poll = poll,
                            submitting = pendingVote?.pollId == poll.id,
                            ru = ru,
                            onSubmitVote = { optionId ->
                                submitVote(poll.id, optionId)
                            },
                            onOpenImage = { fullscreenImageUrl = it },
                            onBack = navigateBackFromSubscreen,
                        )
                    }
                }

                is PollRouteState.Completion -> {
                    val poll = polls.firstOrNull { it.id == currentRoute.pollId }
                    val confirmed = poll != null &&
                        poll.hasVoted &&
                        poll.selectedOptionId == currentRoute.submittedOptionId
                    when {
                        poll == null -> PollEmptyUnavailableView(ru = ru, onBack = navigateBackFromSubscreen)
                        !confirmed && poll.isClosed -> PollResultsView(
                            poll = poll,
                            ru = ru,
                            onOpenImage = { fullscreenImageUrl = it },
                            onRetake = null,
                            onBack = navigateBackFromSubscreen,
                        )
                        !confirmed -> PollTakingView(
                            poll = poll,
                            submitting = pendingVote?.pollId == poll.id,
                            ru = ru,
                            onSubmitVote = { optionId -> submitVote(poll.id, optionId) },
                            onOpenImage = { fullscreenImageUrl = it },
                            onBack = navigateBackFromSubscreen,
                        )
                        else -> PollCompletionView(
                            poll = poll,
                            ru = ru,
                            onOpenResults = { route = PollRouteState.Results(poll.id) },
                            onContinue = {
                                selectedTab = 1
                                navigateBackFromSubscreen()
                            },
                            onRetake = if (poll.allowRetake && !poll.isClosed) {
                                { route = PollRouteState.Taking(poll.id) }
                            } else {
                                null
                            },
                            onBack = navigateBackFromSubscreen,
                        )
                    }
                }

                is PollRouteState.Results -> {
                    val poll = polls.firstOrNull { it.id == currentRoute.pollId }
                    if (poll == null) {
                        PollEmptyUnavailableView(ru = ru, onBack = navigateBackFromSubscreen)
                    } else {
                        PollResultsView(
                            poll = poll,
                            ru = ru,
                            onOpenImage = { fullscreenImageUrl = it },
                            onRetake = if (poll.allowRetake && !poll.isClosed) {
                                { route = PollRouteState.Taking(poll.id) }
                            } else {
                                null
                            },
                            onBack = navigateBackFromSubscreen,
                        )
                    }
                }
            }
        }

        // Exact MSS fullscreen image viewer overlay for poll screen / option images
        MssZoomableImageOverlay(
            imageUrl = fullscreenImageUrl,
            onDismiss = { fullscreenImageUrl = null },
        )
    }
}

// ---------------------------------------------------------------------------
// 1. Polls Directory (`polls_view.xml`, `polls_tab_view.xml`, `poll_item_view.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun PollsDirectoryView(
    polls: List<PollItemUi>,
    selectedTab: Int,
    ru: Boolean,
    onSelectTab: (Int) -> Unit,
    onOpenPoll: (PollItemUi) -> Unit,
    onBack: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
) {
    val availablePolls = remember(polls) {
        polls.filter { !it.hasVoted && !it.isClosed && !it.isPendingState }
    }
    val pendingPolls = remember(polls) {
        polls.filter { it.isPendingState }
    }
    val completedPolls = remember(polls) {
        polls.filter { it.hasVoted }
    }
    val missedPolls = remember(polls) {
        polls.filter { !it.hasVoted && it.isClosed }
    }

    val runningCount = availablePolls.size + pendingPolls.size
    val tabItems = remember(runningCount, ru) {
        listOf(
            MssTabItem(
                label = when {
                    runningCount > 0 && ru -> "Активные ($runningCount)"
                    runningCount > 0 -> "Active ($runningCount)"
                    ru -> "Активные"
                    else -> "Active"
                },
            ),
            MssTabItem(label = if (ru) "Завершенные" else "Completed"),
        )
    }

    val tab0Scroll = rememberScrollState()
    val tab1Scroll = rememberScrollState()
    val isScrolled = if (selectedTab == 0) tab0Scroll.value > 0 else tab1Scroll.value > 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = if (ru) "Опросы" else "Polls",
            onBack = onBack,
            scrolled = isScrolled,
        )

        // Exact MSS 2-tab layout (`polls_view.xml`: Активные (N) / Завершенные)
        MssTabRow(
            tabs = tabItems,
            selectedIndex = selectedTab,
            onSelect = onSelectTab,
        )

        Spacer(Modifier.height(8.dp))

        // Signature `Widget.Eventicious.ContentCard` (`polls_tab_view.xml`)
        MssPollContentCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            SwipeRefreshBox(
                refreshing = refreshing,
                onRefresh = onRefresh ?: {},
                modifier = Modifier.fillMaxSize(),
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = { mssFadeTransition() },
                    label = "MssPollsTabContent",
                    modifier = Modifier.fillMaxSize(),
                ) { tab ->
                    if (tab == 0) {
                        if (availablePolls.isEmpty() && pendingPolls.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(tab0Scroll)
                                    .navigationBarsPadding(),
                                contentAlignment = Alignment.Center,
                            ) {
                                MssEmptyState(
                                    message = if (ru) "Активных опросов пока нет" else "No active polls yet",
                                    icon = WireIcons.EmptyContent,
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(tab0Scroll)
                                    .navigationBarsPadding()
                                    .padding(bottom = 16.dp),
                            ) {
                                if (availablePolls.isNotEmpty()) {
                                    MssPollStickySectionHeader(title = if (ru) "Доступные" else "Available")
                                    availablePolls.forEachIndexed { idx, poll ->
                                        key(poll.id) {
                                            MssPollDirectoryRow(
                                                poll = poll,
                                                trailingIcon = WireIcons.ChevronRightSmall,
                                                onClick = { onOpenPoll(poll) },
                                            )
                                            if (idx < availablePolls.lastIndex || pendingPolls.isNotEmpty()) {
                                                MssDivider()
                                            }
                                        }
                                    }
                                }
                                if (pendingPolls.isNotEmpty()) {
                                    MssPollStickySectionHeader(title = if (ru) "Скоро начнутся" else "Coming soon")
                                    pendingPolls.forEachIndexed { idx, poll ->
                                        key(poll.id) {
                                            MssPollDirectoryRow(
                                                poll = poll,
                                                trailingIcon = WireIcons.Hourglass,
                                                onClick = { onOpenPoll(poll) },
                                            )
                                            if (idx < pendingPolls.lastIndex) {
                                                MssDivider()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        if (completedPolls.isEmpty() && missedPolls.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(tab1Scroll)
                                    .navigationBarsPadding(),
                                contentAlignment = Alignment.Center,
                            ) {
                                MssEmptyState(
                                    message = if (ru) "Завершённых опросов пока нет" else "No completed polls yet",
                                    icon = WireIcons.EmptyContent,
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(tab1Scroll)
                                    .navigationBarsPadding()
                                    .padding(bottom = 16.dp),
                            ) {
                                if (completedPolls.isNotEmpty()) {
                                    MssPollStickySectionHeader(title = if (ru) "Пройденные" else "Completed")
                                    completedPolls.forEachIndexed { idx, poll ->
                                        key(poll.id) {
                                            MssPollDirectoryRow(
                                                poll = poll,
                                                trailingIcon = null,
                                                onClick = { onOpenPoll(poll) },
                                            )
                                            if (idx < completedPolls.lastIndex || missedPolls.isNotEmpty()) {
                                                MssDivider()
                                            }
                                        }
                                    }
                                }
                                if (missedPolls.isNotEmpty()) {
                                    MssPollStickySectionHeader(title = if (ru) "Пропущенные" else "Missed")
                                    missedPolls.forEachIndexed { idx, poll ->
                                        key(poll.id) {
                                            MssPollDirectoryRow(
                                                poll = poll,
                                                trailingIcon = null,
                                                onClick = { onOpenPoll(poll) },
                                            )
                                            if (idx < missedPolls.lastIndex) {
                                                MssDivider()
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
}

/**
 * Exact MSS sticky section header (`polls/r.java` + `meetings/ui/list/i.java`):
 * `height = 36dp`, `background = colorSurfaceVariant (#E9EBEF)`, `paddingStart = 16dp`,
 * `14sp Medium` `colorOnSurface`.
 */
@Composable
private fun MssPollStickySectionHeader(title: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(MssPollTokens.surfaceVariant)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        WireText(
            text = title,
            size = 14.sp,
            lineHeight = 18.sp,
            weight = FontWeight.Medium,
            color = MssPollTokens.onSurface,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact `res/layout/poll_item_view.xml`:
 * `minHeight = 56dp`, `16sp / 21sp` `colorOnSurface`, `padding(start=16dp, vertical=12dp, end=8dp)`,
 * trailing `16dp` icon (`icon_chevron_16` / `icon_time_16`) tinted `colorOnSurfaceVariant` at `end=14dp`.
 */
@Composable
private fun MssPollDirectoryRow(
    poll: PollItemUi,
    trailingIcon: ImageVector?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(
                start = 16.dp,
                top = 12.dp,
                bottom = 12.dp,
                end = if (trailingIcon != null) 14.dp else 16.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = poll.title,
                size = 16.sp,
                lineHeight = 21.sp,
                weight = FontWeight.Normal,
                color = MssPollTokens.onSurface,
                letterSpacing = 0.sp,
            )
            val metaLine = poll.sessionTitle?.takeIf { it.isNotBlank() }
                ?: poll.subtitle.takeIf { it.isNotBlank() }
            if (!metaLine.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                WireText(
                    text = metaLine,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Normal,
                    color = MssPollTokens.onSurfaceVariant,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = MssPollTokens.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Poll Taking Screen (`poll_view.xml`, `poll_screen_title.xml`,
//    `poll_screen_image.xml`, `poll_option_*.xml`, `poll_question_result.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun PollTakingView(
    poll: PollItemUi,
    submitting: Boolean,
    ru: Boolean,
    onSubmitVote: (optionId: String) -> Unit,
    onOpenImage: (String) -> Unit,
    onBack: () -> Unit,
) {
    var draftSelectedId by remember(poll.id) { mutableStateOf(poll.selectedOptionId) }
    var gradedFeedbackShown by remember(poll.id) { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    val isGradedSubmitted = poll.isGraded && gradedFeedbackShown && !draftSelectedId.isNullOrBlank()
    val chosenOption = remember(poll.options, draftSelectedId) {
        poll.options.firstOrNull { it.id == draftSelectedId }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = if (ru) "Опрос" else "Poll",
            subtitle = poll.sessionTitle,
            onBack = onBack,
            scrolled = scrollState.value > 0,
        )

        Spacer(Modifier.height(1.dp))

        MssPollContentCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (poll.options.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    MssEmptyState(
                        message = if (ru) "Этот раздел ещё не заполнен" else "This section is not filled in yet",
                        icon = WireIcons.EmptyContent,
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // `RecyclerView#questions` (`poll/s.java` exact 16dp horizontal & 8dp option spacing)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .padding(horizontal = 16.dp),
                    ) {
                        // `poll_screen_title.xml`: 16sp Bold / 24sp, top=16dp, bottom=16dp
                        Spacer(Modifier.height(16.dp))
                        WireText(
                            text = poll.title,
                            size = 16.sp,
                            lineHeight = 24.sp,
                            weight = FontWeight.Bold,
                            color = MssPollTokens.onSurface,
                            letterSpacing = 0.sp,
                        )
                        if (poll.subtitle.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            WireText(
                                text = poll.subtitle,
                                size = 14.sp,
                                lineHeight = 20.sp,
                                color = MssPollTokens.onSurfaceVariant,
                                letterSpacing = 0.sp,
                            )
                        }
                        Spacer(Modifier.height(16.dp))

                        // Optional `poll_screen_image.xml` (16:9, 8dp corners, bottom-end fullscreen icon)
                        if (!poll.imageUrl.isNullOrBlank()) {
                            MssPollScreenImage(
                                imageUrl = poll.imageUrl,
                                ru = ru,
                                onOpenFullscreen = { onOpenImage(poll.imageUrl) },
                            )
                            Spacer(Modifier.height(12.dp))
                        }

                        // Options (`poll_option_text.xml` / `poll_option_image.xml` / `poll_option_text_image.xml`)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            poll.options.forEach { option ->
                                val isSelected = draftSelectedId == option.id
                                val optionState = resolvePollOptionState(
                                    selected = isSelected,
                                    graded = isGradedSubmitted,
                                    isCorrect = option.isCorrect,
                                )
                                MssPollSelectableOption(
                                    option = option,
                                    state = optionState,
                                    enabled = !submitting && !isGradedSubmitted,
                                    ru = ru,
                                    onSelect = { draftSelectedId = option.id },
                                    onOpenImage = onOpenImage,
                                )
                            }
                        }

                        // Optional `poll_question_result.xml` inline feedback banner for graded tests
                        AnimatedVisibility(
                            visible = isGradedSubmitted && chosenOption?.isCorrect != null,
                            enter = fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)),
                            exit = fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                        ) {
                            val accepted = chosenOption?.isCorrect == true
                            Column {
                                Spacer(Modifier.height(12.dp))
                                MssPollQuestionResultBanner(
                                    accepted = accepted,
                                    title = when {
                                        accepted && ru -> "Ответ засчитан"
                                        accepted -> "Answer accepted"
                                        ru -> "Ответ не засчитан"
                                        else -> "Answer not accepted"
                                    },
                                    summary = null,
                                    ru = ru,
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                    }

                    // Bottom `MaterialButton#continueButton` (`poll_view.xml`: marginHorizontal=12dp, bottom=16dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
                    ) {
                        val buttonText = when {
                            isGradedSubmitted && ru -> "Завершить"
                            isGradedSubmitted -> "Finish"
                            ru -> "Ответить"
                            else -> "Submit"
                        }
                        SiriusButton(
                            text = buttonText,
                            enabled = !draftSelectedId.isNullOrBlank() && !submitting,
                            loading = submitting,
                            onClick = {
                                val chosenId = draftSelectedId ?: return@SiriusButton
                                if (poll.isGraded && !gradedFeedbackShown && poll.options.any { it.isCorrect != null }) {
                                    gradedFeedbackShown = true
                                } else {
                                    onSubmitVote(chosenId)
                                }
                            },
                            height = 52.dp,
                        )
                    }
                }
            }
        }
    }
}

private fun resolvePollOptionState(
    selected: Boolean,
    graded: Boolean,
    isCorrect: Boolean?,
): MssPollOptionState = when {
    graded && selected && isCorrect == true -> MssPollOptionState.CHECKED_RIGHT
    graded && selected && isCorrect == false -> MssPollOptionState.CHECKED_WRONG
    graded && !selected && isCorrect == true -> MssPollOptionState.NOT_CHECKED_RIGHT
    selected -> MssPollOptionState.CHECKED
    else -> MssPollOptionState.NOT_CHECKED
}

/**
 * Exact `poll_option_text.xml`, `poll_option_image.xml`, and `poll_option_text_image.xml`
 * implementing the exact 5-state MSS visual matrix (`poll/state/d.java`, `td/m.java`, `td/f.java`, `td/l.java`).
 */
@Composable
private fun MssPollSelectableOption(
    option: PollOptionUi,
    state: MssPollOptionState,
    enabled: Boolean,
    ru: Boolean,
    onSelect: () -> Unit,
    onOpenImage: (String) -> Unit,
) {
    val hasImage = !option.imageUrl.isNullOrBlank()
    if (!hasImage) {
        // Exact `poll_option_text.xml` (`td/m.java`)
        val targetBg = when (state) {
            MssPollOptionState.NOT_CHECKED -> MssPollTokens.optionIdleBg
            MssPollOptionState.CHECKED -> MssPollTokens.surfaceVariant
            MssPollOptionState.CHECKED_RIGHT -> MssPollTokens.tertiaryContainer
            MssPollOptionState.CHECKED_WRONG -> MssPollTokens.errorContainer
            MssPollOptionState.NOT_CHECKED_RIGHT -> MssPollTokens.optionIdleBg
        }
        val targetTextColor = when (state) {
            MssPollOptionState.CHECKED_RIGHT -> MssPollTokens.onTertiaryContainer
            MssPollOptionState.CHECKED_WRONG -> MssPollTokens.onErrorContainer
            else -> MssPollTokens.onSurface
        }
        val trailingIcon: Pair<ImageVector, Color>? = when (state) {
            MssPollOptionState.NOT_CHECKED -> null
            MssPollOptionState.CHECKED -> MssPollCheck16Icon to MssPollTokens.primary
            MssPollOptionState.CHECKED_RIGHT -> MssPollCheck16Icon to MssPollTokens.tertiary
            MssPollOptionState.CHECKED_WRONG -> WireIcons.CloseBold to MssPollTokens.error
            MssPollOptionState.NOT_CHECKED_RIGHT -> MssPollCheck16Icon to MssPollTokens.outline
        }

        val animatedBg by animateColorAsState(
            targetValue = targetBg,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssPollOptionBg_${option.id}",
        )
        val animatedTextColor by animateColorAsState(
            targetValue = targetTextColor,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssPollOptionText_${option.id}",
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MssPollTokens.optionShape)
                .background(animatedBg)
                .mssMenuViewPress(enabled = enabled)
                .clickable(enabled = enabled, onClick = onSelect)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WireText(
                text = option.label,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = animatedTextColor,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
            AnimatedVisibility(
                visible = trailingIcon != null,
                enter = fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)) +
                    scaleIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard), initialScale = 0.72f),
                exit = fadeOut(tween(140, easing = MssMotion.Standard)) +
                    scaleOut(tween(140, easing = MssMotion.Standard), targetScale = 0.72f),
            ) {
                if (trailingIcon != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(12.dp))
                        Icon(
                            imageVector = trailingIcon.first,
                            contentDescription = null,
                            tint = trailingIcon.second,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    } else {
        // Exact `poll_option_image.xml` / `poll_option_text_image.xml` (`td/f.java`, `td/l.java`)
        val strokeColor = when (state) {
            MssPollOptionState.CHECKED -> MssPollTokens.primary
            MssPollOptionState.CHECKED_RIGHT -> MssPollTokens.tertiary
            MssPollOptionState.CHECKED_WRONG -> MssPollTokens.error
            else -> Color.Transparent
        }
        val badgeVector = when (state) {
            MssPollOptionState.NOT_CHECKED -> WireIcons.PollOptionNotChecked
            MssPollOptionState.CHECKED -> WireIcons.PollOptionChecked
            MssPollOptionState.CHECKED_RIGHT -> WireIcons.PollOptionCheckedCorrect
            MssPollOptionState.CHECKED_WRONG -> WireIcons.PollOptionCheckedWrong
            MssPollOptionState.NOT_CHECKED_RIGHT -> WireIcons.PollOptionNotCheckedCorrect
        }
        val animatedStroke by animateColorAsState(
            targetValue = strokeColor,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssPollImageOptionStroke_${option.id}",
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MssPollTokens.optionShape)
                .background(MssPollTokens.surfaceVariant)
                .then(
                    if (animatedStroke != Color.Transparent) {
                        Modifier.border(2.dp, animatedStroke, MssPollTokens.optionShape)
                    } else {
                        Modifier
                    },
                )
                .mssMenuViewPress(enabled = enabled)
                .clickable(enabled = enabled, onClick = onSelect),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MssPollTokens.surfaceVariant),
            ) {
                val bitmap = rememberRemoteBitmap(option.imageUrl.orEmpty())
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = option.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // Top-end 24x24dp vector badge (marginTop=10dp, marginEnd=10dp)
                Image(
                    imageVector = badgeVector,
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 10.dp)
                        .size(24.dp),
                )
                // Bottom-end `icon_fullscreen_background_48` + `icon_fullscreen_16`
                MssPollFullscreenButton(
                    ru = ru,
                    onClick = { option.imageUrl?.let(onOpenImage) },
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
            if (option.label.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MssPollTokens.optionIdleBg)
                        .padding(16.dp),
                ) {
                    WireText(
                        text = option.label,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = MssPollTokens.onSurface,
                        letterSpacing = 0.sp,
                    )
                }
            }
        }
    }
}

/**
 * Exact `res/layout/poll_screen_image.xml` / `poll_question_group_image.xml`:
 * `16:9` `8dp` rounded image on `colorSurfaceVariant` + bottom-end fullscreen trigger.
 */
@Composable
private fun MssPollScreenImage(
    imageUrl: String,
    ru: Boolean,
    onOpenFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(imageUrl)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(MssPollTokens.optionShape)
            .background(MssPollTokens.surfaceVariant)
            .clickable(onClick = onOpenFullscreen),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        MssPollFullscreenButton(
            ru = ru,
            onClick = onOpenFullscreen,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
}

/** Exact `icon_fullscreen_background_48` (8dp inset around 32x32dp `#40000000` 6dp-radius rect + `icon_fullscreen_16`). */
@Composable
private fun MssPollFullscreenButton(
    ru: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val outerSize = if (compact) 36.dp else 48.dp
    val boxSize = if (compact) 28.dp else 32.dp
    Box(
        modifier = modifier
            .size(outerSize)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(boxSize)
                .clip(MssPollTokens.fullscreenBtnShape)
                .background(MssPollTokens.fullscreenScrim),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.FullscreenSmall,
                contentDescription = if (ru) "На весь экран" else "Fullscreen",
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Exact `res/layout/poll_question_result.xml` (`sd/{a,b,c,d}.java`):
 * `8dp` radius, `6dp` padding, `colorTertiary` / `colorError` background,
 * leading `36x36dp` `poll_result_correct` / `poll_result_wrong`, white title & 80% summary.
 */
@Composable
private fun MssPollQuestionResultBanner(
    accepted: Boolean,
    title: String,
    summary: String?,
    ru: Boolean,
    onClose: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MssPollTokens.optionShape)
            .background(if (accepted) MssPollTokens.tertiary else MssPollTokens.error)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            imageVector = if (accepted) WireIcons.PollResultCorrect else WireIcons.PollResultWrong,
            contentDescription = null,
            modifier = Modifier.size(36.dp),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp, top = 2.dp, bottom = 2.dp),
        ) {
            WireText(
                text = title,
                size = 14.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Medium,
                color = Color.White,
                letterSpacing = 0.sp,
            )
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                WireText(
                    text = summary,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = Color.White.copy(alpha = 0.80f),
                    letterSpacing = 0.sp,
                )
            }
        }
        if (onClose != null) {
            Box(
                modifier = Modifier
                    .padding(end = 2.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = WireIcons.CloseFilled,
                    contentDescription = if (ru) "Закрыть" else "Close",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 3. Pending & Empty Unavailable States (`poll_view.xml`: `#pending` / `#empty`)
// ---------------------------------------------------------------------------

@Composable
private fun PollPendingView(
    title: String,
    ru: Boolean,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = if (ru) "Опрос" else "Poll",
            onBack = onBack,
        )
        Spacer(Modifier.height(1.dp))
        MssPollContentCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // Exact `unavailable_data_view.xml`: `raw/hourglass.json` (56dp) + 16dp gap + message
                MssHourglassAnimation(
                    tint = MssPollTokens.onSurfaceVariant,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(Modifier.height(16.dp))
                WireText(
                    text = title,
                    size = 16.sp,
                    lineHeight = 22.sp,
                    weight = FontWeight.Medium,
                    color = MssPollTokens.onSurface,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                WireText(
                    text = if (ru) {
                        "Этот раздел пока недоступен.\nЧтобы принять участие, вернитесь позже."
                    } else {
                        "This section is not available yet.\nPlease come back later to participate."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = MssPollTokens.onSurfaceVariant,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun PollEmptyUnavailableView(
    ru: Boolean,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = if (ru) "Опрос" else "Poll",
            onBack = onBack,
        )
        Spacer(Modifier.height(1.dp))
        MssPollContentCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                MssEmptyState(
                    message = if (ru) "Этот раздел ещё не заполнен" else "This section is not filled in yet",
                    icon = WireIcons.EmptyContent,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 4. Poll Completion Screen (`res/layout/poll_completion.xml`)
// ---------------------------------------------------------------------------

@Composable
private fun PollCompletionView(
    poll: PollItemUi,
    ru: Boolean,
    onOpenResults: () -> Unit,
    onContinue: () -> Unit,
    onRetake: (() -> Unit)?,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = if (ru) "Опрос" else "Poll",
            onBack = onBack,
        )
        Spacer(Modifier.height(1.dp))
        MssPollContentCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
            ) {
                // Centered ScrollView (`poll_completion.xml`: `poll_done_120` OR `#score` + 16dp + 20sp title + 8dp + 14sp summary)
                val chosenCorrect = poll.isGraded &&
                    poll.options.firstOrNull { it.id == poll.selectedOptionId }?.isCorrect == true
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (poll.isGraded && poll.options.any { it.isCorrect != null }) {
                        WireText(
                            text = if (ru) "Ваш результат:" else "Your score:",
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = MssPollTokens.onSurfaceVariant,
                            letterSpacing = 0.sp,
                            textAlign = TextAlign.Center,
                        )
                        WireText(
                            text = if (chosenCorrect) "100%" else "0%",
                            size = 60.sp,
                            lineHeight = 68.sp,
                            weight = FontWeight.Bold,
                            color = MssPollTokens.primary,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        Image(
                            imageVector = WireIcons.PollDone,
                            contentDescription = null,
                            modifier = Modifier.size(120.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    WireText(
                        text = when {
                            poll.isGraded && ru -> "Завершено"
                            poll.isGraded -> "Completed"
                            ru -> "Спасибо за участие!"
                            else -> "Thank you for participating!"
                        },
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = MssPollTokens.onSurface,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 26.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    WireText(
                        text = if (ru) {
                            "Ваш голос учтён · ${formatVotesCount(poll.totalVotes, ru = true)}"
                        } else {
                            "Your vote has been recorded · ${formatVotesCount(poll.totalVotes, ru = false)}"
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = MssPollTokens.onSurfaceVariant,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }

                // Bottom stacked CTAs (`poll_completion.xml`: marginHorizontal = 12dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SiriusButton(
                        text = if (ru) "Результаты" else "Results",
                        onClick = onOpenResults,
                        kind = SiriusButtonKind.Primary,
                        height = 52.dp,
                    )
                    SiriusButton(
                        text = if (ru) "Продолжить" else "Continue",
                        onClick = onContinue,
                        kind = SiriusButtonKind.Ghost,
                        height = 48.dp,
                    )
                    if (onRetake != null) {
                        SiriusButton(
                            text = if (ru) "Пройти еще раз" else "Take again",
                            onClick = onRetake,
                            kind = SiriusButtonKind.Ghost,
                            height = 48.dp,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 5. Poll Results Screen (`poll_results_view.xml`, `poll_result_question.xml`,
//    `poll_result_question_text_image_option.xml` + `MssAnimatedProgressBar`)
// ---------------------------------------------------------------------------

@Composable
private fun PollResultsView(
    poll: PollItemUi,
    ru: Boolean,
    onOpenImage: (String) -> Unit,
    onRetake: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val totalVotes = poll.totalVotes
    val chosenOption = remember(poll.options, poll.selectedOptionId) {
        poll.options.firstOrNull { it.id == poll.selectedOptionId }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = if (ru) "Результаты" else "Results",
            subtitle = poll.sessionTitle,
            onBack = onBack,
            scrolled = scrollState.value > 0,
        )

        if (poll.options.isEmpty()) {
            Spacer(Modifier.height(1.dp))
            MssPollContentCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    MssEmptyState(
                        message = if (ru) "Нет результатов для отображения" else "No results to display",
                        icon = WireIcons.EmptyContent,
                    )
                }
            }
        } else {
            // Exact `poll_results_view.xml`: paddingHorizontal=10dp, paddingBottom=10dp, 4dp card gap
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Exact `poll_result_question.xml` top-level card (6dp radius, 14dp H / 12dp V padding)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (!SiriusColors.isDark) {
                                Modifier.shadow(MssElevation.ContentCard, MssPollTokens.resultCardShape)
                            } else {
                                Modifier
                            },
                        )
                        .clip(MssPollTokens.resultCardShape)
                        .background(MssPollTokens.surface)
                        .border(1.dp, MssPollTokens.outlineVariant, MssPollTokens.resultCardShape)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    // `#text`: 16sp Bold / 24sp
                    WireText(
                        text = poll.title,
                        size = 16.sp,
                        lineHeight = 24.sp,
                        weight = FontWeight.Bold,
                        color = MssPollTokens.onSurface,
                        letterSpacing = 0.sp,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val meta = buildString {
                            append(formatVotesCount(totalVotes, ru = ru))
                            if (poll.hasVoted) append(if (ru) " · Голос учтён" else " · Vote recorded")
                            else if (poll.isClosed) append(if (ru) " · Завершён" else " · Closed")
                        }
                        WireText(
                            text = meta,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            color = if (poll.hasVoted) MssPollTokens.onTertiaryContainer else MssPollTokens.onSurfaceVariant,
                            letterSpacing = 0.sp,
                        )
                    }

                    // Optional `#imageCard` (16:9, 8dp corners, marginTop=12dp)
                    if (!poll.imageUrl.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        MssPollScreenImage(
                            imageUrl = poll.imageUrl,
                            ru = ru,
                            onOpenFullscreen = { onOpenImage(poll.imageUrl) },
                        )
                    }

                    // `#optionsList` (marginTop=12dp, 8dp spacing between options)
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        poll.options.forEachIndexed { index, option ->
                            val selected = poll.selectedOptionId == option.id
                            val fraction = if (totalVotes > 0) {
                                (option.votes.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            MssPollResultOptionRow(
                                option = option,
                                fraction = fraction,
                                selected = selected,
                                graded = poll.isGraded,
                                revealIndex = index,
                                ru = ru,
                                onOpenImage = onOpenImage,
                            )
                        }
                    }

                    // Optional `poll_question_result.xml` inline banner for graded polls
                    if (poll.isGraded && chosenOption?.isCorrect != null) {
                        Spacer(Modifier.height(8.dp))
                        val accepted = chosenOption.isCorrect
                        MssPollQuestionResultBanner(
                            accepted = accepted,
                            title = when {
                                accepted && ru -> "Ответ засчитан"
                                accepted -> "Answer accepted"
                                ru -> "Ответ не засчитан"
                                else -> "Answer not accepted"
                            },
                            summary = null,
                            ru = ru,
                        )
                    }
                }

                if (onRetake != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MssPollTokens.resultCardShape)
                            .background(MssPollTokens.surface)
                            .border(1.dp, MssPollTokens.outlineVariant, MssPollTokens.resultCardShape)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        SiriusButton(
                            text = if (ru) "Пройти еще раз" else "Take again",
                            onClick = onRetake,
                            kind = SiriusButtonKind.Ghost,
                            height = 48.dp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Exact `poll_result_question_text_image_option.xml` (`vd/o.java`, `results/b.java`)
 * enhanced with `MssAnimatedProgressBar` and smooth staggered fill animation.
 */
@Composable
private fun MssPollResultOptionRow(
    option: PollOptionUi,
    fraction: Float,
    selected: Boolean,
    graded: Boolean,
    revealIndex: Int,
    ru: Boolean,
    onOpenImage: (String) -> Unit,
) {
    var revealed by remember(option.id) { mutableStateOf(false) }
    LaunchedEffect(option.id, fraction) {
        if (!revealed) {
            delay((revealIndex.coerceIn(0, 8) * 45L))
            revealed = true
        }
    }

    val targetFraction = if (revealed) fraction.coerceIn(0f, 1f) else 0f
    val animatedFillFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(
            durationMillis = MssMotion.ProgressAnimateMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        label = "MssPollResultPercentFill_${option.id}",
    )
    val targetPercent = (fraction * 100f).roundToInt().coerceIn(0, 100)
    val animatedPercent by animateIntAsState(
        targetValue = if (revealed) targetPercent else 0,
        animationSpec = tween(
            durationMillis = MssMotion.ProgressAnimateMs,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        label = "MssPollResultPercentText_${option.id}",
    )

    // Exact `results/b.java` 5-state color & icon matrix
    val isRight = option.isCorrect == true
    val isWrong = option.isCorrect == false
    val containerBg: Color
    val percentFillColor: Color
    val textColor: Color
    val progressFillColor: Color
    val progressTrackColor: Color
    val answerIcon: Pair<ImageVector, Color>?

    when {
        graded && selected && isRight -> {
            containerBg = MssPollTokens.tertiaryContainer
            percentFillColor = MssPollTokens.tertiary.copy(alpha = 0.14f)
            textColor = MssPollTokens.onTertiaryContainer
            progressFillColor = MssPollTokens.tertiary
            progressTrackColor = MssPollTokens.tertiary.copy(alpha = 0.16f)
            answerIcon = MssPollCheck16Icon to MssPollTokens.onTertiaryContainer
        }
        graded && selected && isWrong -> {
            containerBg = MssPollTokens.errorContainer
            percentFillColor = MssPollTokens.error.copy(alpha = 0.14f)
            textColor = MssPollTokens.onErrorContainer
            progressFillColor = MssPollTokens.error
            progressTrackColor = MssPollTokens.error.copy(alpha = 0.16f)
            answerIcon = WireIcons.CloseBold to MssPollTokens.onErrorContainer
        }
        graded && !selected && isRight -> {
            containerBg = MssPollTokens.optionIdleBg
            percentFillColor = MssPollTokens.surfaceVariant
            textColor = MssPollTokens.onSurface
            progressFillColor = MssPollTokens.outline
            progressTrackColor = MssPollTokens.outlineVariant
            answerIcon = MssPollCheck16Icon to MssPollTokens.outline
        }
        selected -> {
            containerBg = MssPollTokens.primary.copy(alpha = 0.10f)
            percentFillColor = MssPollTokens.primary.copy(alpha = 0.12f)
            textColor = MssPollTokens.primary
            progressFillColor = MssPollTokens.primary
            progressTrackColor = MssPollTokens.primary.copy(alpha = 0.16f)
            answerIcon = MssPollCheck16Icon to MssPollTokens.primary
        }
        else -> {
            containerBg = MssPollTokens.optionIdleBg
            percentFillColor = MssPollTokens.surfaceVariant
            textColor = MssPollTokens.onSurface
            progressFillColor = MssPollTokens.outline
            progressTrackColor = MssPollTokens.outlineVariant
            answerIcon = null
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!option.imageUrl.isNullOrBlank()) Modifier.height(IntrinsicSize.Min) else Modifier)
            .clip(MssPollTokens.optionShape)
            .background(containerBg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Optional left 20% thumbnail (`poll_result_question_text_image_option.xml` `#imageLayout`)
        if (!option.imageUrl.isNullOrBlank()) {
            val bitmap = rememberRemoteBitmap(option.imageUrl)
            Box(
                modifier = Modifier
                    .weight(0.20f)
                    .fillMaxHeight()
                    .defaultMinSize(minHeight = 64.dp)
                    .background(MssPollTokens.surfaceVariant)
                    .clickable { onOpenImage(option.imageUrl) },
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = option.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                MssPollFullscreenButton(
                    ru = ru,
                    onClick = { onOpenImage(option.imageUrl) },
                    compact = true,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        }

        // Right `#content` container with start-aligned `#percentFill` + text + icon + percent + `MssAnimatedProgressBar`
        Box(
            modifier = Modifier
                .weight(if (!option.imageUrl.isNullOrBlank()) 0.80f else 1f)
                .drawBehind {
                    val widthPx = size.width * animatedFillFraction.coerceIn(0f, 1f)
                    if (widthPx > 0.5f) {
                        drawRect(
                            color = percentFillColor,
                            size = Size(width = widthPx, height = size.height),
                        )
                    }
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        text = option.label,
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        color = textColor,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    // Reserve consistent 16dp alignment column matching `vd/o.java` (`INVISIBLE` when null)
                    Box(
                        modifier = Modifier.size(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (answerIcon != null) {
                            Icon(
                                imageVector = answerIcon.first,
                                contentDescription = null,
                                tint = answerIcon.second,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    WireText(
                        text = "$animatedPercent%",
                        size = 14.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.Medium,
                        color = if (selected) textColor else MssPollTokens.onSurface,
                        letterSpacing = 0.sp,
                        softWrap = false,
                        modifier = Modifier.defaultMinSize(minWidth = 34.dp),
                        textAlign = TextAlign.End,
                    )
                }
                Spacer(Modifier.height(8.dp))
                MssAnimatedProgressBar(
                    progress = targetFraction,
                    trackColor = progressTrackColor,
                    fillColor = progressFillColor,
                    modifier = Modifier.height(4.dp),
                )
            }
        }
    }
}

/**
 * Exact `Widget.Eventicious.ContentCard` wrapper:
 * `10dp` horizontal margin, top `6dp` rounded corners, `1dp` shadow elevation, `#FFFFFF` surface.
 */
@Composable
private fun MssPollContentCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .padding(horizontal = AppSpacing.contentCardMarginH)
            .then(
                if (!SiriusColors.isDark) {
                    Modifier.shadow(MssElevation.ContentCard, MssPollTokens.contentCardShape)
                } else {
                    Modifier
                },
            )
            .clip(MssPollTokens.contentCardShape)
            .background(MssPollTokens.surface)
            .border(1.dp, MssPollTokens.outlineVariant, MssPollTokens.contentCardShape),
        content = content,
    )
}

private fun formatVotesCount(count: Int, ru: Boolean = true): String {
    if (!ru) {
        return if (count == 1) "1 vote" else "$count votes"
    }
    val mod100 = count % 100
    val mod10 = count % 10
    val noun = when {
        mod100 in 11..14 -> "голосов"
        mod10 == 1 -> "голос"
        mod10 in 2..4 -> "голоса"
        else -> "голосов"
    }
    return "$count $noun"
}
