package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.RecHideReason
import ru.siriusbiotech.app.data.RecMatchCard
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.initialsOf
import ru.siriusbiotech.app.data.localizeTaxonomyTag
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAttendeesLoadingSkeleton
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssFavoriteToggle
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssSearchField
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTabItem
import ru.siriusbiotech.app.design.MssTabRow
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssUnauthorizedState
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.OfflineBanner
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.SwipeRefreshBox
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.horizontalSwipe
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.rememberRemoteBitmap

// =============================================================================
// Attendee Favorite State Bridge (combines server `favorites(kind="people")` + `savedRecIds`)
// =============================================================================

private object PeopleFavoriteSessionOverlay {
    val overridesByAccount: SnapshotStateMap<String, Map<String, Boolean>> = mutableStateMapOf()

    fun isFavorite(state: AppState, personId: String): Boolean {
        if (personId.isBlank() || state.isGuest) return false
        val accountId = state.profile?.id.orEmpty()
        if (accountId.isNotBlank()) {
            overridesByAccount[accountId]?.get(personId)?.let { return it }
        }
        return state.favorites.any { it.kind == "people" && it.itemId == personId } ||
            personId in state.savedRecIds
    }

    fun toggle(state: AppState, personId: String) {
        if (personId.isBlank() || state.isGuest) return
        val accountId = state.profile?.id.orEmpty()
        val desired = !isFavorite(state, personId)
        if (accountId.isNotBlank()) {
            val current = overridesByAccount[accountId].orEmpty()
            overridesByAccount[accountId] = current + (personId to desired)
        }
        state.submitRecFeedback(personId, "save")
    }
}

// =============================================================================
// Authentic MSS Attendees Screen (pager_view + attendees_view + attendee_item
// + attendees_loading_view + attendees_empty_view + attendees_search_view)
// =============================================================================

@Composable
fun PeopleScreen(state: AppState) {
    val ru = state.lang != "en"
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val scrollState = remember(state.peopleTab, searchOpen) { ScrollState(0) }
    val scrolled = scrollState.value > 4

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        // Authentic MSS top bar: ONLY Back (←), title «Участники», and Search.
        // Tapping Search switches cleanly into search_input_view.xml (MssSearchField).
        AnimatedContent(
            targetState = searchOpen,
            transitionSpec = { mssFadeTransition() },
            label = "MssAttendeesTopChrome",
        ) { searching ->
            if (searching) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Surface)
                        .statusBarsPadding(),
                ) {
                    MssSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = if (ru) "Поиск по имени, компании, должности" else "Search by name, company, position",
                        onBack = {
                            searchQuery = ""
                            searchOpen = false
                        },
                        showDivider = true,
                    )
                }
            } else {
                MssTopBar(
                    title = if (ru) "Участники" else "Attendees",
                    onBack = { state.handleBack() },
                    scrolled = scrolled,
                    backContentDescription = if (ru) "Назад" else "Back",
                    backgroundColor = SiriusColors.Surface,
                    contentColor = SiriusColors.Ink,
                    actions = {
                        MssTopBarActionButton(
                            icon = WireIcons.Search,
                            contentDescription = if (ru) "Поиск" else "Search",
                            onClick = { searchOpen = true },
                        )
                    },
                )
            }
        }

        if (state.isOffline) {
            OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
        }

        // Authentic MSS MssTabRow: «Все участники» | «Рекомендации» | «Встречи»
        if (!searchOpen) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val scrollableTabs = maxWidth < 360.dp
                val incomingCount = if (state.isGuest) 0 else state.incomingPending.size
                val tabs = remember(ru, incomingCount) {
                    listOf(
                        MssTabItem(label = if (ru) "Все участники" else "All"),
                        MssTabItem(label = if (ru) "Рекомендации" else "Recommended"),
                        MssTabItem(
                            label = if (ru) "Встречи" else "Meetings",
                            badgeCount = incomingCount,
                        ),
                    )
                }
                MssTabRow(
                    tabs = tabs,
                    selectedIndex = state.peopleTab.coerceIn(0, 2),
                    onSelect = { state.peopleTab = it },
                    scrollable = scrollableTabs,
                    containerColor = SiriusColors.Surface,
                    indicatorColor = SiriusColors.Accent,
                    selectedColor = SiriusColors.Accent,
                    unselectedColor = SiriusColors.Muted,
                    showDivider = true,
                )
            }
        }

        // Exact MSS Widget.Eventicious.ContentCard shell (10dp H margin, top-only 6dp radius, 1dp elevation)
        val contentCardShape = MssShapes.ContentCardTop
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(
                    start = AppSpacing.contentCardMarginH,
                    end = AppSpacing.contentCardMarginH,
                    top = if (searchOpen) 10.dp else 1.dp,
                )
                .then(
                    if (!SiriusColors.isDark) {
                        Modifier.shadow(MssElevation.ContentCard, contentCardShape)
                    } else {
                        Modifier
                    },
                )
                .clip(contentCardShape)
                .background(SiriusColors.Surface),
        ) {
            SwipeRefreshBox(
                refreshing = state.refreshing,
                onRefresh = { state.refreshAll() },
                modifier = Modifier.fillMaxSize(),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (!searchOpen) {
                                Modifier.horizontalSwipe(
                                    onSwipeLeft = { if (state.peopleTab < 2) state.peopleTab += 1 },
                                    onSwipeRight = { if (state.peopleTab > 0) state.peopleTab -= 1 },
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    val compact = maxWidth < 340.dp
                    if (searchOpen) {
                        AttendeesSearchResultsBody(
                            state = state,
                            query = searchQuery,
                            scrollState = scrollState,
                        )
                    } else {
                        when (state.peopleTab) {
                            0 -> AttendeesDirectoryBody(
                                state = state,
                                scrollState = scrollState,
                            )
                            1 -> if (state.isGuest) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(scrollState)
                                        .navigationBarsPadding(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MssUnauthorizedState(
                                        message = if (ru) "Войдите, чтобы видеть рекомендации" else "Sign in to view recommendations",
                                        loginText = if (ru) "Войти" else "Sign in",
                                        onLogin = { state.openGuestLogin() },
                                    )
                                }
                            } else {
                                AttendeesRecommendationsBody(
                                    state = state,
                                    compact = compact,
                                    scrollState = scrollState,
                                )
                            }
                            else -> if (state.isGuest) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(scrollState)
                                        .navigationBarsPadding(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MssUnauthorizedState(
                                        message = if (ru) "Войдите, чтобы управлять встречами" else "Sign in to manage meetings",
                                        loginText = if (ru) "Войти" else "Sign in",
                                        onLogin = { state.openGuestLogin() },
                                    )
                                }
                            } else {
                                MeetingsHubBody(
                                    state = state,
                                    compact = compact,
                                    scrollState = scrollState,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Tab 0: All Attendees (attendees_view.xml + attendee_item.xml)
// -----------------------------------------------------------------------------

@Composable
private fun AttendeesDirectoryBody(
    state: AppState,
    scrollState: ScrollState,
) {
    val ru = state.lang != "en"
    val me = state.profile?.id.orEmpty()
    val people = remember(state.people, me) {
        state.people.filter { it.id != me }
    }
    val meetingByPeer = remember(state.meetings, me) {
        buildLatestMeetingMap(state.meetings, me)
    }

    when {
        state.refreshing && people.isEmpty() -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                MssAttendeesLoadingSkeleton(count = 7)
            }
        }
        people.isEmpty() -> {
            MssAttendeesEmptyView(
                message = if (ru) "Список участников пока пуст" else "No attendees yet",
                isSearch = false,
            )
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                people.forEachIndexed { index, person ->
                    if (index > 0) {
                        MssDivider(startIndent = 76.dp)
                    }
                    MssAttendeeItemRow(
                        person = person,
                        online = state.presence[person.id]?.online == true,
                        meeting = meetingByPeer[person.id],
                        meId = me,
                        ru = ru,
                        showFavorite = !state.isGuest,
                        isFavorite = PeopleFavoriteSessionOverlay.isFavorite(state, person.id),
                        onToggleFavorite = { PeopleFavoriteSessionOverlay.toggle(state, person.id) },
                        onClick = { state.openPerson(person.id) },
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Search Results Body (attendees_search_view.xml)
// -----------------------------------------------------------------------------

@Composable
private fun AttendeesSearchResultsBody(
    state: AppState,
    query: String,
    scrollState: ScrollState,
) {
    val ru = state.lang != "en"
    val me = state.profile?.id.orEmpty()
    val trimmed = query.trim()
    val meetingByPeer = remember(state.meetings, me) {
        buildLatestMeetingMap(state.meetings, me)
    }
    val results = remember(state.people, me, trimmed) {
        val base = state.people.filter { it.id != me }
        if (trimmed.isBlank()) {
            base
        } else {
            base.filter { person ->
                (
                    listOf(
                        person.name,
                        person.company,
                        person.position,
                        person.categoryLabel,
                        person.bio,
                    ) + person.interestList
                ).any { it.contains(trimmed, ignoreCase = true) }
            }
        }
    }

    when {
        state.refreshing && state.people.isEmpty() -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                MssAttendeesLoadingSkeleton(count = 6)
            }
        }
        results.isEmpty() -> {
            // Crisp single-line MSS empty search state (ZERO extra paragraphs or clutter)
            MssAttendeesEmptyView(
                message = if (ru) "Ничего не найдено" else "Nothing found",
                isSearch = true,
            )
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                results.forEachIndexed { index, person ->
                    if (index > 0) {
                        MssDivider(startIndent = 76.dp)
                    }
                    MssAttendeeItemRow(
                        person = person,
                        online = state.presence[person.id]?.online == true,
                        meeting = meetingByPeer[person.id],
                        meId = me,
                        ru = ru,
                        showFavorite = !state.isGuest,
                        isFavorite = PeopleFavoriteSessionOverlay.isFavorite(state, person.id),
                        onToggleFavorite = { PeopleFavoriteSessionOverlay.toggle(state, person.id) },
                        onClick = { state.openPerson(person.id) },
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Tab 1: RecSys Recommendations — 100% Native attendee_item.xml + Subtle Tags
// -----------------------------------------------------------------------------

@Composable
private fun AttendeesRecommendationsBody(
    state: AppState,
    compact: Boolean,
    scrollState: ScrollState,
) {
    val ru = state.lang != "en"
    val me = state.profile?.id.orEmpty()
    val meetingByPeer = remember(state.meetings, me) {
        buildLatestMeetingMap(state.meetings, me)
    }
    var hideTarget by remember { mutableStateOf<RecMatchCard?>(null) }

    LaunchedEffect(state.profile?.id, state.people.size) {
        if (!state.isGuest && state.profile != null && state.recommendedMatches.isEmpty() && !state.recLoading && !state.recResponse.abstained) {
            state.loadRecommendations()
        }
    }

    when {
        state.recLoading && state.recommendedMatches.isEmpty() -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                MssAttendeesLoadingSkeleton(count = 4)
            }
        }
        state.recommendedMatches.isEmpty() -> {
            // CRITICAL: ONLY ONE clean minimalist line — ZERO paragraphs, ZERO clutter, ZERO banners
            MssAttendeesEmptyView(
                message = if (ru) "Сейчас нет подходящих кандидатов" else "No matching candidates right now",
                isSearch = false,
            )
        }
        else -> {
            val cards = state.recommendedMatches.take(3)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                cards.forEachIndexed { index, card ->
                    if (index > 0) {
                        MssDivider(startIndent = 76.dp)
                    }
                    val targetPerson = card.person ?: state.people.firstOrNull { it.id == card.personId }
                    MssRecommendedAttendeeItem(
                        card = card,
                        person = targetPerson,
                        online = state.presence[card.personId]?.online == true,
                        meeting = meetingByPeer[card.personId],
                        meId = me,
                        ru = ru,
                        compact = compact,
                        isFavorite = PeopleFavoriteSessionOverlay.isFavorite(state, card.personId),
                        onOpenProfile = { state.openPerson(card.personId) },
                        onToggleFavorite = { PeopleFavoriteSessionOverlay.toggle(state, card.personId) },
                        onBook = {
                            state.submitRecFeedback(card.personId, "like")
                            state.openBooking(card.personId)
                        },
                        onMessage = {
                            // CRITICAL: Direct empty chat — zero starter-message templates
                            if (targetPerson != null) {
                                state.startChatWithPerson(targetPerson)
                            } else {
                                state.openPerson(card.personId)
                            }
                        },
                        onRequestHide = { hideTarget = card },
                    )
                }
                Spacer(Modifier.height(20.dp))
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
}

// -----------------------------------------------------------------------------
// Exact attendee_item.xml + AttendeeInfoView.java Row
// -----------------------------------------------------------------------------

@Composable
private fun MssAttendeeItemRow(
    person: Person,
    online: Boolean,
    meeting: Meeting?,
    meId: String,
    ru: Boolean,
    showFavorite: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 80.dp)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 56dp x 56dp circular avatar + 16dp bottom-end green dot (attendee_item.xml)
        MssAvatar(
            name = person.name,
            avatarUrl = person.avatarUrl,
            size = 56.dp,
            online = if (online) true else null,
        )
        Spacer(Modifier.width(8.dp))

        // Exact AttendeeInfoView 3-line budget (16sp First+Bold Last, 13sp Medium company, 13sp position/meeting status)
        MssAttendeeInfoBlock(
            name = person.name,
            company = person.company,
            position = person.position.ifBlank { person.categoryLabel },
            meeting = meeting,
            meId = meId,
            ru = ru,
            modifier = Modifier.weight(1f),
        )

        Spacer(Modifier.width(2.dp))

        if (showFavorite) {
            Box(modifier = Modifier.align(Alignment.Top)) {
                MssFavoriteToggle(
                    isFavorite = isFavorite,
                    onToggle = onToggleFavorite,
                )
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}

/**
 * Exact `attendee_item.xml` layout + subtle MSS tag chips & direct actions for RecSys candidates.
 * Zero custom wireframe boxes, zero AI jargon, zero starter-message templates.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MssRecommendedAttendeeItem(
    card: RecMatchCard,
    person: Person?,
    online: Boolean,
    meeting: Meeting?,
    meId: String,
    ru: Boolean,
    compact: Boolean,
    isFavorite: Boolean,
    onOpenProfile: () -> Unit,
    onToggleFavorite: () -> Unit,
    onBook: () -> Unit,
    onMessage: () -> Unit,
    onRequestHide: () -> Unit,
) {
    val resolvedName = card.name.ifBlank {
        person?.name.orEmpty().ifBlank { if (ru) "Участник" else "Attendee" }
    }
    val resolvedAvatar = card.avatarUrl.ifBlank { person?.avatarUrl.orEmpty() }
    val resolvedCompany = card.company.ifBlank { person?.company.orEmpty() }
    val resolvedPosition = card.position.ifBlank {
        person?.position.orEmpty().ifBlank { card.category.ifBlank { person?.categoryLabel.orEmpty() } }
    }
    val tags = remember(card.matchedTags, person?.interestList) {
        card.matchedTags.ifEmpty { person?.interestList.orEmpty() }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(3)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenProfile)
            .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
    ) {
        // Exact attendee_item.xml top row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssAvatar(
                name = resolvedName,
                avatarUrl = resolvedAvatar,
                size = 56.dp,
                online = if (online) true else null,
            )
            Spacer(Modifier.width(8.dp))
            MssAttendeeInfoBlock(
                name = resolvedName,
                company = resolvedCompany,
                position = resolvedPosition,
                meeting = meeting,
                meId = meId,
                ru = ru,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(2.dp))
            Row(
                modifier = Modifier.align(Alignment.Top),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MssFavoriteToggle(
                    isFavorite = isFavorite,
                    onToggle = onToggleFavorite,
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .mssMenuViewPress()
                        .clickable(onClick = onRequestHide),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.MoreOptions,
                        contentDescription = if (ru) "Скрыть" else "Hide",
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Subtle MSS tag chips aligned with AttendeeInfoView left text edge (56dp avatar + 8dp gap = 64dp)
        if (tags.isNotEmpty() || card.nextCommonSlot.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 64.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tags.forEach { tag ->
                    Tag(
                        text = localizeTaxonomyTag(tag, ru),
                        background = SiriusColors.SecondaryContainer,
                        color = SiriusColors.Ink,
                    )
                }
                if (card.nextCommonSlot.isNotBlank()) {
                    Tag(
                        text = card.nextCommonSlot,
                        background = SiriusColors.TertiaryContainer,
                        color = SiriusColors.OnTertiaryContainer,
                    )
                }
            }
        }

        // Native MSS inline actions aligned with text column (Meet · Message · Hide)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 64.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(MssShapes.Control)
                    .background(SiriusColors.Dark)
                    .mssMenuViewPress()
                    .clickable(onClick = onBook)
                    .padding(horizontal = if (compact) 12.dp else 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = if (ru) "Встреча" else "Meet",
                    size = 13.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(MssShapes.Control)
                    .background(SiriusColors.PrimaryContainer)
                    .mssMenuViewPress()
                    .clickable(onClick = onMessage)
                    .padding(horizontal = if (compact) 12.dp else 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = if (ru) "Написать" else "Message",
                    size = 13.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Accent,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.weight(1f))
            WireText(
                text = if (ru) "Скрыть" else "Hide",
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(MssShapes.Badge)
                    .mssMenuViewPress()
                    .clickable(onClick = onRequestHide)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun MssAttendeeInfoBlock(
    name: String,
    company: String,
    position: String,
    meeting: Meeting?,
    meId: String,
    ru: Boolean,
    modifier: Modifier = Modifier,
) {
    val inkColor = SiriusColors.Ink
    val formattedName = remember(name, inkColor) {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        buildAnnotatedString {
            when {
                parts.isEmpty() -> append(name)
                parts.size == 1 -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = inkColor)) {
                    append(parts.first())
                }
                else -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = inkColor)) {
                        append(parts.first())
                        append(' ')
                    }
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = inkColor)) {
                        append(parts.drop(1).joinToString(" "))
                    }
                }
            }
        }
    }

    val meetingIndicator = remember(meeting, meId, ru) {
        meeting?.let { resolveInlineMeetingStatus(it, meId, ru) }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = formattedName,
            fontFamily = AppFontFamily,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            color = inkColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (company.isNotBlank()) {
            val companyMaxLines = if (meetingIndicator == null && position.isBlank()) 2 else 1
            WireText(
                text = company,
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = companyMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (meetingIndicator != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = meetingIndicator.icon,
                    contentDescription = null,
                    tint = meetingIndicator.iconTint,
                    modifier = Modifier.size(16.dp),
                )
                WireText(
                    text = meetingIndicator.label,
                    size = 13.sp,
                    lineHeight = 16.sp,
                    weight = FontWeight.Medium,
                    color = meetingIndicator.textColor,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else if (position.isNotBlank()) {
            WireText(
                text = position,
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = if (company.isBlank()) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class InlineMeetingStatusUi(
    val icon: ImageVector,
    val iconTint: Color,
    val textColor: Color,
    val label: String,
)

private fun resolveInlineMeetingStatus(
    meeting: Meeting,
    meId: String,
    ru: Boolean,
): InlineMeetingStatusUi = when (meeting.status.lowercase()) {
    "accepted", "confirmed" -> InlineMeetingStatusUi(
        icon = WireIcons.CheckOutlined,
        iconTint = SiriusColors.Green,
        textColor = SiriusColors.Green,
        label = if (ru) "Встреча согласована" else "Meeting scheduled",
    )
    "pending" -> if (meeting.isIncoming(meId)) {
        InlineMeetingStatusUi(
            icon = WireIcons.Meeting,
            iconTint = SiriusColors.Accent,
            textColor = SiriusColors.Accent,
            label = if (ru) "Подтвердите встречу" else "Confirm the meeting",
        )
    } else {
        InlineMeetingStatusUi(
            icon = WireIcons.Hourglass,
            iconTint = SiriusColors.Accent,
            textColor = SiriusColors.Muted,
            label = if (ru) "Встреча рассматривается" else "Awaiting confirmation",
        )
    }
    "declined", "cancelled", "canceled" -> InlineMeetingStatusUi(
        icon = WireIcons.DeleteCircle,
        iconTint = SiriusColors.Danger,
        textColor = SiriusColors.Muted,
        label = if (ru) "Встреча отменена" else "Meeting cancelled",
    )
    "expired" -> InlineMeetingStatusUi(
        icon = WireIcons.ClockSmall,
        iconTint = SiriusColors.Muted,
        textColor = SiriusColors.Muted,
        label = if (ru) "Срок заявки истёк" else "Meeting expired",
    )
    else -> InlineMeetingStatusUi(
        icon = WireIcons.CheckOutlined,
        iconTint = SiriusColors.Muted,
        textColor = SiriusColors.Muted,
        label = if (ru) "Встреча завершена" else "Meeting finished",
    )
}

private fun buildLatestMeetingMap(meetings: List<Meeting>, meId: String): Map<String, Meeting> {
    if (meId.isBlank() || meetings.isEmpty()) return emptyMap()
    val priority = mapOf(
        "pending" to 0,
        "accepted" to 1,
        "confirmed" to 1,
        "completed" to 2,
        "finished" to 2,
        "declined" to 3,
        "cancelled" to 3,
        "canceled" to 3,
        "expired" to 3,
    )
    val result = HashMap<String, Meeting>()
    for (m in meetings) {
        val peerId = when {
            m.ownerId == meId -> m.personId
            m.personId == meId -> m.ownerId
            else -> continue
        }
        val existing = result[peerId]
        val newPrio = priority[m.status.lowercase()] ?: 4
        val oldPrio = existing?.let { priority[it.status.lowercase()] ?: 4 } ?: 5
        if (existing == null || newPrio < oldPrio || (newPrio == oldPrio && m.startsAt > existing.startsAt)) {
            result[peerId] = m
        }
    }
    return result
}

// -----------------------------------------------------------------------------
// Exact attendees_empty_view.xml & attendees_search_view.xml Empty State
// Single clean MSS sentence, vertical bias ~0.25, zero explanatory clutter.
// -----------------------------------------------------------------------------

@Composable
private fun MssAttendeesEmptyView(
    message: String,
    isSearch: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(viewportHeight)
                    .navigationBarsPadding()
                    .padding(horizontal = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(0.25f))
                if (isSearch) {
                    Icon(
                        imageVector = WireIcons.EmptySearch,
                        contentDescription = null,
                        tint = SiriusColors.Outline,
                        modifier = Modifier.size(96.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                } else {
                    if (SiriusColors.isDark) {
                        Icon(
                            imageVector = WireIcons.EmptyAttendees,
                            contentDescription = null,
                            tint = SiriusColors.OutlineVariant,
                            modifier = Modifier.size(96.dp),
                        )
                    } else {
                        Image(
                            imageVector = WireIcons.EmptyAttendees,
                            contentDescription = null,
                            modifier = Modifier.size(96.dp),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
                WireText(
                    text = message,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.weight(0.75f))
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 4-Reason Hide Menu as Authentic MssBottomSheet (bottom_sheet_view.xml)
// -----------------------------------------------------------------------------

@Composable
internal fun DiagnosticHideSheet(
    card: RecMatchCard,
    ru: Boolean,
    onDismiss: () -> Unit,
    onSelectReason: (RecHideReason) -> Unit,
) {
    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = if (ru) "Скрыть рекомендацию" else "Hide recommendation",
        showCloseButton = true,
    ) {
        RecHideReason.entries.forEachIndexed { index, reason ->
            if (index > 0) {
                MssDivider(startIndent = 56.dp)
            }
            val (icon, title, subtitle) = when (reason) {
                RecHideReason.AlreadyKnow -> Triple(
                    WireIcons.User,
                    if (ru) "Уже знакомы" else "Already know",
                    if (ru) "Скроем контакт, похожие темы останутся" else "Hide this contact, keep similar topics",
                )
                RecHideReason.WrongRoleOrStage -> Triple(
                    WireIcons.Profile,
                    if (ru) "Не моя роль / стадия" else "Different role or stage",
                    if (ru) "Подберём более подходящий профиль" else "Suggest a closer role or stage",
                )
                RecHideReason.NoTimeToday -> Triple(
                    WireIcons.ClockSmall,
                    if (ru) "Нет времени сегодня" else "No time today",
                    if (ru) "Вернёмся к контакту позже" else "Revisit this contact later",
                )
                RecHideReason.WrongTopic -> Triple(
                    WireIcons.Blocked,
                    if (ru) "Не моя тема" else "Not my topic",
                    if (ru) "Будем реже предлагать это направление" else "Show fewer suggestions on this topic",
                )
            }
            MssBottomSheetItem(
                text = title,
                subtitle = subtitle,
                icon = icon,
                iconTint = SiriusColors.Muted,
                onClick = { onSelectReason(reason) },
            )
        }
    }
}

// -----------------------------------------------------------------------------
// Tab 2: Meetings Hub (attendee_meeting_*.xml styling inside MSS ContentCard)
// -----------------------------------------------------------------------------

@Composable
private fun MeetingsHubBody(
    state: AppState,
    compact: Boolean,
    scrollState: ScrollState,
) {
    val ru = state.lang != "en"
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
            (it.ownerId == me || it.personId == me) && (it.status == "accepted" || it.status == "confirmed")
        }.sortedBy { it.startsAt }
    }
    val history = remember(state.meetings, me) {
        state.meetings.filter {
            (it.ownerId == me || it.personId == me) &&
                it.status.lowercase() in setOf("declined", "cancelled", "canceled", "expired", "completed", "finished")
        }.sortedByDescending { it.startsAt }
    }

    val list = when (subTab) {
        0 -> incoming
        1 -> outgoing
        2 -> scheduled
        else -> history
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        // Authentic MSS availability trigger row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(MssShapes.Control)
                .background(SiriusColors.PrimaryContainer)
                .mssMenuViewPress()
                .clickable { state.openMeetingAvailability() }
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = WireIcons.ClockSmall,
                contentDescription = null,
                tint = SiriusColors.Accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            WireText(
                text = if (ru) "Время для встреч" else "Meeting availability",
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Accent,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
            )
        }

        Spacer(Modifier.height(10.dp))

        MeetingsSubTabs(
            ru = ru,
            compact = compact,
            selected = subTab,
            incomingCount = incoming.size,
            outgoingCount = outgoing.size,
            scheduledCount = scheduled.size,
            historyCount = history.size,
            onSelect = { state.meetingsTab = it },
        )

        Spacer(Modifier.height(12.dp))

        if (list.isEmpty()) {
            val emptyMessage = when (subTab) {
                0 -> if (ru) "Входящих заявок нет" else "No incoming requests"
                1 -> if (ru) "Исходящих приглашений нет" else "No outgoing invites"
                2 -> if (ru) "Запланированных встреч нет" else "No scheduled meetings"
                else -> if (ru) "История встреч пуста" else "No meeting history"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 56.dp, horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = emptyMessage,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                list.forEach { meeting ->
                    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
                    val other = state.people.firstOrNull { it.id == otherId }
                    MssAttendeeMeetingCard(
                        meeting = meeting,
                        meId = me,
                        peerName = other?.name ?: (if (ru) "Участник" else "Attendee"),
                        peerAvatarUrl = other?.avatarUrl,
                        ru = ru,
                        busy = state.meetingActionId == meeting.id,
                        actionsDisabled = state.meetingActionId != null,
                        onOpenDetail = { state.openMeeting(meeting.id) },
                        onAccept = { acceptTarget = meeting },
                        onDecline = { declineTarget = meeting },
                        onWithdraw = { state.respondMeeting(meeting.id, "cancelled") },
                        onCancel = { cancelTarget = meeting },
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    cancelTarget?.let { target ->
        CancelMeetingSheet(
            state = state,
            meeting = target,
            compact = compact,
            loading = state.meetingActionId == target.id,
            onDismiss = { if (state.meetingActionId == null) cancelTarget = null },
            onConfirm = { reason ->
                state.cancelScheduledMeeting(target.id, reason) { cancelTarget = null }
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
    ru: Boolean,
    compact: Boolean,
    selected: Int,
    incomingCount: Int,
    outgoingCount: Int,
    scheduledCount: Int,
    historyCount: Int,
    onSelect: (Int) -> Unit,
) {
    val labels = if (ru) {
        if (compact) listOf("Вход.", "Исход.", "План") else listOf("Входящие", "Исходящие", "Принятые")
    } else {
        if (compact) listOf("In", "Out", "Set") else listOf("Incoming", "Outgoing", "Scheduled")
    }
    val counts = listOf(incomingCount, outgoingCount, scheduledCount)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(MssShapes.Control)
                .background(SiriusColors.SurfaceDim)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val active = selected == index
                val count = counts[index]
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(MssShapes.SegmentPill)
                        .background(if (active) SiriusColors.Surface else Color.Transparent)
                        .mssMenuViewPress()
                        .clickable { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        WireText(
                            text = label,
                            size = if (compact) 12.sp else 13.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = if (active) SiriusColors.Ink else SiriusColors.Muted,
                            letterSpacing = 0.sp,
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

        val historyActive = selected == 3
        Box(
            modifier = Modifier
                .size(42.dp)
                .mssMenuViewPress()
                .clickable { onSelect(3) },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(MssShapes.Control)
                    .background(if (historyActive) SiriusColors.Surface else SiriusColors.SurfaceDim)
                    .then(
                        if (historyActive) {
                            Modifier.border(1.dp, SiriusColors.OutlineVariant, MssShapes.Control)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.History,
                    contentDescription = if (ru) "История встреч" else "History",
                    tint = if (historyActive) SiriusColors.Ink else SiriusColors.Muted,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (historyCount > 0) {
                MeetingCountBadge(
                    count = historyCount,
                    active = historyActive,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp),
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
) {
    if (count <= 0) return
    val bg = if (active) SiriusColors.Accent else SiriusColors.PrimaryContainer
    val fg = if (active) Color.White else SiriusColors.Accent
    Box(
        modifier = modifier
            .heightIn(min = 16.dp)
            .widthIn(min = 16.dp)
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = if (count > 99) "99+" else count.toString(),
            size = 10.sp,
            lineHeight = 12.sp,
            weight = FontWeight.Medium,
            color = fg,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Exact MSS `attendee_meeting_item_*.xml` status cards:
 * - `confirmed`: `#EDEFF2` body + `#0FC42E` header banner + `icon_check_outlined_24`
 * - `need_confirmation` (incoming pending): `#356AFF` primary card + `24dp` peer avatar + white divider + actions
 * - `wait_confirmation` (outgoing pending): `#EDEFF2` body + `#8F9DAD` header banner + `icon_time_24`
 * - `canceled` / `declined`: `#EDEFF2` flat card + `#8F9DAD` `icon_delete_24` header + `1dp` divider
 */
@Composable
private fun MssAttendeeMeetingCard(
    meeting: Meeting,
    meId: String,
    peerName: String,
    peerAvatarUrl: String?,
    ru: Boolean,
    busy: Boolean,
    actionsDisabled: Boolean,
    onOpenDetail: () -> Unit,
    onAccept: (() -> Unit)? = null,
    onDecline: (() -> Unit)? = null,
    onWithdraw: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
) {
    val cardShape = MssShapes.Badge // exact 8dp cornerRadius from attendee_meeting_item_*.xml
    val statusLower = meeting.status.lowercase()
    val isIncomingPending = statusLower == "pending" && meeting.isIncoming(meId)
    val isOutgoingPending = statusLower == "pending" && meeting.isOutgoing(meId)
    val isConfirmed = statusLower == "accepted" || statusLower == "confirmed"
    val isCompleted = statusLower == "completed" || statusLower == "finished"
    val isExpired = statusLower == "expired"
    val isDeclined = statusLower == "declined"
    val isCanceled = statusLower == "declined" || statusLower == "cancelled" || statusLower == "canceled"

    if (isIncomingPending) {
        // Exact attendee_meeting_item_need_confirmation.xml (#356AFF primary card)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(SiriusColors.Accent)
                .mssMenuViewPress()
                .clickable(onClick = onOpenDetail),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MssAvatar(
                    name = peerName,
                    avatarUrl = peerAvatarUrl,
                    size = 24.dp,
                    borderColor = Color.White.copy(alpha = 0.25f),
                )
                Spacer(Modifier.width(10.dp))
                WireText(
                    text = if (ru) "Подтвердите встречу" else "Confirm the meeting",
                    size = 16.sp,
                    lineHeight = 22.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    letterSpacing = 0.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = WireIcons.ChevronRightSmall,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp),
                )
            }
            WireText(
                text = listOf(peerName, meeting.title).filter { it.isNotBlank() }.joinToString(" · "),
                size = 13.sp,
                lineHeight = 18.sp,
                color = Color.White.copy(alpha = 0.78f),
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            WireText(
                text = listOf("${meeting.dayLabel}, ${meeting.timeRangeWithZone}", meeting.location)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                size = 12.sp,
                lineHeight = 16.sp,
                color = Color.White.copy(alpha = 0.70f),
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.14f)),
            )
            if (onAccept != null && onDecline != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(enabled = !actionsDisabled, onClick = onDecline),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = if (ru) "Отклонить" else "Decline",
                            size = 15.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.85f),
                            letterSpacing = 0.sp,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(Color.White.copy(alpha = 0.18f)),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(enabled = !actionsDisabled, onClick = onAccept),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp,
                            )
                        } else {
                            WireText(
                                text = if (ru) "Принять" else "Accept",
                                size = 15.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = Color.White,
                                letterSpacing = 0.sp,
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        text = if (ru) "Ответить" else "Respond",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                    )
                }
            }
        }
        return
    }

    // Confirmed, Wait confirmation, or Canceled/Declined cards (#EDEFF2 surfaceDim)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(SiriusColors.SurfaceDim)
            .mssMenuViewPress()
            .clickable(onClick = onOpenDetail),
    ) {
        when {
            isConfirmed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Green)
                        .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.CheckOutlined,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (ru) "Встреча согласована" else "Meeting scheduled",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = WireIcons.ChevronRightSmall,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            isOutgoingPending -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.Muted)
                        .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.Hourglass,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (ru) "Встреча рассматривается" else "Awaiting confirmation",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = WireIcons.ChevronRightSmall,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            isCompleted -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.CheckOutlined,
                        contentDescription = null,
                        tint = SiriusColors.Green,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (ru) "Встреча завершена" else "Meeting completed",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
                MssDivider(color = SiriusColors.SecondaryContainer)
            }
            isExpired -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.ClockSmall,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (ru) "Срок заявки истёк" else "Meeting expired",
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
                MssDivider(color = SiriusColors.SecondaryContainer)
            }
            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.DeleteCircle,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    WireText(
                        text = if (isDeclined) {
                            if (ru) "Встреча отклонена" else "Meeting declined"
                        } else {
                            if (ru) "Встреча отменена" else "Meeting cancelled"
                        },
                        size = 16.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
                MssDivider(color = SiriusColors.SecondaryContainer)
            }
        }

        // Exact MSS detail rows with 24dp Widget.Eventicious.Icon.Round.Grey badges
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (peerName.isNotBlank()) {
                MssMeetingMetaRow(
                    icon = WireIcons.User,
                    text = listOf(peerName, meeting.title).filter { it.isNotBlank() }.joinToString(" · "),
                )
            } else if (meeting.title.isNotBlank()) {
                MssMeetingMetaRow(
                    icon = WireIcons.FileText,
                    text = meeting.title,
                )
            }
            if (!isCanceled) {
                MssMeetingMetaRow(
                    icon = WireIcons.ClockSmall,
                    text = "${meeting.dayLabel}, ${meeting.timeRangeWithZone}",
                )
                if (meeting.location.isNotBlank()) {
                    MssMeetingMetaRow(
                        icon = WireIcons.PinSmall,
                        text = meeting.location,
                    )
                }
            }
            if ((isCanceled || isExpired) && meeting.reason.isNotBlank()) {
                MssMeetingMetaRow(
                    icon = WireIcons.Info,
                    text = meeting.reason,
                )
            }

            if (isOutgoingPending && onWithdraw != null) {
                SiriusButton(
                    text = if (ru) "Отозвать приглашение" else "Withdraw",
                    onClick = onWithdraw,
                    kind = SiriusButtonKind.Secondary,
                    enabled = !actionsDisabled,
                    height = 44.dp,
                )
            } else if (isConfirmed && onCancel != null) {
                SiriusButton(
                    text = if (ru) "Отменить встречу" else "Cancel meeting",
                    onClick = onCancel,
                    kind = SiriusButtonKind.Danger,
                    enabled = !actionsDisabled,
                    height = 44.dp,
                )
            }
        }
    }
}

@Composable
private fun MssMeetingMetaRow(
    icon: ImageVector,
    text: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Exact Widget.Eventicious.Icon.Round.Grey (24dp circle, secondary_30 = #4D8F9DAD, 16dp icon)
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(SiriusColors.Muted.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SiriusColors.Muted,
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

// -----------------------------------------------------------------------------
// Cancel Meeting Bottom Sheet (public — also used by BookingScreens.kt)
// -----------------------------------------------------------------------------

@Composable
fun CancelMeetingSheet(
    state: AppState,
    meeting: Meeting,
    compact: Boolean,
    loading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val ru = state.lang != "en"
    var reason by rememberSaveable(meeting.id) { mutableStateOf("") }
    val me = state.profile?.id.orEmpty()
    val otherId = if (meeting.ownerId == me) meeting.personId else meeting.ownerId
    val otherName = state.people.firstOrNull { it.id == otherId }?.name ?: (if (ru) "Участник" else "Attendee")

    MssBottomSheet(
        visible = true,
        onDismiss = { if (!loading) onDismiss() },
        title = if (ru) "Отменить встречу?" else "Cancel meeting?",
        showCloseButton = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MssShapes.Badge)
                    .background(SiriusColors.SurfaceContainerHigh)
                    .padding(14.dp),
            ) {
                WireText(
                    text = meeting.title,
                    size = 15.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                WireText(
                    text = listOf("${meeting.dayLabel}, ${meeting.timeRangeWithZone}", meeting.location)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    size = 13.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                )
                WireText(
                    text = if (ru) "Участник: $otherName" else "With: $otherName",
                    size = 13.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            SiriusTextField(
                label = if (ru) "Причина отмены" else "Reason for cancellation",
                value = reason,
                onValueChange = { if (it.length <= 500) reason = it },
                placeholder = if (ru) "Например, изменились планы" else "e.g. schedule changed",
                singleLine = false,
                enabled = !loading,
            )
            Spacer(Modifier.height(16.dp))
            if (compact) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SiriusButton(
                        text = if (ru) "Назад" else "Back",
                        onClick = onDismiss,
                        kind = SiriusButtonKind.Secondary,
                        enabled = !loading,
                        height = 48.dp,
                    )
                    SiriusButton(
                        text = if (ru) "Отменить встречу" else "Cancel meeting",
                        onClick = { onConfirm(reason) },
                        kind = SiriusButtonKind.Danger,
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
                        text = if (ru) "Назад" else "Back",
                        onClick = onDismiss,
                        kind = SiriusButtonKind.Secondary,
                        modifier = Modifier.weight(1f),
                        enabled = !loading,
                        height = 48.dp,
                    )
                    SiriusButton(
                        text = if (ru) "Отменить встречу" else "Cancel meeting",
                        onClick = { onConfirm(reason) },
                        kind = SiriusButtonKind.Danger,
                        modifier = Modifier.weight(1f),
                        enabled = reason.isNotBlank() && !loading,
                        loading = loading,
                        height = 48.dp,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// =============================================================================
// Authentic MSS Attendee Profile Detail Screen
// (attendee_view + attendee_header_view + attendee_info_view + attendee_field_*
// + attendee_session_view + attendee_meeting_*)
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonDetailScreen(state: AppState, personId: String) {
    val ru = state.lang != "en"
    val person = state.people.firstOrNull { it.id == personId }
    val meId = state.profile?.id.orEmpty()
    val isSelf = person != null && person.id == meId

    var detailTab by rememberSaveable(personId) { mutableIntStateOf(0) } // 0 = Info, 1 = Meetings
    var moreSheetOpen by remember { mutableStateOf(false) }
    var contactActionTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // kind ("email"/"phone") to value
    var confirmBlock by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var reportSent by remember { mutableStateOf(false) }
    var viewerImageUrl by remember { mutableStateOf<String?>(null) }
    var cancelTarget by remember { mutableStateOf<Meeting?>(null) }
    var acceptTarget by remember { mutableStateOf<Meeting?>(null) }
    var declineTarget by remember { mutableStateOf<Meeting?>(null) }

    if (person == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.Background),
        ) {
            MssTopBar(
                title = if (ru) "Участник" else "Attendee",
                onBack = { state.handleBack() },
                backContentDescription = if (ru) "Назад" else "Back",
                backgroundColor = SiriusColors.Background,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.contentCardMarginH)
                    .clip(MssShapes.ContentCardTop)
                    .background(SiriusColors.Surface),
            ) {
                MssAttendeesEmptyView(
                    message = if (ru) "Профиль недоступен" else "Profile unavailable",
                    isSearch = false,
                )
            }
        }
        return
    }

    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val nameCollapsePx = with(density) { 120.dp.toPx() }
    val titleProgress = ((scrollState.value - nameCollapsePx * 0.65f) / (nameCollapsePx * 0.55f))
        .coerceIn(0f, 1f)
    val toolbarTitleAlpha by animateFloatAsState(
        targetValue = titleProgress,
        animationSpec = tween(durationMillis = 120, easing = MssMotion.Standard),
        label = "MssAttendeeToolbarTitleAlpha",
    )

    val isOnline = state.presence[person.id]?.online == true
    val isFavorite = PeopleFavoriteSessionOverlay.isFavorite(state, person.id)
    val isMuted = state.isPersonMuted(person.id)
    val unreadChatCount = remember(state.chats, person.id) {
        state.chats.firstOrNull { it.personId == person.id }?.unread ?: 0
    }
    val personMeetings = remember(state.meetings, meId, person.id) {
        state.meetings.filter {
            (it.ownerId == meId && it.personId == person.id) ||
                (it.ownerId == person.id && it.personId == meId)
        }.sortedByDescending { it.startsAt }
    }
    val pendingMeetingCount = remember(personMeetings, meId) {
        personMeetings.count { it.status == "pending" && it.isIncoming(meId) }
    }
    val speakerSessions = remember(state.sessions, person.name) {
        val needle = person.name.trim()
        if (needle.isBlank()) {
            emptyList()
        } else {
            state.sessions.filter { session ->
                session.speakers.any { sp ->
                    sp.equals(needle, ignoreCase = true) || sp.contains(needle, ignoreCase = true)
                }
            }.sortedWith(compareBy<SessionItem> { it.date }.thenBy { it.startTime })
        }
    }

    val cardTopShape = MssShapes.ContentCardTop
    val avatarShape = RoundedCornerShape(16.dp) // exact attendee_header_view.xml app:cornerRadius="16dp"
    val cardTopOffsetPx = with(density) { 40.dp.toPx() }
    val cardTranslationY = (cardTopOffsetPx - scrollState.value).coerceAtLeast(0f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Exact attendee_view.xml Toolbar: Back (←) + scroll-linked Name title + Favorite star
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SiriusColors.Background)
                    .statusBarsPadding()
                    .height(AppSpacing.actionBarSize)
                    .padding(start = 4.dp, end = 8.dp),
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
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            alpha = toolbarTitleAlpha
                            translationY = (1f - toolbarTitleAlpha) * 18f
                        },
                ) {
                    WireText(
                        text = person.name,
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!state.isGuest && !isSelf) {
                    MssFavoriteToggle(
                        isFavorite = isFavorite,
                        onToggle = { PeopleFavoriteSessionOverlay.toggle(state, person.id) },
                    )
                }
            }

            // Exact attendee_view.xml FrameLayout (10dp H margin, 1dp top margin)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = AppSpacing.contentCardMarginH, end = AppSpacing.contentCardMarginH, top = 1.dp)
                    .clipToBounds(),
            ) {
                val compact = maxWidth < 340.dp

                // Sliding white card surface (AttendeeBackgroundBehaviour: starts at +40dp, pins at 0dp on scroll)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationY = cardTranslationY }
                        .then(
                            if (!SiriusColors.isDark) {
                                Modifier.shadow(MssElevation.ContentCard, cardTopShape)
                            } else {
                                Modifier
                            },
                        )
                        .clip(cardTopShape)
                        .background(SiriusColors.Surface),
                )

                // Scrollable header + body inside the ContentCard
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .navigationBarsPadding(),
                ) {
                    // Exact attendee_header_view.xml: 100dp x 100dp r=16dp elev=4dp avatar protruding above white card
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Top-end overflow options button (marginTop=40dp, marginEnd=4dp, 40dp target)
                        if (!isSelf) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 40.dp, end = 4.dp)
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .mssMenuViewPress()
                                    .clickable { moreSheetOpen = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = WireIcons.MoreOptions,
                                    contentDescription = if (ru) "Действия" else "More options",
                                    tint = SiriusColors.Muted,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }

                        // 100dp x 100dp rounded-square avatar (cornerRadius=16dp, elev=4dp, y=+4dp, start=12dp)
                        MssDetailSquareAvatar(
                            name = person.name,
                            avatarUrl = person.avatarUrl,
                            shape = avatarShape,
                            onClick = if (person.avatarUrl.isNotBlank()) {
                                { viewerImageUrl = person.avatarUrl }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .padding(start = 12.dp, top = 4.dp),
                        )
                    }

                    // Name Row (marginTop=22dp below avatar, start=12dp, 16sp/24sp Medium, optional mic + 8dp green dot)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (speakerSessions.isNotEmpty()) {
                            Icon(
                                imageVector = WireIcons.Mic,
                                contentDescription = null,
                                tint = SiriusColors.Muted,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        WireText(
                            text = person.name,
                            size = 16.sp,
                            lineHeight = 24.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isOnline) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(SiriusColors.Green),
                            )
                        }
                    }

                    // Authentic MSS Attendee Tabs (attendee_header_view.xml TabLayout: Info · Chat/Message · Meeting)
                    if (!isSelf) {
                        Spacer(Modifier.height(16.dp))
                        val actionTabs = remember(ru, unreadChatCount, pendingMeetingCount) {
                            listOf(
                                MssTabItem(
                                    label = if (ru) "Инфо" else "Info",
                                    icon = WireIcons.Profile,
                                ),
                                MssTabItem(
                                    label = if (ru) "Написать" else "Message",
                                    icon = WireIcons.ChatBubbles,
                                    badgeCount = unreadChatCount,
                                ),
                                MssTabItem(
                                    label = if (ru) "Встреча" else "Meeting",
                                    icon = WireIcons.Meeting,
                                    badgeCount = pendingMeetingCount,
                                ),
                            )
                        }
                        MssTabRow(
                            tabs = actionTabs,
                            selectedIndex = if (detailTab == 0) 0 else 2,
                            onSelect = { tapped ->
                                when (tapped) {
                                    0 -> detailTab = 0
                                    1 -> {
                                        // CRITICAL: Direct clean chat — zero starter-message templates
                                        state.startChatWithPerson(person)
                                    }
                                    2 -> detailTab = 1
                                }
                            },
                            containerColor = Color.Transparent,
                            indicatorColor = SiriusColors.Accent,
                            selectedColor = SiriusColors.Accent,
                            unselectedColor = SiriusColors.Muted,
                            showDivider = true,
                        )
                    } else {
                        Spacer(Modifier.height(16.dp))
                        MssDivider()
                    }

                    // Tab Body: Info (attendee_info_view + attendee_field_*) OR Meetings (attendee_meeting_*)
                    if (detailTab == 0 || isSelf) {
                        AttendeeInfoTabContent(
                            person = person,
                            speakerSessions = speakerSessions,
                            ru = ru,
                            onContactTap = { kind, value -> contactActionTarget = kind to value },
                            onOpenSession = { state.openSession(it) },
                        )
                    } else {
                        AttendeeMeetingsTabContent(
                            person = person,
                            meetings = personMeetings,
                            meId = meId,
                            ru = ru,
                            actionBusyId = state.meetingActionId,
                            isGuest = state.isGuest,
                            onLogin = { state.openGuestLogin() },
                            onBook = { state.openBooking(person.id) },
                            onOpenMeeting = { state.openMeeting(it.id) },
                            onAccept = { acceptTarget = it },
                            onDecline = { declineTarget = it },
                            onWithdraw = { state.respondMeeting(it.id, "cancelled") },
                            onCancel = { cancelTarget = it },
                        )
                    }

                    Spacer(Modifier.height(28.dp))
                }

                cancelTarget?.let { target ->
                    CancelMeetingSheet(
                        state = state,
                        meeting = target,
                        compact = compact,
                        loading = state.meetingActionId == target.id,
                        onDismiss = { if (state.meetingActionId == null) cancelTarget = null },
                        onConfirm = { reason ->
                            state.cancelScheduledMeeting(target.id, reason) { cancelTarget = null }
                        },
                    )
                }
            }
        }

        // Authentic MSS fullscreen pinch-to-zoom avatar viewer (image_viewer.xml)
        MssZoomableImageOverlay(
            imageUrl = viewerImageUrl,
            onDismiss = { viewerImageUrl = null },
        )
    }

    // Header overflow options bottom sheet (Mute · Report · Block)
    if (moreSheetOpen) {
        MssBottomSheet(
            visible = true,
            onDismiss = { moreSheetOpen = false },
            title = person.name,
        ) {
            MssBottomSheetItem(
                text = if (isMuted) {
                    if (ru) "Включить уведомления" else "Unmute notifications"
                } else {
                    if (ru) "Отключить уведомления" else "Mute notifications"
                },
                icon = WireIcons.SpeakerOff,
                iconTint = if (isMuted) SiriusColors.Accent else SiriusColors.Ink,
                onClick = {
                    moreSheetOpen = false
                    state.toggleMutePerson(person.id)
                },
            )
            MssDivider(startIndent = 56.dp)
            MssBottomSheetItem(
                text = if (ru) "Пожаловаться" else "Report",
                icon = WireIcons.Flag,
                onClick = {
                    moreSheetOpen = false
                    reportSent = false
                    state.clearReportError()
                    reportOpen = true
                },
            )
            MssDivider(startIndent = 56.dp)
            MssBottomSheetItem(
                text = if (ru) "Заблокировать" else "Block",
                icon = WireIcons.Blocked,
                destructive = true,
                onClick = {
                    moreSheetOpen = false
                    confirmBlock = true
                },
            )
        }
    }

    // Contact tap action bottom sheet (attendees/ui/details/info/g.java -> bottom_sheet_view.xml)
    contactActionTarget?.let { (kind, value) ->
        MssBottomSheet(
            visible = true,
            onDismiss = { contactActionTarget = null },
            title = value,
        ) {
            MssBottomSheetItem(
                text = if (ru) "Написать в чат" else "Send message",
                icon = WireIcons.ChatBubbles,
                onClick = {
                    contactActionTarget = null
                    state.startChatWithPerson(person)
                },
            )
            if (kind == "email" || kind == "phone") {
                MssDivider(startIndent = 56.dp)
                MssBottomSheetItem(
                    text = if (ru) "Назначить встречу" else "Schedule a meeting",
                    icon = WireIcons.Meeting,
                    onClick = {
                        contactActionTarget = null
                        state.openBooking(person.id)
                    },
                )
            }
        }
    }

    acceptTarget?.let { target ->
        AcceptMeetingConfirmModal(state = state, meeting = target, onDismiss = { acceptTarget = null })
    }
    declineTarget?.let { target ->
        DeclineMeetingConfirmModal(state = state, meeting = target, onDismiss = { declineTarget = null })
    }
    if (confirmBlock) {
        BlockUserDialog(
            person = person,
            onConfirm = {
                confirmBlock = false
                state.blockPerson(person) {
                    if (state.stack.lastOrNull() is Route.PersonDetail) state.handleBack()
                }
            },
            onDismiss = { confirmBlock = false },
            ru = ru,
        )
    }
    if (reportOpen) {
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
            ru = ru,
        )
    }
}

@Composable
private fun MssDetailSquareAvatar(
    name: String,
    avatarUrl: String?,
    shape: RoundedCornerShape,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberRemoteBitmap(avatarUrl.orEmpty())
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "MssDetailAvatarAlpha",
    )
    val initials = remember(name) { initialsOf(name) }

    Box(
        modifier = modifier
            .size(100.dp)
            .shadow(MssElevation.View, shape)
            .clip(shape)
            .background(SiriusColors.Surface)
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SiriusColors.AvatarPlaceholderBg),
            contentAlignment = Alignment.Center,
        ) {
            if (initials == "?" || name.isBlank()) {
                Icon(
                    imageVector = WireIcons.User,
                    contentDescription = null,
                    tint = SiriusColors.Muted,
                    modifier = Modifier.size(44.dp),
                )
            } else {
                WireText(
                    text = initials,
                    size = 32.sp,
                    lineHeight = 36.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.AvatarPlaceholderInk,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = imageAlpha },
            )
        }
    }
}

// -----------------------------------------------------------------------------
// Exact attendee_info_view.xml + attendee_field_group_view / attendee_field_*
// + attendee_session_view.xml
// -----------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttendeeInfoTabContent(
    person: Person,
    speakerSessions: List<SessionItem>,
    ru: Boolean,
    onContactTap: (kind: String, value: String) -> Unit,
    onOpenSession: (String) -> Unit,
) {
    val hasGeneral = person.company.isNotBlank() ||
        person.position.isNotBlank() ||
        person.categoryLabel.isNotBlank() ||
        person.bio.isNotBlank()
    val hasContacts = person.contactEmail.isNotBlank() || person.contactPhone.isNotBlank()
    val interests = person.interestList
    val hasAnyInfo = hasGeneral || hasContacts || interests.isNotEmpty() || speakerSessions.isNotEmpty()

    if (!hasAnyInfo) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 80.dp, bottom = 48.dp, start = 24.dp, end = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = if (ru) "Нет подробной информации" else "No detailed information",
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        if (hasGeneral) {
            MssAttendeeFieldGroupHeader(
                icon = WireIcons.User,
                title = if (ru) "Основная информация" else "General",
            )
            if (person.company.isNotBlank()) {
                MssAttendeePlainField(
                    label = if (ru) "Компания" else "Company",
                    value = person.company,
                )
            }
            if (person.position.isNotBlank()) {
                MssAttendeePlainField(
                    label = if (ru) "Должность" else "Position",
                    value = person.position,
                )
            }
            if (person.categoryLabel.isNotBlank()) {
                MssAttendeePlainField(
                    label = if (ru) "Категория" else "Category",
                    value = person.categoryLabel,
                )
            }
            if (person.bio.isNotBlank()) {
                MssAttendeePlainField(
                    label = if (ru) "О себе" else "About",
                    value = person.bio,
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        if (hasContacts) {
            MssAttendeeFieldGroupHeader(
                icon = if (person.contactPhone.isNotBlank()) WireIcons.Phone else WireIcons.Email,
                title = if (ru) "Контакты" else "Contacts",
            )
            if (person.contactEmail.isNotBlank()) {
                MssAttendeeContactField(
                    label = if (ru) "Email" else "Email",
                    value = person.contactEmail,
                    onClick = { onContactTap("email", person.contactEmail) },
                )
            }
            if (person.contactPhone.isNotBlank()) {
                MssAttendeeContactField(
                    label = if (ru) "Телефон" else "Phone",
                    value = person.contactPhone,
                    onClick = { onContactTap("phone", person.contactPhone) },
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        if (interests.isNotEmpty()) {
            MssAttendeeFieldGroupHeader(
                icon = WireIcons.Star,
                title = if (ru) "Интересы" else "Interests",
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                interests.forEach { topic ->
                    Tag(
                        text = localizeTaxonomyTag(topic, ru),
                        background = SiriusColors.PrimaryContainer,
                        color = SiriusColors.Ink,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        if (speakerSessions.isNotEmpty()) {
            MssAttendeeFieldGroupHeader(
                icon = WireIcons.Calendar,
                title = if (ru) "Выступления" else "Sessions",
            )
            Spacer(Modifier.height(4.dp))
            speakerSessions.forEach { session ->
                MssAttendeeSessionCard(
                    session = session,
                    onClick = { onOpenSession(session.id) },
                )
            }
        }
    }
}

/**
 * Exact `attendee_field_group_view.xml`:
 * - `24dp × 24dp` round accent badge (`Widget.Eventicious.Icon.Round`) at `marginStart = 16dp`
 *   with `16dp` white inner icon
 * - `12dp` gap + `16sp / 24sp Medium` title in accent color (`#356AFF`)
 * - Total height: `44dp`
 */
@Composable
private fun MssAttendeeFieldGroupHeader(
    icon: ImageVector,
    title: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(SiriusColors.Accent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        WireText(
            text = title,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Accent,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact `attendee_field_view.xml`:
 * `52dp` start indent, `16dp` end margin, `14sp/16sp Medium` muted label, `2dp` gap, `16sp/24sp Normal` ink value.
 */
@Composable
private fun MssAttendeePlainField(
    label: String,
    value: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 52.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        WireText(
            text = label,
            size = 14.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
        )
        Spacer(Modifier.height(2.dp))
        WireText(
            text = value,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
        )
    }
}

/**
 * Exact `attendee_field_contact_view.xml`:
 * Clickable row with `52dp` start indent and `#356AFF` (`colorPrimary`) value text.
 */
@Composable
private fun MssAttendeeContactField(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 52.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        WireText(
            text = label,
            size = 14.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Muted,
            letterSpacing = 0.sp,
        )
        Spacer(Modifier.height(2.dp))
        WireText(
            text = value,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Accent,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact `attendee_session_view.xml` + `BulletListView.java`:
 * `#F4F5F7` (`surfaceContainerHigh`) card, `8dp` corner radius, `16dp` H margin, `4dp` V margin,
 * `12sp/16sp Medium` time/room, `15sp/20sp Medium` title, `8dp` colored tag bullets.
 */
@Composable
private fun MssAttendeeSessionCard(
    session: SessionItem,
    onClick: () -> Unit,
) {
    val meta = remember(session.date, session.timeRange, session.room) {
        listOfNotNull(
            formatDayMonth(session.date).takeIf { it.isNotBlank() },
            session.timeRange.takeIf { it.isNotBlank() },
            session.room.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    }
    val bulletColors = remember {
        listOf(
            Color(0xFF356AFF),
            Color(0xFF0FC42E),
            Color(0xFF0F94F3),
            Color(0xFF511BDF),
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(MssShapes.Badge)
            .background(SiriusColors.SurfaceContainerHigh)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        if (meta.isNotBlank()) {
            WireText(
                text = meta,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
        }
        WireText(
            text = session.title,
            size = 15.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
        )
        if (session.tags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                session.tags.take(3).forEachIndexed { idx, tag ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(bulletColors[idx % bulletColors.size]),
                        )
                        Spacer(Modifier.width(8.dp))
                        WireText(
                            text = tag,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Muted,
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

// -----------------------------------------------------------------------------
// Attendee Detail Meetings Tab (attendee_meeting_view.xml + attendee_meeting_item_*)
// -----------------------------------------------------------------------------

@Composable
private fun AttendeeMeetingsTabContent(
    person: Person,
    meetings: List<Meeting>,
    meId: String,
    ru: Boolean,
    actionBusyId: String?,
    isGuest: Boolean,
    onLogin: () -> Unit,
    onBook: () -> Unit,
    onOpenMeeting: (Meeting) -> Unit,
    onAccept: (Meeting) -> Unit,
    onDecline: (Meeting) -> Unit,
    onWithdraw: (Meeting) -> Unit,
    onCancel: (Meeting) -> Unit,
) {
    if (isGuest) {
        MssUnauthorizedState(
            message = if (ru) "Войдите, чтобы назначить встречу" else "Sign in to schedule a meeting",
            loginText = if (ru) "Войти" else "Sign in",
            onLogin = onLogin,
        )
        return
    }

    if (meetings.isEmpty()) {
        // Exact attendee_meeting_item_empty.xml: 14sp centered prompt (max 260dp) + 52dp primary CTA
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            WireText(
                text = if (ru) "Пригласите участника на встречу 1:1" else "Invite this attendee to a 1:1 meeting",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 260.dp),
            )
            Spacer(Modifier.height(16.dp))
            SiriusButton(
                text = if (ru) "Назначить встречу" else "Schedule a meeting",
                onClick = onBook,
                kind = SiriusButtonKind.Primary,
                height = 52.dp,
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        meetings.forEach { meeting ->
            MssAttendeeMeetingCard(
                meeting = meeting,
                meId = meId,
                peerName = "",
                peerAvatarUrl = person.avatarUrl,
                ru = ru,
                busy = actionBusyId == meeting.id,
                actionsDisabled = actionBusyId != null,
                onOpenDetail = { onOpenMeeting(meeting) },
                onAccept = { onAccept(meeting) },
                onDecline = { onDecline(meeting) },
                onWithdraw = { onWithdraw(meeting) },
                onCancel = { onCancel(meeting) },
            )
        }
        SiriusButton(
            text = if (ru) "Назначить встречу" else "Schedule a meeting",
            onClick = onBook,
            kind = SiriusButtonKind.Primary,
            height = 52.dp,
        )
    }
}

// =============================================================================
// Shared Internal Compatibility Primitives
// Preserved with 100% source compatibility for MicroOnboardingScreen & PollsScreens,
// backed directly by exact MSS SiriusColors tokens & MSS vector icons.
// =============================================================================

internal object MssPeoplePalette {
    val isDark: Boolean get() = SiriusColors.isDark

    val canvas: Color get() = SiriusColors.Background
    val surface: Color get() = SiriusColors.Surface
    val surfaceSoft: Color get() = SiriusColors.SurfaceContainer
    val surfaceTint: Color get() = SiriusColors.SurfaceDim
    val hairline: Color get() = SiriusColors.OutlineVariant
    val hairlineStrong: Color get() = SiriusColors.Outline

    val navy: Color get() = SiriusColors.Dark
    val navyText: Color get() = if (isDark) Color(0xFFDCE4FF) else SiriusColors.Dark
    val onNavy: Color = Color(0xFFFFFFFF)

    val ink: Color get() = SiriusColors.Ink
    val muted: Color get() = SiriusColors.Muted
    val placeholder: Color get() = SiriusColors.Placeholder

    val accent: Color get() = SiriusColors.Accent
    val azure: Color get() = SiriusColors.Info
    val accentSoft: Color get() = SiriusColors.AvatarPlaceholderBg

    val avatarBg: Color get() = SiriusColors.AvatarPlaceholderBg
    val avatarInk: Color get() = SiriusColors.AvatarPlaceholderInk

    val okBg: Color get() = SiriusColors.TertiaryContainer
    val okInk: Color get() = SiriusColors.OnTertiaryContainer

    val warnBg: Color get() = SiriusColors.WarnBg
    val warnInk: Color get() = SiriusColors.Warn

    val danger: Color get() = SiriusColors.Danger
    val dangerBg: Color get() = SiriusColors.ErrorContainer
    val dangerBorder: Color get() = SiriusColors.DangerLine

    val starGold: Color get() = SiriusColors.SunflowerYellow

    val cardShape = RoundedCornerShape(12.dp)
    val sheetCardShape = RoundedCornerShape(12.dp)
    val buttonShape = RoundedCornerShape(12.dp)
    val inputShape = RoundedCornerShape(8.dp)
    val pillShape = RoundedCornerShape(10.dp)
    val chipShape = RoundedCornerShape(999.dp)
}

@Composable
internal fun MssCleanAvatar(
    name: String,
    avatarUrl: String?,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
) {
    MssAvatar(
        name = name,
        avatarUrl = avatarUrl,
        size = size,
        modifier = modifier,
    )
}

@Composable
internal fun MssCleanCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    shape: RoundedCornerShape = MssPeoplePalette.cardShape,
    background: Color = MssPeoplePalette.surface,
    borderColor: Color = MssPeoplePalette.hairline,
    content: @Composable ColumnScope.() -> Unit,
) {
    var mod = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
    if (borderColor != Color.Transparent) {
        mod = mod.border(1.dp, borderColor, shape)
    }
    if (onClick != null) {
        mod = mod.mssMenuViewPress().clickable(onClick = onClick)
    }
    Column(modifier = mod.padding(padding), content = content)
}

@Composable
internal fun MssCleanDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = 0.dp,
) {
    MssDivider(modifier = modifier, startIndent = startIndent)
}

@Composable
internal fun MssCleanPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 48.dp,
) {
    SiriusButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        loading = loading,
        kind = SiriusButtonKind.Primary,
        height = height,
    )
}

@Composable
internal fun MssCleanSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    tinted: Boolean = true,
) {
    val bg = if (tinted) MssPeoplePalette.surfaceTint else MssPeoplePalette.surface
    val border = if (tinted) Color.Transparent else MssPeoplePalette.hairline
    val fg = if (tinted) MssPeoplePalette.navyText else MssPeoplePalette.ink
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(MssPeoplePalette.buttonShape)
            .background(bg)
            .then(
                if (border != Color.Transparent) {
                    Modifier.border(1.dp, border, MssPeoplePalette.buttonShape)
                } else {
                    Modifier
                },
            )
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = fg,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
    }
}

@Composable
internal fun MssCleanDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 46.dp,
) {
    SiriusButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        loading = loading,
        kind = SiriusButtonKind.Danger,
        height = height,
    )
}

@Composable
internal fun MssCleanBackButton(
    onClick: () -> Unit,
    contentDescription: String = "Назад",
    tint: Color = MssPeoplePalette.ink,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(AppSpacing.touchTarget)
            .clip(CircleShape)
            .mssMenuViewPress()
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = WireIcons.Back,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
internal fun MssCleanTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    applyStatusBarsPadding: Boolean = true,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    MssTopBar(
        title = title,
        onBack = onBack,
        modifier = modifier,
        applyStatusBarsPadding = applyStatusBarsPadding,
        backgroundColor = MssPeoplePalette.canvas,
        contentColor = MssPeoplePalette.ink,
        actions = trailing,
    )
}

@Composable
internal fun MssCleanSegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    SegmentedTabs(
        options = options,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier,
    )
}

@Composable
internal fun MssCleanTag(
    text: String,
    background: Color = MssPeoplePalette.surfaceSoft,
    color: Color = MssPeoplePalette.muted,
    modifier: Modifier = Modifier,
) {
    Tag(
        text = text,
        background = background,
        color = color,
        modifier = modifier,
    )
}

@Composable
internal fun MssCleanInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String = "",
    singleLine: Boolean = true,
    enabled: Boolean = true,
    minHeight: Dp = 46.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            WireText(
                text = label,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = MssPeoplePalette.muted,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = singleLine,
            textStyle = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
                color = MssPeoplePalette.ink,
            ),
            interactionSource = interactionSource,
            cursorBrush = SolidColor(MssPeoplePalette.accent),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = minHeight)
                        .clip(MssPeoplePalette.inputShape)
                        .background(if (enabled) SiriusColors.SurfaceContainerHigh else MssPeoplePalette.surfaceTint)
                        .border(
                            width = if (focused) 1.5.dp else 1.dp,
                            color = if (focused) MssPeoplePalette.accent else MssPeoplePalette.hairline,
                            shape = MssPeoplePalette.inputShape,
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
                ) {
                    if (value.isEmpty() && placeholder.isNotBlank()) {
                        WireText(
                            text = placeholder,
                            size = 15.sp,
                            lineHeight = 20.sp,
                            color = MssPeoplePalette.placeholder,
                            letterSpacing = 0.sp,
                            maxLines = if (singleLine) 1 else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
internal fun MssCleanEmptyCard(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    // Crisp minimalist single-sentence MSS empty card (no cluttered multi-paragraph blocks)
    MssCleanCard(
        modifier = modifier,
        padding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WireText(
                text = title.trim().ifBlank { text.trim() },
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = MssPeoplePalette.muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
            if (actionText != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                WireText(
                    text = actionText,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = MssPeoplePalette.accent,
                    letterSpacing = 0.sp,
                    modifier = Modifier
                        .clip(MssShapes.Control)
                        .mssMenuViewPress()
                        .clickable(onClick = onAction)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}
