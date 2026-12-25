package ru.siriusbiotech.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.data.AppRepository
import ru.siriusbiotech.app.data.AppStage
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.MainTab
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.design.ArchiveBanner
import ru.siriusbiotech.app.design.BottomTabBar
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.ImeMirrorOverlay
import ru.siriusbiotech.app.design.ImeMirrorState
import ru.siriusbiotech.app.design.LocalImeMirror
import ru.siriusbiotech.app.design.SiriusTheme
import ru.siriusbiotech.app.design.InAppNotificationBanner
import ru.siriusbiotech.app.design.Toast
import ru.siriusbiotech.app.design.ThemedPillNotice
import ru.siriusbiotech.app.design.UI_SCALE_BASE
import ru.siriusbiotech.app.screens.BookingScreen
import ru.siriusbiotech.app.screens.BookingSuccessScreen
import ru.siriusbiotech.app.data.AuthScreen
import ru.siriusbiotech.app.screens.ChatDetailScreen
import ru.siriusbiotech.app.screens.ChatsScreen
import ru.siriusbiotech.app.screens.AboutAppScreen
import ru.siriusbiotech.app.screens.BlockedUsersScreen
import ru.siriusbiotech.app.screens.ContactVisibilityScreen
import ru.siriusbiotech.app.screens.CounterOfferScreen
import ru.siriusbiotech.app.screens.DeleteAccountScreen
import ru.siriusbiotech.app.screens.EditProfileScreen
import ru.siriusbiotech.app.screens.HiddenRecommendationsScreen
import ru.siriusbiotech.app.screens.HomeScreen
import ru.siriusbiotech.app.screens.GroupAddMembersScreen
import ru.siriusbiotech.app.screens.GroupChatScreen
import ru.siriusbiotech.app.screens.GroupEditorScreen
import ru.siriusbiotech.app.screens.GroupInfoScreen
import ru.siriusbiotech.app.screens.GroupSettingsScreen
import ru.siriusbiotech.app.screens.LoginScreen
import ru.siriusbiotech.app.screens.MapScreen
import ru.siriusbiotech.app.screens.MaintenanceScreen
import ru.siriusbiotech.app.screens.MeetingDetailScreen
import ru.siriusbiotech.app.screens.NoAccessScreen
import ru.siriusbiotech.app.screens.NotificationsScreen
import ru.siriusbiotech.app.screens.NotificationSettingsScreen
import ru.siriusbiotech.app.screens.OnboardingScreen
import ru.siriusbiotech.app.screens.OtpScreen
import ru.siriusbiotech.app.screens.PasswordSetupScreen
import ru.siriusbiotech.app.screens.PeopleScreen
import ru.siriusbiotech.app.screens.PersonDetailScreen
import ru.siriusbiotech.app.screens.PostDetailScreen
import ru.siriusbiotech.app.screens.PrivacyPolicyScreen
import ru.siriusbiotech.app.screens.ProfileScreen
import ru.siriusbiotech.app.screens.RecoveryScreen
import ru.siriusbiotech.app.screens.ScheduleScreen
import ru.siriusbiotech.app.screens.SessionDetailScreen
import ru.siriusbiotech.app.screens.SessionsScreen
import ru.siriusbiotech.app.screens.SettingsScreen
import ru.siriusbiotech.app.screens.SupportScreen
import ru.siriusbiotech.app.screens.SpeakerScreen
import ru.siriusbiotech.app.screens.SplashScreen
import ru.siriusbiotech.app.screens.UiScaleScreen
import ru.siriusbiotech.app.screens.WelcomeScreen

@Composable
fun App(repository: AppRepository) {
    val state = remember { AppState(repository) }
    val imeMirror = remember { ImeMirrorState() }
    DisposableEffect(Unit) {
        onDispose { state.dispose() }
    }

    val gradientAuth = state.stage == AppStage.Login && state.authScreen == AuthScreen.Login
    val onboardingAuth = state.authScreen == AuthScreen.Onboarding
    val gradientAuthBranch = state.stage == AppStage.Login &&
        (state.authScreen == AuthScreen.Otp || state.authScreen == AuthScreen.NoAccess)
    val passwordSetup = state.currentRoute == Route.PasswordSetup
    val lightStatusBars = when (state.stage) {
        AppStage.Loading, AppStage.Welcome, AppStage.Splash -> true
        AppStage.Login -> gradientAuth || onboardingAuth || gradientAuthBranch || state.darkTheme
        AppStage.Main -> state.currentRoute == null || passwordSetup || state.darkTheme
    }
    val lightNavigationBars = when (state.stage) {
        AppStage.Loading, AppStage.Welcome, AppStage.Splash -> true
        AppStage.Login -> gradientAuth || onboardingAuth || gradientAuthBranch || state.darkTheme
        AppStage.Main -> passwordSetup || state.darkTheme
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
    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalImeMirror provides imeMirror,
    ) {
    SiriusTheme(darkTheme = state.darkTheme) {
        if (state.maintenance) {
            MaintenanceScreen(onRetry = { state.retrySystemConfig() })
            return@SiriusTheme
        }
        androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize()) {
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
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    SiriusButton("Войти в аккаунт", onClick = { state.openGuestLogin() })
                    Spacer(Modifier.height(8.dp))
                    SiriusButton(
                        "Отмена",
                        onClick = { state.dismissGuestPrompt() },
                        kind = SiriusButtonKind.Secondary,
                    )
                }
            }
        }
        ImeMirrorOverlay(imeMirror)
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
        state.scheduleNoticeMessage?.let { message ->
            val noticeId = state.scheduleNoticeId
            LaunchedEffect(noticeId) {
                delay(2300)
                if (state.scheduleNoticeId == noticeId) state.consumeScheduleNotice()
            }
            ThemedPillNotice(
                message = message,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 150.dp),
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
        MainTab.Map -> MapScreen(state)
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
        else -> Unit
    }
}
