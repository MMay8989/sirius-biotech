package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAnimatedProgressBar
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssFilterChip
import ru.siriusbiotech.app.design.MssHourglassAnimation
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssRadii
import ru.siriusbiotech.app.design.MssSectionCard
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTabItem
import ru.siriusbiotech.app.design.MssTabRow
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireCheckbox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.design.mssPopTransition
import ru.siriusbiotech.app.design.mssPushTransition
import ru.siriusbiotech.app.rememberRemoteBitmap
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// UI Models for Polls, Session Ratings & Q&A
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

data class SessionQuestionUi(
    val id: String,
    val authorName: String,
    val text: String,
    val createdAtLabel: String = "Только что",
    val upvotes: Int = 0,
    val upvotedByMe: Boolean = false,
    val isAnonymous: Boolean = false,
    val answered: Boolean = false,
)

fun defaultSummitPolls(): List<PollItemUi> = listOf(
    PollItemUi(
        id = "poll-plenary-modality-2027",
        title = "Какая терапевтическая платформа даст главный прорыв в РФ к 2030 году?",
        subtitle = "Интерактивное голосование пленарной сессии открытия",
        sessionTitle = "Пленарное заседание · Зал пленарных заседаний",
        isLive = true,
        options = listOf(
            PollOptionUi("opt-rna", "мРНК и таргетные липидные наночастицы (LNP)", 64),
            PollOptionUi("opt-adc", "Конъюгаты антитело-лекарство (ADC) и биспецифики", 51),
            PollOptionUi("opt-cgt", "Генная терапия (AAV / CRISPR) и CAR-T", 43),
            PollOptionUi("opt-ai-sm", "Малые молекулы, спроектированные с ИИ", 29),
        ),
    ),
    PollItemUi(
        id = "poll-bottleneck-2027",
        title = "Главное узкое место при переходе биотех-проекта из доклиники в первую фазу клиники?",
        subtitle = "Трек «Партнёрства, клиника и регуляторика»",
        sessionTitle = "Зал №6 «Лиганд»",
        isLive = true,
        options = listOf(
            PollOptionUi("opt-gmp", "Доступ к производственным площадкам и масштабированию выпуска", 48),
            PollOptionUi("opt-capital", "Нехватка венчурного капитала на ранних стадиях", 39),
            PollOptionUi("opt-reg", "Регуляторная стратегия и регистрационное досье", 24),
            PollOptionUi("opt-cro", "Сроки доклинических исследований и биоаналитики", 19),
        ),
    ),
    PollItemUi(
        id = "poll-day2-wrapup-2027",
        title = "Итоги второго дня: какие форматы партнёринга принесли максимум контактов?",
        subtitle = "Откроется после закрытия треков второго дня Саммита",
        sessionTitle = "Зал пленарных заседаний",
        isLive = false,
        isPending = true,
        options = listOf(
            PollOptionUi("opt-1to1", "Индивидуальные 1:1 слоты с фарм-компаниями", 0),
            PollOptionUi("opt-pitch", "Питч-сессии биотех-стартапов", 0),
            PollOptionUi("opt-roundtable", "Тематические круглые столы по регуляторике", 0),
        ),
    ),
    PollItemUi(
        id = "poll-day1-format",
        title = "Какой формат нетворкинга на Саммите для вас наиболее продуктивен?",
        subtitle = "Обратная связь для организаторов Сириус.Биотех 2027",
        isLive = false,
        isClosed = true,
        selectedOptionId = "opt-15min",
        options = listOf(
            PollOptionUi("opt-15min", "15-минутные 1:1 слоты в зоне партнёринга", 92),
            PollOptionUi("opt-booth", "Встречи у стендов компаний на 2-м этаже", 38),
            PollOptionUi("opt-poster", "Обсуждения в постерной зоне после докладов", 31),
        ),
    ),
)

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
    data class Completion(val pollId: String) : PollRouteState
    data class Results(val pollId: String) : PollRouteState
}

// ---------------------------------------------------------------------------
// Authentic MSS Polls Screen (`polls_view.xml` -> `poll_view.xml` ->
// `poll_completion.xml` -> `poll_results_view.xml`)
// ---------------------------------------------------------------------------

@Composable
fun PollsScreen(
    polls: List<PollItemUi> = defaultSummitPolls(),
    onVote: (pollId: String, optionId: String) -> Unit = { _, _ -> },
    onBack: () -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
) {
    var localPolls by remember(polls) { mutableStateOf(polls) }
    LaunchedEffect(polls, refreshing) {
        if (!refreshing && localPolls != polls) {
            localPolls = polls
        }
    }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Активные, 1 = Завершенные
    var route by remember { mutableStateOf<PollRouteState>(PollRouteState.Directory) }
    var fullscreenImageUrl by remember { mutableStateOf<String?>(null) }

    val navigateBackFromSubscreen = {
        route = PollRouteState.Directory
    }

    PlatformBackHandler(enabled = fullscreenImageUrl != null || route !is PollRouteState.Directory) {
        if (fullscreenImageUrl != null) {
            fullscreenImageUrl = null
        } else {
            navigateBackFromSubscreen()
        }
    }

    fun applyLocalVote(pollId: String, optionId: String) {
        localPolls = localPolls.map { item ->
            if (item.id != pollId) {
                item
            } else {
                val previousSelected = item.selectedOptionId
                val updatedOptions = item.options.map { opt ->
                    when {
                        previousSelected == optionId -> opt
                        opt.id == optionId -> opt.copy(votes = opt.votes + 1)
                        opt.id == previousSelected -> opt.copy(votes = (opt.votes - 1).coerceAtLeast(0))
                        else -> opt
                    }
                }
                item.copy(
                    selectedOptionId = optionId,
                    options = updatedOptions,
                )
            }
        }
        onVote(pollId, optionId)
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
                        polls = localPolls,
                        selectedTab = selectedTab,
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
                    val poll = localPolls.firstOrNull { it.id == currentRoute.pollId }
                    PollPendingView(
                        title = poll?.title ?: "Опрос",
                        onBack = navigateBackFromSubscreen,
                    )
                }

                is PollRouteState.Taking -> {
                    val poll = localPolls.firstOrNull { it.id == currentRoute.pollId }
                    if (poll == null) {
                        PollEmptyUnavailableView(onBack = navigateBackFromSubscreen)
                    } else {
                        PollTakingView(
                            poll = poll,
                            onSubmitVote = { optionId ->
                                applyLocalVote(poll.id, optionId)
                                route = PollRouteState.Completion(poll.id)
                            },
                            onOpenImage = { fullscreenImageUrl = it },
                            onBack = navigateBackFromSubscreen,
                        )
                    }
                }

                is PollRouteState.Completion -> {
                    val poll = localPolls.firstOrNull { it.id == currentRoute.pollId }
                    if (poll == null) {
                        PollEmptyUnavailableView(onBack = navigateBackFromSubscreen)
                    } else {
                        PollCompletionView(
                            poll = poll,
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
                    val poll = localPolls.firstOrNull { it.id == currentRoute.pollId }
                    if (poll == null) {
                        PollEmptyUnavailableView(onBack = navigateBackFromSubscreen)
                    } else {
                        PollResultsView(
                            poll = poll,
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
    val tabItems = remember(runningCount) {
        listOf(
            MssTabItem(
                label = if (runningCount > 0) "Активные ($runningCount)" else "Активные",
            ),
            MssTabItem(label = "Завершенные"),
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
            title = "Опросы",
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
                                    message = "Нет результатов для отображения",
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
                                    MssPollStickySectionHeader(title = "Доступные")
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
                                    MssPollStickySectionHeader(title = "Скоро начнутся")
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
                                    message = "Нет результатов для отображения",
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
                                    MssPollStickySectionHeader(title = "Пройденные")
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
                                    MssPollStickySectionHeader(title = "Пропущенные")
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
    onSubmitVote: (optionId: String) -> Unit,
    onOpenImage: (String) -> Unit,
    onBack: () -> Unit,
) {
    var draftSelectedId by remember(poll.id) { mutableStateOf(poll.selectedOptionId) }
    var submitting by remember(poll.id) { mutableStateOf(false) }
    var gradedFeedbackShown by remember(poll.id) { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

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
            title = "Опрос",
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
                        message = "Этот раздел ещё не заполнен",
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
                                    title = if (accepted) "Ответ засчитан" else "Ответ не засчитан",
                                    summary = null,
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
                            isGradedSubmitted -> "Завершить"
                            poll.isGraded -> "Ответить"
                            else -> "Ответить"
                        }
                        SiriusButton(
                            text = buttonText,
                            enabled = !draftSelectedId.isNullOrBlank(),
                            loading = submitting,
                            onClick = {
                                val chosenId = draftSelectedId ?: return@SiriusButton
                                if (poll.isGraded && !gradedFeedbackShown && poll.options.any { it.isCorrect != null }) {
                                    gradedFeedbackShown = true
                                } else {
                                    submitting = true
                                    scope.launch {
                                        delay(220L)
                                        submitting = false
                                        onSubmitVote(chosenId)
                                    }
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
            onClick = onOpenFullscreen,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
}

/** Exact `icon_fullscreen_background_48` (8dp inset around 32x32dp `#40000000` 6dp-radius rect + `icon_fullscreen_16`). */
@Composable
private fun MssPollFullscreenButton(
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
                contentDescription = "На весь экран",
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
                    contentDescription = "Закрыть",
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
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = "Опрос",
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
                    text = "Этот раздел пока недоступен.\nЧтобы принять участие, вернитесь позже.",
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
private fun PollEmptyUnavailableView(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MssPollTokens.canvas),
    ) {
        MssTopBar(
            title = "Опрос",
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
                    message = "Этот раздел ещё не заполнен",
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
            title = "Опрос",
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
                            text = "Ваш результат:",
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
                        text = if (poll.isGraded) "Завершено" else "Спасибо за участие!",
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
                        text = "Ваш голос учтён · ${formatVotesCount(poll.totalVotes)}",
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
                        text = "Результаты",
                        onClick = onOpenResults,
                        kind = SiriusButtonKind.Primary,
                        height = 52.dp,
                    )
                    SiriusButton(
                        text = "Продолжить",
                        onClick = onContinue,
                        kind = SiriusButtonKind.Ghost,
                        height = 48.dp,
                    )
                    if (onRetake != null) {
                        SiriusButton(
                            text = "Пройти еще раз",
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
            title = "Результаты",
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
                        message = "Нет результатов для отображения",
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
                            append(formatVotesCount(totalVotes))
                            if (poll.hasVoted) append(" · Голос учтён")
                            else if (poll.isClosed) append(" · Завершён")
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
                            title = if (accepted) "Ответ засчитан" else "Ответ не засчитан",
                            summary = null,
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
                            text = "Пройти еще раз",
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

// ---------------------------------------------------------------------------
// Reusable Inline Live Poll Card (MSS `poll_option_text.xml` -> Smooth
// Vote-to-Results Transition into `poll_result_question_text_image_option.xml`
// + `MssAnimatedProgressBar`)
// ---------------------------------------------------------------------------

@Composable
fun LivePollCard(
    poll: PollItemUi,
    onVote: (optionId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showResults = poll.hasVoted || poll.isClosed
    val totalVotes = poll.totalVotes
    var draftSelectedId by remember(poll.id, poll.selectedOptionId) { mutableStateOf(poll.selectedOptionId) }
    var submitting by remember(poll.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    MssSectionCard(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        shape = MssPollTokens.resultCardShape,
    ) {
        if (!poll.sessionTitle.isNullOrBlank()) {
            WireText(
                text = poll.sessionTitle,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = MssPollTokens.onSurfaceVariant,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
        }

        // `poll_screen_title.xml` / `poll_result_question.xml`
        WireText(
            text = poll.title,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Bold,
            color = MssPollTokens.onSurface,
            letterSpacing = 0.sp,
        )

        if (poll.subtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            WireText(
                text = poll.subtitle,
                size = 13.sp,
                lineHeight = 18.sp,
                color = MssPollTokens.onSurfaceVariant,
                letterSpacing = 0.sp,
            )
        }

        Spacer(Modifier.height(12.dp))

        // Smooth MSS `300ms` vote-to-results crossfade
        AnimatedContent(
            targetState = showResults,
            transitionSpec = { mssFadeTransition() },
            label = "MssLivePollVoteToResults_${poll.id}",
        ) { resultsVisible ->
            if (!resultsVisible) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    poll.options.forEach { option ->
                        val state = if (draftSelectedId == option.id) {
                            MssPollOptionState.CHECKED
                        } else {
                            MssPollOptionState.NOT_CHECKED
                        }
                        MssPollSelectableOption(
                            option = option,
                            state = state,
                            enabled = !submitting && !poll.isPending,
                            onSelect = { draftSelectedId = option.id },
                            onOpenImage = {},
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    SiriusButton(
                        text = "Ответить",
                        enabled = !draftSelectedId.isNullOrBlank() && !poll.isPending,
                        loading = submitting,
                        onClick = {
                            val chosen = draftSelectedId ?: return@SiriusButton
                            submitting = true
                            scope.launch {
                                delay(200L)
                                submitting = false
                                onVote(chosen)
                            }
                        },
                        height = 48.dp,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    poll.options.forEachIndexed { idx, option ->
                        val fraction = if (totalVotes > 0) {
                            (option.votes.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        MssPollResultOptionRow(
                            option = option,
                            fraction = fraction,
                            selected = poll.selectedOptionId == option.id,
                            graded = poll.isGraded,
                            revealIndex = idx,
                            onOpenImage = {},
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    WireText(
                        text = if (poll.hasVoted) {
                            "Голос учтён · ${formatVotesCount(totalVotes)}"
                        } else {
                            "Завершён · ${formatVotesCount(totalVotes)}"
                        },
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = if (poll.hasVoted) MssPollTokens.onTertiaryContainer else MssPollTokens.onSurfaceVariant,
                        letterSpacing = 0.sp,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Reusable Session Rating (`poll_question_rating.xml` + `RatingView.java` +
// `poll_result_rating_question.xml` + `poll_question_text.xml`) & Q&A Section
// ---------------------------------------------------------------------------

@Composable
fun SessionQaAndRatingSection(
    sessionId: String,
    initialRating: Int = 0,
    averageRating: Float? = null,
    ratingsCount: Int = 0,
    initialQuestions: List<SessionQuestionUi> = emptyList(),
    currentUserName: String = "Вы",
    onSubmitRating: (sessionId: String, rating: Int, comment: String) -> Unit = { _, _, _ -> },
    onSubmitQuestion: (sessionId: String, text: String, anonymous: Boolean) -> Unit = { _, _, _ -> },
    onToggleUpvote: (sessionId: String, questionId: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    var selectedStars by remember(sessionId, initialRating) { mutableIntStateOf(initialRating.coerceIn(0, 5)) }
    var ratingComment by remember(sessionId) { mutableStateOf("") }
    var ratingSubmitted by remember(sessionId, initialRating) { mutableStateOf(initialRating in 1..5) }

    var questions by remember(sessionId, initialQuestions) { mutableStateOf(initialQuestions) }
    var draftQuestion by remember(sessionId) { mutableStateOf("") }
    var askAnonymously by remember(sessionId) { mutableStateOf(false) }
    var sortByPopular by remember(sessionId) { mutableStateOf(true) }

    val orderedQuestions = remember(questions, sortByPopular) {
        if (sortByPopular) questions.sortedByDescending { it.upvotes } else questions
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Exact MSS 1–5 Star Session Rating Card (`poll_question_rating.xml` + `poll_result_rating_question.xml`)
        MssSectionCard(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            shape = MssPollTokens.resultCardShape,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Оценка сессии",
                    size = 16.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Bold,
                    color = MssPollTokens.onSurface,
                    letterSpacing = 0.sp,
                    modifier = Modifier.weight(1f),
                )
                if (averageRating != null && ratingsCount > 0) {
                    val avgTenths = (averageRating * 10f).roundToInt()
                    val avgFormatted = "${avgTenths / 10}.${avgTenths % 10}"
                    Tag(
                        text = "★ $avgFormatted · $ratingsCount",
                        background = SiriusColors.WarnBg,
                        color = SiriusColors.Warn,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            AnimatedContent(
                targetState = ratingSubmitted,
                transitionSpec = { mssFadeTransition() },
                label = "MssSessionRatingStage_$sessionId",
            ) { submitted ->
                if (submitted) {
                    // Exact `poll_result_rating_question.xml`: 40dp sunflower_yellow star + 20dp gap + 16sp score
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = WireIcons.RatingStar,
                            contentDescription = null,
                            tint = MssPollTokens.sunflowerYellow,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.width(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            WireText(
                                text = "$selectedStars / 5",
                                size = 16.sp,
                                lineHeight = 22.sp,
                                weight = FontWeight.Medium,
                                color = MssPollTokens.onSurface,
                                letterSpacing = 0.sp,
                            )
                            WireText(
                                text = "Оценка сохранена",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                color = MssPollTokens.onTertiaryContainer,
                                letterSpacing = 0.sp,
                            )
                        }
                        WireText(
                            text = "Изменить",
                            size = 14.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = MssPollTokens.primary,
                            letterSpacing = 0.sp,
                            modifier = Modifier
                                .clip(MssPollTokens.optionShape)
                                .mssMenuViewPress()
                                .clickable { ratingSubmitted = false }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        MssRatingBar(
                            rating = selectedStars,
                            maxRating = 5,
                            onRatingChange = { selectedStars = it },
                        )

                        AnimatedVisibility(
                            visible = selectedStars > 0,
                            enter = fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                            exit = fadeOut(tween(150, easing = MssMotion.Standard)),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Spacer(Modifier.height(14.dp))
                                MssPollTextField(
                                    value = ratingComment,
                                    onValueChange = { ratingComment = it.take(300) },
                                    placeholder = "Введите текст",
                                    maxLength = 300,
                                    minLines = 3,
                                )
                                Spacer(Modifier.height(12.dp))
                                SiriusButton(
                                    text = "Отправить оценку",
                                    onClick = {
                                        ratingSubmitted = true
                                        onSubmitRating(sessionId, selectedStars, ratingComment.trim())
                                    },
                                    height = 52.dp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Session Q&A Card (MSS `poll_question_text.xml` + `WireCheckbox` + Upvote list)
        MssSectionCard(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            shape = MssPollTokens.resultCardShape,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Вопросы спикерам",
                    size = 16.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Bold,
                    color = MssPollTokens.onSurface,
                    letterSpacing = 0.sp,
                    modifier = Modifier.weight(1f),
                )
                if (questions.isNotEmpty()) {
                    Tag(
                        text = questions.size.toString(),
                        background = SiriusColors.PrimaryContainer,
                        color = MssPollTokens.primary,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            MssPollTextField(
                value = draftQuestion,
                onValueChange = { draftQuestion = it.take(400) },
                placeholder = "Введите вопрос для спикеров",
                maxLength = 400,
                minLines = 3,
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(MssPollTokens.optionShape)
                        .clickable { askAnonymously = !askAnonymously }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireCheckbox(
                        checked = askAnonymously,
                        onCheckedChange = { askAnonymously = it },
                    )
                    Spacer(Modifier.width(10.dp))
                    WireText(
                        text = "Анонимно",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = MssPollTokens.onSurface,
                        letterSpacing = 0.sp,
                    )
                }

                val canSend = draftQuestion.isNotBlank()
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .alpha(if (canSend) 1f else MssMotion.DisabledAlpha)
                        .clip(MssShapes.Control)
                        .background(SiriusColors.Dark)
                        .mssMenuViewPress(enabled = canSend)
                        .clickable(enabled = canSend) {
                            val trimmed = draftQuestion.trim()
                            if (trimmed.isNotEmpty()) {
                                val newItem = SessionQuestionUi(
                                    id = "local-q-${questions.size + 1}-${trimmed.hashCode()}",
                                    authorName = if (askAnonymously) "Анонимный участник" else currentUserName,
                                    text = trimmed,
                                    createdAtLabel = "Только что",
                                    upvotes = 1,
                                    upvotedByMe = true,
                                    isAnonymous = askAnonymously,
                                )
                                questions = listOf(newItem) + questions
                                draftQuestion = ""
                                onSubmitQuestion(sessionId, trimmed, askAnonymously)
                            }
                        }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        text = "Отправить",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        softWrap = false,
                    )
                }
            }

            if (questions.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                MssDivider()
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MssFilterChip(
                        text = "Популярные",
                        selected = sortByPopular,
                        onClick = { sortByPopular = true },
                    )
                    MssFilterChip(
                        text = "Новые",
                        selected = !sortByPopular,
                        onClick = { sortByPopular = false },
                    )
                }

                Spacer(Modifier.height(6.dp))

                Column {
                    orderedQuestions.forEachIndexed { index, q ->
                        if (index > 0) MssDivider()
                        SessionQuestionRow(
                            question = q,
                            onToggleUpvote = {
                                questions = questions.map { item ->
                                    if (item.id != q.id) item
                                    else if (item.upvotedByMe) {
                                        item.copy(
                                            upvotedByMe = false,
                                            upvotes = (item.upvotes - 1).coerceAtLeast(0),
                                        )
                                    } else {
                                        item.copy(upvotedByMe = true, upvotes = item.upvotes + 1)
                                    }
                                }
                                onToggleUpvote(sessionId, q.id)
                            },
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(12.dp))
                WireText(
                    text = "Вопросов пока нет",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = MssPollTokens.onSurfaceVariant,
                    letterSpacing = 0.sp,
                )
            }
        }
    }
}

/**
 * Exact `poll_question_rating.xml` (`RatingView.java`):
 * Centered row of `40dp` `icon_rating` stars (`WireIcons.RatingStar`) with `20dp` default spacing
 * (dynamically shrinking gap/size when narrower), `colorSurfaceVariant` unselected -> `@color/sunflower_yellow` selected.
 */
@Composable
private fun MssRatingBar(
    rating: Int,
    maxRating: Int = 5,
    onRatingChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val defaultStar = 40.dp
        val defaultGap = 20.dp
        val neededWithGaps = defaultStar * maxRating + defaultGap * (maxRating - 1).coerceAtLeast(0)
        val neededNoGaps = defaultStar * maxRating

        val (starSize, starGap) = when {
            maxWidth >= neededWithGaps -> defaultStar to defaultGap
            maxWidth >= neededNoGaps -> {
                val rem = maxWidth - neededNoGaps
                val gap = if (maxRating > 1) rem / (maxRating - 1) else 0.dp
                defaultStar to gap.coerceAtLeast(0.dp)
            }
            else -> (maxWidth / maxRating.coerceAtLeast(1)) to 0.dp
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(starGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (star in 1..maxRating) {
                MssRatingStarItem(
                    filled = star <= rating,
                    size = starSize,
                    onClick = { onRatingChange(star) },
                )
            }
        }
    }
}

@Composable
private fun MssRatingStarItem(
    filled: Boolean,
    size: Dp,
    onClick: () -> Unit,
) {
    val tint by animateColorAsState(
        targetValue = if (filled) MssPollTokens.sunflowerYellow else MssPollTokens.surfaceVariant,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssRatingStarTint",
    )
    val scale = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(filled) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (filled) {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = MssMotion.FavoritePopMs
                    0.82f at 45 using MssMotion.Accelerate
                    1.20f at 135 using MssMotion.Decelerate
                    1.0f at MssMotion.FavoritePopMs
                },
            )
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = WireIcons.RatingStar,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}

/**
 * Exact `res/layout/poll_question_text.xml` (`td/v.java`):
 * `colorSurfaceContainerHighest` (`#F2F3F5`), `8dp` corners, `0dp` stroke unfocused / `1.5dp` `colorOutline` focused,
 * `22sp` line height, live character counter (`0/1500`).
 */
@Composable
private fun MssPollTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    maxLength: Int = 1500,
    minLines: Int = 5,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val strokeColor by animateColorAsState(
        targetValue = if (focused) MssPollTokens.outline else Color.Transparent,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssPollTextBorder",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(maxLength)) },
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.sp,
                color = MssPollTokens.onSurface,
            ),
            interactionSource = interactionSource,
            cursorBrush = SolidColor(MssPollTokens.primary),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = (minLines * 22 + 24).dp)
                        .clip(MssPollTokens.optionShape)
                        .background(MssPollTokens.optionIdleBg)
                        .then(
                            if (strokeColor != Color.Transparent) {
                                Modifier.border(1.5.dp, strokeColor, MssPollTokens.optionShape)
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    if (value.isEmpty() && placeholder.isNotBlank()) {
                        WireText(
                            text = placeholder,
                            size = 14.sp,
                            lineHeight = 22.sp,
                            color = MssPollTokens.onSurfaceVariant,
                            letterSpacing = 0.sp,
                        )
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.height(4.dp))
        WireText(
            text = "${value.length}/$maxLength",
            size = 12.sp,
            lineHeight = 16.sp,
            color = MssPollTokens.onSurfaceVariant,
            letterSpacing = 0.sp,
            textAlign = TextAlign.End,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 4.dp),
        )
    }
}

@Composable
private fun SessionQuestionRow(
    question: SessionQuestionUi,
    onToggleUpvote: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WireText(
                    text = if (question.isAnonymous) "Анонимно" else question.authorName,
                    size = 13.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = MssPollTokens.onSurface,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WireText(
                    text = "· ${question.createdAtLabel}",
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = MssPollTokens.onSurfaceVariant,
                    letterSpacing = 0.sp,
                    softWrap = false,
                )
                if (question.answered) {
                    Tag(
                        text = "Отвечено",
                        background = MssPollTokens.tertiaryContainer,
                        color = MssPollTokens.onTertiaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            WireText(
                text = question.text,
                size = 14.sp,
                lineHeight = 20.sp,
                color = MssPollTokens.onSurface,
                letterSpacing = 0.sp,
            )
        }
        Spacer(Modifier.width(12.dp))
        val upvoteBg by animateColorAsState(
            targetValue = if (question.upvotedByMe) MssPollTokens.primary.copy(alpha = 0.10f) else MssPollTokens.optionIdleBg,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssQaUpvoteBg_${question.id}",
        )
        val upvoteTint by animateColorAsState(
            targetValue = if (question.upvotedByMe) MssPollTokens.primary else MssPollTokens.onSurfaceVariant,
            animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
            label = "MssQaUpvoteTint_${question.id}",
        )
        Row(
            modifier = Modifier
                .clip(MssPollTokens.optionShape)
                .background(upvoteBg)
                .mssMenuViewPress()
                .clickable(onClick = onToggleUpvote)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = WireIcons.Like,
                contentDescription = "Поддержать вопрос",
                tint = upvoteTint,
                modifier = Modifier.size(14.dp),
            )
            WireText(
                text = question.upvotes.toString(),
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = if (question.upvotedByMe) MssPollTokens.primary else MssPollTokens.onSurface,
                letterSpacing = 0.sp,
                softWrap = false,
            )
        }
    }
}

private fun formatVotesCount(count: Int): String {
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
