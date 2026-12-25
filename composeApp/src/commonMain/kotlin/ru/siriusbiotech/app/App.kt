package ru.siriusbiotech.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.data.AppRepository
import ru.siriusbiotech.app.data.AppStage
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.AuthScreen
import ru.siriusbiotech.app.data.AvailabilitySlot
import ru.siriusbiotech.app.data.MainTab
import ru.siriusbiotech.app.data.PartnerBoothItem
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.design.ArchiveBanner
import ru.siriusbiotech.app.design.BottomTabBar
import ru.siriusbiotech.app.design.InAppNotificationBanner
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTheme
import ru.siriusbiotech.app.design.Toast
import ru.siriusbiotech.app.design.UI_SCALE_BASE
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.screens.AVAILABILITY_30_MIN_SLOTS
import ru.siriusbiotech.app.screens.AboutAppScreen
import ru.siriusbiotech.app.screens.ActiveTableCheckInUi
import ru.siriusbiotech.app.screens.BlockedUsersScreen
import ru.siriusbiotech.app.screens.BookingScreen
import ru.siriusbiotech.app.screens.BookingSuccessScreen
import ru.siriusbiotech.app.screens.ChatDetailScreen
import ru.siriusbiotech.app.screens.ChatsScreen
import ru.siriusbiotech.app.screens.ContactVisibilityScreen
import ru.siriusbiotech.app.screens.CounterOfferScreen
import ru.siriusbiotech.app.screens.DeleteAccountScreen
import ru.siriusbiotech.app.screens.EditProfileScreen
import ru.siriusbiotech.app.screens.ExchangedContactUi
import ru.siriusbiotech.app.screens.GroupAddMembersScreen
import ru.siriusbiotech.app.screens.GroupChatScreen
import ru.siriusbiotech.app.screens.GroupEditorScreen
import ru.siriusbiotech.app.screens.GroupInfoScreen
import ru.siriusbiotech.app.screens.GroupSettingsScreen
import ru.siriusbiotech.app.screens.HiddenRecommendationsScreen
import ru.siriusbiotech.app.screens.HomeScreen
import ru.siriusbiotech.app.screens.LoginScreen
import ru.siriusbiotech.app.screens.MaintenanceScreen
import ru.siriusbiotech.app.screens.MapScreen
import ru.siriusbiotech.app.screens.MeetingAvailabilityScreen
import ru.siriusbiotech.app.screens.MeetingDetailScreen
import ru.siriusbiotech.app.screens.MicroOnboardingLanguage
import ru.siriusbiotech.app.screens.MicroOnboardingScreen
import ru.siriusbiotech.app.screens.NoAccessScreen
import ru.siriusbiotech.app.screens.NotificationSettingsScreen
import ru.siriusbiotech.app.screens.NotificationsScreen
import ru.siriusbiotech.app.screens.OnboardingPersonaOption
import ru.siriusbiotech.app.screens.OnboardingScreen
import ru.siriusbiotech.app.screens.OtpScreen
import ru.siriusbiotech.app.screens.PartnerBoothUi
import ru.siriusbiotech.app.screens.PartnersCatalogScreen
import ru.siriusbiotech.app.screens.PasswordSetupScreen
import ru.siriusbiotech.app.screens.PeopleScreen
import ru.siriusbiotech.app.screens.PersonDetailScreen
import ru.siriusbiotech.app.screens.PollItemUi
import ru.siriusbiotech.app.screens.PollOptionUi
import ru.siriusbiotech.app.screens.PollsScreen
import ru.siriusbiotech.app.screens.PostDetailScreen
import ru.siriusbiotech.app.screens.PrivacyPolicyScreen
import ru.siriusbiotech.app.screens.ProfileScreen
import ru.siriusbiotech.app.screens.QrBadgeProfileUi
import ru.siriusbiotech.app.screens.QrBadgeScreen
import ru.siriusbiotech.app.screens.RecoveryScreen
import ru.siriusbiotech.app.screens.SIRIUS_BIOTECH_2027_EXHIBITORS
import ru.siriusbiotech.app.screens.SUMMIT_AVAILABILITY_DAYS
import ru.siriusbiotech.app.screens.ScheduleScreen
import ru.siriusbiotech.app.screens.SessionDetailScreen
import ru.siriusbiotech.app.screens.SessionsScreen
import ru.siriusbiotech.app.screens.SettingsScreen
import ru.siriusbiotech.app.screens.SpeakerScreen
import ru.siriusbiotech.app.screens.SplashScreen
import ru.siriusbiotech.app.screens.UiScaleScreen
import ru.siriusbiotech.app.screens.SupportScreen
import ru.siriusbiotech.app.screens.WelcomeScreen
import ru.siriusbiotech.app.screens.defaultSummitPolls

@Composable
fun App(repository: AppRepository) {
    val state = remember { AppState(repository) }
    DisposableEffect(Unit) {
        onDispose { state.dispose() }
    }

    val gradientAuth = state.stage == AppStage.Login && state.authScreen == AuthScreen.Login
    val onboardingAuth = state.authScreen == AuthScreen.Onboarding
    val onboardingRoute = state.currentRoute == Route.PasswordSetup
    val lightStatusBars = when (state.stage) {
        AppStage.Loading, AppStage.Welcome, AppStage.Splash -> true
        AppStage.Login -> gradientAuth || onboardingAuth || state.darkTheme
        AppStage.Main -> state.currentRoute == null || onboardingRoute || state.darkTheme
    }
    val lightNavigationBars = when (state.stage) {
        AppStage.Loading, AppStage.Welcome, AppStage.Splash -> true
        AppStage.Login -> gradientAuth || onboardingAuth || state.darkTheme
        AppStage.Main -> onboardingRoute || state.darkTheme
    }
    PlatformSystemBars(lightStatusBars, lightNavigationBars)
    PlatformBackHandler(enabled = state.canHandleBack()) {
        state.handleBack()
    }

    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density * UI_SCALE_BASE * state.uiScale,
        fontScale = baseDensity.fontScale,
    )
    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        SiriusTheme(darkTheme = state.darkTheme) {
        if (state.maintenance) {
            MaintenanceScreen(onRetry = { state.retrySystemConfig() })
            return@SiriusTheme
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(if (state.forumClosed) SiriusColors.Warn else SiriusColors.Background),
        ) {
            if (state.forumClosed) ArchiveBanner()
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (state.stage) {
                    AppStage.Loading -> SplashScreen(state.splashProgress)
                    AppStage.Welcome -> WelcomeScreen(state)
                    AppStage.Login -> when (state.authScreen) {
                        AuthScreen.Login -> LoginScreen(state)
                        AuthScreen.Otp -> OtpScreen(state)
                        AuthScreen.NoAccess -> NoAccessScreen(state)
                        AuthScreen.Onboarding -> OnboardingScreen(state)
                        AuthScreen.Recovery -> RecoveryScreen(state)
                    }
                    AppStage.Splash -> SplashScreen(state.splashProgress)
                    AppStage.Main -> MainShell(state)
                }
            }
        }
        state.guestPrompt?.let { message ->
            WireBottomSheet(onDismiss = { state.dismissGuestPrompt() }) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    WireText(":(", size = 40.sp, lineHeight = 42.sp, weight = FontWeight.ExtraBold, color = SiriusColors.TealDark)
                    Spacer(Modifier.height(12.dp))
                    WireText(
                        text = message,
                        size = 15.sp,
                        lineHeight = 21.sp,
                        color = SiriusColors.Ink,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    SiriusButton(
                        text = if (state.lang == "en") "Sign in" else "Войти в аккаунт",
                        onClick = { state.openGuestLogin() },
                    )
                    Spacer(Modifier.height(8.dp))
                    SiriusButton(
                        text = if (state.lang == "en") "Cancel" else "Отмена",
                        onClick = { state.dismissGuestPrompt() },
                        kind = SiriusButtonKind.Secondary,
                    )
                }
            }
        }
        LaunchedEffect(state.stage, state.isGuest) {
            if (state.stage == AppStage.Main && !state.isGuest) {
                state.runRealtimeForeground()
            }
        }
    }
    }
}

@Composable
private fun MainShell(state: AppState) {
    val route = state.currentRoute
    Box(modifier = Modifier.fillMaxSize().siriusBackground()) {
        if (route == null) {
            MainTabs(state)
            BottomTabBar(
                selected = state.tab,
                onSelect = { state.selectTab(it) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        } else {
            RouteContent(state, route)
        }
        state.inAppBanner?.let { banner ->
            LaunchedEffect(banner.id) {
                delay(4500)
                if (state.inAppBanner?.id == banner.id) state.dismissInAppBanner()
            }
            InAppNotificationBanner(
                item = banner,
                onClick = {
                    state.dismissInAppBanner()
                    state.openNotification(banner)
                },
                onDismiss = { state.dismissInAppBanner() },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        LaunchedEffect(route) {
            if (state.inAppBanner != null) state.dismissInAppBanner()
        }
        state.toastMessage?.let { message ->
            LaunchedEffect(state.toastId) {
                delay(2600)
                state.consumeToast()
            }
            Toast(
                message = message,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (route == null) 104.dp else 18.dp),
            )
        }
    }
}

@Composable
private fun MainTabs(state: AppState) {
    when (state.tab) {
        MainTab.Home -> HomeScreen(state)
        MainTab.Schedule -> ScheduleScreen(state)
        MainTab.People -> PeopleScreen(state)
        MainTab.Chats -> ChatsScreen(state)
        MainTab.Map -> {
            val mapSuggestions = remember(
                state.sessions,
                state.favorites,
                state.meetings,
                state.bookedPartnerSlots,
                state.people,
                state.partners,
                state.profile,
            ) { state.upcomingRouteSuggestions() }
            MapScreen(
                state = state,
                initialPoiId = state.selectedMapPoiId,
                suggestions = mapSuggestions,
                autoRoutePoiId = state.pendingAutoRoutePoiId,
                onAutoRouteConsumed = { state.consumePendingAutoRoute() },
            )
        }
    }
}

@Composable
private fun RouteContent(state: AppState, route: Route) {
    when (route) {
        is Route.PostDetail -> PostDetailScreen(state, route.postId)
        is Route.SessionDetail -> SessionDetailScreen(state, route.sessionId)
        is Route.Speaker -> SpeakerScreen(state, route.name, route.personId)
        is Route.PersonDetail -> PersonDetailScreen(state, route.personId)
        is Route.ChatDetail -> ChatDetailScreen(state, route.chatId)
        is Route.GroupChat -> GroupChatScreen(state, route.groupId)
        is Route.GroupInfo -> GroupInfoScreen(state, route.groupId)
        is Route.GroupEditor -> GroupEditorScreen(state, route.groupId)
        is Route.GroupSettings -> GroupSettingsScreen(state, route.groupId)
        is Route.GroupAddMembers -> GroupAddMembersScreen(state, route.groupId)
        is Route.Booking -> BookingScreen(state, route.personId)
        is Route.BookingSuccess -> BookingSuccessScreen(state, route.meetingId, route.isCounter)
        is Route.MeetingDetail -> MeetingDetailScreen(state, route.meetingId, route.fromSuccess)
        is Route.CounterOffer -> CounterOfferScreen(state, route.meetingId)
        Route.Profile -> ProfileScreen(state)
        Route.EditProfile -> EditProfileScreen(state)
        Route.ContactVisibility -> ContactVisibilityScreen(state)
        Route.Settings -> SettingsScreen(state)
        Route.BlockedUsers -> BlockedUsersScreen(state)
        Route.HiddenRecommendations -> HiddenRecommendationsScreen(state)
        Route.PrivacyPolicy -> PrivacyPolicyScreen(state)
        Route.Support -> SupportScreen(state)
        Route.NotificationSettings -> NotificationSettingsScreen(state)
        Route.AboutApp -> AboutAppScreen(state)
        Route.Sessions -> SessionsScreen(state)
        Route.DeleteAccount -> DeleteAccountScreen(state)
        Route.PasswordSetup -> PasswordSetupScreen(state)
        Route.UiScale -> UiScaleScreen(state)
        Route.Notifications -> NotificationsScreen(state)
        Route.MicroOnboarding -> MicroOnboardingRoute(state)
        Route.Polls -> PollsRoute(state)
        Route.Partners -> PartnersRoute(state)
        Route.QrBadge -> QrBadgeRoute(state)
        Route.MeetingAvailability -> MeetingAvailabilityRoute(state)
    }
}

@Composable
private fun MicroOnboardingRoute(state: AppState) {
    val initialLang = if (state.lang == "en") MicroOnboardingLanguage.EN else MicroOnboardingLanguage.RU
    val preselected = remember(state.interestProfile.personaRole) {
        OnboardingPersonaOption.entries.firstOrNull {
            it.id.equals(state.interestProfile.personaRole, ignoreCase = true)
        }
    }
    MicroOnboardingScreen(
        initialLanguage = initialLang,
        preselectedPersona = preselected,
        userDisplayName = state.firstName(),
        onComplete = { result ->
            state.completeMicroOnboarding(
                personaId = result.personaId,
                intentIds = result.intentIds,
                stageId = result.stageId,
                topicIds = result.topicIds,
                languageCode = if (result.language == MicroOnboardingLanguage.EN) "en" else "ru",
            )
        },
        onSkip = { state.skipMicroOnboarding() },
        onBack = { state.dismissMicroOnboarding() },
    )
}

@Composable
private fun PollsRoute(state: AppState) {
    val uiPolls = remember(state.polls, state.sessions) {
        if (state.polls.isEmpty()) {
            defaultSummitPolls()
        } else {
            state.polls.map { poll ->
                val sessionTitle = poll.sessionId.takeIf { it.isNotBlank() }?.let { sid ->
                    state.sessions.firstOrNull { it.id == sid }?.let { s ->
                        listOf(s.title, s.room).filter { it.isNotBlank() }.joinToString(" · ")
                    }
                }
                PollItemUi(
                    id = poll.id,
                    title = poll.title,
                    subtitle = poll.description,
                    sessionTitle = sessionTitle,
                    isLive = poll.status in setOf("available", "active", "live"),
                    isClosed = poll.status == "closed",
                    options = poll.options.map { opt ->
                        PollOptionUi(id = opt.id, label = opt.text, votes = opt.votes)
                    },
                    selectedOptionId = poll.myOptionId ?: poll.myOptionIds.firstOrNull(),
                )
            }
        }
    }
    PollsScreen(
        polls = uiPolls,
        onVote = { pollId, optionId -> state.votePoll(pollId, optionId) },
        onBack = { state.handleBack() },
    )
}

@Composable
private fun PartnersRoute(state: AppState) {
    val uiPartners = remember(state.partners) { mapPartnersToUi(state.partners) }
    PartnersCatalogScreen(
        exhibitors = uiPartners,
        initialBookmarkedIds = state.bookmarkedPartnerIds,
        onToggleBookmark = { partnerId, _ -> state.togglePartnerBookmark(partnerId) },
        onOpenOnFloor2Map = { zoneId, boothNumber ->
            val targetPoi = zoneId.ifBlank { "stand-$boothNumber" }
            val partnerName = uiPartners.firstOrNull { it.zoneId == targetPoi || it.boothNumber == boothNumber }?.name.orEmpty()
            state.openMapToPoi(
                poiId = targetPoi,
                title = if (partnerName.isNotBlank()) "Стенд №$boothNumber · $partnerName" else "Стенд №$boothNumber",
                subtitle = "2-й этаж · Выставочная зона стендов 9–31",
            )
        },
        onBookBoothMeeting = { request ->
            val topic = buildString {
                append(request.specialty.title)
                if (request.note.isNotBlank()) {
                    append(": ")
                    append(request.note)
                }
            }
            state.bookPartnerSlot(
                partnerId = request.partnerId,
                date = request.dateIso,
                time = request.slotLabel.substringBefore('–'),
                topic = topic,
                partnerName = request.partnerName,
                boothNumber = request.boothNumber,
                zoneId = request.zoneId,
            )
        },
        onBack = { state.handleBack() },
    )
}

@Composable
private fun QrBadgeRoute(state: AppState) {
    val profile = state.profile
    val badge = state.qrBadge
    val badgeUi = remember(profile, badge) {
        QrBadgeProfileUi(
            userId = badge?.personId?.ifBlank { profile?.id.orEmpty() } ?: profile?.id.orEmpty().ifBlank { "participant" },
            fullName = badge?.fullName?.ifBlank { profile?.name.orEmpty() } ?: profile?.name.orEmpty().ifBlank { "Участник Саммита" },
            company = badge?.company?.ifBlank { profile?.company.orEmpty() } ?: profile?.company.orEmpty(),
            position = badge?.position?.ifBlank { profile?.position.orEmpty() } ?: profile?.position.orEmpty(),
            roleBadge = badge?.category?.ifBlank { profile?.category.orEmpty() }?.ifBlank { "Участник" } ?: "Участник",
        )
    }
    val contactsUi = remember(state.qrContacts) {
        state.qrContacts.map { c ->
            ExchangedContactUi(
                id = c.personId.ifBlank { c.id },
                name = c.name,
                company = c.company,
                position = c.position,
                exchangedAtLabel = c.scannedAt.substringAfter('T', "").take(5).ifBlank { "Сегодня" },
                sourceLabel = if (c.context == "booth") "Стенд" else "QR-бейдж",
            )
        }
    }
    val activeCheckIn = remember(state.meetings, state.people, profile?.id) {
        findActiveTableCheckIn(state)
    }
    QrBadgeScreen(
        profile = badgeUi,
        initialContacts = contactsUi,
        activeTableCheckIn = activeCheckIn,
        onRotateToken = { _, _ -> state.loadQrBadge() },
        onExchangeContactByToken = { token ->
            state.scanQr(token = token, context = "contact")
            val matched = state.people.firstOrNull { person ->
                token.contains(person.id, ignoreCase = true)
            }
            matched?.let { p ->
                ExchangedContactUi(
                    id = p.id,
                    name = p.name,
                    company = p.company,
                    position = p.position,
                    exchangedAtLabel = "Только что",
                    sourceLabel = "QR-бейдж",
                )
            }
        },
        onTableQrCheckIn = { tableCode ->
            state.scanQr(
                token = tableCode,
                context = "meeting_checkin",
                meetingId = activeCheckIn?.meetingId,
            )
            true
        },
        onOpenContactChat = { contactId ->
            val person = state.people.firstOrNull { it.id == contactId }
            if (person != null) state.startChatWithPerson(person) else state.openPerson(contactId)
        },
        onOpenContactProfile = { contactId -> state.openPerson(contactId) },
        onBack = { state.handleBack() },
    )
}

@Composable
private fun MeetingAvailabilityRoute(state: AppState) {
    val initialSlotsByDate = remember(state.availabilitySlots) {
        buildAvailabilitySlotsMap(state.availabilitySlots)
    }
    val busySlotsByDate = remember(state.meetings, state.profile?.id) {
        buildBusySlotsMap(state)
    }
    MeetingAvailabilityScreen(
        initialSlotsByDate = initialSlotsByDate,
        busySlotsByDate = busySlotsByDate,
        initialDailyCap = state.availabilityDailyCap,
        saving = state.availabilitySaving,
        onSave = { result ->
            val payload = result.mergedIntervals.map { interval ->
                AvailabilitySlot(
                    start = "${interval.dateIso}T${interval.startClock}:00+03:00",
                    end = "${interval.dateIso}T${interval.endClock}:00+03:00",
                    date = interval.dateIso,
                    available = true,
                )
            }
            state.saveAvailability(payload, result.dailyMeetingCap)
        },
        onBack = { state.handleBack() },
    )
}

private fun mapPartnersToUi(items: List<PartnerBoothItem>): List<PartnerBoothUi> {
    if (items.isEmpty()) return SIRIUS_BIOTECH_2027_EXHIBITORS
    return items.mapIndexed { index, item ->
        val parsedBooth = item.boothNumber.filter { it.isDigit() }.toIntOrNull()
            ?: item.mapZoneId.removePrefix("stand-").toIntOrNull()
            ?: (9 + index)
        val canonical = SIRIUS_BIOTECH_2027_EXHIBITORS.firstOrNull { it.boothNumber == parsedBooth }
        PartnerBoothUi(
            id = item.id.ifBlank { canonical?.id ?: "stand-$parsedBooth" },
            boothNumber = parsedBooth,
            zoneId = item.mapZoneId.ifBlank { canonical?.zoneId ?: "stand-$parsedBooth" },
            floor = 2,
            name = item.name.ifBlank { canonical?.name ?: "Партнёр №$parsedBooth" },
            category = item.category.ifBlank { canonical?.category ?: "Биотех и R&D" },
            description = item.description.ifBlank { canonical?.description.orEmpty() },
            tags = item.tags.ifEmpty { canonical?.tags.orEmpty() },
        )
    }
}

private fun findActiveTableCheckIn(state: AppState): ActiveTableCheckInUi? {
    val me = state.profile?.id.orEmpty()
    if (me.isBlank()) return null
    val accepted = state.meetings
        .filter { it.status == "accepted" && (it.ownerId == me || it.personId == me) }
        .sortedBy { it.startsAt }
        .firstOrNull() ?: return null
    val tableNum = Regex("""стол\s*(\d+)""", RegexOption.IGNORE_CASE)
        .find(accepted.location)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull() ?: 5
    val otherId = if (accepted.ownerId == me) accepted.personId else accepted.ownerId
    val otherName = state.people.firstOrNull { it.id == otherId }?.name ?: accepted.title
    return ActiveTableCheckInUi(
        meetingId = accepted.id,
        tableNumber = tableNum,
        partnerName = otherName,
        slotLabel = "${accepted.dayLabel}, ${accepted.startClock}–${accepted.endClock}",
    )
}

private fun buildAvailabilitySlotsMap(slots: List<AvailabilitySlot>): Map<String, Set<String>> {
    if (slots.isEmpty()) {
        val morning = AVAILABILITY_30_MIN_SLOTS.filter { it < "13:00" }.toSet()
        val allDay = AVAILABILITY_30_MIN_SLOTS.toSet()
        return mapOf(
            "2027-05-17" to morning,
            "2027-05-18" to allDay,
            "2027-05-19" to morning,
        )
    }
    val map = SUMMIT_AVAILABILITY_DAYS.associate { it.dateIso to mutableSetOf<String>() }
    for (slot in slots) {
        if (!slot.available) continue
        val dayKey = slot.date.take(10)
        val bucket = map[dayKey] ?: continue
        val startClock = slot.startClock
        val endClock = slot.endClock
        if (startClock.length == 5 && endClock.length == 5) {
            for (candidate in AVAILABILITY_30_MIN_SLOTS) {
                if (candidate >= startClock && candidate < endClock) {
                    bucket.add(candidate)
                }
            }
        }
    }
    return map.mapValues { it.value.toSet() }
}

private fun buildBusySlotsMap(state: AppState): Map<String, Set<String>> {
    val me = state.profile?.id.orEmpty()
    if (me.isBlank()) return emptyMap()
    val result = HashMap<String, MutableSet<String>>()
    for (meeting in state.meetings) {
        if (meeting.status != "accepted") continue
        if (meeting.ownerId != me && meeting.personId != me) continue
        val day = meeting.startsAt.take(10)
        val clock = meeting.startClock
        if (day.length == 10 && clock.length == 5) {
            result.getOrPut(day) { mutableSetOf() }.add(clock)
        }
    }
    return result.mapValues { it.value.toSet() }
}
