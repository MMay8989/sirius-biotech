package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.currentHour
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Greeting
import ru.siriusbiotech.app.data.PostItem
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.UpcomingRouteSuggestion
import ru.siriusbiotech.app.data.formatEventCountdown
import ru.siriusbiotech.app.data.meetingTargetMillis
import ru.siriusbiotech.app.data.summitSubtitle
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.FilterChipFlow
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.StatusPill
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.parseMoscowDateTimeMillis

@Composable
fun HomeScreen(state: AppState) {
    var filterOpen by remember { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val ru = state.lang != "en"

    val categories = remember(state.posts) {
        state.posts.map { it.category }.filter { it.isNotBlank() }.distinct()
    }
    val visiblePosts = remember(state.posts, selectedCategory) {
        selectedCategory?.let { cat -> state.posts.filter { it.category == cat } } ?: state.posts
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
    val routeSuggestions = remember(
        nowMs / 60_000,
        state.sessions,
        state.favorites,
        state.meetings,
        state.bookedPartnerSlots,
        state.people,
        state.partners,
        state.profile,
    ) { state.upcomingRouteSuggestions() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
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
                    Spacer(Modifier.height(22.dp))
                    val greetingSize = if (compact) 24.sp else 28.sp
                    if (state.isGuest) {
                        WireText(
                            text = if (ru) "Добро пожаловать!" else "Welcome!",
                            size = greetingSize,
                            lineHeight = (greetingSize.value * 1.05f).sp,
                            weight = FontWeight.ExtraBold,
                            color = SiriusColors.Ink,
                        )
                        Spacer(Modifier.height(12.dp))
                        AppCard(padding = PaddingValues(16.dp)) {
                            WireText(
                                text = if (ru) "Вы просматриваете приложение как гость" else "You are browsing as a guest",
                                size = 15.sp,
                                lineHeight = 19.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                            )
                            Spacer(Modifier.height(4.dp))
                            WireText(
                                text = if (ru) {
                                    "Войдите в аккаунт, чтобы участвовать во встречах, общаться в чатах и сохранять расписание."
                                } else {
                                    "Sign in to book 1:1 meetings, use chat, and access personalized recommendations."
                                },
                                size = 12.5.sp,
                                lineHeight = 17.sp,
                                color = SiriusColors.Muted,
                            )
                            Spacer(Modifier.height(12.dp))
                            SiriusButton(
                                text = if (ru) "Войти в аккаунт" else "Sign in",
                                onClick = { state.openGuestLogin() },
                                height = 48.dp,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        AdaptiveHubStrip(state = state, compact = compact, ru = ru)
                    } else {
                        val hour = currentHour()
                        WireText(
                            text = if (ru) {
                                "${Greeting.forHour(hour)}, ${state.firstName()}"
                            } else {
                                "Hello, ${state.firstName()}"
                            },
                            size = greetingSize,
                            lineHeight = (greetingSize.value * 1.05f).sp,
                            weight = FontWeight.ExtraBold,
                            color = SiriusColors.Ink,
                            letterSpacing = (-greetingSize.value * 0.04f).sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        WireText(
                            text = summitSubtitle(todayMoscow),
                            size = if (compact) 13.5.sp else 14.5.sp,
                            lineHeight = if (compact) 19.sp else 20.5.sp,
                            color = SiriusColors.Muted,
                        )
                        Spacer(Modifier.height(14.dp))

                        if (upcoming != null) {
                            HomeEventCard(
                                start = upcoming.start,
                                end = upcoming.end,
                                title = upcoming.title,
                                meta = upcoming.meta,
                                timerLabel = formatEventCountdown(upcoming.targetMs, nowMs, compact),
                                statusLabel = if (upcoming.isMeeting) (if (ru) "Принята" else "Accepted") else null,
                                onClick = {
                                    if (upcoming.isMeeting) {
                                        state.openMeeting(upcoming.id)
                                    } else {
                                        state.openSession(upcoming.id)
                                    }
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        if (routeSuggestions.isNotEmpty()) {
                            val nextRoute = routeSuggestions.first()
                            HomeNextRouteCard(
                                suggestion = nextRoute,
                                totalCount = routeSuggestions.size,
                                compact = compact,
                                ru = ru,
                                onPlotRoute = {
                                    state.openMapWithRouteTo(
                                        poiId = nextRoute.poiId,
                                        title = nextRoute.title,
                                        subtitle = listOf(nextRoute.timeLabel, nextRoute.venueLabel)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" · "),
                                    )
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        if (state.incomingPending.isNotEmpty()) {
                            RequestCard(
                                count = state.incomingPending.size,
                                onClick = { state.openPeopleMeetings() },
                            )
                            Spacer(Modifier.height(14.dp))
                        }

                        // MSS Adaptive Hub quick-access strip
                        AdaptiveHubStrip(state = state, compact = compact, ru = ru)
                        Spacer(Modifier.height(18.dp))

                        // Curated "Рекомендуем познакомиться"
                        CuratedMatchDeck(
                            state = state,
                            compact = compact,
                            showHeader = true,
                            showViewAll = true,
                        )
                    }

                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = if (ru) "Новости" else "News",
                            size = 18.sp,
                            lineHeight = 22.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                            letterSpacing = (-0.36).sp,
                            modifier = Modifier.weight(1f),
                        )
                        WireText(
                            text = if (selectedCategory == null) {
                                if (ru) "Фильтры" else "Filters"
                            } else {
                                if (ru) "Фильтры, 1" else "Filters, 1"
                            },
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
                            Tag(selectedCategory.orEmpty(), background = SiriusColors.TealTint, color = SiriusColors.TealDeep)
                            Spacer(Modifier.width(10.dp))
                            WireText(
                                text = if (ru) "Сбросить" else "Reset",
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
                            title = if (ru) "Новостей пока нет" else "No news yet",
                            text = if (ru) {
                                "Когда организаторы опубликуют новости, они появятся здесь."
                            } else {
                                "Summit announcements will appear here once published."
                            },
                        )
                    } else {
                        val featured = visiblePosts.first()
                        FeaturedPostCard(featured, ru) { state.openPost(featured.id) }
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
                    Spacer(Modifier.height(28.dp))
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
                    text = if (ru) "Фильтры" else "Filters",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { filterOpen = false })
            }
            Spacer(Modifier.height(18.dp))
            WireText(if (ru) "Рубрики" else "Topics", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            FilterChipFlow(
                options = listOf<String?>(null) + categories,
                selected = selectedCategory,
                allLabel = if (ru) "Все" else "All",
                onSelect = { selectedCategory = it },
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiriusButton(
                    text = if (ru) "Сбросить" else "Reset",
                    onClick = { selectedCategory = null },
                    kind = SiriusButtonKind.Secondary,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
                SiriusButton(
                    text = if (ru) "Применить" else "Apply",
                    onClick = { filterOpen = false },
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            }
        }
    }
}

private data class HubTileSpec(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val badge: String? = null,
    val liveBadge: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun AdaptiveHubStrip(
    state: AppState,
    compact: Boolean,
    ru: Boolean,
) {
    val activePollsCount = state.polls.count { !it.isVoted && it.status != "closed" }
    val boothsCount = state.partners.size.takeIf { it > 0 } ?: SIRIUS_BIOTECH_2027_EXHIBITORS.size
    val tiles = listOf(
        HubTileSpec(
            title = if (ru) "Опросы" else "Polls",
            subtitle = if (ru) "Голосования саммита" else "Summit polls",
            icon = WireIcons.News,
            badge = if (activePollsCount > 0) activePollsCount.toString() else null,
            liveBadge = false,
            onClick = { state.openPolls() },
        ),
        HubTileSpec(
            title = if (ru) "Партнёры" else "Partners",
            subtitle = if (ru) "Стенды и компании" else "Booths & companies",
            icon = WireIcons.Map,
            badge = boothsCount.toString(),
            onClick = { state.openPartners() },
        ),
        HubTileSpec(
            title = if (ru) "Мой QR" else "My QR",
            subtitle = if (ru) "Бейдж участника" else "Attendee badge",
            icon = WireIcons.Person,
            onClick = { state.openQrBadge() },
        ),
        HubTileSpec(
            title = if (ru) "Слоты встреч" else "Availability",
            subtitle = if (ru) "До ${state.availabilityDailyCap} в день" else "Up to ${state.availabilityDailyCap}/day",
            icon = WireIcons.Calendar,
            onClick = { state.openMeetingAvailability() },
        ),
        HubTileSpec(
            title = if (ru) "Интересы" else "Interests",
            subtitle = if (ru) "Настройка подбора" else "Match preferences",
            icon = WireIcons.People,
            badge = null,
            onClick = { state.openMicroOnboarding() },
        ),
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        WireText(
            text = if (ru) "Быстрый доступ" else "Summit Hub",
            size = 15.sp,
            lineHeight = 19.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
        )
        Spacer(Modifier.height(8.dp))
        if (compact) {
            // 2-2-1 layout on compact phones (<340dp) so labels stay crisp
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdaptiveHubTile(tiles[0], Modifier.weight(1f))
                    AdaptiveHubTile(tiles[1], Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdaptiveHubTile(tiles[2], Modifier.weight(1f))
                    AdaptiveHubTile(tiles[3], Modifier.weight(1f))
                }
                AdaptiveHubTile(tiles[4], Modifier.fillMaxWidth())
            }
        } else {
            // 3 + 2 balanced adaptive grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdaptiveHubTile(tiles[0], Modifier.weight(1f))
                    AdaptiveHubTile(tiles[1], Modifier.weight(1f))
                    AdaptiveHubTile(tiles[2], Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdaptiveHubTile(tiles[3], Modifier.weight(1f))
                    AdaptiveHubTile(tiles[4], Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AdaptiveHubTile(
    tile: HubTileSpec,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(SiriusShape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, SiriusShape)
            .clickable(onClick = tile.onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.TealTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = tile.icon,
                    contentDescription = tile.title,
                    tint = SiriusColors.TealDark,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (!tile.badge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(SiriusShape)
                        .background(if (tile.liveBadge) SiriusColors.Danger else SiriusColors.TealTint)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    WireText(
                        text = tile.badge,
                        size = 9.5.sp,
                        lineHeight = 12.sp,
                        weight = FontWeight.ExtraBold,
                        color = if (tile.liveBadge) Color.White else SiriusColors.TealDeep,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        WireText(
            text = tile.title,
            size = 12.5.sp,
            lineHeight = 15.5.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        WireText(
            text = tile.subtitle,
            size = 10.5.sp,
            lineHeight = 13.5.sp,
            color = SiriusColors.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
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

@Composable
private fun HomeEventCard(
    start: String,
    end: String,
    title: String,
    meta: String,
    timerLabel: String,
    statusLabel: String?,
    onClick: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compact = maxWidth < 300.dp
        AppCard(
            onClick = onClick,
            background = SiriusColors.TealTint,
            borderColor = SiriusColors.TealTintStrong,
            padding = PaddingValues(if (compact) 15.dp else 17.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(SiriusShape)
                        .background(SiriusColors.Surface)
                        .padding(
                            horizontal = if (compact) 8.dp else 10.dp,
                            vertical = if (compact) 4.dp else 5.dp,
                        ),
                ) {
                    WireText(
                        text = "БЛИЖАЙШЕЕ МЕРОПРИЯТИЕ",
                        size = if (compact) 9.5.sp else 11.sp,
                        lineHeight = if (compact) 12.sp else 14.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Muted,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                WireText(
                    text = timerLabel,
                    size = if (compact) 9.5.sp else 11.sp,
                    lineHeight = if (compact) 12.sp else 14.sp,
                    color = SiriusColors.TealDeep,
                    weight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.height(if (compact) 11.dp else 13.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.width(if (compact) 42.dp else 48.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    WireText(
                        start,
                        size = if (compact) 13.sp else 14.sp,
                        lineHeight = if (compact) 16.sp else 17.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.TealDeep,
                        softWrap = false,
                    )
                    WireText(
                        end,
                        size = 11.sp,
                        lineHeight = 14.sp,
                        color = SiriusColors.Muted,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier
                        .width(1.dp)
                        .height(if (compact) 48.dp else 52.dp)
                        .background(SiriusColors.TealTintStrong),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    WireText(
                        text = title,
                        size = if (compact) 14.5.sp else 16.sp,
                        lineHeight = if (compact) 18.sp else 20.5.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    WireText(
                        text = meta,
                        size = if (compact) 11.sp else 12.sp,
                        lineHeight = if (compact) 15.sp else 16.5.sp,
                        color = SiriusColors.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (statusLabel != null) {
                    Spacer(Modifier.width(8.dp))
                    StatusPill(statusLabel, active = true)
                }
            }
        }
    }
}

@Composable
private fun HomeNextRouteCard(
    suggestion: UpcomingRouteSuggestion,
    totalCount: Int,
    compact: Boolean,
    ru: Boolean,
    onPlotRoute: () -> Unit,
) {
    val kindBadge = when (suggestion.kind) {
        "meeting" -> if (ru) "Встреча 1:1" else "1:1 Meeting"
        "booth" -> if (ru) "Стенд" else "Booth"
        else -> if (ru) "Сессия" else "Session"
    }
    val venueSummary = buildString {
        if (suggestion.timeLabel.isNotBlank()) append(suggestion.timeLabel)
        val venue = suggestion.venueLabel.ifBlank { suggestion.poiTitle }
        if (venue.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(venue)
        }
    }
    AppCard(
        background = SiriusColors.Surface,
        borderColor = SiriusColors.Teal.copy(alpha = 0.45f),
        padding = PaddingValues(if (compact) 14.dp else 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(SiriusShape)
                    .background(SiriusColors.TealTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Map,
                    contentDescription = null,
                    tint = SiriusColors.TealDark,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(9.dp))
            WireText(
                text = if (ru) "Куда идти дальше" else "Where to go next",
                size = if (compact) 13.5.sp else 14.5.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Tag(
                text = kindBadge,
                background = SiriusColors.TealTint,
                color = SiriusColors.TealDeep,
            )
        }
        Spacer(Modifier.height(9.dp))
        WireText(
            text = suggestion.title,
            size = if (compact) 14.5.sp else 15.5.sp,
            lineHeight = 19.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (venueSummary.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            WireText(
                text = venueSummary,
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WireText(
                text = if (ru) "2 этаж · ${suggestion.poiTitle}" else "Floor 2 · ${suggestion.poiTitle}",
                size = 11.5.sp,
                lineHeight = 15.sp,
                weight = FontWeight.SemiBold,
                color = SiriusColors.TealDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (totalCount > 1) {
                WireText(
                    text = if (ru) "• ещё ${totalCount - 1}" else "• +${totalCount - 1} more",
                    size = 11.5.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Spacer(Modifier.height(11.dp))
        SiriusButton(
            text = if (ru) "Маршрут на карте" else "Route on map",
            onClick = onPlotRoute,
            height = 44.dp,
        )
    }
}

@Composable
private fun RequestCard(count: Int, onClick: () -> Unit) {
    AppCard(
        onClick = onClick,
        background = SiriusColors.WarnBg,
        borderColor = SiriusColors.Warn.copy(alpha = 0.35f),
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
private fun FeaturedPostCard(post: PostItem, ru: Boolean, onClick: () -> Unit) {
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
            letterSpacing = (-0.36).sp,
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
            WireText(if (ru) "Читать →" else "Read →", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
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
)

private fun pickHomeUpcoming(state: AppState, nowMs: Long): HomeUpcoming? {
    val profileId = state.profile?.id.orEmpty()
    val meetings = state.meetings
        .filter { it.status == "accepted" }
        .filter { it.ownerId == profileId || it.personId == profileId }
        .mapNotNull { meeting ->
            val target = meetingTargetMillis(meeting.startsAt) ?: return@mapNotNull null
            val otherId = if (meeting.ownerId == profileId) meeting.personId else meeting.ownerId
            val otherName = state.people.firstOrNull { it.id == otherId }?.name ?: "Участник"
            HomeUpcoming(
                isMeeting = true,
                id = meeting.id,
                title = meeting.title,
                meta = "$otherName, ${meeting.location}",
                start = meeting.startClock,
                end = meeting.endClock,
                targetMs = target,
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
