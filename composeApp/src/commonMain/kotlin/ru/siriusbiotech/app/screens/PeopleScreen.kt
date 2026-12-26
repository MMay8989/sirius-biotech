package ru.siriusbiotech.app.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.formatPhoneDisplay
import ru.siriusbiotech.app.data.formatPortfolioFileSize
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.data.personCategory
import ru.siriusbiotech.app.data.personInterests
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.ScaleInFromOrigin
import ru.siriusbiotech.app.design.CascadeList
import ru.siriusbiotech.app.design.appTween
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.GuestPromptCard
import ru.siriusbiotech.app.design.FilterChipFlow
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
import ru.siriusbiotech.app.design.siriusBackground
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
import ru.siriusbiotech.app.rememberFileOpener
import ru.siriusbiotech.app.design.horizontalSwipe
import ru.siriusbiotech.app.design.rememberPhotoPullConnection
import ru.siriusbiotech.app.design.rememberPhotoPullState
import ru.siriusbiotech.app.design.PhotoPullHeader
import ru.siriusbiotech.app.design.PhotoHeaderSubtitle
import ru.siriusbiotech.app.design.PhotoHeaderNameLine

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
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(12.dp))
                SegmentedTabs(
                    options = listOf("Поиск", "Для Вас", "Встречи"),
                    selectedIndex = state.peopleTab,
                    onSelect = { state.peopleTab = it },
                )
                Spacer(Modifier.height(12.dp))
                PeopleBody(state, compact)
                MainTabBottomSpacer(extra = 28.dp)
            }
        }
        }
    }
}

private data class PeopleRowModel(
    val kind: Int,
    val person: Person? = null,
    val meeting: Meeting? = null,
    val showHideLink: Boolean = false,
    val mode: Int = 0,
)

@Composable
private fun PeopleBody(state: AppState, compact: Boolean) {
    val tab = state.peopleTab
    if (tab == 1 && state.isGuest) {
        GuestPromptCard(
            state = state,
            title = "Рекомендации доступны после входа",
            text = "Войдите в аккаунт, чтобы видеть персональные рекомендации участников.",
        )
        return
    }
    if (tab == 2 && state.isGuest) {
        GuestPromptCard(
            state = state,
            title = "Встречи доступны после входа",
            text = "Войдите в аккаунт, чтобы назначать встречи и управлять заявками.",
        )
        return
    }

    var query by rememberSaveable { mutableStateOf("") }
    var filtersOpen by remember { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCompany by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedRecId by remember { mutableStateOf<String?>(null) }
    var cancelTarget by remember { mutableStateOf<Meeting?>(null) }
    var acceptTarget by remember { mutableStateOf<Meeting?>(null) }
    var declineTarget by remember { mutableStateOf<Meeting?>(null) }
    LaunchedEffect(tab) { filtersOpen = false }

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
    val recommended = remember(state.people, state.profile, state.hiddenRecommendations, state.aiRecommendations) {
        state.recommendedPeople()
    }
    val meId = state.profile?.id.orEmpty()
    val incoming = remember(state.meetings, meId) {
        state.meetings.filter { it.isIncoming(meId) && it.status == "pending" }.sortedBy { it.startsAt }
    }
    val outgoing = remember(state.meetings, meId) {
        state.meetings.filter { it.isOutgoing(meId) && it.status == "pending" }.sortedBy { it.startsAt }
    }
    val scheduled = remember(state.meetings, meId) {
        state.meetings.filter { (it.ownerId == meId || it.personId == meId) && it.status == "accepted" }
            .sortedBy { it.startsAt }
    }
    val history = remember(state.meetings, meId) {
        state.meetings.filter { (it.ownerId == meId || it.personId == meId) && it.status in listOf("declined", "cancelled") }
            .sortedByDescending { it.startsAt }
    }
    val subTab = state.meetingsTab
    if (tab == 0) {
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
    } else if (tab == 1) {
        AppCard(padding = PaddingValues(17.dp)) {
            WireText(
                text = "Рекомендации для вас",
                size = 18.sp,
                lineHeight = 22.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
            )
            WireText(
                text = "Подбираем участников на основе ваших интересов, целей и взаимодополняемости запросов. Чем полнее профиль, тем точнее подбор.",
                size = if (compact) 13.sp else 14.sp,
                lineHeight = if (compact) 19.sp else 20.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 7.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
    } else {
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
    }

    val rows: List<PeopleRowModel> = when (tab) {
        0 -> visiblePeople.map { PeopleRowModel(kind = 0, person = it) }
        1 -> recommended.mapIndexed { index, person ->
            PeopleRowModel(kind = 1, person = person, showHideLink = index == 0)
        }
        else -> {
            val list = when (subTab) {
                0 -> incoming
                1 -> outgoing
                2 -> scheduled
                else -> history
            }
            list.map { PeopleRowModel(kind = 2, meeting = it, mode = subTab) }
        }
    }
    val cascadeKey = when (tab) {
        0 -> "people:search:${selectedCategory.orEmpty()}|${selectedCompany.orEmpty()}"
        1 -> "people:recs"
        else -> "people:meetings:$subTab"
    }
    val emptyTitle: String
    val emptyText: String
    when (tab) {
        0 -> {
            emptyTitle = "Никого не нашли"
            emptyText = "Попробуйте изменить запрос или сбросить фильтры."
        }
        1 -> {
            emptyTitle = "Рекомендации закончились"
            emptyText = "Скрытые рекомендации можно вернуть в разделе «Настройки → Скрытые рекомендации»."
        }
        else -> {
            emptyTitle = when (subTab) {
                0 -> "Входящих встреч нет"
                1 -> "Нет исходящих приглашений"
                2 -> "Запланированных встреч нет"
                else -> "История встреч пуста"
            }
            emptyText = when (subTab) {
                0 -> "Когда участник предложит встречу, она появится здесь."
                1 -> "Назначьте встречу из профиля участника — она появится здесь."
                2 -> "Принятые встречи появятся здесь. Их можно отменить с указанием причины."
                else -> "Отклонённые и отменённые встречи будут здесь."
            }
        }
    }

    CascadeList(
        items = rows,
        contentKey = cascadeKey,
        spacing = if (tab == 1) 12.dp else 10.dp,
        emptyContent = { EmptyState(title = emptyTitle, text = emptyText) },
    ) { row ->
        when (row.kind) {
            0 -> {
                val person = row.person ?: return@CascadeList
                PersonListCard(
                    person = person,
                    compact = compact,
                    onClick = { state.openPerson(person.id) },
                )
            }
            1 -> {
                val person = row.person ?: return@CascadeList
                RecommendationCard(
                    state = state,
                    person = person,
                    compact = compact,
                    expanded = expandedRecId == person.id,
                    showHideLink = row.showHideLink,
                    onToggleExpand = {
                        expandedRecId = if (expandedRecId == person.id) null else person.id
                    },
                    onHide = {
                        if (expandedRecId == person.id) expandedRecId = null
                        state.hideRecommendation(person)
                    },
                )
            }
            else -> {
                val meeting = row.meeting ?: return@CascadeList
                MeetingListCard(
                    state = state,
                    meeting = meeting,
                    me = meId,
                    compact = compact,
                    mode = row.mode,
                    onAccept = { acceptTarget = meeting },
                    onDecline = { declineTarget = meeting },
                    onReschedule = { state.openCounterOffer(meeting.id) },
                    onCancel = { cancelTarget = meeting },
                )
            }
        }
    }

    if (tab == 0 && filtersOpen) {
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

    if (tab == 2) {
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
    val allRecommended = remember(state.people, state.profile, state.hiddenRecommendations, state.aiRecommendations) { state.recommendedPeople() }
    var expandedId by remember { mutableStateOf<String?>(null) }
    val visible = allRecommended

    AppCard(padding = PaddingValues(17.dp)) {
        WireText(
            text = "Рекомендации для вас",
            size = 18.sp,
            lineHeight = 22.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
        )
        WireText(
            text = "Подбираем участников на основе ваших интересов, целей и взаимодополняемости запросов. Чем полнее профиль, тем точнее подбор.",
            size = if (compact) 13.sp else 14.sp,
            lineHeight = if (compact) 19.sp else 20.sp,
            color = SiriusColors.Muted,
            modifier = Modifier.padding(top = 7.dp),
        )
    }
    Spacer(Modifier.height(12.dp))
    if (visible.isEmpty()) {
        EmptyState(
            title = "Рекомендации закончились",
            text = "Скрытые рекомендации можно вернуть в разделе «Настройки → Скрытые рекомендации».",
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            visible.forEachIndexed { index, person ->
                RecommendationCard(
                    state = state,
                    person = person,
                    compact = compact,
                    expanded = expandedId == person.id,
                    showHideLink = index == 0,
                    onToggleExpand = {
                        expandedId = if (expandedId == person.id) null else person.id
                    },
                    onHide = {
                        if (expandedId == person.id) expandedId = null
                        state.hideRecommendation(person)
                    },
                )
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    state: AppState,
    person: Person,
    compact: Boolean,
    expanded: Boolean,
    showHideLink: Boolean,
    onToggleExpand: () -> Unit,
    onHide: () -> Unit,
) {
    AppCard(padding = PaddingValues(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemotePhoto(url = person.avatarUrl, size = if (compact) 42.dp else 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = person.name,
                    size = if (compact) 15.sp else 16.sp,
                    lineHeight = if (compact) 18.5.sp else 20.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WireText(
                    text = listOf(person.position, person.company).filter { it.isNotBlank() }.joinToString(", "),
                    size = if (compact) 12.sp else 12.5.sp,
                    lineHeight = if (compact) 15.5.sp else 16.sp,
                    color = SiriusColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        WireText(
            text = "Почему вам: ${state.recommendationBrief(person).replaceFirstChar { it.lowercase() }}",
            size = if (compact) 12.5.sp else 13.sp,
            lineHeight = if (compact) 17.sp else 18.5.sp,
            color = SiriusColors.Muted,
            modifier = Modifier.padding(top = 10.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
        ) {
            PillButton(
                text = "Написать",
                onClick = { state.startChatWithPerson(person) },
                height = if (compact) 36.dp else 40.dp,
                horizontalPadding = if (compact) 8.dp else 12.dp,
                fontSize = if (compact) 11.5.sp else 12.5.sp,
                loading = state.creatingChat,
            )
            PillButton(
                text = "Встреча",
                onClick = { state.openBooking(person.id) },
                height = if (compact) 36.dp else 40.dp,
                horizontalPadding = if (compact) 8.dp else 12.dp,
                fontSize = if (compact) 11.5.sp else 12.5.sp,
            )
            if (showHideLink) {
                WireText(
                    text = "Не интересно",
                    size = if (compact) 11.5.sp else 12.5.sp,
                    lineHeight = if (compact) 14.sp else 15.5.sp,
                    weight = FontWeight.SemiBold,
                    color = SiriusColors.Accent,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(SiriusShape)
                        .clickable(onClick = onHide)
                        .padding(horizontal = 3.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(SiriusShape)
                    .clickable(onClick = onToggleExpand),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.ChevronDown,
                    contentDescription = if (expanded) "Скрыть сходства" else "Показать сходства",
                    tint = SiriusColors.TealDark,
                    modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(appTween(180)) +
                expandVertically(appTween(220), expandFrom = Alignment.Top) +
                scaleIn(appTween(220), initialScale = 0.96f, transformOrigin = TransformOrigin(0.5f, 0f)),
            exit = fadeOut(appTween(130)) +
                shrinkVertically(appTween(180), shrinkTowards = Alignment.Top),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                Spacer(Modifier.height(10.dp))
                WireText(
                    text = "Сходства с вами",
                    size = if (compact) 12.sp else 12.5.sp,
                    lineHeight = 15.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                )
                state.recommendationReasons(person).forEachIndexed { index, reason ->
                    WireText(
                        text = "• $reason",
                        size = if (compact) 12.sp else 12.5.sp,
                        lineHeight = if (compact) 16.5.sp else 17.5.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = if (index == 0) 6.dp else 3.dp),
                    )
                }
            }
        }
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
                    onReschedule = { state.openCounterOffer(meeting.id) },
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
    val density = LocalDensity.current
    val indicatorX = remember { Animatable(0f) }
    val indicatorWidth = remember { Animatable(0f) }
    val indicatorReady = remember { mutableStateOf(false) }
    val tabBounds = remember { mutableStateMapOf<Int, Rect>() }
    val selectedBounds = tabBounds[selected]
    LaunchedEffect(selected, selectedBounds) {
        if (selected in 0..2 && selectedBounds != null) {
            if (!indicatorReady.value) {
                indicatorX.snapTo(selectedBounds.left)
                indicatorWidth.snapTo(selectedBounds.width)
                indicatorReady.value = true
            } else {
                coroutineScope {
                    launch { indicatorX.animateTo(selectedBounds.left, animationSpec = appTween(durationMillis = 170)) }
                    launch { indicatorWidth.animateTo(selectedBounds.width, animationSpec = appTween(durationMillis = 170)) }
                }
            }
        }
    }
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (selected in 0..2) 1f else 0f,
        animationSpec = appTween(durationMillis = 140),
        label = "meetingsIndicatorAlpha",
    )
    val historyActive = selected == 3
    val historySize = touchHeight + 4.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 4.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(outer)
                .background(SiriusColors.SoftBg)
                .border(1.5.dp, SiriusColors.Line, outer)
                .padding(2.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        if (indicatorAlpha > 0.01f && indicatorWidth.value > 0f) {
                            val h = tabHeight.toPx()
                            val top = (size.height - h) / 2f
                            val corner = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                            drawRoundRect(
                                color = SiriusColors.Surface.copy(alpha = indicatorAlpha),
                                topLeft = Offset(indicatorX.value, top),
                                size = Size(indicatorWidth.value, h),
                                cornerRadius = corner,
                            )
                            drawRoundRect(
                                color = SiriusColors.Line.copy(alpha = indicatorAlpha),
                                topLeft = Offset(indicatorX.value, top),
                                size = Size(indicatorWidth.value, h),
                                cornerRadius = corner,
                                style = Stroke(width = 1.5.dp.toPx()),
                            )
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                labels.forEachIndexed { index, label ->
                    val active = selected == index
                    val count = counts[index]
                    val labelColor by animateColorAsState(
                        targetValue = if (active) SiriusColors.Ink else SiriusColors.Muted,
                        animationSpec = appTween(durationMillis = 150),
                        label = "meetingTabLabel",
                    )
                    Box(
                        modifier = Modifier
                            .weight(weights[index])
                            .height(touchHeight)
                            .onGloballyPositioned { coordinates ->
                                val rect = coordinates.boundsInParent()
                                if (tabBounds[index] != rect) tabBounds[index] = rect
                            }
                            .clickable { onSelect(index) },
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
                                color = labelColor,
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
        val historyBg by animateColorAsState(
            targetValue = if (historyActive) SiriusColors.Surface else SiriusColors.SoftBg,
            animationSpec = appTween(durationMillis = 150),
            label = "historyTabBg",
        )
        val historyTint by animateColorAsState(
            targetValue = if (historyActive) SiriusColors.Ink else SiriusColors.Muted,
            animationSpec = appTween(durationMillis = 150),
            label = "historyTabTint",
        )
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
                    .background(historyBg)
                    .border(1.5.dp, SiriusColors.Line, SiriusShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.History,
                    contentDescription = "История встреч",
                    tint = historyTint,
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
    onReschedule: () -> Unit,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(
                    text = "Изменить время",
                    onClick = onReschedule,
                    primary = false,
                    modifier = Modifier.weight(1f),
                    enabled = state.meetingActionId == null,
                    height = 40.dp,
                    horizontalPadding = 10.dp,
                    fontSize = 12.sp,
                )
                PillButton(
                    text = "Отменить",
                    onClick = onCancel,
                    primary = false,
                    modifier = Modifier.weight(1f),
                    enabled = state.meetingActionId == null,
                    height = 40.dp,
                    horizontalPadding = 10.dp,
                    fontSize = 12.sp,
                )
            }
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
    val fileOpener = rememberFileOpener()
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
                val nameParts = person.name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                val headerLastName = nameParts.lastOrNull().orEmpty()
                val headerFirstName = if (nameParts.size > 1) nameParts.first() else ""
                val headerSubtitle = listOf(person.position, person.company)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                val lastNameSizeCollapsed = if (compact) 24.sp else 27.sp
                val lastNameSizeExpanded = if (compact) 25.sp else 28.sp
                val firstNameSize = if (compact) 22.sp else 25.sp
                val subtitleSize = if (compact) 12.5.sp else 13.sp
                val subtitleLineHeight = if (compact) 16.sp else 17.sp
                PhotoPullHeader(
                    state = photoPull,
                    compact = compact,
                    imageUrl = person.avatarUrl,
                    avatarSize = if (compact) 100.dp else 112.dp,
                    nameLines = buildList {
                        if (headerLastName.isNotBlank()) {
                            add(
                                PhotoHeaderNameLine(
                                    text = headerLastName,
                                    collapsedSize = lastNameSizeCollapsed,
                                    expandedSize = lastNameSizeExpanded,
                                    collapsedLineHeight = (lastNameSizeCollapsed.value * 1.08f).sp,
                                    expandedLineHeight = (lastNameSizeExpanded.value * 1.08f).sp,
                                ),
                            )
                        }
                        if (headerFirstName.isNotBlank()) {
                            add(
                                PhotoHeaderNameLine(
                                    text = headerFirstName,
                                    collapsedSize = firstNameSize,
                                    expandedSize = firstNameSize,
                                    collapsedLineHeight = (firstNameSize.value * 1.08f).sp,
                                    expandedLineHeight = (firstNameSize.value * 1.08f).sp,
                                ),
                            )
                        }
                    },
                    subtitle = PhotoHeaderSubtitle(
                        text = headerSubtitle,
                        collapsedSize = subtitleSize,
                        expandedSize = subtitleSize,
                        collapsedLineHeight = subtitleLineHeight,
                        expandedLineHeight = subtitleLineHeight,
                    ),
                    modifier = Modifier.semantics {
                        customActions = listOf(
                            CustomAccessibilityAction(
                                if (photoPull.expanded) "Свернуть фото" else "Развернуть фото",
                            ) {
                                photoPull.toggle()
                                true
                            },
                        )
                    },
                    collapsedTop = {
                        HeaderCircleButton("←", "Назад", { state.handleBack() })
                        PersonMoreMenuButton(
                            hero = false,
                            muted = muted,
                            onToggleMute = { state.toggleMutePerson(person.id) },
                            onBlock = { confirmBlock = true },
                        )
                    },
                    expandedTop = {
                        HeroCircleButton("←", "Назад", { state.handleBack() })
                        PersonMoreMenuButton(
                            hero = true,
                            muted = muted,
                            onToggleMute = { state.toggleMutePerson(person.id) },
                            onBlock = { confirmBlock = true },
                        )
                    },
                )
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
                                InfoPair("Телефон", formatPhoneDisplay(person.contactPhone))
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
                    if (person.portfolio.isEmpty()) {
                        AppCard(padding = PaddingValues(16.dp)) {
                            WireText(
                                text = "Портфолио пока не заполнено",
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Muted,
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            person.portfolio.forEach { item ->
                                AppCard(padding = PaddingValues(16.dp)) {
                                    WireText(
                                        text = item.title,
                                        size = 15.sp,
                                        lineHeight = 19.sp,
                                        weight = FontWeight.Bold,
                                        color = SiriusColors.Ink,
                                    )
                                    if (item.description.isNotBlank()) {
                                        WireText(
                                            text = item.description,
                                            size = 13.sp,
                                            lineHeight = 18.sp,
                                            color = SiriusColors.Muted,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                    if (item.url.isNotBlank()) {
                                        WireText(
                                            text = item.url,
                                            size = 12.5.sp,
                                            lineHeight = 16.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.TealDark,
                                            modifier = Modifier.padding(top = 5.dp),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (item.fileId.isNotBlank()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 8.dp)
                                                .clip(SiriusShape)
                                                .background(SiriusColors.SoftBg)
                                                .border(1.dp, SiriusColors.Line, SiriusShape)
                                                .clickable { state.openPortfolioFile(item) { fileOpener(it) } }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = WireIcons.FileText,
                                                contentDescription = null,
                                                tint = SiriusColors.TealDark,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column(Modifier.weight(1f)) {
                                                WireText(
                                                    text = item.fileName.ifBlank { "Файл" },
                                                    size = 12.5.sp,
                                                    lineHeight = 16.sp,
                                                    weight = FontWeight.SemiBold,
                                                    color = SiriusColors.Ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (item.fileSize > 0) {
                                                    WireText(
                                                        text = formatPortfolioFileSize(item.fileSize),
                                                        size = 11.sp,
                                                        lineHeight = 14.sp,
                                                        color = SiriusColors.Muted,
                                                    )
                                                }
                                            }
                                            WireText("→", size = 14.sp, lineHeight = 17.sp, color = SiriusColors.Muted)
                                        }
                                    }
                                }
                            }
                        }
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
        letterSpacing = 0.sp,
        textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
    )
    if (firstName.isNotBlank()) {
        WireText(
            text = firstName,
            size = firstSize,
            lineHeight = (firstSize.value * 1.08f).sp,
            weight = FontWeight.Bold,
            color = if (light) Color.White else SiriusColors.Ink,
            letterSpacing = 0.sp,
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
                ScaleInFromOrigin(origin = TransformOrigin(1f, 0f)) {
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
