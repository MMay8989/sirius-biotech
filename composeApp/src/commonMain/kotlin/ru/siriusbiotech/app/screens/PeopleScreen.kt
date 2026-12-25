package ru.siriusbiotech.app.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.RecHideReason
import ru.siriusbiotech.app.data.RecMatchCard
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.data.personCategory
import ru.siriusbiotech.app.data.personInterests
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.DividerLine
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.GuestPromptCard
import ru.siriusbiotech.app.design.FilterChipFlow
import ru.siriusbiotech.app.design.LoadingBlock
import ru.siriusbiotech.app.design.PhotoHero
import ru.siriusbiotech.app.design.MainTabBottomSpacer
import ru.siriusbiotech.app.design.PhotoPlaceholder
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SearchField
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireStatus
import ru.siriusbiotech.app.design.WireStatusTone
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.horizontalSwipe
import ru.siriusbiotech.app.design.rememberPhotoPullConnection
import ru.siriusbiotech.app.design.rememberPhotoPullState

@Composable
fun PeopleScreen(state: AppState) {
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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .horizontalSwipe(
                    onSwipeLeft = { if (state.peopleTab < 2) state.peopleTab += 1 },
                    onSwipeRight = { if (state.peopleTab > 0) state.peopleTab -= 1 },
                ),
        ) {
            val compact = maxWidth < 340.dp
            val scrollState = remember(state.peopleTab) { ScrollState(0) }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 17.dp),
            ) {
                Spacer(Modifier.height(14.dp))
                val titleSize = if (compact) 25.sp else 28.sp
                WireText(
                    text = "Люди",
                    size = titleSize,
                    lineHeight = (titleSize.value * 1.05f).sp,
                    weight = FontWeight.ExtraBold,
                    color = SiriusColors.Ink,
                    letterSpacing = (-titleSize.value * 0.04f).sp,
                )
                Spacer(Modifier.height(12.dp))
                SegmentedTabs(
                    options = listOf("Поиск", "Для Вас", "Встречи"),
                    selectedIndex = state.peopleTab,
                    onSelect = { state.peopleTab = it },
                )
                Spacer(Modifier.height(12.dp))
                when (state.peopleTab) {
                    0 -> PeopleSearchTab(state, compact)
                    1 -> if (state.isGuest) GuestPromptCard(
                        state = state,
                        title = "Рекомендации доступны после входа",
                        text = "Войдите в аккаунт, чтобы видеть персональные рекомендации участников.",
                    ) else PeopleRecommendationsTab(state, compact)
                    else -> if (state.isGuest) GuestPromptCard(
                        state = state,
                        title = "Встречи доступны после входа",
                        text = "Войдите в аккаунт, чтобы назначать встречи и управлять заявками.",
                    ) else MeetingsTab(state, compact)
                }
                MainTabBottomSpacer(extra = 28.dp)
            }
        }
        }
    }
}

@Composable
private fun PeopleSearchTab(state: AppState, compact: Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    var filtersOpen by remember { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCompany by rememberSaveable { mutableStateOf<String?>(null) }

    val me = state.profile?.id
    val basePeople = remember(state.people, me) { state.people.filter { it.id != me } }
    val categories = remember(basePeople) { basePeople.map { it.categoryLabel }.distinct().sorted() }
    val companies = remember(basePeople) { basePeople.map { it.company }.filter { it.isNotBlank() }.distinct().sorted() }
    val visiblePeople = remember(basePeople, query, selectedCategory, selectedCompany) {
        val q = query.trim()
        basePeople
            .filter { selectedCategory == null || it.categoryLabel == selectedCategory }
            .filter { selectedCompany == null || it.company == selectedCompany }
            .filter { person ->
                q.isBlank() || (
                    listOf(person.name, person.company, person.position, person.bio) +
                        person.interestList
                    ).any { it.contains(q, ignoreCase = true) }
            }
    }

    val ru = state.lang != "en"
    if (!state.isGuest) {
        CuratedMatchDeck(
            state = state,
            compact = compact,
            showHeader = true,
            showViewAll = false,
        )
        Spacer(Modifier.height(16.dp))
        WireText(
            text = if (ru) "Каталог участников" else "Participant directory",
            size = 18.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            letterSpacing = (-0.36).sp,
        )
        Spacer(Modifier.height(10.dp))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = if (compact) "Имя, компания, тег" else "Имя, организация или тег",
            modifier = Modifier.weight(1f),
            minHeight = 44.dp,
        )
        PillButton(
            text = "Фильтры",
            onClick = { filtersOpen = true },
            modifier = Modifier.width(if (compact) 72.dp else 78.dp),
            height = 44.dp,
            horizontalPadding = 10.dp,
            fontSize = 12.sp,
        )
    }
    Spacer(Modifier.height(10.dp))
    WireText(
        text = "Найдено: ${visiblePeople.size}",
        size = 12.5.sp,
        lineHeight = 16.sp,
        color = SiriusColors.Muted,
    )
    Spacer(Modifier.height(8.dp))

    if (visiblePeople.isEmpty()) {
        EmptyState(
            title = "Никого не нашли",
            text = "Попробуйте изменить запрос или сбросить фильтры.",
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            visiblePeople.forEach { person ->
                PersonListCard(
                    person = person,
                    compact = compact,
                    onClick = { state.openPerson(person.id) },
                )
            }
        }
    }

    if (filtersOpen) {
        WireBottomSheet(onDismiss = { filtersOpen = false }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Фильтры каталога",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { filtersOpen = false })
            }
            Spacer(Modifier.height(18.dp))
            WireText("Категория", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            PeopleFilterChips(
                options = listOf<String?>(null) + categories,
                selected = selectedCategory,
                allLabel = "Все",
                onSelect = { selectedCategory = it },
            )
            Spacer(Modifier.height(14.dp))
            WireText("Организация", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            PeopleFilterChips(
                options = listOf<String?>(null) + companies,
                selected = selectedCompany,
                allLabel = "Все",
                onSelect = { selectedCompany = it },
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiriusButton(
                    text = "Сбросить",
                    onClick = {
                        selectedCategory = null
                        selectedCompany = null
                    },
                    kind = SiriusButtonKind.Secondary,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
                SiriusButton(
                    text = "Применить",
                    onClick = { filtersOpen = false },
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            }
        }
    }
}

@Composable
private fun PeopleFilterChips(
    options: List<String?>,
    selected: String?,
    allLabel: String,
    onSelect: (String?) -> Unit,
) {
    FilterChipFlow(options = options, selected = selected, allLabel = allLabel, onSelect = onSelect)
}

@Composable
private fun PersonListCard(person: Person, compact: Boolean, onClick: () -> Unit) {
    AppCard(onClick = onClick, padding = PaddingValues(if (compact) 15.dp else 17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemotePhoto(url = person.avatarUrl, size = if (compact) 48.dp else 54.dp)
            Spacer(Modifier.width(if (compact) 10.dp else 12.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = person.name,
                    size = if (compact) 14.5.sp else 15.5.sp,
                    lineHeight = if (compact) 18.sp else 19.5.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WireText(
                    text = person.position.ifBlank { person.categoryLabel },
                    size = if (compact) 12.sp else 12.5.sp,
                    lineHeight = if (compact) 15.sp else 16.sp,
                    color = SiriusColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (person.company.isNotBlank()) {
                    WireText(
                        text = person.company,
                        size = if (compact) 12.sp else 12.5.sp,
                        lineHeight = if (compact) 15.sp else 16.sp,
                        color = SiriusColors.Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val tags = person.interestList.take(if (compact) 1 else 2)
                    tags.forEach { Tag(it) }
                }
            }
            Spacer(Modifier.width(6.dp))
            WireText("→", size = 14.sp, lineHeight = 17.sp, color = SiriusColors.Muted, softWrap = false)
        }
    }
}

@Composable
private fun PeopleRecommendationsTab(state: AppState, compact: Boolean) {
    val ru = state.lang != "en"
    AppCard(padding = PaddingValues(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                WireText(
                    text = if (ru) "Взаимный подбор 2027" else "Mutual Matching 2027",
                    size = 17.sp,
                    lineHeight = 21.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                )
                WireText(
                    text = if (ru) {
                        "До 3 точных контактов в день по ролям, стадии и общим темам. Без информационного шума."
                    } else {
                        "Up to 3 high-precision contacts daily by role, stage, and shared topics."
                    },
                    size = if (compact) 12.5.sp else 13.sp,
                    lineHeight = if (compact) 17.sp else 18.5.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(11.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillButton(
                text = if (ru) "Настроить интересы" else "Tune interests",
                onClick = { state.openMicroOnboarding() },
                primary = true,
                height = 38.dp,
                horizontalPadding = 12.dp,
                fontSize = 12.sp,
            )
            PillButton(
                text = if (ru) "Обновить" else "Refresh",
                onClick = { state.loadRecommendations(force = true) },
                primary = false,
                loading = state.recLoading,
                height = 38.dp,
                horizontalPadding = 12.dp,
                fontSize = 12.sp,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    CuratedMatchDeck(
        state = state,
        compact = compact,
        showHeader = true,
        showViewAll = false,
    )
}

@Composable
internal fun CuratedMatchDeck(
    state: AppState,
    compact: Boolean,
    showHeader: Boolean = true,
    showViewAll: Boolean = false,
) {
    val ru = state.lang != "en"
    var hideTarget by remember { mutableStateOf<RecMatchCard?>(null) }
    var introTarget by remember { mutableStateOf<RecMatchCard?>(null) }

    LaunchedEffect(state.profile?.id, state.people.size) {
        if (!state.isGuest && state.profile != null && state.recommendedMatches.isEmpty() && !state.recLoading && !state.recResponse.abstained) {
            state.loadRecommendations()
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    WireText(
                        text = if (ru) "Лучшие 3 знакомства на сегодня" else "Top 3 matches for today",
                        size = if (compact) 16.5.sp else 18.sp,
                        lineHeight = if (compact) 20.sp else 22.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        letterSpacing = (-0.32).sp,
                    )
                    WireText(
                        text = if (ru) "С учётом ролей, стадии и общих слотов" else "By role, stage & common slots",
                        size = 11.5.sp,
                        lineHeight = 15.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(SiriusShape)
                        .background(SiriusColors.TealTint)
                        .border(1.dp, SiriusColors.TealTintStrong, SiriusShape)
                        .clickable { state.openMicroOnboarding() }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                ) {
                    WireText(
                        text = if (ru) "Настроить интересы" else "Interests",
                        size = 11.sp,
                        lineHeight = 13.5.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.TealDeep,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            if (showViewAll) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    WireText(
                        text = if (ru) "Все рекомендации →" else "All matches →",
                        size = 12.sp,
                        lineHeight = 15.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.Accent,
                        modifier = Modifier
                            .clip(SiriusShape)
                            .clickable { state.openPeopleRecommendations() }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        when {
            state.recLoading && state.recommendedMatches.isEmpty() -> {
                LoadingBlock(text = if (ru) "Подбираем лучшие знакомства…" else "Finding your top matches…")
            }
            state.recommendedMatches.isEmpty() -> {
                CalibratedAbstentionCard(
                    state = state,
                    message = state.recResponse.abstentionMessage,
                    ru = ru,
                )
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    state.recommendedMatches.take(3).forEach { card ->
                        CuratedMatchCard(
                            state = state,
                            card = card,
                            compact = compact,
                            saved = card.personId in state.savedRecIds,
                            onOpenProfile = { state.openPerson(card.personId) },
                            onBook = {
                                state.submitRecFeedback(card.personId, "like")
                                state.openBooking(card.personId)
                            },
                            onOpenIntro = {
                                state.loadIcebreakers(card.personId)
                                introTarget = card
                            },
                            onToggleSave = { state.submitRecFeedback(card.personId, "save") },
                            onRequestHide = { hideTarget = card },
                        )
                    }
                }
            }
        }
    }

    hideTarget?.let { target ->
        DiagnosticHideSheet(
            card = target,
            ru = ru,
            onDismiss = { hideTarget = null },
            onSelectReason = { reason ->
                hideTarget = null
                state.submitRecFeedback(target.personId, "hide", reason.code)
            },
        )
    }

    introTarget?.let { target ->
        WarmIntroIcebreakerSheet(
            state = state,
            card = target,
            onDismiss = { introTarget = null },
        )
    }
}

@Composable
private fun CalibratedAbstentionCard(
    state: AppState,
    message: String,
    ru: Boolean,
) {
    AppCard(
        padding = PaddingValues(17.dp),
        background = SiriusColors.Surface,
        borderColor = SiriusColors.Line,
    ) {
        Tag(
            text = if (ru) "Честный подбор · без случайного шума" else "Calibrated abstention · zero noise",
            background = SiriusColors.InfoSoft,
            color = SiriusColors.OnInfoSoft,
        )
        Spacer(Modifier.height(10.dp))
        WireText(
            text = if (ru) "На сегодня сильных совпадений больше нет" else "No more high-confidence matches today",
            size = 16.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
        )
        Spacer(Modifier.height(5.dp))
        WireText(
            text = message.ifBlank {
                if (ru) {
                    "Мы не заполняем ленту слабыми совпадениями. Уточните интересы или выберите собеседника в каталоге участников."
                } else {
                    "We never pad your deck with low-confidence profiles. Update your interests or explore the directory."
                }
            },
            size = 13.sp,
            lineHeight = 18.5.sp,
            color = SiriusColors.Muted,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillButton(
                text = if (ru) "Настроить интересы" else "Tune interests",
                onClick = { state.openMicroOnboarding() },
                primary = true,
                height = 40.dp,
                horizontalPadding = 12.dp,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            PillButton(
                text = if (ru) "Обновить" else "Refresh",
                onClick = { state.loadRecommendations(force = true) },
                primary = false,
                height = 40.dp,
                horizontalPadding = 12.dp,
                fontSize = 12.sp,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CuratedMatchCard(
    state: AppState,
    card: RecMatchCard,
    compact: Boolean,
    saved: Boolean,
    onOpenProfile: () -> Unit,
    onBook: () -> Unit,
    onOpenIntro: () -> Unit,
    onToggleSave: () -> Unit,
    onRequestHide: () -> Unit,
) {
    val ru = state.lang != "en"
    val resolvedName = card.name.ifBlank { card.person?.name.orEmpty().ifBlank { "Участник" } }
    val resolvedAvatar = card.avatarUrl.ifBlank { card.person?.avatarUrl.orEmpty() }
    val matchPct = (card.mutualProbability.coerceIn(0.0, 1.0) * 100.0).toInt().coerceIn(55, 99)
    val previewDraft = (state.icebreakersCache[card.personId] ?: card.icebreakers).firstOrNull()

    AppCard(
        onClick = onOpenProfile,
        padding = PaddingValues(if (compact) 14.dp else 16.dp),
    ) {
        // Header: Avatar + Name/Subtitle + Mutual / Exploratory Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            RemotePhoto(url = resolvedAvatar, size = if (compact) 44.dp else 48.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = resolvedName,
                    size = if (compact) 15.sp else 16.sp,
                    lineHeight = if (compact) 18.5.sp else 20.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (card.subtitle.isNotBlank()) {
                    WireText(
                        text = card.subtitle,
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (card.isExploratory) {
                Tag(
                    text = if (ru) "Рекомендация" else "Suggested",
                    background = SiriusColors.AccentPurpleSoft,
                    color = SiriusColors.OnAccentPurpleSoft,
                )
            } else {
                Tag(
                    text = if (ru) "Взаимно $matchPct%" else "Match $matchPct%",
                    background = SiriusColors.TealTint,
                    color = SiriusColors.TealDeep,
                )
            }
        }

        // Goldilocks XAI tags & concise headline
        if (card.matchedTags.isNotEmpty() || card.nextCommonSlot.isNotBlank()) {
            Spacer(Modifier.height(9.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                card.matchedTags.take(3).forEach { tag ->
                    Tag(
                        text = tag,
                        background = SiriusColors.TealTint,
                        color = SiriusColors.TealDeep,
                    )
                }
                if (card.nextCommonSlot.isNotBlank()) {
                    Tag(
                        text = card.nextCommonSlot,
                        background = SiriusColors.OkBg,
                        color = SiriusColors.OkInk,
                    )
                }
            }
        }

        val headline = card.reasonHeadline.ifBlank { card.reasonBullets.firstOrNull().orEmpty() }
        if (headline.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            WireText(
                text = headline,
                size = 13.sp,
                lineHeight = 18.sp,
                weight = FontWeight.SemiBold,
                color = SiriusColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val extraBullet = card.reasonBullets.firstOrNull { it != headline }
        if (!extraBullet.isNullOrBlank()) {
            WireText(
                text = "• $extraBullet",
                size = 12.sp,
                lineHeight = 16.5.sp,
                color = SiriusColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }

        // Grounded Icebreaker Preview Strip (1-tap to open 3-tone Warm-Intro Sheet)
        if (previewDraft != null) {
            Spacer(Modifier.height(9.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .background(SiriusColors.SoftBg)
                    .border(1.dp, SiriusColors.Line, SiriusShape)
                    .clickable(onClick = onOpenIntro)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        text = if (ru) "Сообщение · ${previewDraft.displayTone}" else "Message · ${previewDraft.displayTone}",
                        size = 11.sp,
                        lineHeight = 14.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.TealDark,
                        modifier = Modifier.weight(1f),
                    )
                    WireText(
                        text = if (ru) "3 тона →" else "3 tones →",
                        size = 11.sp,
                        lineHeight = 14.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.Accent,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.height(3.dp))
                WireText(
                    text = previewDraft.text,
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(11.dp))
        DividerLine()
        Spacer(Modifier.height(10.dp))

        // 1-tap Action Bar: Назначить · Интро · Сохранить · Скрыть
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PillButton(
                text = if (ru) "Назначить" else "Book",
                onClick = onBook,
                primary = true,
                height = 36.dp,
                horizontalPadding = if (compact) 9.dp else 12.dp,
                fontSize = if (compact) 11.5.sp else 12.sp,
            )
            PillButton(
                text = if (ru) "Написать" else "Message",
                onClick = onOpenIntro,
                primary = false,
                height = 36.dp,
                horizontalPadding = if (compact) 9.dp else 12.dp,
                fontSize = if (compact) 11.5.sp else 12.sp,
            )
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(SiriusShape)
                    .background(if (saved) SiriusColors.TealTint else SiriusColors.Surface)
                    .border(
                        width = 1.5.dp,
                        color = if (saved) SiriusColors.TealDark else SiriusColors.Line,
                        shape = SiriusShape,
                    )
                    .clickable(onClick = onToggleSave)
                    .padding(horizontal = if (compact) 8.dp else 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = if (saved) (if (ru) "Сохр. ✓" else "Saved") else (if (ru) "Сохранить" else "Save"),
                    size = if (compact) 11.sp else 11.5.sp,
                    lineHeight = 14.sp,
                    weight = FontWeight.SemiBold,
                    color = if (saved) SiriusColors.TealDeep else SiriusColors.Ink,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.weight(1f))
            WireText(
                text = if (ru) "Скрыть" else "Hide",
                size = if (compact) 11.sp else 12.sp,
                lineHeight = 14.sp,
                weight = FontWeight.SemiBold,
                color = SiriusColors.Muted,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(SiriusShape)
                    .clickable(onClick = onRequestHide)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
internal fun DiagnosticHideSheet(
    card: RecMatchCard,
    ru: Boolean,
    onDismiss: () -> Unit,
    onSelectReason: (RecHideReason) -> Unit,
) {
    WireBottomSheet(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                WireText(
                    text = if (ru) "Почему скрыть рекомендацию?" else "Why hide this match?",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                )
                WireText(
                    text = card.name.ifBlank { card.person?.name.orEmpty() },
                    size = 13.sp,
                    lineHeight = 17.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            CloseButton(onClick = onDismiss)
        }
        Spacer(Modifier.height(10.dp))
        WireText(
            text = if (ru) {
                "Причина помогает мгновенно перестроить ленту без искажения ваших общих интересов."
            } else {
                "Diagnostic feedback re-ranks your slate immediately without corrupting your core interests."
            },
            size = 12.5.sp,
            lineHeight = 17.sp,
            color = SiriusColors.Muted,
        )
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RecHideReason.entries.forEach { reason ->
                val (title, hint) = when (reason) {
                    RecHideReason.AlreadyKnow -> if (ru) {
                        "Уже знакомы" to "Уберём из списка — похожие роли и темы останутся"
                    } else {
                        "Already know" to "Exclude only this person; keep similar roles & topics"
                    }
                    RecHideReason.WrongRoleOrStage -> if (ru) {
                        "Не моя роль / стадия" to "Скорректируем ролевую и стадийную матрицу"
                    } else {
                        "Wrong role / stage" to "Adjust role & R&D stage filter for today"
                    }
                    RecHideReason.NoTimeToday -> if (ru) {
                        "Нет времени сегодня" to "Отложим контакт до завтра без штрафа профилю"
                    } else {
                        "No time today" to "Snooze until tomorrow without penalizing preferences"
                    }
                    RecHideReason.WrongTopic -> if (ru) {
                        "Не моя тема" to "Снизим вес этой научной тематики в подборе"
                    } else {
                        "Not my topic" to "Down-weight this topic in your session slate"
                    }
                }
                AppCard(
                    onClick = { onSelectReason(reason) },
                    padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            WireText(
                                text = title,
                                size = 14.5.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                            )
                            WireText(
                                text = hint,
                                size = 12.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        WireText("→", size = 14.sp, lineHeight = 16.sp, color = SiriusColors.Muted, softWrap = false)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WarmIntroIcebreakerSheet(
    state: AppState,
    card: RecMatchCard,
    onDismiss: () -> Unit,
) {
    val ru = state.lang != "en"
    LaunchedEffect(card.personId) {
        state.loadIcebreakers(card.personId)
    }
    val drafts = state.icebreakersCache[card.personId].orEmpty().ifEmpty { card.icebreakers }
    var toneIndex by remember(card.personId) { mutableIntStateOf(0) }
    val activeDraft = drafts.getOrNull(toneIndex.coerceIn(0, (drafts.size - 1).coerceAtLeast(0)))
    var messageText by remember(card.personId, toneIndex, activeDraft?.text) {
        mutableStateOf(activeDraft?.text.orEmpty())
    }
    val targetPerson = card.person ?: state.people.firstOrNull { it.id == card.personId }

    WireBottomSheet(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                WireText(
                    text = if (ru) "Начать диалог" else "Start conversation",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                )
                WireText(
                    text = card.name.ifBlank { targetPerson?.name.orEmpty() },
                    size = 13.sp,
                    lineHeight = 17.sp,
                    color = SiriusColors.TealDark,
                    weight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            CloseButton(onClick = onDismiss)
        }

        Spacer(Modifier.height(10.dp))
        Tag(
            text = if (ru) "Ознакомительная встреча · 15 мин" else "Intro meeting · 15 min",
            background = SiriusColors.InfoSoft,
            color = SiriusColors.OnInfoSoft,
        )

        Spacer(Modifier.height(12.dp))
        SegmentedTabs(
            options = if (drafts.size >= 3) {
                drafts.take(3).map { it.displayTone }
            } else {
                listOf("Деловой", "Краткий", "Научный")
            },
            selectedIndex = toneIndex,
            onSelect = { toneIndex = it },
        )

        Spacer(Modifier.height(12.dp))
        if (state.icebreakersLoading[card.personId] == true && drafts.isEmpty()) {
            LoadingBlock(text = if (ru) "Подбираем варианты приветствия…" else "Preparing greeting drafts…")
        } else {
            SiriusTextField(
                label = if (ru) "Текст сообщения (можно отредактировать)" else "Message draft (editable)",
                value = messageText,
                onValueChange = { messageText = it.take(600) },
                placeholder = if (ru) "Напишите короткое приветствие…" else "Write a brief intro…",
                singleLine = false,
            )
            val facts = activeDraft?.groundedFacts.orEmpty()
            if (facts.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                WireText(
                    text = if (ru) "Основано на фактах профиля:" else "Grounded in profile facts:",
                    size = 11.5.sp,
                    lineHeight = 15.sp,
                    weight = FontWeight.SemiBold,
                    color = SiriusColors.Muted,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    facts.take(3).forEach { fact ->
                        Tag(
                            text = fact,
                            background = SiriusColors.TealTint,
                            color = SiriusColors.TealDeep,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SiriusButton(
            text = if (ru) "Отправить интро в чат" else "Send intro to chat",
            onClick = {
                val p = targetPerson
                if (p != null && messageText.isNotBlank()) {
                    onDismiss()
                    state.sendIntroMessage(p, messageText)
                }
            },
            enabled = targetPerson != null && messageText.isNotBlank() && !state.creatingChat,
            loading = state.creatingChat,
            height = 48.dp,
        )
        Spacer(Modifier.height(8.dp))
        SiriusButton(
            text = if (ru) "Назначить 1:1 встречу" else "Book 1:1 meeting",
            onClick = {
                onDismiss()
                state.submitRecFeedback(card.personId, "like")
                state.openBooking(card.personId)
            },
            kind = SiriusButtonKind.Secondary,
            height = 46.dp,
        )
    }
}

@Composable
private fun MeetingsTab(state: AppState, compact: Boolean) {
    val subTab = state.meetingsTab
    var cancelTarget by remember { mutableStateOf<Meeting?>(null) }
    var acceptTarget by remember { mutableStateOf<Meeting?>(null) }
    var declineTarget by remember { mutableStateOf<Meeting?>(null) }
    val me = state.profile?.id.orEmpty()
    val incoming = remember(state.meetings, me) {
        state.meetings.filter { it.isIncoming(me) && it.status == "pending" }
            .sortedBy { it.startsAt }
    }
    val outgoing = remember(state.meetings, me) {
        state.meetings.filter { it.isOutgoing(me) && it.status == "pending" }
            .sortedBy { it.startsAt }
    }
    val scheduled = remember(state.meetings, me) {
        state.meetings.filter {
            (it.ownerId == me || it.personId == me) && it.status == "accepted"
        }.sortedBy { it.startsAt }
    }
    val history = remember(state.meetings, me) {
        state.meetings.filter {
            (it.ownerId == me || it.personId == me) && it.status in listOf("declined", "cancelled")
        }.sortedByDescending { it.startsAt }
    }

    MeetingsSubTabs(
        compact = compact,
        selected = subTab,
        incomingCount = incoming.size,
        outgoingCount = outgoing.size,
        scheduledCount = scheduled.size,
        historyCount = history.size,
        onSelect = { state.meetingsTab = it },
    )
    Spacer(Modifier.height(12.dp))
    val list = when (subTab) {
        0 -> incoming
        1 -> outgoing
        2 -> scheduled
        else -> history
    }
    if (list.isEmpty()) {
        EmptyState(
            title = when (subTab) {
                0 -> "Входящих встреч нет"
                1 -> "Нет исходящих приглашений"
                2 -> "Запланированных встреч нет"
                else -> "История встреч пуста"
            },
            text = when (subTab) {
                0 -> "Когда участник предложит встречу, она появится здесь."
                1 -> "Назначьте встречу из профиля участника — она появится здесь."
                2 -> "Принятые встречи появятся здесь. Их можно отменить с указанием причины."
                else -> "Отклонённые и отменённые встречи будут здесь."
            },
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            list.forEach { meeting ->
                MeetingListCard(
                    state = state,
                    meeting = meeting,
                    me = me,
                    compact = compact,
                    mode = subTab,
                    onAccept = { acceptTarget = meeting },
                    onDecline = { declineTarget = meeting },
                    onCancel = { cancelTarget = meeting },
                )
            }
        }
    }

    cancelTarget?.let { target ->
        CancelMeetingSheet(
            state = state,
            meeting = target,
            compact = compact,
            loading = state.meetingActionId == target.id,
            onDismiss = {
                if (state.meetingActionId == null) cancelTarget = null
            },
            onConfirm = { reason ->
                state.cancelScheduledMeeting(target.id, reason) {
                    cancelTarget = null
                }
            },
        )
    }
    acceptTarget?.let { target ->
        AcceptMeetingConfirmModal(state = state, meeting = target, onDismiss = { acceptTarget = null })
    }
    declineTarget?.let { target ->
        DeclineMeetingConfirmModal(state = state, meeting = target, onDismiss = { declineTarget = null })
    }
}

@Composable
private fun MeetingsSubTabs(
    compact: Boolean,
    selected: Int,
    incomingCount: Int,
    outgoingCount: Int,
    scheduledCount: Int,
    historyCount: Int,
    onSelect: (Int) -> Unit,
) {
    val outer = SiriusShape
    val inner = SiriusShape
    val tabHeight = if (compact) 38.dp else 40.dp
    val touchHeight = 44.dp
    val labels = if (compact) {
        listOf("Вход.", "Исход.", "Запланир.")
    } else {
        listOf("Входящие", "Исходящие", "Запланированные")
    }
    val counts = listOf(incomingCount, outgoingCount, scheduledCount)
    val weights = if (compact) listOf(1f, 1.05f, 1.35f) else listOf(1.12f, 1.18f, 1.7f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 4.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(outer)
                .background(SiriusColors.SoftBg)
                .border(1.5.dp, SiriusColors.Line, outer)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val active = selected == index
                val count = counts[index]
                Box(
                    modifier = Modifier
                        .weight(weights[index])
                        .height(touchHeight)
                        .clickable { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(tabHeight)
                            .clip(inner)
                            .background(if (active) SiriusColors.Surface else Color.Transparent)
                            .then(
                                if (active) Modifier.border(1.5.dp, SiriusColors.Line, inner) else Modifier,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            WireText(
                                text = label,
                                size = if (compact) 11.sp else 10.5.sp,
                                lineHeight = if (compact) 13.5.sp else 13.sp,
                                weight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) SiriusColors.Ink else SiriusColors.Muted,
                                letterSpacing = (-0.12).sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (count > 0) {
                                MeetingCountBadge(count = count, active = active)
                            }
                        }
                    }
                }
            }
        }
        val historyActive = selected == 3
        val historySize = touchHeight + 4.dp
        Box(
            modifier = Modifier
                .size(historySize)
                .clickable { onSelect(3) },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(historySize)
                    .clip(SiriusShape)
                    .background(if (historyActive) SiriusColors.Surface else SiriusColors.SoftBg)
                    .border(1.5.dp, SiriusColors.Line, SiriusShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.History,
                    contentDescription = "История встреч",
                    tint = if (historyActive) SiriusColors.Ink else SiriusColors.Muted,
                    modifier = Modifier.size(if (compact) 18.dp else 19.dp),
                )
            }
            if (historyCount > 0) {
                MeetingCountBadge(
                    count = historyCount,
                    active = historyActive,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 1.dp, y = (-1).dp),
                )
            }
        }
    }
}

@Composable
private fun MeetingCountBadge(
    count: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    inverted: Boolean = false,
) {
    if (count <= 0) return
    val shape = SiriusShape
    val bg = when {
        inverted -> SiriusColors.Surface
        active -> SiriusColors.Dark
        else -> SiriusColors.TealTint
    }
    val fg = when {
        inverted -> SiriusColors.Dark
        active -> Color.White
        else -> SiriusColors.TealDeep
    }
    Box(
        modifier = modifier
            .heightIn(min = 17.dp)
            .widthIn(min = 17.dp)
            .clip(shape)
            .background(bg)
            .then(if (inverted) Modifier.border(1.5.dp, SiriusColors.Line, shape) else Modifier)
            .padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = if (count > 99) "99+" else count.toString(),
            size = 10.sp,
            lineHeight = 12.sp,
            weight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun MeetingListCard(
    state: AppState,
    meeting: Meeting,
    me: String,
    compact: Boolean,
    mode: Int,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onCancel: () -> Unit,
) {
    val incoming = meeting.isIncoming(me)
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val other = state.people.firstOrNull { it.id == otherId }
    val pendingIncoming = mode == 0 && meeting.status == "pending"
    val pendingOutgoing = mode == 1 && meeting.status == "pending"
    val scheduledMode = mode == 2
    val historyMode = mode == 3

    AppCard(
        onClick = { state.openMeeting(meeting.id) },
        padding = PaddingValues(if (compact) 15.dp else 17.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            WireText(
                text = meeting.title,
                size = if (compact) 14.5.sp else 15.5.sp,
                lineHeight = if (compact) 18.sp else 19.5.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            val statusText = when {
                meeting.status == "pending" && meeting.isOutgoing(me) -> "Ожидаем ответа"
                meeting.status == "pending" -> "Ожидает"
                meeting.status == "accepted" -> "Принята"
                meeting.status == "declined" -> "Отклонена"
                meeting.status == "cancelled" -> "Отменена"
                else -> meeting.statusLabel
            }
            val tone = when (meeting.status) {
                "accepted" -> WireStatusTone.Ok
                "declined", "cancelled" -> WireStatusTone.Bad
                else -> WireStatusTone.Warn
            }
            WireStatus(statusText, tone)
        }
        Spacer(Modifier.height(5.dp))
        WireText(
            text = "${meeting.dayLabel}, ${meeting.timeRangeWithZone}",
            size = if (compact) 12.sp else 12.5.sp,
            lineHeight = if (compact) 15.5.sp else 16.sp,
            color = SiriusColors.Muted,
        )
        if (mode == 0 || mode == 1) {
            Spacer(Modifier.height(8.dp))
            WireText(
                text = if (incoming) "Предлагает" else "Кому",
                size = if (compact) 12.sp else 12.5.sp,
                lineHeight = if (compact) 15.5.sp else 16.sp,
                color = SiriusColors.Muted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhotoPlaceholder(size = if (compact) 40.dp else 44.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = other?.name ?: "Участник",
                    size = if (compact) 14.5.sp else 15.5.sp,
                    lineHeight = if (compact) 18.sp else 19.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (other != null && other.position.isNotBlank()) {
                    WireText(
                        text = other.position,
                        size = if (compact) 12.sp else 12.5.sp,
                        lineHeight = if (compact) 15.5.sp else 16.sp,
                        color = SiriusColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (other != null && other.company.isNotBlank()) {
                    WireText(
                        text = other.company,
                        size = if (compact) 12.sp else 12.5.sp,
                        lineHeight = if (compact) 15.5.sp else 16.sp,
                        color = SiriusColors.Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (pendingIncoming) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    text = "Принять",
                    onClick = onAccept,
                    enabled = state.meetingActionId == null,
                    loading = state.meetingActionId == meeting.id,
                    height = 40.dp,
                )
                PillButton(
                    text = "Отклонить",
                    onClick = onDecline,
                    primary = false,
                    enabled = state.meetingActionId == null && state.meetingActionId != meeting.id,
                    height = 40.dp,
                )
            }
        } else if (pendingOutgoing) {
            Spacer(Modifier.height(10.dp))
            PillButton(
                text = "Отозвать",
                onClick = { state.respondMeeting(meeting.id, "cancelled") },
                primary = false,
                enabled = state.meetingActionId == null,
                height = 40.dp,
            )
        } else if (scheduledMode) {
            Spacer(Modifier.height(10.dp))
            SiriusButton(
                text = "Отменить встречу",
                onClick = onCancel,
                kind = SiriusButtonKind.Danger,
                height = 44.dp,
                enabled = state.meetingActionId == null,
            )
        }
        if (historyMode && meeting.reason.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .background(SiriusColors.SoftBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                WireText(
                    text = "Причина",
                    size = 11.5.sp,
                    lineHeight = 14.sp,
                    weight = FontWeight.SemiBold,
                    color = SiriusColors.Muted,
                )
                WireText(
                    text = meeting.reason,
                    size = 13.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Ink,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
fun CancelMeetingSheet(
    state: AppState,
    meeting: Meeting,
    compact: Boolean,
    loading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var reason by rememberSaveable(meeting.id) { mutableStateOf("") }
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val otherName = state.people.firstOrNull { it.id == otherId }?.name ?: "Участник"

    WireBottomSheet(onDismiss = { if (!loading) onDismiss() }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WireText(
                text = "Отменить встречу?",
                size = 20.sp,
                lineHeight = 24.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                modifier = Modifier.weight(1f),
            )
            CloseButton(onClick = { if (!loading) onDismiss() })
        }
        Spacer(Modifier.height(12.dp))
        AppCard(
            background = SiriusColors.SoftBg,
            borderColor = SiriusColors.Line,
            padding = PaddingValues(if (compact) 15.dp else 17.dp),
        ) {
            WireText(
                text = meeting.title,
                size = 15.sp,
                lineHeight = 19.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            WireText(
                text = "${meeting.dayLabel}, ${meeting.timeRangeWithZone}, ${meeting.location}",
                size = 12.5.sp,
                lineHeight = 17.sp,
                color = SiriusColors.Muted,
            )
            WireText(
                text = "Участник: $otherName",
                size = 12.5.sp,
                lineHeight = 17.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        SiriusTextField(
            label = "Причина отмены",
            value = reason,
            onValueChange = { if (it.length <= 500) reason = it },
            placeholder = "Например, изменились планы",
            singleLine = false,
            enabled = !loading,
        )
        Spacer(Modifier.height(7.dp))
        WireText(
            text = "Причина будет видна второму участнику. Без причины отменить встречу нельзя.",
            size = 12.sp,
            lineHeight = 16.sp,
            color = SiriusColors.Muted,
        )
        Spacer(Modifier.height(16.dp))
        if (compact) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiriusButton(
                    text = "Назад",
                    onClick = onDismiss,
                    kind = SiriusButtonKind.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading,
                    height = 48.dp,
                )
                SiriusButton(
                    text = "Отменить встречу",
                    onClick = { onConfirm(reason) },
                    kind = SiriusButtonKind.Danger,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = reason.isNotBlank() && !loading,
                    loading = loading,
                    height = 48.dp,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiriusButton(
                    text = "Назад",
                    onClick = onDismiss,
                    kind = SiriusButtonKind.Secondary,
                    modifier = Modifier.weight(1f),
                    enabled = !loading,
                    height = 48.dp,
                )
                SiriusButton(
                    text = "Отменить встречу",
                    onClick = { onConfirm(reason) },
                    kind = SiriusButtonKind.Danger,
                    modifier = Modifier.weight(1f),
                    enabled = reason.isNotBlank() && !loading,
                    loading = loading,
                    height = 48.dp,
                )
            }
        }
    }
}

@Composable
fun PersonDetailScreen(state: AppState, personId: String) {
    val person = state.people.firstOrNull { it.id == personId }
    var confirmBlock by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var reportSent by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        if (person == null) {
            DetailTopBar(title = "Профиль участника", onBack = { state.handleBack() })
            EmptyState(title = "Участник не найден", text = "Возможно, профиль больше недоступен.")
            return@Column
        }
        val muted = state.isPersonMuted(person.id)
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 340.dp
            val scrollState = rememberScrollState()
            val photoPull = rememberPhotoPullState()
            val scrollConnection = rememberPhotoPullConnection(scrollState, photoPull, compact)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollConnection)
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(
                                    if (photoPull.expanded) "Свернуть фото" else "Развернуть фото",
                                ) {
                                    photoPull.toggle()
                                    true
                                },
                            )
                        },
                ) {
                    if (photoPull.expanded) {
                        ExpandedPersonHeader(
                            person = person,
                            compact = compact,
                            muted = muted,
                            onBack = { state.handleBack() },
                            onMore = { confirmBlock = true },
                            onToggleMute = { state.toggleMutePerson(person.id) },
                        )
                    } else {
                        CollapsedPersonHeader(
                            person = person,
                            compact = compact,
                            muted = muted,
                            onBack = { state.handleBack() },
                            onMore = { confirmBlock = true },
                            onToggleMute = { state.toggleMutePerson(person.id) },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 17.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
                ) {
                    PersonActionButton(
                        icon = WireIcons.Calendar,
                        label = "Назначить встречу",
                        compact = compact,
                        onClick = { state.openBooking(person.id) },
                        modifier = Modifier.weight(1f),
                    )
                    PersonActionButton(
                        icon = WireIcons.Chat,
                        label = "Написать",
                        compact = compact,
                        onClick = { state.startChatWithPerson(person) },
                        modifier = Modifier.weight(1f),
                    )
                    PersonActionButton(
                        icon = WireIcons.Flag,
                        label = "Пожаловаться",
                        compact = compact,
                        danger = true,
                        onClick = {
                            reportSent = false
                            state.clearReportError()
                            reportOpen = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 17.dp)) {
                    if (person.bio.isNotBlank()) {
                        WireText("О себе", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                        Spacer(Modifier.height(7.dp))
                        WireText(
                            text = person.bio,
                            size = if (compact) 14.sp else 14.5.sp,
                            lineHeight = if (compact) 20.sp else 21.sp,
                            color = SiriusColors.Muted,
                        )
                        Spacer(Modifier.height(20.dp))
                    }
                    WireText("Сведения", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                    Spacer(Modifier.height(9.dp))
                    AppCard(padding = PaddingValues(17.dp)) {
                        InfoPair("Организация", person.company.ifBlank { person.categoryLabel })
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                        Spacer(Modifier.height(10.dp))
                        InfoPair("Должность", person.position.ifBlank { "Участник" })
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                        Spacer(Modifier.height(10.dp))
                        InfoPair("Категория", person.categoryLabel)
                    }
                    if (person.contactEmail.isNotBlank() || person.contactPhone.isNotBlank()) {
                        Spacer(Modifier.height(20.dp))
                        WireText("Контакты", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                        Spacer(Modifier.height(9.dp))
                        AppCard(padding = PaddingValues(17.dp)) {
                            if (person.contactEmail.isNotBlank()) {
                                InfoPair("Почта", person.contactEmail)
                            }
                            if (person.contactEmail.isNotBlank() && person.contactPhone.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                                Spacer(Modifier.height(10.dp))
                            }
                            if (person.contactPhone.isNotBlank()) {
                                InfoPair("Телефон", person.contactPhone)
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    WireText("Интересы", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                    Spacer(Modifier.height(9.dp))
                    val interests = person.interestList
                    interests.chunked(2).forEach { rowTags ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            rowTags.forEach { Tag(it) }
                        }
                    }
                    Spacer(Modifier.height(11.dp))
                    WireText("Портфолио", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                    Spacer(Modifier.height(9.dp))
                    AppCard(padding = PaddingValues(17.dp)) {
                        WireText(
                            text = "Проекты и публикации",
                            size = 15.sp,
                            lineHeight = 19.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                        )
                        WireText(
                            text = "4 публикации, открыто для участников",
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            color = SiriusColors.Muted,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }

    if (confirmBlock && person != null) {
        BlockUserDialog(
            person = person,
            onConfirm = {
                confirmBlock = false
                state.blockPerson(person) {
                    if (state.stack.lastOrNull() is Route.PersonDetail) state.handleBack()
                }
            },
            onDismiss = { confirmBlock = false },
        )
    }
    if (reportOpen && person != null) {
        ReportSheet(
            subjectName = person.name,
            subjectSubtitle = listOf(person.position, person.company).filter { it.isNotBlank() }.joinToString(", "),
            avatarUrl = person.avatarUrl,
            busy = state.reportBusy,
            error = state.reportError,
            sent = reportSent,
            onDismiss = {
                reportOpen = false
                state.clearReportError()
            },
            onSend = { reason, comment ->
                state.submitReport("person", person.id, reason, comment) { reportSent = true }
            },
        )
    }
}

@Composable
private fun CollapsedPersonHeader(
    person: Person,
    compact: Boolean,
    muted: Boolean,
    onBack: () -> Unit,
    onMore: () -> Unit,
    onToggleMute: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 17.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderCircleButton("←", "Назад", onBack)
            Spacer(Modifier.weight(1f))
            PersonMoreMenuButton(hero = false, muted = muted, onToggleMute = onToggleMute, onBlock = onMore)
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RemotePhoto(url = person.avatarUrl, size = if (compact) 100.dp else 112.dp)
            Spacer(Modifier.height(14.dp))
            PersonNameLines(person, compact, light = false)
            Spacer(Modifier.height(6.dp))
            WireText(
                text = listOf(person.position, person.company).filter { it.isNotBlank() }.joinToString(", "),
                size = if (compact) 12.5.sp else 13.sp,
                lineHeight = if (compact) 16.sp else 17.sp,
                color = SiriusColors.Muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ExpandedPersonHeader(
    person: Person,
    compact: Boolean,
    muted: Boolean,
    onBack: () -> Unit,
    onMore: () -> Unit,
    onToggleMute: () -> Unit,
) {
    PhotoHero(
        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
        darkenBottom = true,
        imageUrl = person.avatarUrl,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(start = 17.dp, end = 17.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroCircleButton("←", "Назад", onBack)
            Spacer(Modifier.weight(1f))
            PersonMoreMenuButton(hero = true, muted = muted, onToggleMute = onToggleMute, onBlock = onMore)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(start = 18.dp, end = 18.dp, bottom = if (compact) 16.dp else 20.dp),
        ) {
            PersonNameLines(person, compact, light = true, expanded = true)
            Spacer(Modifier.height(5.dp))
            WireText(
                text = listOf(person.position, person.company).filter { it.isNotBlank() }.joinToString(", "),
                size = if (compact) 12.5.sp else 13.sp,
                lineHeight = if (compact) 16.sp else 17.sp,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PersonNameLines(
    person: Person,
    compact: Boolean,
    light: Boolean,
    expanded: Boolean = false,
) {
    val parts = person.name.trim().split(Regex("\\s+"))
    val lastName = parts.lastOrNull().orEmpty()
    val firstName = if (parts.size > 1) parts.first() else ""
    val lastSize = when {
        expanded && compact -> 25.sp
        expanded -> 28.sp
        compact -> 24.sp
        else -> 27.sp
    }
    val firstSize = when {
        expanded && compact -> 22.sp
        expanded -> 25.sp
        compact -> 22.sp
        else -> 25.sp
    }
    WireText(
        text = lastName,
        size = lastSize,
        lineHeight = (lastSize.value * 1.08f).sp,
        weight = FontWeight.Bold,
        color = if (light) Color.White else SiriusColors.Ink,
        letterSpacing = (-0.5).sp,
        textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
    )
    if (firstName.isNotBlank()) {
        WireText(
            text = firstName,
            size = firstSize,
            lineHeight = (firstSize.value * 1.08f).sp,
            weight = FontWeight.Bold,
            color = if (light) Color.White else SiriusColors.Ink,
            letterSpacing = (-0.4).sp,
            textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
        )
    }
}

private class BelowAnchorPopupPositionProvider(
    private val gapPx: Int,
    private val marginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(marginPx, maxX)
        val desiredY = anchorBounds.bottom + gapPx
        val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = desiredY.coerceAtMost(maxY)
        return IntOffset(x, y)
    }
}

@Composable
private fun PersonMoreMenuButton(hero: Boolean, muted: Boolean, onToggleMute: () -> Unit, onBlock: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val positionProvider = remember(density) {
        BelowAnchorPopupPositionProvider(
            gapPx = with(density) { 6.dp.roundToPx() },
            marginPx = with(density) { 13.dp.roundToPx() },
        )
    }
    Box {
        if (hero) {
            HeroCircleButton("⋯", "Действия с профилем", { open = true })
        } else {
            HeaderCircleButton("⋯", "Действия с профилем", { open = true })
        }
        if (open) {
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                val shape = SiriusShape
                Column(
                    modifier = Modifier
                        .width(224.dp)
                        .shadow(12.dp, shape)
                        .clip(shape)
                        .background(SiriusColors.Surface)
                        .border(1.5.dp, SiriusColors.Line, shape)
                        .padding(5.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .clickable {
                                open = false
                                onToggleMute()
                            }
                            .padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = WireIcons.SpeakerOff,
                            contentDescription = null,
                            tint = if (muted) SiriusColors.TealDark else SiriusColors.Ink,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        WireText(
                            text = if (muted) "Выключить беззвучный режим" else "Беззвучный режим",
                            size = 13.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = if (muted) SiriusColors.TealDark else SiriusColors.Ink,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .clickable {
                                open = false
                                onBlock()
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                    ) {
                        WireText(
                            text = "Заблокировать",
                            size = 13.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Danger,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderCircleButton(symbol: String, contentDescription: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(SiriusShape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, SiriusShape)
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = symbol,
            size = 20.sp,
            lineHeight = 22.sp,
            color = SiriusColors.Ink,
            softWrap = false,
            modifier = Modifier.semantics { this.contentDescription = contentDescription },
        )
    }
}

@Composable
private fun HeroCircleButton(symbol: String, contentDescription: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(SiriusShape)
            .background(Color.Black.copy(alpha = 0.30f))
            .border(1.5.dp, Color.White.copy(alpha = 0.38f), SiriusShape)
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = symbol,
            size = 20.sp,
            lineHeight = 22.sp,
            color = Color.White,
            softWrap = false,
            modifier = Modifier.semantics { this.contentDescription = contentDescription },
        )
    }
}

@Composable
private fun InfoPair(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(
            text = label,
            size = 12.sp,
            lineHeight = 15.sp,
            color = SiriusColors.Muted,
        )
        Spacer(Modifier.width(10.dp))
        WireText(
            text = value,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PersonActionButton(
    icon: ImageVector,
    label: String,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    val shape = SiriusShape
    Column(
        modifier = modifier
            .height(if (compact) 68.dp else 74.dp)
            .clip(shape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (danger) SiriusColors.Danger else SiriusColors.Ink,
            modifier = Modifier.size(if (compact) 20.dp else 22.dp),
        )
        Spacer(Modifier.height(5.dp))
        WireText(
            text = label,
            size = if (compact) 10.5.sp else 12.sp,
            lineHeight = if (compact) 12.5.sp else 15.sp,
            weight = FontWeight.SemiBold,
            color = if (danger) SiriusColors.Danger else SiriusColors.Ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
