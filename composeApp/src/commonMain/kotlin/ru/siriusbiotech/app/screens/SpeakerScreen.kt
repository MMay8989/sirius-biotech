package ru.siriusbiotech.app.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Meeting
import ru.siriusbiotech.app.data.Person
import ru.siriusbiotech.app.data.SessionItem
import ru.siriusbiotech.app.data.formatDayMonth
import ru.siriusbiotech.app.data.initialsOf
import ru.siriusbiotech.app.data.localizeTaxonomyTag
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssTabItem
import ru.siriusbiotech.app.design.MssTabRow
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.rememberRemoteBitmap
import ru.siriusbiotech.app.rememberShareAction

private sealed interface SpeakerContactSheet {
    data class Email(val address: String) : SpeakerContactSheet
    data class Phone(val number: String) : SpeakerContactSheet
}

/**
 * 100% Authentic MSS Attendee/Speaker Detail Screen:
 * - `attendee_view.xml`: Transparent toolbar with Back (`←`), collapsing toolbar title sync (`sa/c.java`),
 *   `MssScrollElevationShadow`, and `10dp`-inset `ContentCard` (`6dp` top radius).
 * - `attendee_header_view.xml`: `100dp × 100dp` rounded-square (`16dp` radius, `4dp` elevation) avatar
 *   protruding `36dp` above the white card top, overflow `moreButton` (`icon_more_options_24`),
 *   speaker microphone `16dp` + `16sp/24sp Medium` name + `8dp` `#0FC42E` online/authorized dot,
 *   and collapsing Info / Chat / Meeting tabs (`tab_item_view.xml`).
 * - `attendee_field_group_view.xml`, `attendee_field_view.xml`, `attendee_field_contact_view.xml`,
 *   `attendee_field_link_view.xml`: `24dp` round group badge + `52dp`-aligned 2-column field stack.
 * - `attendee_session_view.xml`: `#F4F5F7` `8dp` session cards with `12sp` time/room, `15sp/20sp Medium` title,
 *   and `BulletListView` (`8dp` color dot + `8dp` gap + `12sp Medium` tag).
 * - `MssZoomableImageOverlay` on avatar tap.
 */
@Composable
fun SpeakerScreen(state: AppState, name: String, personId: String? = null) {
    val ru = state.lang != "en"
    val shareAction = rememberShareAction()
    val uriHandler = LocalUriHandler.current

    val cleanName = name.trim()
    val person = remember(cleanName, personId, state.people) {
        personId?.takeIf { it.isNotBlank() }?.let { id -> state.people.firstOrNull { it.id == id } }
            ?: cleanName.takeIf { it.isNotBlank() }?.let { target ->
                state.people.firstOrNull { speakerNamesMatch(it.name, target) }
            }
    }
    val displayName = person?.name ?: cleanName.ifBlank { if (ru) "Спикер" else "Speaker" }
    val meId = state.profile?.id.orEmpty()
    val isSelf = person != null && meId.isNotBlank() && person.id == meId
    val canCommunicate = person != null && !isSelf

    val sessions = remember(cleanName, person?.name, state.sessions) {
        val keys = listOfNotNull(
            cleanName.takeIf { it.isNotBlank() },
            person?.name?.trim()?.takeIf { it.isNotBlank() },
        ).distinct()
        if (keys.isEmpty()) {
            emptyList()
        } else {
            state.sessions.filter { session ->
                session.speakers.any { speaker ->
                    keys.any { key -> speakerNamesMatch(speaker, key) }
                }
            }.sortedWith(compareBy({ it.date }, { it.startTime }, { it.title }))
        }
    }

    val speakerMeetings = remember(person?.id, meId, state.meetings) {
        if (person == null || meId.isBlank()) {
            emptyList()
        } else {
            state.meetings
                .filter {
                    (it.ownerId == meId && it.personId == person.id) ||
                        (it.ownerId == person.id && it.personId == meId)
                }
                .sortedBy { it.startsAt }
        }
    }
    val pendingMeetingsCount = remember(speakerMeetings, meId) {
        speakerMeetings.count { it.isIncoming(meId) && it.status.equals("pending", ignoreCase = true) }
    }

    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val scrolled = scrollState.value > 0
    val headerCollapseThresholdPx = with(density) { 124.dp.toPx() }
    val showSpeakerInToolbar = scrollState.value > headerCollapseThresholdPx
    val toolbarTitle = if (showSpeakerInToolbar) {
        displayName
    } else {
        if (ru) "Спикер" else "Speaker"
    }

    var selectedTab by rememberSaveable(person?.id, name) { mutableIntStateOf(0) }
    var zoomAvatarUrl by remember { mutableStateOf<String?>(null) }
    var moreSheetOpen by remember { mutableStateOf(false) }
    var contactSheet by remember { mutableStateOf<SpeakerContactSheet?>(null) }

    PlatformBackHandler(enabled = zoomAvatarUrl != null) {
        zoomAvatarUrl = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ProfileMssColors.Canvas),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Exact attendee_view.xml Toolbar: Back (←) + collapsing title + MssScrollElevationShadow
            MssTopBar(
                title = toolbarTitle,
                onBack = { state.handleBack() },
                scrolled = scrolled,
                backgroundColor = ProfileMssColors.Canvas,
                contentColor = ProfileMssColors.Ink,
                actions = {
                    MssTopBarActionButton(
                        icon = WireIcons.Share,
                        contentDescription = if (ru) "Поделиться" else "Share",
                        onClick = {
                            val summary = buildString {
                                append(displayName)
                                val sub = listOfNotNull(
                                    person?.position?.takeIf { it.isNotBlank() },
                                    person?.company?.takeIf { it.isNotBlank() },
                                ).joinToString(", ")
                                if (sub.isNotBlank()) append("\n$sub")
                                if (sessions.isNotEmpty()) {
                                    append("\n")
                                    append(sessions.first().title)
                                }
                            }
                            shareAction(displayName, summary)
                        },
                    )
                },
            )

            // Exact attendee_view.xml 10dp horizontal inset container with protruding 100dp avatar
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(
                        start = AppSpacing.contentCardMarginH,
                        end = AppSpacing.contentCardMarginH,
                        top = 1.dp,
                    ),
            ) {
                // Sliding white ContentCard background starting 40dp below avatar top (AttendeeBackgroundBehaviour)
                val initialOffsetPx = with(density) { 40.dp.toPx() }
                val cardOffsetPx = (initialOffsetPx - scrollState.value.toFloat()).coerceAtLeast(0f)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationY = cardOffsetPx }
                        .then(
                            if (!ProfileMssColors.isDark) {
                                Modifier.shadow(MssElevation.ContentCard, ProfileMssSheetShape)
                            } else {
                                Modifier
                            },
                        )
                        .clip(ProfileMssSheetShape)
                        .background(ProfileMssColors.Sheet)
                        .then(
                            if (ProfileMssColors.isDark) {
                                Modifier.border(1.dp, ProfileMssColors.Hairline, ProfileMssSheetShape)
                            } else {
                                Modifier
                            },
                        ),
                )

                // Scrollable header + tabbed body
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .navigationBarsPadding(),
                ) {
                    // Exact attendee_header_view.xml
                    SpeakerAttendeeHeader(
                        displayName = displayName,
                        avatarUrl = person?.avatarUrl.orEmpty(),
                        isAuthorized = person != null,
                        showOverflow = person != null,
                        showTabs = canCommunicate,
                        selectedTab = selectedTab,
                        pendingMeetingsCount = pendingMeetingsCount,
                        ru = ru,
                        onAvatarTap = {
                            val url = person?.avatarUrl.orEmpty()
                            if (url.isNotBlank()) {
                                zoomAvatarUrl = url
                            }
                        },
                        onOverflowTap = { moreSheetOpen = true },
                        onSelectInfoTab = { selectedTab = 0 },
                        onSelectChatTab = {
                            if (person != null) {
                                // Opens clean empty chat directly (Rule 5: zero starter templates)
                                state.startChatWithPerson(person)
                            }
                        },
                        onSelectMeetingTab = { selectedTab = 1 },
                    )

                    if (selectedTab == 1 && canCommunicate && person != null) {
                        SpeakerMeetingsTabBody(
                            meetings = speakerMeetings,
                            meId = meId,
                            ru = ru,
                            onScheduleMeeting = { state.openBooking(person.id) },
                            onOpenMeeting = { meetingId -> state.openMeeting(meetingId) },
                        )
                    } else {
                        SpeakerInfoTabBody(
                            person = person,
                            sessions = sessions,
                            ru = ru,
                            onEmailTap = { email -> contactSheet = SpeakerContactSheet.Email(email) },
                            onPhoneTap = { phone -> contactSheet = SpeakerContactSheet.Phone(phone) },
                            onOpenSession = { sessionId -> state.openSession(sessionId) },
                        )
                    }

                    Spacer(Modifier.height(24.dp))
                }
            }
        }

        // Exact MSS Overflow Actions Bottom Sheet (`moreButton`)
        MssBottomSheet(
            visible = moreSheetOpen && person != null,
            onDismiss = { moreSheetOpen = false },
            title = displayName,
            showCloseButton = true,
        ) {
            if (person != null) {
                MssBottomSheetItem(
                    text = if (ru) "Открыть профиль участника" else "Open participant profile",
                    icon = WireIcons.Profile,
                    onClick = {
                        moreSheetOpen = false
                        state.openPerson(person.id)
                    },
                )
                if (!isSelf) {
                    MssDivider(startIndent = 56.dp)
                    MssBottomSheetItem(
                        text = if (ru) "Написать сообщение" else "Send message",
                        icon = WireIcons.ChatBubbles,
                        onClick = {
                            moreSheetOpen = false
                            state.startChatWithPerson(person)
                        },
                    )
                    MssDivider(startIndent = 56.dp)
                    MssBottomSheetItem(
                        text = if (ru) "Назначить встречу" else "Schedule a meeting",
                        icon = WireIcons.Meeting,
                        onClick = {
                            moreSheetOpen = false
                            state.openBooking(person.id)
                        },
                    )
                }
            }
        }

        // Exact MSS Contact Tap Action Bottom Sheet (`attendees/ui/details/info/g.java`)
        val activeContact = contactSheet
        MssBottomSheet(
            visible = activeContact != null,
            onDismiss = { contactSheet = null },
            title = when (activeContact) {
                is SpeakerContactSheet.Email -> activeContact.address
                is SpeakerContactSheet.Phone -> activeContact.number
                null -> null
            },
            showCloseButton = true,
        ) {
            when (activeContact) {
                is SpeakerContactSheet.Email -> {
                    MssBottomSheetItem(
                        text = if (ru) "Написать письмо" else "Send email",
                        icon = WireIcons.Email,
                        onClick = {
                            contactSheet = null
                            runCatching { uriHandler.openUri("mailto:${activeContact.address}") }
                        },
                    )
                    MssDivider(startIndent = 56.dp)
                    MssBottomSheetItem(
                        text = if (ru) "Поделиться контактом" else "Share contact",
                        icon = WireIcons.Share,
                        onClick = {
                            contactSheet = null
                            shareAction(displayName, "$displayName\n${activeContact.address}")
                        },
                    )
                }
                is SpeakerContactSheet.Phone -> {
                    MssBottomSheetItem(
                        text = if (ru) "Позвонить" else "Call",
                        icon = WireIcons.Phone,
                        onClick = {
                            contactSheet = null
                            runCatching { uriHandler.openUri("tel:${activeContact.number}") }
                        },
                    )
                    MssDivider(startIndent = 56.dp)
                    MssBottomSheetItem(
                        text = if (ru) "Отправить SMS" else "Send SMS",
                        icon = WireIcons.ChatBubbles,
                        onClick = {
                            contactSheet = null
                            runCatching { uriHandler.openUri("sms:${activeContact.number}") }
                        },
                    )
                    MssDivider(startIndent = 56.dp)
                    MssBottomSheetItem(
                        text = if (ru) "Поделиться контактом" else "Share contact",
                        icon = WireIcons.Share,
                        onClick = {
                            contactSheet = null
                            shareAction(displayName, "$displayName\n${activeContact.number}")
                        },
                    )
                }
                null -> Unit
            }
        }

        // Exact MSS Fullscreen Pinch-to-Zoom Image Viewer on Avatar Tap
        MssZoomableImageOverlay(
            imageUrl = zoomAvatarUrl,
            onDismiss = { zoomAvatarUrl = null },
        )
    }
}

// ---------------------------------------------------------------------------
// Exact attendee_header_view.xml (100dp Avatar + Name + Speaker Mic + Tabs)
// ---------------------------------------------------------------------------

@Composable
private fun SpeakerAttendeeHeader(
    displayName: String,
    avatarUrl: String,
    isAuthorized: Boolean,
    showOverflow: Boolean,
    showTabs: Boolean,
    selectedTab: Int,
    pendingMeetingsCount: Int,
    ru: Boolean,
    onAvatarTap: () -> Unit,
    onOverflowTap: () -> Unit,
    onSelectInfoTab: () -> Unit,
    onSelectChatTab: () -> Unit,
    onSelectMeetingTab: () -> Unit,
) {
    val avatarShape = RoundedCornerShape(16.dp)
    val bitmap = rememberRemoteBitmap(avatarUrl)
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(MssMotion.ImageFadeMs, easing = MssMotion.Standard),
        label = "SpeakerAvatarAlpha",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        // Top avatar + overflow row (avatar protrudes 36dp above the white card top at y=40dp)
        Box(modifier = Modifier.fillMaxWidth()) {
            // 100dp × 100dp rounded-square avatar (cornerRadius=16dp, elevation=4dp, translationY=4dp, marginStart=12dp)
            Box(
                modifier = Modifier
                    .padding(start = 12.dp, top = 4.dp)
                    .size(100.dp)
                    .shadow(MssElevation.View, avatarShape)
                    .clip(avatarShape)
                    .background(ProfileMssColors.AvatarBg)
                    .then(
                        if (avatarUrl.isNotBlank()) {
                            Modifier
                                .mssMenuViewPress()
                                .clickable(onClick = onAvatarTap)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val initials = initialsOf(displayName)
                if (initials == "?" || displayName.isBlank()) {
                    Icon(
                        imageVector = WireIcons.User,
                        contentDescription = null,
                        tint = ProfileMssColors.Muted,
                        modifier = Modifier.size(48.dp),
                    )
                } else {
                    WireText(
                        text = initials,
                        size = 32.sp,
                        lineHeight = 36.sp,
                        weight = FontWeight.Medium,
                        color = ProfileMssColors.AvatarInk,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = imageAlpha },
                    )
                }
            }

            // Overflow moreButton aligned top-end at y=40dp (flush with card top), marginEnd=4dp
            if (showOverflow) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 44.dp, end = 4.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .mssMenuViewPress()
                        .clickable(onClick = onOverflowTap),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.MoreOptions,
                        contentDescription = if (ru) "Действия" else "Actions",
                        tint = ProfileMssColors.Muted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        // Name row: marginTop=22dp, marginStart=12dp, marginEnd=12dp
        // Leading 16dp speaker mic (#8F9DAD, 4dp gap) + 16sp/24sp Medium name + 8dp #0FC42E dot
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = 22.dp,
                    bottom = if (showTabs) 0.dp else 16.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = WireIcons.Mic,
                contentDescription = null,
                tint = ProfileMssColors.Muted,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            WireText(
                text = displayName,
                size = 16.sp,
                lineHeight = 24.sp,
                weight = FontWeight.Medium,
                color = ProfileMssColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isAuthorized) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(ProfileMssColors.Green),
                )
            }
        }

        // Collapsing tabs (Info | Chat | Meeting) or single-tab suppression divider
        if (showTabs) {
            Spacer(Modifier.height(16.dp))
            val tabs = remember(ru, pendingMeetingsCount) {
                listOf(
                    MssTabItem(
                        label = if (ru) "Инфо" else "Info",
                        icon = WireIcons.Profile,
                    ),
                    MssTabItem(
                        label = if (ru) "Чат" else "Chat",
                        icon = WireIcons.ChatBubbles,
                    ),
                    MssTabItem(
                        label = if (ru) "Встреча" else "Meeting",
                        icon = WireIcons.Meeting,
                        badgeCount = pendingMeetingsCount,
                    ),
                )
            }
            val uiSelectedIndex = if (selectedTab == 1) 2 else 0
            MssTabRow(
                tabs = tabs,
                selectedIndex = uiSelectedIndex,
                onSelect = { idx ->
                    when (idx) {
                        0 -> onSelectInfoTab()
                        1 -> onSelectChatTab()
                        2 -> onSelectMeetingTab()
                    }
                },
                containerColor = ProfileMssColors.Sheet,
                showDivider = true,
            )
        } else {
            MssDivider()
        }
    }
}

// ---------------------------------------------------------------------------
// Exact attendee_info_view.xml + attendee_field_*.xml + attendee_session_view.xml
// ---------------------------------------------------------------------------

@Composable
private fun SpeakerInfoTabBody(
    person: Person?,
    sessions: List<SessionItem>,
    ru: Boolean,
    onEmailTap: (String) -> Unit,
    onPhoneTap: (String) -> Unit,
    onOpenSession: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        // Group 1: Main / Work info
        val hasWorkInfo = person != null && (
            person.company.isNotBlank() ||
                person.position.isNotBlank() ||
                person.categoryLabel.isNotBlank()
            )
        if (hasWorkInfo && person != null) {
            AttendeeFieldGroupHeader(
                icon = WireIcons.Profile,
                title = if (ru) "Основная информация" else "Main information",
            )
            if (person.company.isNotBlank()) {
                AttendeePlainFieldRow(
                    label = if (ru) "Организация" else "Company",
                    value = person.company,
                )
            }
            if (person.position.isNotBlank()) {
                AttendeePlainFieldRow(
                    label = if (ru) "Должность" else "Position",
                    value = person.position,
                )
            }
            if (person.categoryLabel.isNotBlank()) {
                AttendeePlainFieldRow(
                    label = if (ru) "Категория" else "Category",
                    value = person.categoryLabel,
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Group 2: About & Interests
        val bio = person?.bio.orEmpty().trim()
        val interests = person?.localizedInterests(ru).orEmpty()
        if (bio.isNotBlank() || interests.isNotEmpty()) {
            AttendeeFieldGroupHeader(
                icon = WireIcons.Info,
                title = if (ru) "О спикере" else "About",
            )
            if (bio.isNotBlank()) {
                AttendeePlainFieldRow(
                    label = if (ru) "Биография" else "Bio",
                    value = bio,
                )
            }
            if (interests.isNotEmpty()) {
                AttendeePlainFieldRow(
                    label = if (ru) "Интересы" else "Interests",
                    value = interests.joinToString(", "),
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Group 3: Contacts (attendee_field_contact_view.xml)
        val email = person?.contactEmail.orEmpty().trim()
        val phone = person?.contactPhone.orEmpty().trim()
        if (email.isNotBlank() || phone.isNotBlank()) {
            AttendeeFieldGroupHeader(
                icon = WireIcons.Phone,
                title = if (ru) "Контакты" else "Contacts",
            )
            if (phone.isNotBlank()) {
                AttendeeContactFieldRow(
                    label = if (ru) "Телефон" else "Phone",
                    value = phone,
                    onClick = { onPhoneTap(phone) },
                )
            }
            if (email.isNotBlank()) {
                AttendeeContactFieldRow(
                    label = if (ru) "Почта" else "Email",
                    value = email,
                    onClick = { onEmailTap(email) },
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Group 4: Speaker Sessions (attendee_session_view.xml)
        AttendeeFieldGroupHeader(
            icon = WireIcons.Calendar,
            title = if (ru) "Выступления" else "Sessions",
        )
        if (sessions.isEmpty()) {
            // Single crisp MSS sentence (Rule 7 + attendee_info_view.xml emptyView)
            WireText(
                text = if (ru) "Нет запланированных выступлений" else "No scheduled sessions",
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = ProfileMssColors.Muted,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            )
        } else {
            Spacer(Modifier.height(4.dp))
            sessions.forEach { session ->
                AttendeeSessionCard(
                    session = session,
                    ru = ru,
                    onClick = { onOpenSession(session.id) },
                )
            }
        }
    }
}

/**
 * Exact `res/layout/attendee_field_group_view.xml`:
 * - Total height `44dp`.
 * - `24dp × 24dp` round accent badge (`marginStart = 16dp`, `marginVertical = 10dp`) with `16dp` white icon.
 * - `16sp / 24sp Medium` title tinted `eventColor` (`#356AFF`), `marginStart = 12dp`, `marginEnd = 16dp`.
 */
@Composable
internal fun AttendeeFieldGroupHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(ProfileMssColors.Blue)
                .padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        WireText(
            text = title,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Medium,
            color = ProfileMssColors.Blue,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Exact `res/layout/attendee_field_view.xml`:
 * - `52dp` start inset (`16dp + 24dp + 12dp`), `16dp` end inset.
 * - Label: `14sp / 16sp Medium`, `#8F9DAD`, `marginTop = 10dp`.
 * - Value: `16sp / 24sp Regular`, `#2A333D`, `marginTop = 2dp`, `marginBottom = 10dp`.
 */
@Composable
internal fun AttendeePlainFieldRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 52.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        WireText(
            text = label,
            size = 14.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = ProfileMssColors.Muted,
            letterSpacing = 0.sp,
        )
        Spacer(Modifier.height(2.dp))
        WireText(
            text = value,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Normal,
            color = ProfileMssColors.Ink,
            letterSpacing = 0.sp,
        )
    }
}

/**
 * Exact `res/layout/attendee_field_contact_view.xml`:
 * - Clickable row, `52dp` start / `16dp` end alignment.
 * - Label: `14sp / 16sp Medium`, `#8F9DAD`.
 * - Value: `16sp / 24sp Regular`, `#356AFF` (`colorPrimary`), single line ellipsized.
 */
@Composable
internal fun AttendeeContactFieldRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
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
            color = ProfileMssColors.Muted,
            letterSpacing = 0.sp,
        )
        Spacer(Modifier.height(2.dp))
        WireText(
            text = value,
            size = 16.sp,
            lineHeight = 24.sp,
            weight = FontWeight.Normal,
            color = ProfileMssColors.Blue,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact `res/layout/attendee_session_view.xml` + `BulletListView.java`:
 * - Card background: `?attr/colorSurfaceContainerHigh` (`#F4F5F7`), `cornerRadius = 8dp`,
 *   `marginHorizontal = 16dp`, `marginVertical = 4dp`.
 * - Time / Location (`text2`): `12sp / 16sp Medium`, `#8F9DAD`, `marginTop = 12dp`, `marginHorizontal = 12dp`.
 * - Title (`text1`): `15sp / 20sp Medium`, `#2A333D`, `maxLines = 5`, `marginTop = 8dp`, `marginHorizontal = 12dp`,
 *   `goneMarginBottom = 16dp`.
 * - Tags (`BulletListView`): `8dp` colored dot (`4dp` radius) + `8dp` gap + `12sp / 16sp Medium` `#8F9DAD`.
 */
@Composable
internal fun AttendeeSessionCard(
    session: SessionItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ru: Boolean = true,
) {
    val cardShape = RoundedCornerShape(8.dp)
    val metaLine = remember(session.date, session.startTime, session.endTime, session.room) {
        listOfNotNull(
            formatDayMonth(session.date).takeIf { it.isNotBlank() },
            session.timeRange.ifBlank { session.startTime }.takeIf { it.isNotBlank() },
            session.room.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    }
    val tags = remember(session.tags, session.category, ru) {
        val rawTags = session.tags.ifEmpty { listOfNotNull(session.category.takeIf { it.isNotBlank() }) }
        rawTags
            .map { localizeTaxonomyTag(it, ru) }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase().replace('ё', 'е') }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(cardShape)
            .background(ProfileMssColors.SurfaceContainerHigh)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
    ) {
        if (metaLine.isNotBlank()) {
            WireText(
                text = metaLine,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = ProfileMssColors.Muted,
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
            color = ProfileMssColors.Ink,
            letterSpacing = 0.sp,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
        )
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tags.forEach { tag ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(mssTagDotColor(tag)),
                        )
                        Spacer(Modifier.width(8.dp))
                        WireText(
                            text = tag,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = ProfileMssColors.Muted,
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

// ---------------------------------------------------------------------------
// Exact attendee_meeting_*.xml Cards for the Speaker "Meeting" Tab
// ---------------------------------------------------------------------------

@Composable
private fun SpeakerMeetingsTabBody(
    meetings: List<Meeting>,
    meId: String,
    ru: Boolean,
    onScheduleMeeting: () -> Unit,
    onOpenMeeting: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (meetings.isEmpty()) {
            // Exact attendee_meeting_item_empty.xml
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(16.dp))
                WireText(
                    text = if (ru) {
                        "Вы можете пригласить спикера на встречу"
                    } else {
                        "Invite this speaker to a meeting"
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = ProfileMssColors.Ink,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                ProfileMssPrimaryButton(
                    text = if (ru) "Назначить встречу" else "Schedule a meeting",
                    onClick = onScheduleMeeting,
                    height = 52.dp,
                )
            }
        } else {
            meetings.forEach { meeting ->
                AttendeeMeetingStatusCard(
                    meeting = meeting,
                    isIncomingPending = meeting.isIncoming(meId) && meeting.status.equals("pending", ignoreCase = true),
                    ru = ru,
                    onClick = { onOpenMeeting(meeting.id) },
                )
            }
            ProfileMssPrimaryButton(
                text = if (ru) "Назначить встречу" else "Schedule a meeting",
                onClick = onScheduleMeeting,
                height = 52.dp,
            )
        }
    }
}

@Composable
private fun AttendeeMeetingStatusCard(
    meeting: Meeting,
    isIncomingPending: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
) {
    val cardShape = RoundedCornerShape(8.dp)
    if (isIncomingPending) {
        // Exact attendee_meeting_item_need_confirmation.xml (#356AFF full card)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(ProfileMssColors.Blue)
                .mssMenuViewPress()
                .clickable(onClick = onClick),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                WireText(
                    text = if (ru) "Подтвердите встречу" else "Confirm the meeting",
                    size = 16.sp,
                    lineHeight = 22.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(6.dp))
                WireText(
                    text = listOf(meeting.title, meeting.whenLabel)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    size = 13.sp,
                    lineHeight = 18.sp,
                    color = Color.White.copy(alpha = 0.8f),
                    letterSpacing = 0.sp,
                )
            }
            MssDivider(color = Color.White.copy(alpha = 0.16f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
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
        return
    }

    val normalizedStatus = meeting.status.trim().lowercase()
    val isAccepted = normalizedStatus == "accepted" || normalizedStatus == "confirmed"
    val isPending = normalizedStatus == "pending"
    val bannerBg = when {
        isAccepted -> ProfileMssColors.Green
        isPending -> ProfileMssColors.Muted
        else -> ProfileMssColors.SurfaceDim
    }
    val bannerInk = if (isAccepted || isPending) Color.White else ProfileMssColors.Ink
    val bannerIcon = when {
        isAccepted -> WireIcons.CheckOutlined
        isPending -> WireIcons.Hourglass
        else -> WireIcons.DeleteCircle
    }
    val statusText = when (normalizedStatus) {
        "accepted", "confirmed" -> if (ru) "Встреча согласована" else "Meeting scheduled"
        "pending" -> if (ru) "Встреча рассматривается" else "Awaiting confirmation"
        "declined" -> if (ru) "Встреча отклонена" else "Meeting declined"
        "cancelled", "canceled" -> if (ru) "Встреча отменена" else "Meeting cancelled"
        else -> meeting.statusLabel(ru)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(ProfileMssColors.SurfaceDim)
            .mssMenuViewPress()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(bannerBg)
                .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = bannerIcon,
                contentDescription = null,
                tint = if (isAccepted || isPending) Color.White else ProfileMssColors.Muted,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            WireText(
                text = statusText,
                size = 16.sp,
                lineHeight = 22.sp,
                weight = FontWeight.Medium,
                color = bannerInk,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
            if (isAccepted || isPending) {
                Icon(
                    imageVector = WireIcons.ChevronRightSmall,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (!isAccepted && !isPending) {
            MssDivider()
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (meeting.title.isNotBlank()) {
                MeetingDetailRow(icon = WireIcons.Info, text = meeting.title)
            }
            if (meeting.whenLabel.isNotBlank()) {
                MeetingDetailRow(icon = WireIcons.ClockAlarm, text = meeting.whenLabel)
            }
            if (meeting.location.isNotBlank()) {
                MeetingDetailRow(icon = WireIcons.PinSmall, text = meeting.location)
            }
        }
    }
}

@Composable
private fun MeetingDetailRow(
    icon: ImageVector,
    text: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(ProfileMssColors.Muted.copy(alpha = 0.30f))
                .padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ProfileMssColors.Muted,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            color = ProfileMssColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun normalizeSpeakerName(raw: String): String =
    raw.trim().lowercase().replace('ё', 'е')

private fun tokenizeSpeakerName(raw: String): List<String> {
    val norm = normalizeSpeakerName(raw)
    if (norm.isEmpty()) return emptyList()
    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    for (ch in norm) {
        if (ch.isLetterOrDigit()) {
            current.append(ch)
        } else if (current.isNotEmpty()) {
            tokens.add(current.toString())
            current.clear()
        }
    }
    if (current.isNotEmpty()) {
        tokens.add(current.toString())
    }
    return tokens
}

/**
 * Matches speaker names across ФИО / ИОФ / ФИ / ИФ orderings, `ё`/`е` variants, and initials
 * (e.g. "Иванов Пётр Сергеевич" vs "Петр Иванов" vs "Иванов П. С."), while rejecting blank inputs.
 */
private fun speakerNamesMatch(a: String, b: String): Boolean {
    val normA = normalizeSpeakerName(a)
    val normB = normalizeSpeakerName(b)
    if (normA.isEmpty() || normB.isEmpty()) return false
    if (normA == normB) return true

    val tokensA = tokenizeSpeakerName(normA)
    val tokensB = tokenizeSpeakerName(normB)
    if (tokensA.isEmpty() || tokensB.isEmpty()) return false

    val (shorter, longer) = if (tokensA.size <= tokensB.size) tokensA to tokensB else tokensB to tokensA
    if (shorter.size < 2) {
        return longer.size == 1 && shorter.first() == longer.first()
    }

    val usedLonger = BooleanArray(longer.size)
    var fullWordMatches = 0

    // First pass: exact full-token matches (length >= 2)
    val unmatchedShorter = mutableListOf<String>()
    for (tok in shorter) {
        if (tok.length >= 2) {
            val matchIdx = longer.indices.firstOrNull { !usedLonger[it] && longer[it] == tok }
            if (matchIdx != null) {
                usedLonger[matchIdx] = true
                fullWordMatches++
            } else {
                unmatchedShorter.add(tok)
            }
        } else {
            unmatchedShorter.add(tok)
        }
    }
    if (fullWordMatches == 0) return false

    // Second pass: match single-character initials against unused longer tokens (or vice versa)
    for (tok in unmatchedShorter) {
        val matchIdx = if (tok.length == 1) {
            longer.indices.firstOrNull { !usedLonger[it] && longer[it].startsWith(tok) }
        } else {
            longer.indices.firstOrNull { !usedLonger[it] && longer[it].length == 1 && tok.startsWith(longer[it]) }
        }
        if (matchIdx == null) return false
        usedLonger[matchIdx] = true
    }
    return true
}
