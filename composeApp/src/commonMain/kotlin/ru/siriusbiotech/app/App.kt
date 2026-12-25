package ru.siriusbiotech.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.data.AppNotification
import ru.siriusbiotech.app.data.AppRepository
import ru.siriusbiotech.app.data.AppStage
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.AuthCandidate
import ru.siriusbiotech.app.data.AuthScreen
import ru.siriusbiotech.app.data.AvailabilitySlot
import ru.siriusbiotech.app.data.BOOKING_TABLE_COUNT
import ru.siriusbiotech.app.data.MainTab
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.MeetingTableSlot
import ru.siriusbiotech.app.data.PartnerBoothItem
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.data.isoMoscowClock
import ru.siriusbiotech.app.data.isoMoscowDate
import ru.siriusbiotech.app.design.ArchiveBanner
import ru.siriusbiotech.app.design.InAppNotificationBanner
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.data.localizePartnerCategory
import ru.siriusbiotech.app.data.localizePartnerDescription
import ru.siriusbiotech.app.data.localizeTaxonomyTag
import ru.siriusbiotech.app.design.SiriusTheme
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuHideTransition
import ru.siriusbiotech.app.design.mssMenuShowTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.design.mssPopTransition
import ru.siriusbiotech.app.design.mssPushTransition
import ru.siriusbiotech.app.screens.AVAILABILITY_30_MIN_SLOTS
import ru.siriusbiotech.app.screens.AboutAppScreen
import ru.siriusbiotech.app.screens.ActiveTableCheckInUi
import ru.siriusbiotech.app.screens.BlockedUsersScreen
import ru.siriusbiotech.app.screens.BoothMeetingSpecialty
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
import ru.siriusbiotech.app.screens.MeetingTableOption
import ru.siriusbiotech.app.screens.MicroOnboardingLanguage
import ru.siriusbiotech.app.screens.MicroOnboardingScreen
import ru.siriusbiotech.app.screens.NewsFeedScreen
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
import ru.siriusbiotech.app.screens.SupportScreen
import ru.siriusbiotech.app.screens.WelcomeScreen
import ru.siriusbiotech.app.screens.resetHomeMenuEntrance

// =============================================================================
// Root Stage & Main Navigation State Machines
// =============================================================================

private enum class RootStage {
    Maintenance,
    Splash,
    Welcome,
    Login,
    Main,
}

private sealed interface MainNavDestination {
    val depth: Int
    val isMenu: Boolean get() = false

    data object Menu : MainNavDestination {
        override val depth: Int = 0
        override val isMenu: Boolean = true
    }

    data class TabSection(val tab: MainTab) : MainNavDestination {
        override val depth: Int = 1
    }

    data class RoutePage(
        val route: Route,
        val stackDepth: Int,
        val fromMenu: Boolean,
    ) : MainNavDestination {
        override val depth: Int
            get() = if (fromMenu) stackDepth else stackDepth + 1
    }

    data class OnboardingOverlay(val returnDepth: Int) : MainNavDestination {
        override val depth: Int = returnDepth + 1
    }
}

private class MainNavTracker {
    var tabBeforeMap: MainTab = MainTab.Home
    var hadRouteOnMapTab: Boolean = false
    var lastNonMapDestination: MainNavDestination = MainNavDestination.Menu
}

private fun authScreenDepth(screen: AuthScreen): Int = when (screen) {
    AuthScreen.Login -> 0
    AuthScreen.Otp, AuthScreen.NoAccess, AuthScreen.Recovery -> 1
    AuthScreen.Onboarding -> 2
}

/**
 * Smooth MSS splash dissolution: destination settles softly from `0.96 -> 1.0` with
 * `MssMotion.FastOutExtraSlowIn` while splash artwork expands slightly (`1.0 -> 1.03`) and fades out.
 */
private fun mssSplashExitTransition(): ContentTransform {
    val enter = fadeIn(
        animationSpec = tween(
            durationMillis = 360,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
    ) + scaleIn(
        animationSpec = tween(
            durationMillis = 360,
            easing = MssMotion.FastOutExtraSlowIn,
        ),
        initialScale = 0.96f,
    )
    val exit = fadeOut(
        animationSpec = tween(
            durationMillis = MssMotion.ScreenTransitionMs,
            easing = MssMotion.Standard,
        ),
    ) + scaleOut(
        animationSpec = tween(
            durationMillis = MssMotion.ScreenTransitionMs,
            easing = MssMotion.Standard,
        ),
        targetScale = 1.03f,
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        targetContentZIndex = 1f,
    )
}

private fun rootStageTransition(
    from: RootStage,
    to: RootStage,
): ContentTransform = when {
    from == RootStage.Splash && to != RootStage.Splash -> mssSplashExitTransition()
    to == RootStage.Splash || from == RootStage.Maintenance || to == RootStage.Maintenance -> mssFadeTransition()
    (from == RootStage.Welcome || from == RootStage.Main) && to == RootStage.Login -> mssPushTransition()
    from == RootStage.Login && to == RootStage.Welcome -> mssPopTransition()
    else -> mssFadeTransition()
}

private fun mainNavTransition(
    from: MainNavDestination,
    to: MainNavDestination,
): ContentTransform = when {
    // Opening a section or root route from the MSS Menu -> exact Flow TransitionMenuHide (300ms)
    from.isMenu && !to.isMenu -> mssMenuHideTransition()
    // Returning to the MSS Menu -> exact Flow TransitionMenuShow (300ms)
    !from.isMenu && to.isMenu -> mssMenuShowTransition()
    // BookingSuccess -> MeetingDetail (fromSuccess) is a forward replace, not a pop
    from is MainNavDestination.RoutePage &&
        from.route is Route.BookingSuccess &&
        to is MainNavDestination.RoutePage &&
        to.route is Route.MeetingDetail -> mssFadeTransition()
    // Deeper navigation push -> MSS 300ms FastOutExtraSlowIn push
    to.depth > from.depth -> mssPushTransition()
    // Back navigation pop -> MSS 300ms FastOutExtraSlowIn pop
    to.depth < from.depth -> mssPopTransition()
    // Equal-depth replace (lateral tab switch, Booking -> BookingSuccess, forward chat swap) -> 300ms crossfade
    else -> mssFadeTransition()
}

// =============================================================================
// Root App Entrypoint
// =============================================================================

@Composable
fun App(repository: AppRepository) {
    val state = remember { AppState(repository) }
    DisposableEffect(Unit) {
        onDispose { state.dispose() }
    }

    val rootStage = when {
        state.maintenance -> RootStage.Maintenance
        state.stage == AppStage.Loading || state.stage == AppStage.Splash -> RootStage.Splash
        state.stage == AppStage.Welcome -> RootStage.Welcome
        state.stage == AppStage.Login -> RootStage.Login
        else -> RootStage.Main
    }

    val showArchiveBanner = state.forumClosed &&
        rootStage != RootStage.Splash &&
        rootStage != RootStage.Maintenance
    // P3-07: Use light status-bar icons whenever dark ArchiveBanner (#252650) sits behind the status bar
    val useLightSystemBarIcons = rootStage == RootStage.Splash || state.darkTheme || showArchiveBanner
    PlatformSystemBars(useLightSystemBarIcons)
    PlatformBackHandler(enabled = !state.maintenance && state.canHandleBack()) {
        state.handleBack()
    }

    // P2-32: Reset home menu entrance animation whenever leaving Main (logout from Home, Profile, 401, Delete Account)
    LaunchedEffect(rootStage) {
        if (rootStage != RootStage.Main) {
            resetHomeMenuEntrance()
        }
    }

    SiriusTheme(darkTheme = state.darkTheme) {
        val rootBg = if (rootStage == RootStage.Splash) {
            SiriusColors.SplashBackground
        } else {
            SiriusColors.Background
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(rootBg),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = showArchiveBanner,
                    enter = expandVertically(
                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                    exit = shrinkVertically(
                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(tween(150, easing = MssMotion.Standard)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SiriusColors.Dark)
                            .statusBarsPadding(),
                    ) {
                        ArchiveBanner()
                    }
                }

                AnimatedContent(
                    targetState = rootStage,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    transitionSpec = { rootStageTransition(initialState, targetState) },
                    label = "MssRootStage",
                ) { stage ->
                    when (stage) {
                        RootStage.Maintenance -> MaintenanceScreen(
                            onRetry = { state.retrySystemConfig() },
                            ru = state.lang != "en",
                        )
                        RootStage.Splash -> SplashScreen()
                        RootStage.Welcome -> WelcomeScreen(state)
                        RootStage.Login -> AuthFlowShell(state)
                        RootStage.Main -> MainShell(state)
                    }
                }
            }

            // Global MSS Snackbar (res/anim/design_snackbar_in.xml & design_snackbar_out.xml)
            MssGlobalSnackbarHost(
                message = state.toastMessage,
                toastId = state.toastId,
                onDismiss = { state.consumeToast() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            )
        }

        // Animated MSS Guest Sign-In Prompt Bottom Sheet
        var cachedGuestPrompt by remember { mutableStateOf("") }
        val activeGuestPrompt = state.guestPrompt
        if (activeGuestPrompt != null) {
            cachedGuestPrompt = activeGuestPrompt
        }
        MssBottomSheet(
            visible = activeGuestPrompt != null,
            onDismiss = { state.dismissGuestPrompt() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(SiriusColors.AvatarPlaceholderBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Person,
                        contentDescription = null,
                        tint = SiriusColors.Dark,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                WireText(
                    text = cachedGuestPrompt,
                    size = 15.sp,
                    lineHeight = 21.sp,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                SiriusButton(
                    text = if (state.lang == "en") "Sign in" else "Войти",
                    onClick = { state.openGuestLogin() },
                    kind = SiriusButtonKind.Primary,
                )
                Spacer(Modifier.height(10.dp))
                SiriusButton(
                    text = if (state.lang == "en") "Cancel" else "Отмена",
                    onClick = { state.dismissGuestPrompt() },
                    kind = SiriusButtonKind.Secondary,
                    height = 48.dp,
                )
            }
        }

        LaunchedEffect(state.stage, state.isGuest) {
            if (state.stage == AppStage.Main && !state.isGuest) {
                state.runRealtimeForeground()
            }
        }
    }
}

// =============================================================================
// Auth Flow Container
// =============================================================================

@Composable
private fun AuthFlowShell(state: AppState) {
    // P2-30: Remember the candidate picked during multi-profile email login so OTP Resend
    // re-targets that exact profile instead of always falling back to the 1st candidate.
    var selectedCandidate by remember { mutableStateOf<AuthCandidate?>(null) }
    LaunchedEffect(state.authScreen) {
        if (state.authScreen != AuthScreen.Login && state.authScreen != AuthScreen.Otp) {
            selectedCandidate = null
        }
    }

    AnimatedContent(
        targetState = state.authScreen,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val fromDepth = authScreenDepth(initialState)
            val toDepth = authScreenDepth(targetState)
            when {
                toDepth > fromDepth -> mssPushTransition()
                toDepth < fromDepth -> mssPopTransition()
                else -> mssFadeTransition()
            }
        },
        label = "MssAuthFlow",
    ) { screen ->
        when (screen) {
            AuthScreen.Login -> LoginScreen(
                state = state,
                onAuthCandidateChosen = { selectedCandidate = it },
            )
            AuthScreen.Otp -> OtpScreen(
                state = state,
                selectedCandidate = selectedCandidate,
            )
            AuthScreen.NoAccess -> NoAccessScreen(state)
            AuthScreen.Onboarding -> OnboardingScreen(state)
            AuthScreen.Recovery -> RecoveryScreen(state)
        }
    }
}

// =============================================================================
// Global MSS Snackbar (design_snackbar_in / design_snackbar_out)
// =============================================================================

@Composable
private fun MssGlobalSnackbarHost(
    message: String?,
    toastId: Long,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var displayedMessage by remember { mutableStateOf("") }
    if (message != null) {
        displayedMessage = message
    }

    LaunchedEffect(toastId, message) {
        if (message != null) {
            delay(2600L)
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        // Exact res/anim/design_snackbar_in.xml (translate Y: +100% -> 0, 250ms FastOutSlowIn)
        enter = slideInVertically(
            animationSpec = tween(
                durationMillis = 250,
                easing = MssMotion.FastOutSlowIn,
            ),
            initialOffsetY = { fullHeight -> fullHeight },
        ) + fadeIn(
            animationSpec = tween(
                durationMillis = 250,
                easing = MssMotion.FastOutSlowIn,
            ),
        ),
        // Exact res/anim/design_snackbar_out.xml (translate Y: 0 -> +100%, 200ms FastOutSlowIn)
        exit = slideOutVertically(
            animationSpec = tween(
                durationMillis = 200,
                easing = MssMotion.FastOutSlowIn,
            ),
            targetOffsetY = { fullHeight -> fullHeight },
        ) + fadeOut(
            animationSpec = tween(
                durationMillis = 200,
                easing = MssMotion.FastOutSlowIn,
            ),
        ),
    ) {
        val snackbarBg = if (SiriusColors.isDark) Color(0xFF2D324A) else Color(0xFF2A333D)
        Box(
            modifier = Modifier
                .widthIn(min = 180.dp, max = 520.dp)
                .shadow(6.dp, MssShapes.Control)
                .clip(MssShapes.Control)
                .background(snackbarBg)
                .mssMenuViewPress()
                .clickable(onClick = onDismiss)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = displayedMessage,
                transitionSpec = {
                    fadeIn(tween(150, easing = MssMotion.Standard)) togetherWith
                        fadeOut(tween(120, easing = MssMotion.Standard))
                },
                label = "MssSnackbarMessage",
            ) { text ->
                WireText(
                    text = text,
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// =============================================================================
// Authentic MSS Main Navigation Shell + Instant Native Navigator Launch
// =============================================================================

/**
 * Authentic MSS navigation shell (`com/eventicious/flow/`):
 * - Home is the minimalist 3x3 MSS Menu with NO bottom navigation bar.
 * - Opening any section from Menu runs `mssMenuHideTransition()`; Back (`←`) to Menu runs `mssMenuShowTransition()`.
 * - Deeper routes push/pop with `mssPushTransition()` / `mssPopTransition()`; lateral replaces crossfade via `mssFadeTransition()`.
 * - Opening Floor-2 Map immediately invokes the native platform navigator (`com.gmcnav.navi.MainActivity` on Android
 *   or native navigator on iOS) with zero intermediate bridge flicker, falling back seamlessly to `MapScreen` if unavailable.
 */
@Composable
private fun MainShell(state: AppState) {
    val route = state.currentRoute
    val showOnboardingOverlay = state.showOnboarding && route !is Route.MicroOnboarding
    val hasExplicitMapTarget = state.mapFocus != null ||
        state.pendingAutoRoutePoiId != null ||
        state.selectedMapPoiId != null

    val tracker = remember { MainNavTracker() }
    var nativeMapFallbackActive by remember { mutableStateOf(false) }
    var lastLaunchedNonce by remember { mutableStateOf<Long?>(null) }

    // P2-29: Collapse accidental consecutive duplicate routes pushed by rapid double-taps
    LaunchedEffect(state.stack) {
        val currentStack = state.stack
        if (currentStack.size >= 2 && currentStack[currentStack.lastIndex] == currentStack[currentStack.lastIndex - 1]) {
            state.handleBack()
        }
    }

    val handleBackFromMap: () -> Unit = {
        val hasReturnStack = state.mapFocus?.returnStack?.isNotEmpty() == true
        when {
            hasReturnStack -> state.handleBack()
            tracker.tabBeforeMap != MainTab.Home && tracker.tabBeforeMap != MainTab.Map -> {
                state.selectTab(tracker.tabBeforeMap)
            }
            else -> state.handleBack()
        }
    }

    val isMapTabAtRoot = !showOnboardingOverlay && route == null && state.tab == MainTab.Map
    val isStaleMapPop = isMapTabAtRoot && tracker.hadRouteOnMapTab && !hasExplicitMapTarget
    val shouldLaunchNativeMap = isMapTabAtRoot && !isStaleMapPop

    // P2-29: System Back on root Map returns to `tabBeforeMap` when `returnStack` is empty
    PlatformBackHandler(enabled = isMapTabAtRoot) {
        handleBackFromMap()
    }

    val resolvedDestPoi = remember(state.pendingAutoRoutePoiId) {
        state.pendingAutoRoutePoiId?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            MapVenueData.zoneById(raw)?.id ?: MapVenueData.resolvePoiForVenue(raw)
        }
    }
    val resolvedFocusPoi = remember(state.selectedMapPoiId, state.mapFocus?.zoneId, resolvedDestPoi) {
        if (resolvedDestPoi != null) {
            null
        } else {
            (state.selectedMapPoiId ?: state.mapFocus?.zoneId)?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                MapVenueData.zoneById(raw)?.id ?: MapVenueData.resolvePoiForVenue(raw)
            }
        }
    }
    val mapSuggestions = remember(
        state.sessions,
        state.favorites,
        state.meetings,
        state.bookedPartnerSlots,
        state.people,
        state.partners,
        state.profile,
    ) { state.upcomingRouteSuggestions() }

    val launchNativeNavigator = rememberNativeNavigatorLauncher(
        onReturned = {
            nativeMapFallbackActive = false
            lastLaunchedNonce = null
            if (state.tab == MainTab.Map && state.currentRoute == null) {
                handleBackFromMap()
            }
        },
    )

    // Restore prior tab cleanly when popping a route that returned from native Map with a stale MainTab.Map
    LaunchedEffect(isStaleMapPop) {
        if (isStaleMapPop) {
            val restoreTab = tracker.tabBeforeMap
            tracker.hadRouteOnMapTab = false
            nativeMapFallbackActive = false
            lastLaunchedNonce = null
            if (restoreTab == MainTab.Home) {
                state.goHome()
            } else {
                state.selectTab(restoreTab)
            }
        }
    }

    // Instant native navigator launch on both Android & iOS without flashing an intermediate bridge screen.
    // Keyed on (shouldLaunchNativeMap, mapLaunchNonce) so consumePendingAutoRoute() never triggers a double-launch.
    val mapLaunchNonce = state.mapFocus?.nonce ?: 0L
    LaunchedEffect(shouldLaunchNativeMap, mapLaunchNonce) {
        if (!shouldLaunchNativeMap) {
            nativeMapFallbackActive = false
            lastLaunchedNonce = null
            return@LaunchedEffect
        }
        if (lastLaunchedNonce == mapLaunchNonce) return@LaunchedEffect
        lastLaunchedNonce = mapLaunchNonce
        val launched = launchNativeNavigator(
            NativeNavigatorLaunchRequest(
                destPoiId = resolvedDestPoi,
                focusPoiId = resolvedFocusPoi,
                suggestions = mapSuggestions,
                apiBaseUrl = state.serverUrl.takeIf { it.isNotBlank() },
            ),
        )
        if (launched && (resolvedDestPoi != null || state.pendingAutoRoutePoiId != null)) {
            state.consumePendingAutoRoute()
        }
        nativeMapFallbackActive = !launched
    }

    val effectiveTabForDepth = if (state.tab == MainTab.Map) tracker.tabBeforeMap else state.tab
    val uniqueStackDepth = remember(state.stack) {
        val s = state.stack
        if (s.isEmpty()) 0 else 1 + s.zipWithNext().count { (a, b) -> a != b }
    }
    val effectiveDestination: MainNavDestination = when {
        showOnboardingOverlay -> {
            val baseDepth = when {
                route != null -> if (effectiveTabForDepth == MainTab.Home) uniqueStackDepth else uniqueStackDepth + 1
                effectiveTabForDepth == MainTab.Home -> 0
                else -> 1
            }
            MainNavDestination.OnboardingOverlay(returnDepth = baseDepth)
        }
        route != null -> MainNavDestination.RoutePage(
            route = route,
            stackDepth = uniqueStackDepth,
            fromMenu = effectiveTabForDepth == MainTab.Home,
        )
        isStaleMapPop -> {
            if (tracker.tabBeforeMap == MainTab.Home) {
                MainNavDestination.Menu
            } else {
                MainNavDestination.TabSection(tracker.tabBeforeMap)
            }
        }
        state.tab == MainTab.Map -> {
            if (nativeMapFallbackActive) {
                MainNavDestination.TabSection(MainTab.Map)
            } else {
                tracker.lastNonMapDestination
            }
        }
        state.tab == MainTab.Home -> MainNavDestination.Menu
        else -> MainNavDestination.TabSection(state.tab)
    }

    SideEffect {
        if (state.tab != MainTab.Map) {
            tracker.tabBeforeMap = state.tab
            tracker.hadRouteOnMapTab = false
        } else if (route != null) {
            tracker.hadRouteOnMapTab = true
        }
        val isMapDestination = effectiveDestination is MainNavDestination.TabSection &&
            effectiveDestination.tab == MainTab.Map
        if (!isMapDestination) {
            tracker.lastNonMapDestination = effectiveDestination
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        AnimatedContent(
            targetState = effectiveDestination,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { mainNavTransition(initialState, targetState) },
            label = "MssMainNavigation",
        ) { destination ->
            when (destination) {
                MainNavDestination.Menu -> HomeScreen(state)
                is MainNavDestination.TabSection -> MainDestination(
                    state = state,
                    tab = destination.tab,
                    mapSuggestions = mapSuggestions,
                    onBackFromMap = handleBackFromMap,
                )
                is MainNavDestination.RoutePage -> RouteContent(state, destination.route)
                is MainNavDestination.OnboardingOverlay -> MicroOnboardingRoute(state)
            }
        }

        // Animated top in-app notification banner
        var cachedBanner by remember { mutableStateOf<AppNotification?>(null) }
        val activeBanner = state.inAppBanner
        if (activeBanner != null) {
            cachedBanner = activeBanner
        }
        LaunchedEffect(activeBanner?.id) {
            if (activeBanner != null) {
                delay(4500L)
                if (state.inAppBanner?.id == activeBanner.id) {
                    state.dismissInAppBanner()
                }
            }
        }
        LaunchedEffect(route, state.tab) {
            if (state.inAppBanner != null) state.dismissInAppBanner()
        }
        AnimatedVisibility(
            visible = activeBanner != null && cachedBanner != null,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            enter = slideInVertically(
                animationSpec = tween(250, easing = MssMotion.FastOutExtraSlowIn),
                initialOffsetY = { fullHeight -> -fullHeight },
            ) + fadeIn(tween(200, easing = MssMotion.Standard)),
            exit = slideOutVertically(
                animationSpec = tween(200, easing = MssMotion.FastOutSlowIn),
                targetOffsetY = { fullHeight -> -fullHeight },
            ) + fadeOut(tween(150, easing = MssMotion.Standard)),
        ) {
            cachedBanner?.let { banner ->
                InAppNotificationBanner(
                    item = banner,
                    onClick = {
                        state.dismissInAppBanner()
                        state.openNotification(banner)
                    },
                    onDismiss = { state.dismissInAppBanner() },
                )
            }
        }
    }
}

@Composable
private fun MainDestination(
    state: AppState,
    tab: MainTab,
    mapSuggestions: List<ru.siriusbiotech.app.data.UpcomingRouteSuggestion>,
    onBackFromMap: () -> Unit,
) {
    when (tab) {
        MainTab.Home -> HomeScreen(state)
        MainTab.Schedule -> ScheduleScreen(
            state = state,
            favoritesOnly = state.scheduleTab == 0,
        )
        MainTab.People -> PeopleScreen(state)
        MainTab.Chats -> ChatsScreen(state)
        MainTab.Map -> MapScreen(
            state = state,
            initialPoiId = state.selectedMapPoiId,
            autoRoutePoiId = state.pendingAutoRoutePoiId,
            routeSuggestions = mapSuggestions,
            onAutoRouteConsumed = { state.consumePendingAutoRoute() },
            onBackToMenu = onBackFromMap,
        )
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
        is Route.Booking -> BookingRoute(state, route.personId)
        is Route.BookingSuccess -> BookingSuccessScreen(state, route.meetingId, route.isCounter)
        is Route.MeetingDetail -> MeetingDetailScreen(state, route.meetingId, route.fromSuccess)
        is Route.CounterOffer -> CounterOfferRoute(state, route.meetingId)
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
        Route.Notifications -> NotificationsScreen(state)
        Route.MicroOnboarding -> MicroOnboardingRoute(state)
        Route.Polls -> PollsRoute(state)
        Route.Partners -> PartnersRoute(state)
        Route.QrBadge -> QrBadgeRoute(state)
        Route.MeetingAvailability -> MeetingAvailabilityRoute(state)
        Route.NewsFeed -> NewsFeedScreen(state)
    }
}

@Composable
private fun BookingRoute(state: AppState, personId: String) {
    var activeSlotKey by remember(personId) { mutableStateOf("") }
    val parts = activeSlotKey.split('|')
    val activeDate = parts.getOrNull(0).orEmpty()
    val activeTime = parts.getOrNull(1).orEmpty()
    val rawSlots = if (activeDate.length == 10 && activeTime.length == 5) {
        state.availableTablesFor(activeDate, activeTime)
    } else {
        null
    }
    val tableOptions = remember(rawSlots) { buildMeetingTableOptions(rawSlots) }
    val loading = activeSlotKey.isNotBlank() && state.availableTablesLoading[activeSlotKey] == true
    BookingScreen(
        state = state,
        personId = personId,
        availableTables = tableOptions,
        tablesLoading = loading,
        onSlotSelected = { slotIso ->
            val date = isoMoscowDate(slotIso)
            val time = isoMoscowClock(slotIso)
            if (date.length == 10 && time.length == 5) {
                activeSlotKey = state.availableTablesSlotKey(date, time)
                state.loadAvailableTables(date, time)
            }
        },
    )
}

@Composable
private fun CounterOfferRoute(state: AppState, meetingId: String) {
    var activeSlotKey by remember(meetingId) { mutableStateOf("") }
    val parts = activeSlotKey.split('|')
    val activeDate = parts.getOrNull(0).orEmpty()
    val activeTime = parts.getOrNull(1).orEmpty()
    val rawSlots = if (activeDate.length == 10 && activeTime.length == 5) {
        state.availableTablesFor(activeDate, activeTime)
    } else {
        null
    }
    val tableOptions = remember(rawSlots) { buildMeetingTableOptions(rawSlots) }
    val loading = activeSlotKey.isNotBlank() && state.availableTablesLoading[activeSlotKey] == true
    CounterOfferScreen(
        state = state,
        meetingId = meetingId,
        availableTables = tableOptions,
        tablesLoading = loading,
        onSlotSelected = { slotIso ->
            val date = isoMoscowDate(slotIso)
            val time = isoMoscowClock(slotIso)
            if (date.length == 10 && time.length == 5) {
                activeSlotKey = state.availableTablesSlotKey(date, time)
                state.loadAvailableTables(date, time)
            }
        },
    )
}

private fun buildMeetingTableOptions(serverSlots: List<MeetingTableSlot>?): List<MeetingTableOption>? {
    if (serverSlots.isNullOrEmpty()) return null
    val hasExplicitUnavailable = serverSlots.any { !it.available }
    if (hasExplicitUnavailable) {
        return serverSlots.mapNotNull { slot ->
            val num = slot.tableNumber ?: return@mapNotNull null
            MeetingTableOption(
                number = num,
                label = slot.label.ifBlank { "Стол $num" },
                zone = slot.zone.ifBlank { "Партнёринг" },
                available = slot.available,
            )
        }.sortedBy { it.number }
    }
    // GET /api/v1/meetings/tables/available returns only free tables: mark omitted tables as unavailable.
    val byNumber = serverSlots.mapNotNull { slot ->
        slot.tableNumber?.let { it to slot }
    }.toMap()
    if (byNumber.isEmpty()) return null
    val maxTable = maxOf(BOOKING_TABLE_COUNT, byNumber.keys.maxOrNull() ?: BOOKING_TABLE_COUNT)
    return (1..maxTable).map { num ->
        val freeSlot = byNumber[num]
        MeetingTableOption(
            number = num,
            label = freeSlot?.label?.ifBlank { "Стол $num" } ?: "Стол $num",
            zone = freeSlot?.zone?.ifBlank { "Партнёринг" } ?: "Партнёринг",
            available = freeSlot != null && freeSlot.available,
        )
    }
}

@Composable
private fun MicroOnboardingRoute(state: AppState) {
    val initialLang = if (state.lang == "en") MicroOnboardingLanguage.EN else MicroOnboardingLanguage.RU
    val interest = state.interestProfile
    val preselected = remember(interest.personaRole) {
        val raw = interest.personaRole.trim().lowercase()
        val canonical = when (raw) {
            "pharma" -> "pharma_bd"
            "startup" -> "biotech_startup"
            "investor", "vc" -> "investor_vc"
            "academia_career", "academia", "early_career", "student" -> "academia_talent"
            "cro", "cdmo" -> "cro_cdmo"
            else -> raw
        }
        OnboardingPersonaOption.entries.firstOrNull {
            it.id.equals(canonical, ignoreCase = true)
        }
    }
    val preselectedIntents = remember(interest.seekingIntents, interest.offeringIntents, interest.goals) {
        (interest.seekingIntents + interest.offeringIntents + interest.goals)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
    val preselectedStage = remember(interest.stageFocus) {
        interest.stageFocus.firstOrNull { it.isNotBlank() }
    }
    val preselectedTopics = remember(interest.modalities, interest.therapeuticAreas) {
        (interest.modalities + interest.therapeuticAreas)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
    MicroOnboardingScreen(
        initialLanguage = initialLang,
        preselectedPersona = preselected,
        preselectedIntents = preselectedIntents,
        preselectedStage = preselectedStage,
        preselectedTopics = preselectedTopics,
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
    LaunchedEffect(state.profile?.id, state.isGuest) {
        if (!state.isGuest && state.profile != null) {
            state.loadPolls()
        }
    }
    // P1-44: Render ONLY real server polls (empty list -> authentic empty state, NEVER fake demo polls)
    val uiPolls = remember(state.polls, state.sessions) {
        state.polls.map { poll ->
            val sessionTitle = poll.sessionId.takeIf { it.isNotBlank() }?.let { sid ->
                state.sessions.firstOrNull { it.id == sid }?.let { s ->
                    listOf(s.title, s.room).filter { it.isNotBlank() }.joinToString(" · ")
                }
            }
            val normalizedStatus = poll.status.trim().lowercase()
            val selectedOptionId = poll.myOptionId?.takeIf { it.isNotBlank() }
                ?: poll.myOptionIds.firstOrNull { it.isNotBlank() }
            PollItemUi(
                id = poll.id,
                title = poll.title,
                subtitle = poll.description,
                sessionTitle = sessionTitle,
                isLive = normalizedStatus in setOf("available", "active", "live"),
                isClosed = normalizedStatus == "closed",
                isPending = normalizedStatus == "pending",
                options = poll.options.map { opt ->
                    PollOptionUi(id = opt.id, label = opt.text, votes = opt.votes)
                },
                selectedOptionId = selectedOptionId,
            )
        }
    }
    PollsScreen(
        polls = uiPolls,
        onVote = { pollId, optionId -> state.votePoll(pollId, optionId) },
        onBack = { state.handleBack() },
        refreshing = state.pollsLoading,
        onRefresh = {
            if (!state.isGuest && state.profile != null) {
                state.loadPolls()
            }
        },
    )
}

@Composable
private fun PartnersRoute(state: AppState) {
    val ru = state.lang != "en"
    LaunchedEffect(Unit) {
        state.loadPartners()
    }
    val uiPartners = remember(state.partners, ru) { mapPartnersToUi(state.partners, ru) }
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
        refreshing = state.partnersLoading,
        onRefresh = { state.loadPartners() },
    )
}

@Composable
private fun QrBadgeRoute(state: AppState) {
    val ru = state.lang != "en"
    val profile = state.profile
    val badge = state.qrBadge
    val badgeUi = remember(profile, badge, ru) {
        QrBadgeProfileUi(
            userId = badge?.personId?.ifBlank { profile?.id.orEmpty() } ?: profile?.id.orEmpty().ifBlank { "participant" },
            fullName = badge?.fullName?.ifBlank { profile?.name.orEmpty() }
                ?: profile?.name.orEmpty().ifBlank { if (ru) "Участник Саммита" else "Summit Participant" },
            company = badge?.company?.ifBlank { profile?.company.orEmpty() } ?: profile?.company.orEmpty(),
            position = badge?.position?.ifBlank { profile?.position.orEmpty() } ?: profile?.position.orEmpty(),
            roleBadge = badge?.category?.ifBlank { profile?.category.orEmpty() }
                ?.ifBlank { if (ru) "Участник" else "Participant" }
                ?: if (ru) "Участник" else "Participant",
            avatarUrl = profile?.avatarUrl?.takeIf { it.isNotBlank() },
        )
    }
    val contactsUi = remember(state.qrContacts, ru) {
        state.qrContacts.map { c ->
            ExchangedContactUi(
                id = c.personId.ifBlank { c.id },
                name = c.name,
                company = c.company,
                position = c.position,
                exchangedAtLabel = c.scannedMoscowClock.ifBlank { if (ru) "Сегодня" else "Today" },
                sourceLabel = if (c.context == "booth") {
                    if (ru) "Стенд" else "Booth"
                } else {
                    if (ru) "QR-бейдж" else "QR badge"
                },
            )
        }
    }
    val activeCheckIn = remember(state.meetings, state.people, profile?.id, state.checkedInMeetingIds) {
        findActiveTableCheckIn(state)
    }
    QrBadgeScreen(
        profile = badgeUi,
        serverToken = state.qrBadgeToken,
        expiresAtIso = state.qrBadgeExpiresAt,
        badgeLoading = state.qrLoading,
        badgeError = state.qrBadgeError,
        ru = ru,
        initialContacts = contactsUi,
        activeTableCheckIn = activeCheckIn,
        onRefreshBadge = { state.refreshQrBadge() },
        onExchangeContactByToken = { token, onResult ->
            state.scanQr(token = token, context = "contact") { res ->
                if (res.isSuccess) {
                    val person = res.person
                        ?: state.people.firstOrNull { it.id == res.personId }
                    val contactUi = person?.let { p ->
                        ExchangedContactUi(
                            id = p.id,
                            name = p.name,
                            company = p.company,
                            position = p.position,
                            exchangedAtLabel = if (ru) "Только что" else "Just now",
                            sourceLabel = if (ru) "QR-бейдж" else "QR badge",
                        )
                    }
                    val successMsg = res.message.ifBlank {
                        if (contactUi != null) {
                            if (ru) "Контакт «${contactUi.name}» сохранён" else "Contact \"${contactUi.name}\" saved"
                        } else {
                            if (ru) "Контакт сохранён" else "Contact saved"
                        }
                    }
                    onResult(true, successMsg, contactUi)
                } else {
                    val errMsg = res.message.ifBlank {
                        if (ru) "Не удалось проверить QR-токен" else "Failed to verify QR token"
                    }
                    onResult(false, errMsg, null)
                }
            }
        },
        onTableQrCheckIn = { partnerToken, meetingId, onResult ->
            state.scanQr(
                token = partnerToken,
                context = "meeting_checkin",
                meetingId = meetingId,
            ) { res ->
                if (res.isSuccess) {
                    val okMsg = res.message.ifBlank {
                        if (ru) "Присутствие на встрече подтверждено" else "Meeting check-in confirmed"
                    }
                    onResult(true, okMsg)
                } else {
                    val errMsg = res.message.ifBlank {
                        if (ru) "Не удалось подтвердить присутствие" else "Failed to confirm meeting check-in"
                    }
                    onResult(false, errMsg)
                }
            }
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
    val initialSlotsByDate = remember(state.availabilitySlots, state.availabilityUnavailableAll) {
        buildAvailabilitySlotsMap(state.availabilitySlots, state.availabilityUnavailableAll)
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

private fun mapPartnersToUi(items: List<PartnerBoothItem>, ru: Boolean = true): List<PartnerBoothUi> {
    if (items.isEmpty()) return SIRIUS_BIOTECH_2027_EXHIBITORS
    return items.mapIndexed { index, item ->
        val parsedBooth = item.boothNumber.filter { it.isDigit() }.toIntOrNull()
            ?: item.mapZoneId.removePrefix("stand-").toIntOrNull()
            ?: (9 + index)
        val canonical = SIRIUS_BIOTECH_2027_EXHIBITORS.firstOrNull { it.boothNumber == parsedBooth }
        val localizedCategory = if (item.category.isNotBlank()) {
            localizePartnerCategory(item.category, ru)
        } else {
            canonical?.category ?: if (ru) "Биотех и R&D" else "Biotech & R&D"
        }
        val localizedTags = item.tags
            .map { localizeTaxonomyTag(it, ru) }
            .filter { it.isNotBlank() }
            .distinct()
            .ifEmpty { canonical?.tags.orEmpty() }
        val localizedDescription = localizePartnerDescription(
            raw = item.description.ifBlank { canonical?.description.orEmpty() },
            ru = ru,
        )
        PartnerBoothUi(
            id = item.id.ifBlank { canonical?.id ?: "stand-$parsedBooth" },
            boothNumber = parsedBooth,
            zoneId = item.mapZoneId.ifBlank { canonical?.zoneId ?: "stand-$parsedBooth" },
            floor = 2,
            name = item.name.ifBlank { canonical?.name ?: "Партнёр №$parsedBooth" },
            category = localizedCategory,
            description = localizedDescription,
            tags = localizedTags,
            specialties = canonical?.specialties ?: BoothMeetingSpecialty.entries,
        )
    }
}

private fun findActiveTableCheckIn(state: AppState): ActiveTableCheckInUi? {
    val me = state.profile?.id.orEmpty()
    if (me.isBlank()) return null
    val acceptedList = state.meetings
        .filter { it.status == "accepted" && (it.ownerId == me || it.personId == me) }
        .sortedBy { it.startsAt }
    val accepted = acceptedList.firstOrNull { it.id !in state.checkedInMeetingIds }
        ?: acceptedList.firstOrNull()
        ?: return null
    val tableNum = Regex("""(?:стол|table)\s*[#-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
        .find(accepted.tableId.ifBlank { accepted.location })
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
        ?: Regex("""(?:стол|table)\s*[#-]?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(accepted.location)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        ?: 0
    val otherId = if (accepted.ownerId == me) accepted.personId else accepted.ownerId
    val otherName = state.people.firstOrNull { it.id == otherId }?.name ?: accepted.title
    return ActiveTableCheckInUi(
        meetingId = accepted.id,
        tableNumber = tableNum,
        locationLabel = accepted.location,
        partnerName = otherName,
        slotLabel = "${accepted.dayLabel}, ${accepted.startClock}–${accepted.endClock}",
        checkedIn = accepted.id in state.checkedInMeetingIds,
    )
}

private fun buildAvailabilitySlotsMap(
    slots: List<AvailabilitySlot>,
    unavailableAll: Boolean = false,
): Map<String, Set<String>> {
    if (unavailableAll) {
        return SUMMIT_AVAILABILITY_DAYS.associate { it.dateIso to emptySet() }
    }
    if (slots.isEmpty()) {
        val morning = AVAILABILITY_30_MIN_SLOTS.filter { it < "13:00" }.toSet()
        val allDay = AVAILABILITY_30_MIN_SLOTS.toSet()
        return mapOf(
            "2027-05-20" to morning,
            "2027-05-21" to allDay,
            "2027-05-22" to morning,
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
    val result = mutableMapOf<String, MutableSet<String>>()
    for (meeting in state.meetings) {
        if (meeting.status != "accepted") continue
        if (meeting.ownerId != me && meeting.personId != me) continue
        val day = meeting.moscowDate
        val clock = meeting.startClock
        if (day.length == 10 && clock.length == 5) {
            result.getOrPut(day) { mutableSetOf() }.add(clock)
        }
    }
    return result.mapValues { it.value.toSet() }
}
