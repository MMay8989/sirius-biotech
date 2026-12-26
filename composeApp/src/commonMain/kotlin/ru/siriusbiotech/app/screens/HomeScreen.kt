package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.currentHour
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.parseMoscowDateTimeMillis
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Greeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.PostItem
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.formatEventCountdown
import ru.siriusbiotech.app.data.meetingTargetMillis
import ru.siriusbiotech.app.data.summitSubtitle
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.appTween
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.FilterChipFlow
import ru.siriusbiotech.app.design.PhotoPlaceholder
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.ScheduleTimeBlock
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.StatusPill
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.MainTabBottomSpacer
import ru.siriusbiotech.app.design.WireStatus
import ru.siriusbiotech.app.design.WireStatusTone
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.brandGradientMesh
import ru.siriusbiotech.app.design.homeHeroBackdrop

@Composable
fun HomeScreen(state: AppState) {
    var filterOpen by remember { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var openRecId by remember { mutableStateOf<String?>(null) }
    var heroHeightPx by remember { mutableStateOf(0) }

    val categories = remember(state.posts) {
        state.posts.map { it.category }.filter { it.isNotBlank() }.distinct()
    }
    val visiblePosts = remember(state.posts, selectedCategory) {
        selectedCategory?.let { cat -> state.posts.filter { it.category == cat } } ?: state.posts
    }
    val recommendations = remember(state.people, state.profile, state.hiddenRecommendations, state.aiRecommendations) {
        state.recommendedPeople().take(3)
    }
    var nowMs by remember { mutableStateOf(currentMoscowMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = currentMoscowMillis()
            delay(1_000)
        }
    }
    val todayMoscow = currentMoscowDate()
    val upcoming = remember(
        nowMs / 60_000,
        state.meetings,
        state.sessions,
        state.favoriteSessionIds,
        state.people,
        state.profile,
    ) { pickHomeUpcoming(state, nowMs) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        SharedHeader(state)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            SwipeRefreshBox(
                refreshing = state.refreshing,
                onRefresh = { state.refreshAll() },
                modifier = Modifier.fillMaxSize(),
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val compact = maxWidth < 340.dp
                    val viewportHeight = maxHeight
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .homeHeroBackdrop()
                                .onSizeChanged { heroHeightPx = it.height }
                                .padding(horizontal = 17.dp),
                        ) {
                            Spacer(Modifier.height(28.dp))
                            val greetingSize = if (compact) 24.sp else 28.sp
                            if (state.isGuest) {
                                WireText(
                                    text = "Добро пожаловать!",
                                    size = greetingSize,
                                    lineHeight = (greetingSize.value * 1.05f).sp,
                                    weight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    letterSpacing = 0.sp,
                                )
                                Spacer(Modifier.height(12.dp))
                                AppCard(padding = PaddingValues(16.dp)) {
                                    WireText("Вы просматриваете приложение как гость", size = 15.sp, lineHeight = 19.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                                    Spacer(Modifier.height(4.dp))
                                    WireText(
                                        "Войдите в аккаунт, чтобы участвовать во встречах, общаться в чатах и сохранять расписание.",
                                        size = 12.5.sp,
                                        lineHeight = 17.sp,
                                        color = SiriusColors.Muted,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    SiriusButton("Войти в аккаунт", onClick = { state.openGuestLogin() }, height = 48.dp)
                                }
                            } else {
                                val hour = currentHour()
                                WireText(
                                    text = "${Greeting.forHour(hour)}, ${state.firstName()}",
                                    size = greetingSize,
                                    lineHeight = (greetingSize.value * 1.05f).sp,
                                    weight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    letterSpacing = 0.sp,
                                )
                                Spacer(Modifier.height(if (compact) 35.dp else 36.dp))

                                if (upcoming != null) {
                                    HomeEventCard(
                                        start = upcoming.start,
                                        end = upcoming.end,
                                        title = upcoming.title,
                                        meta = upcoming.meta,
                                        timerLabel = formatEventCountdown(upcoming.targetMs, nowMs, compact),
                                        statusLabel = if (upcoming.isMeeting) "Принята" else null,
                                        isMeeting = upcoming.isMeeting,
                                        personName = upcoming.personName,
                                        avatarUrl = upcoming.avatarUrl,
                                        onClick = {
                                            if (upcoming.isMeeting) {
                                                state.openMeeting(upcoming.id)
                                            } else {
                                                state.openSession(upcoming.id)
                                            }
                                        },
                                    )
                                    Spacer(Modifier.height(22.dp))
                                }

                                if (recommendations.isNotEmpty()) {
                                    QuickRecommendations(
                                        state = state,
                                        people = recommendations,
                                        compact = compact,
                                        openRecId = openRecId,
                                        onToggle = { id -> openRecId = if (openRecId == id) null else id },
                                    )
                                    Spacer(Modifier.height(14.dp))
                                }

                                if (state.incomingPending.isNotEmpty()) {
                                    RequestCard(
                                        count = state.incomingPending.size,
                                        onClick = { state.openPeopleMeetings() },
                                    )
                                    Spacer(Modifier.height(14.dp))
                                }
                            }
                            Spacer(Modifier.height(if (state.isGuest) 18.dp else 8.dp))
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = viewportHeight)
                                .siriusBackground(meshOffsetY = heroHeightPx.toFloat())
                                .padding(horizontal = 17.dp),
                        ) {
                            Spacer(Modifier.height(20.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WireText(
                                    text = "Новости",
                                    size = 18.sp,
                                    lineHeight = 22.sp,
                                    weight = FontWeight.Bold,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                WireText(
                                    text = if (selectedCategory == null) "Фильтры" else "Фильтры, 1",
                                    size = 12.5.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.SemiBold,
                                    color = SiriusColors.Accent,
                                    modifier = Modifier
                                        .clip(SiriusShape)
                                        .clickable { filterOpen = true }
                                        .padding(horizontal = 5.dp, vertical = 6.dp),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (selectedCategory != null) {
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Tag(selectedCategory.orEmpty(), background = SiriusColors.TealTint, color = SiriusColors.TealDark)
                                    Spacer(Modifier.width(10.dp))
                                    WireText(
                                        text = "Сбросить",
                                        size = 12.sp,
                                        lineHeight = 15.sp,
                                        color = SiriusColors.Accent,
                                        modifier = Modifier
                                            .clip(SiriusShape)
                                            .clickable { selectedCategory = null }
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            if (visiblePosts.isEmpty()) {
                                EmptyState(
                                    title = "Новостей пока нет",
                                    text = "Когда организаторы опубликуют новости, они появятся здесь.",
                                )
                            } else {
                                val featured = visiblePosts.first()
                                FeaturedPostCard(featured) { state.openPost(featured.id) }
                                val rest = visiblePosts.drop(1)
                                if (rest.isNotEmpty()) {
                                    Spacer(Modifier.height(10.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        rest.forEach { post ->
                                            CompactPostRow(post) { state.openPost(post.id) }
                                        }
                                    }
                                }
                            }
                            MainTabBottomSpacer(extra = 28.dp)
                        }
                    }
                }
            }
        }
    }

    if (filterOpen) {
        WireBottomSheet(onDismiss = { filterOpen = false }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Фильтры",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { filterOpen = false })
            }
            Spacer(Modifier.height(18.dp))
            WireText("Рубрики", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChipFlow(
                options = listOf<String?>(null) + categories,
                selected = selectedCategory,
                allLabel = "Все",
                onSelect = { selectedCategory = it },
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiriusButton(
                    text = "Сбросить",
                    onClick = { selectedCategory = null },
                    kind = SiriusButtonKind.Secondary,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
                SiriusButton(
                    text = "Применить",
                    onClick = { filterOpen = false },
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            }
        }
    }
}

private fun pendingLabel(count: Int): String {
    val word = when {
        count % 10 == 1 && count % 100 != 11 -> "встреча"
        count % 10 in 2..4 && count % 100 !in 12..14 -> "встречи"
        else -> "встреч"
    }
    return "$count $word ${if (count == 1) "ждёт" else "ждут"} подтверждения"
}

private fun clockOf(isoLocalDateTime: String): String {
    val time = isoLocalDateTime.substringAfter('T', "").take(5)
    return time.ifBlank { "12:00" }
}

private fun addThirtyMinutes(clock: String): String {
    val parts = clock.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return clock
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: return clock
    val total = (hour * 60 + minute + 30) % (24 * 60)
    return "${(total / 60).toString().padStart(2, '0')}:${(total % 60).toString().padStart(2, '0')}"
}

@Composable
private fun HomeEventCard(
    start: String,
    end: String,
    title: String,
    meta: String,
    timerLabel: String,
    statusLabel: String?,
    isMeeting: Boolean,
    personName: String?,
    avatarUrl: String?,
    onClick: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compact = maxWidth < 340.dp
        AppCard(
            onClick = onClick,
            background = SiriusColors.Surface,
            borderColor = SiriusColors.Line,
            padding = PaddingValues(if (compact) 15.dp else 17.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tag(
                    text = "БЛИЖАЙШЕЕ МЕРОПРИЯТИЕ",
                    color = SiriusColors.TealDark,
                    fontSize = 9.5.sp,
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                WireText(
                    text = timerLabel,
                    size = 9.5.sp,
                    lineHeight = 12.5.sp,
                    color = SiriusColors.Muted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.height(if (compact) 11.dp else 13.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ScheduleTimeBlock(
                    start = start,
                    end = end,
                    compact = compact,
                )
                Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
                Box(
                    modifier = Modifier
                        .width(if (compact) 3.dp else 4.dp)
                        .fillMaxHeight()
                        .clip(SiriusShape)
                        .background(SiriusColors.Accent),
                )
                Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
                Column(Modifier.weight(1f)) {
                    if (statusLabel != null) {
                        WireStatus(text = statusLabel, tone = WireStatusTone.Ok)
                        Spacer(Modifier.height(5.dp))
                    }
                    WireText(
                        text = title,
                        size = if (compact) 14.5.sp else 15.5.sp,
                        lineHeight = if (compact) 18.sp else 19.5.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                    if (isMeeting) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!avatarUrl.isNullOrBlank()) {
                                RemotePhoto(url = avatarUrl, size = 32.dp)
                            } else {
                                Avatar(
                                    name = personName.orEmpty().ifBlank { "Участник" },
                                    size = 32.dp,
                                    fontSize = 11,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            WireText(
                                text = meta,
                                size = if (compact) 11.5.sp else 12.sp,
                                lineHeight = if (compact) 15.sp else 16.sp,
                                color = SiriusColors.Muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        WireText(
                            text = meta,
                            size = if (compact) 11.5.sp else 12.sp,
                            lineHeight = if (compact) 15.sp else 16.sp,
                            color = SiriusColors.Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestCard(count: Int, onClick: () -> Unit) {
    AppCard(
        onClick = onClick,
        background = SiriusColors.WarnBg,
        borderColor = Color(0xFFE2D1B5),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar("!", size = 38.dp, fontSize = 13)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = pendingLabel(count),
                    size = 14.5.sp,
                    lineHeight = 19.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                WireText(
                    text = "Примите встречу или предложите другое время",
                    size = 12.5.sp,
                    lineHeight = 17.sp,
                    color = SiriusColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            WireText("→", size = 15.sp, lineHeight = 18.sp, color = SiriusColors.Muted, softWrap = false)
        }
    }
}

@Composable
private fun QuickRecommendations(
    state: AppState,
    people: List<ru.siriusbiotech.app.data.Person>,
    compact: Boolean,
    openRecId: String?,
    onToggle: (String) -> Unit,
) {
    val visible = people.take(3)
    if (visible.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth()) {
        WireText(
            text = "Рекомендации",
            size = 18.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Bold,
            color = Color.White,
            letterSpacing = 0.sp,
        )
        WireText(
            text = "Самые подходящие по интересам люди из вашего персонального списка рекомендаций",
            size = if (compact) 11.sp else 11.5.sp,
            lineHeight = if (compact) 14.5.sp else 15.sp,
            color = Color.White.copy(alpha = 0.84f),
            modifier = Modifier.padding(top = 4.dp).widthIn(max = if (compact) 250.dp else 300.dp),
        )
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val gap = if (compact) 5.dp else 6.dp
            val cardWidth = (maxWidth - gap * 2f) / 3f
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Top,
            ) {
                visible.forEachIndexed { index, person ->
                    if (index > 0) Spacer(Modifier.width(gap))
                    val expanded = openRecId == person.id
                    val shape = SiriusShape
                    Box(
                        modifier = Modifier
                            .width(cardWidth)
                            .fillMaxHeight()
                            .clip(shape)
                            .background(if (expanded) SiriusColors.TealTint else SiriusColors.Surface)
                            .border(1.5.dp, if (expanded) Color(0xFFBFDCDC) else SiriusColors.Line, shape)
                            .clickable { state.openPerson(person.id) },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = if (compact) 5.dp else 6.dp,
                                    end = if (compact) 5.dp else 6.dp,
                                    top = if (compact) 6.dp else 8.dp,
                                    bottom = if (compact) 8.dp else 9.dp,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            RemotePhoto(url = person.avatarUrl, size = if (compact) 32.dp else 36.dp)
                            Spacer(Modifier.height(4.dp))
                            WireText(
                                text = person.name,
                                size = if (compact) 11.sp else 12.sp,
                                lineHeight = if (compact) 13.5.sp else 14.5.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            WireText(
                                text = listOf(person.position, person.company)
                                    .filter { it.isNotBlank() }
                                    .joinToString(", "),
                                size = if (compact) 9.sp else 10.sp,
                                lineHeight = if (compact) 12.sp else 13.sp,
                                color = SiriusColors.Muted,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 2.dp, top = 2.dp)
                                .size(22.dp)
                                .clip(SiriusShape)
                                .clickable { onToggle(person.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.ChevronDown,
                                contentDescription = if (expanded) "Скрыть сходства" else "Показать сходства",
                                tint = SiriusColors.TealDark,
                                modifier = Modifier
                                    .size(14.dp)
                                    .rotate(if (expanded) 180f else 0f),
                            )
                        }
                    }
                }
            }
        }
        val opened = visible.firstOrNull { it.id == openRecId }
        var lastOpened by remember { mutableStateOf<Person?>(null) }
        LaunchedEffect(opened) { if (opened != null) lastOpened = opened }
        AnimatedVisibility(
            visible = opened != null,
            enter = fadeIn(appTween(180)) +
                expandVertically(appTween(220), expandFrom = Alignment.Top) +
                scaleIn(appTween(220), initialScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 0f)),
            exit = fadeOut(appTween(130)) +
                shrinkVertically(appTween(180), shrinkTowards = Alignment.Top),
        ) {
            val shown = opened ?: lastOpened
            if (shown != null) {
                Column(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(8.dp))
                    AppCard(
                        padding = PaddingValues(horizontal = 16.dp, vertical = 15.dp),
                        shape = SiriusShape,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            WireText(
                                text = "Сходства с вами",
                                size = 11.5.sp,
                                lineHeight = 15.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.TealDark,
                                letterSpacing = 0.3.sp,
                                textAlign = TextAlign.Center,
                            )
                            WireText(
                                text = state.recommendationSummary(shown),
                                size = 13.sp,
                                lineHeight = 18.5.sp,
                                color = SiriusColors.Ink,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedPostCard(post: PostItem, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        if (post.category.isNotBlank()) {
            Tag(post.category.uppercase())
            Spacer(Modifier.height(9.dp))
        }
        WireText(
            text = post.title,
            size = 18.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (post.summary.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            WireText(
                text = post.summary,
                size = 14.5.sp,
                lineHeight = 21.sp,
                color = SiriusColors.Muted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            WireText("Читать →", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
        }
    }
}

@Composable
private fun CompactPostRow(post: PostItem, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.GrayBlock),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (post.category.isNotBlank()) {
                    WireText(
                        text = post.category.uppercase(),
                        size = 11.5.sp,
                        lineHeight = 15.sp,
                        color = SiriusColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                WireText(
                    text = post.title,
                    size = 15.sp,
                    lineHeight = 19.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
                WireText(
                    text = post.date,
                    size = 11.5.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

private data class HomeUpcoming(
    val isMeeting: Boolean,
    val id: String,
    val title: String,
    val meta: String,
    val start: String,
    val end: String,
    val targetMs: Long,
    val personName: String? = null,
    val avatarUrl: String? = null,
)

private fun pickHomeUpcoming(state: AppState, nowMs: Long): HomeUpcoming? {
    val profileId = state.profile?.id.orEmpty()
    val meetings = state.meetings
        .filter { it.status == "accepted" }
        .filter { it.ownerId == profileId || it.personId == profileId }
        .mapNotNull { meeting ->
            val target = meetingTargetMillis(meeting.startsAt) ?: return@mapNotNull null
            val otherId = if (meeting.ownerId == profileId) meeting.personId else meeting.ownerId
            val other = state.people.firstOrNull { it.id == otherId }
            val otherName = other?.name ?: "Участник"
            HomeUpcoming(
                isMeeting = true,
                id = meeting.id,
                title = meeting.title,
                meta = "$otherName, ${meeting.location}",
                start = meeting.startClock,
                end = meeting.endClock,
                targetMs = target,
                personName = otherName,
                avatarUrl = other?.avatarUrl,
            )
        }
    fun upcomingFrom(session: SessionItem): HomeUpcoming? {
        val target = parseMoscowDateTimeMillis(session.date, session.startTime) ?: return null
        val meta = listOf(
            session.speakerLine.takeIf { it.isNotBlank() },
            session.room.takeIf { it.isNotBlank() },
        ).filterNotNull().joinToString(", ")
        return HomeUpcoming(
            isMeeting = false,
            id = session.id,
            title = session.title,
            meta = meta,
            start = session.startTime,
            end = session.endTime,
            targetMs = target,
        )
    }
    val scheduled = state.sessions.filter { it.scheduled }.mapNotNull(::upcomingFrom)
    val personalFuture = (meetings + scheduled).filter { it.targetMs > nowMs }
    val pool = if (personalFuture.isNotEmpty()) {
        personalFuture
    } else {
        state.sessions.mapNotNull(::upcomingFrom).filter { it.targetMs > nowMs }
    }
    return pool.minWithOrNull(
        compareBy<HomeUpcoming> { it.targetMs }.thenBy { if (it.isMeeting) 0 else 1 },
    )
}
