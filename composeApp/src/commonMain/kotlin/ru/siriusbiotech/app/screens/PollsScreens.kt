package ru.siriusbiotech.app.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.DividerLine
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireCheckbox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireStatus
import ru.siriusbiotech.app.design.WireStatusTone
import ru.siriusbiotech.app.design.WireText
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Self-contained UI Models for Live Polls, Session Ratings & Q&A
// ---------------------------------------------------------------------------

data class PollOptionUi(
    val id: String,
    val label: String,
    val votes: Int,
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
) {
    val totalVotes: Int get() = options.sumOf { it.votes.coerceAtLeast(0) }
    val hasVoted: Boolean get() = !selectedOptionId.isNullOrBlank()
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
        title = "Главное узкое место при переходе биотех-проекта из доклиники в Phase I?",
        subtitle = "Трек «Партнёрства, клиника и регуляторика»",
        sessionTitle = "Зал №6 «Лиганд»",
        isLive = true,
        options = listOf(
            PollOptionUi("opt-gmp", "Доступ к GMP-площадкам и масштабированию CDMO", 48),
            PollOptionUi("opt-capital", "Нехватка венчурного капитала стадии Seed–Series A", 39),
            PollOptionUi("opt-reg", "Регуляторная стратегия и досье CTD", 24),
            PollOptionUi("opt-cro", "Сроки GLP-доклиники и биоаналитики", 19),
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
// Live Polls Screen
// ---------------------------------------------------------------------------

@Composable
fun PollsScreen(
    polls: List<PollItemUi> = defaultSummitPolls(),
    onVote: (pollId: String, optionId: String) -> Unit = { _, _ -> },
    onBack: () -> Unit = {},
) {
    var localPolls by remember(polls) { mutableStateOf(polls) }
    var filterTab by remember { mutableIntStateOf(0) } // 0=Активные, 1=Пройденные, 2=Все

    val filtered = remember(localPolls, filterTab) {
        when (filterTab) {
            0 -> localPolls.filter { !it.isClosed && !it.hasVoted }
            1 -> localPolls.filter { it.hasVoted || it.isClosed }
            else -> localPolls
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        DetailTopBar(
            title = "Опросы и голосования",
            onBack = onBack,
            trailing = {
                val liveCount = localPolls.count { it.isLive && !it.isClosed }
                if (liveCount > 0) {
                    LivePillBadge(text = "LIVE · $liveCount")
                }
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 17.dp, vertical = 6.dp),
        ) {
            SegmentedTabs(
                options = listOf("Доступные", "Пройденные", "Все"),
                selectedIndex = filterTab,
                onSelect = { filterTab = it },
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            if (filtered.isEmpty()) {
                EmptyState(
                    title = if (filterTab == 0) "Все доступные опросы пройдены" else "Пока нет опросов",
                    text = if (filterTab == 0) {
                        "Спасибо за участие! Итоги голосований доступны во вкладке «Пройденные»."
                    } else {
                        "Здесь появятся интерактивные голосования пленарных и тематических сессий."
                    },
                    actionText = if (filterTab == 0 && localPolls.isNotEmpty()) "Показать итоги" else null,
                    onAction = if (filterTab == 0 && localPolls.isNotEmpty()) ({ filterTab = 1 }) else null,
                )
            } else {
                filtered.forEach { poll ->
                    LivePollCard(
                        poll = poll,
                        onVote = { optionId ->
                            localPolls = localPolls.map { item ->
                                if (item.id != poll.id || item.hasVoted || item.isClosed) {
                                    item
                                } else {
                                    item.copy(
                                        selectedOptionId = optionId,
                                        options = item.options.map { opt ->
                                            if (opt.id == optionId) opt.copy(votes = opt.votes + 1) else opt
                                        },
                                    )
                                }
                            }
                            onVote(poll.id, optionId)
                        },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun LivePollCard(
    poll: PollItemUi,
    onVote: (optionId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showResults = poll.hasVoted || poll.isClosed
    val totalVotes = poll.totalVotes

    AppCard(modifier = modifier, padding = PaddingValues(17.dp)) {
        // Status & Total Votes Badge Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (poll.isLive && !poll.isClosed) {
                LivePillBadge(text = "LIVE")
            }
            when {
                poll.isClosed -> WireStatus("Завершён", WireStatusTone.Neutral)
                poll.hasVoted -> WireStatus("Голос учтён", WireStatusTone.Ok)
                else -> WireStatus("Идёт голосование", WireStatusTone.Warn)
            }
            Spacer(Modifier.weight(1f))
            // Total votes badge
            Tag(
                text = formatVotesCount(totalVotes),
                background = SiriusColors.SoftBg,
                color = SiriusColors.Ink,
            )
        }

        if (!poll.sessionTitle.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Tag(
                text = poll.sessionTitle,
                background = SiriusColors.TealTint,
                color = SiriusColors.TealDeep,
            )
        }

        Spacer(Modifier.height(10.dp))
        WireText(
            text = poll.title,
            size = 16.5.sp,
            lineHeight = 21.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
        )
        if (poll.subtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            WireText(
                text = poll.subtitle,
                size = 12.5.sp,
                lineHeight = 17.sp,
                color = SiriusColors.Muted,
            )
        }

        Spacer(Modifier.height(13.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            poll.options.forEach { option ->
                val isSelected = poll.selectedOptionId == option.id
                val targetFraction = if (showResults && totalVotes > 0) {
                    (option.votes.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val animatedFraction by animateFloatAsState(
                    targetValue = targetFraction,
                    animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                    label = "pollOptionProgress_${option.id}",
                )
                val percent = (targetFraction * 100f).roundToInt()

                PollOptionRow(
                    label = option.label,
                    votes = option.votes,
                    percent = percent,
                    animatedFraction = animatedFraction,
                    showResults = showResults,
                    selected = isSelected,
                    enabled = !showResults,
                    onClick = { onVote(option.id) },
                )
            }
        }

        if (!showResults) {
            Spacer(Modifier.height(10.dp))
            WireText(
                text = "Нажмите на вариант ответа, чтобы проголосовать и увидеть результаты.",
                size = 11.5.sp,
                lineHeight = 15.sp,
                color = SiriusColors.Muted,
            )
        }
    }
}

@Composable
private fun PollOptionRow(
    label: String,
    votes: Int,
    percent: Int,
    animatedFraction: Float,
    showResults: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = when {
        selected -> SiriusColors.TealDark
        showResults -> SiriusColors.Line
        else -> SiriusColors.LineStrong
    }
    val fillColor = when {
        selected -> SiriusColors.TealTintStrong
        else -> SiriusColors.SoftBg
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SiriusShape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, borderColor, SiriusShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        if (showResults && animatedFraction > 0f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawRect(
                    color = fillColor,
                    size = Size(size.width * animatedFraction.coerceIn(0f, 1f), size.height),
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!showResults) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(SiriusShape)
                            .border(1.5.dp, SiriusColors.LineStrong, SiriusShape),
                    )
                    Spacer(Modifier.width(10.dp))
                } else if (selected) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(SiriusShape)
                            .background(SiriusColors.TealDark),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }

                WireText(
                    text = label,
                    size = 13.5.sp,
                    lineHeight = 18.sp,
                    weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) SiriusColors.TealDeep else SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )

                if (showResults) {
                    Spacer(Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        WireText(
                            text = "$percent%",
                            size = 14.sp,
                            lineHeight = 17.sp,
                            weight = FontWeight.ExtraBold,
                            color = if (selected) SiriusColors.TealDeep else SiriusColors.Ink,
                            softWrap = false,
                        )
                        WireText(
                            text = "$votes",
                            size = 10.5.sp,
                            lineHeight = 13.sp,
                            color = SiriusColors.Muted,
                            softWrap = false,
                        )
                    }
                }
            }

            if (showResults) {
                Spacer(Modifier.height(7.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(SiriusShape)
                        .background(SiriusColors.Line.copy(alpha = 0.45f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedFraction.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(SiriusShape)
                            .background(if (selected) SiriusColors.TealDark else SiriusColors.Accent),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Reusable Session Q&A + 1-5 Star Interactive Rating Section
// ---------------------------------------------------------------------------

/**
 * Reusable section for embedding inside SessionDetailScreen (Wave 2):
 * - 1–5 star interactive rating with optional comment & instant feedback state
 * - Live Q&A question submission (with optional anonymous flag) + upvote toggle
 */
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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 1–5 Star Interactive Session Rating Card
        AppCard(padding = PaddingValues(17.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Оценка сессии",
                    size = 16.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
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
            Spacer(Modifier.height(4.dp))
            WireText(
                text = if (ratingSubmitted) {
                    "Спасибо! Ваша оценка ($selectedStars из 5) сохранена."
                } else {
                    "Оцените практическую пользу доклада для программы Саммита."
                },
                size = 12.5.sp,
                lineHeight = 17.sp,
                color = if (ratingSubmitted) SiriusColors.OkInk else SiriusColors.Muted,
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (star in 1..5) {
                        val filled = star <= selectedStars
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(SiriusShape)
                                .background(if (filled) SiriusColors.WarnBg else SiriusColors.SoftBg)
                                .border(
                                    width = 1.5.dp,
                                    color = if (filled) SiriusColors.Warn else SiriusColors.Line,
                                    shape = SiriusShape,
                                )
                                .clickable {
                                    selectedStars = star
                                    ratingSubmitted = false
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            StarGlyph(
                                filled = filled,
                                size = 22.dp,
                                activeColor = SiriusColors.Warn,
                                inactiveColor = SiriusColors.Soft,
                            )
                        }
                    }
                }
                if (selectedStars > 0) {
                    WireText(
                        text = ratingLabelRu(selectedStars),
                        size = 12.sp,
                        lineHeight = 15.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            if (selectedStars > 0 && !ratingSubmitted) {
                Spacer(Modifier.height(12.dp))
                SiriusTextField(
                    label = "Комментарий (необязательно)",
                    value = ratingComment,
                    onValueChange = { ratingComment = it.take(300) },
                    placeholder = "Что было особенно полезно или чего не хватило?",
                    singleLine = false,
                )
                Spacer(Modifier.height(10.dp))
                SiriusButton(
                    text = "Отправить оценку ($selectedStars ★)",
                    onClick = {
                        ratingSubmitted = true
                        onSubmitRating(sessionId, selectedStars, ratingComment.trim())
                    },
                    height = 46.dp,
                )
            }
        }

        // 2. Session Q&A Card (Submit + Upvote)
        AppCard(padding = PaddingValues(17.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Вопросы спикерам (Q&A)",
                    size = 16.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                Tag(
                    text = "${questions.size}",
                    background = SiriusColors.TealTint,
                    color = SiriusColors.TealDeep,
                )
            }
            Spacer(Modifier.height(10.dp))

            SiriusTextField(
                label = "Ваш вопрос",
                value = draftQuestion,
                onValueChange = { draftQuestion = it.take(400) },
                placeholder = "Напишите вопрос для модератора и спикеров…",
                singleLine = false,
            )
            Spacer(Modifier.height(9.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(SiriusShape)
                        .clickable { askAnonymously = !askAnonymously }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireCheckbox(
                        checked = askAnonymously,
                        onCheckedChange = { askAnonymously = it },
                    )
                    Spacer(Modifier.width(8.dp))
                    WireText(
                        text = "Анонимно",
                        size = 13.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Ink,
                    )
                }
                PillButton(
                    text = "Задать вопрос",
                    onClick = {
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
                    },
                    enabled = draftQuestion.isNotBlank(),
                    height = 38.dp,
                )
            }

            if (questions.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                DividerLine()
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WireText(
                        text = "Сортировка:",
                        size = 12.sp,
                        lineHeight = 15.sp,
                        color = SiriusColors.Muted,
                    )
                    SortMiniChip(
                        text = "Популярные",
                        active = sortByPopular,
                        onClick = { sortByPopular = true },
                    )
                    SortMiniChip(
                        text = "Сначала новые",
                        active = !sortByPopular,
                        onClick = { sortByPopular = false },
                    )
                }
                Spacer(Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    orderedQuestions.forEach { q ->
                        SessionQuestionRow(
                            question = q,
                            onToggleUpvote = {
                                questions = questions.map { item ->
                                    if (item.id != q.id) item
                                    else if (item.upvotedByMe) {
                                        item.copy(upvotedByMe = false, upvotes = (item.upvotes - 1).coerceAtLeast(0))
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
                    text = "Пока нет вопросов. Задайте первый — лучшие вопросы выводятся на экран зала.",
                    size = 12.5.sp,
                    lineHeight = 17.sp,
                    color = SiriusColors.Muted,
                )
            }
        }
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
            .clip(SiriusShape)
            .background(SiriusColors.Background)
            .border(1.dp, SiriusColors.Line, SiriusShape)
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WireText(
                    text = if (question.isAnonymous) "Анонимно" else question.authorName,
                    size = 12.sp,
                    lineHeight = 15.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WireText(
                    text = "· ${question.createdAtLabel}",
                    size = 11.sp,
                    lineHeight = 14.sp,
                    color = SiriusColors.Muted,
                    softWrap = false,
                )
                if (question.answered) {
                    Tag(
                        text = "Отвечено",
                        background = SiriusColors.OkBg,
                        color = SiriusColors.OkInk,
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            WireText(
                text = question.text,
                size = 13.5.sp,
                lineHeight = 19.sp,
                color = SiriusColors.Ink,
            )
        }
        Spacer(Modifier.width(10.dp))
        // Interactive upvote pill button
        Column(
            modifier = Modifier
                .clip(SiriusShape)
                .background(if (question.upvotedByMe) SiriusColors.TealTint else SiriusColors.Surface)
                .border(
                    width = 1.5.dp,
                    color = if (question.upvotedByMe) SiriusColors.TealDark else SiriusColors.Line,
                    shape = SiriusShape,
                )
                .clickable(onClick = onToggleUpvote)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WireText(
                text = "▲",
                size = 10.sp,
                lineHeight = 11.sp,
                weight = FontWeight.Bold,
                color = if (question.upvotedByMe) SiriusColors.TealDeep else SiriusColors.Muted,
            )
            Spacer(Modifier.height(1.dp))
            WireText(
                text = question.upvotes.toString(),
                size = 12.5.sp,
                lineHeight = 15.sp,
                weight = FontWeight.Bold,
                color = if (question.upvotedByMe) SiriusColors.TealDeep else SiriusColors.Ink,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun LivePillBadge(text: String) {
    Row(
        modifier = Modifier
            .clip(SiriusShape)
            .background(Color(0xFFD63838))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(SiriusShape)
                .background(Color.White),
        )
        Spacer(Modifier.width(5.dp))
        WireText(
            text = text,
            size = 10.5.sp,
            lineHeight = 13.sp,
            weight = FontWeight.ExtraBold,
            color = Color.White,
            softWrap = false,
        )
    }
}

@Composable
private fun SortMiniChip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(SiriusShape)
            .background(if (active) SiriusColors.Dark else SiriusColors.SoftBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        WireText(
            text = text,
            size = 11.5.sp,
            lineHeight = 14.sp,
            weight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) Color.White else SiriusColors.Muted,
            softWrap = false,
        )
    }
}

@Composable
private fun StarGlyph(
    filled: Boolean,
    size: Dp,
    activeColor: Color,
    inactiveColor: Color,
) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val outerR = minOf(cx, cy) * 0.92f
        val innerR = outerR * 0.44f
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outerR else innerR
            val angle = (-PI / 2.0) + (i * PI / 5.0)
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        if (filled) {
            drawPath(path = path, color = activeColor, style = Fill)
        } else {
            drawPath(
                path = path,
                color = inactiveColor,
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

private fun ratingLabelRu(stars: Int): String = when (stars) {
    1 -> "Слабо"
    2 -> "Ниже ожиданий"
    3 -> "Нормально"
    4 -> "Полезно"
    5 -> "Отлично!"
    else -> ""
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
