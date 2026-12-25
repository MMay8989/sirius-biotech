package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.MssMenuLogo
import ru.siriusbiotech.app.MssSplashArtwork
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.AuthCandidate
import ru.siriusbiotech.app.data.LoginMethod
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssShakeContainer
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireCheckbox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress

// =============================================================================
// 1. MSS Splash Screen (`splash_background_color = #FF65709A`)
// =============================================================================

@Composable
fun SplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.SplashBackground),
        contentAlignment = Alignment.Center,
    ) {
        MssSplashArtwork(modifier = Modifier.fillMaxSize())
    }
}

// =============================================================================
// 2. MSS WelcomeScreenKt (`com.eventicious.auth.welcome.a` + `TransitionState`)
//    + `languages_sheet.xml` (`kc/e.java`)
// =============================================================================

private enum class WelcomeTransitionState {
    Initial,
    Welcome,
    Onboarding,
}

private fun mssWelcomeItemEnter(index: Int): EnterTransition {
    val delayMs = index * MssMotion.StandardTransitionMs
    val slideSpec = tween<IntOffset>(
        durationMillis = MssMotion.StandardTransitionMs,
        delayMillis = delayMs,
        easing = MssMotion.FastOutSlowIn,
    )
    val fadeSpec = tween<Float>(
        durationMillis = MssMotion.StandardTransitionMs,
        delayMillis = delayMs,
        easing = MssMotion.FastOutSlowIn,
    )
    return slideInVertically(animationSpec = slideSpec) { fullHeight -> fullHeight } +
        fadeIn(animationSpec = fadeSpec)
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun WelcomeScreen(state: AppState) {
    val ru = state.lang != "en"
    val dark = SiriusColors.isDark
    val canvasColor = SiriusColors.Background
    val cardColor = SiriusColors.SurfaceContainerLowest
    val inkColor = SiriusColors.Ink
    val mutedColor = SiriusColors.Muted
    val ctaColor = SiriusColors.Dark

    var transitionState by remember { mutableStateOf(WelcomeTransitionState.Initial) }
    var languageSheetOpen by remember { mutableStateOf(false) }

    // P2-29: System Back from "About the Summit" sub-step returns to Welcome instead of exiting.
    PlatformBackHandler(enabled = transitionState == WelcomeTransitionState.Onboarding) {
        transitionState = WelcomeTransitionState.Welcome
    }

    // Exact `WelcomeScreen$1$1$1`: 250ms initial pause -> Welcome
    LaunchedEffect(Unit) {
        delay(250L)
        transitionState = WelcomeTransitionState.Welcome
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
            .statusBarsPadding(),
    ) {
        // Minimal MSS top strip with Language picker trigger (`languages_sheet.xml`)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppSpacing.actionBarSize)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MssLanguagePillButton(
                langCode = if (ru) "RU" else "EN",
                ru = ru,
                onClick = { languageSheetOpen = true },
            )
        }

        // Exact MSS `ContentCard`: 10dp horizontal margin, 6dp top-only radius, 1dp shadow, 12dp inner padding
        MssAuthContentCard(
            modifier = Modifier.weight(1f),
            outerTopPadding = 1.dp,
            innerTopPadding = 0.dp,
            innerBottomPadding = 12.dp,
        ) {
            AnimatedContent(
                targetState = transitionState,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    fadeIn(animationSpec = spring(dampingRatio = 1.0f, stiffness = 400.0f)) togetherWith
                        fadeOut(animationSpec = spring(dampingRatio = 1.0f, stiffness = 400.0f))
                },
                contentAlignment = Alignment.Center,
                label = "MssWelcomeTransitionState",
            ) { currentStage ->
                when (currentStage) {
                    WelcomeTransitionState.Initial -> {
                        Box(modifier = Modifier.fillMaxSize())
                    }

                    WelcomeTransitionState.Welcome -> {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val compact = maxWidth < 340.dp
                            Column(modifier = Modifier.fillMaxSize()) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                                        .verticalScroll(rememberScrollState())
                                        .padding(bottom = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(0.dp, BiasAlignment.Vertical(-0.4f)),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Spacer(Modifier.height(20.dp))
                                    Box(
                                        modifier = Modifier.animateEnterExit(
                                            enter = mssWelcomeItemEnter(0),
                                            exit = fadeOut(spring(dampingRatio = 1.0f, stiffness = 400.0f)),
                                        ),
                                    ) {
                                        MssMenuLogo(size = if (compact) 148.dp else 176.dp)
                                    }
                                    Spacer(Modifier.height(20.dp))
                                    WireText(
                                        text = if (ru) "Сириус.БИОТЕХ 2027" else "Sirius.BIOTECH 2027",
                                        size = 24.sp,
                                        lineHeight = 32.sp,
                                        weight = FontWeight.Medium,
                                        color = inkColor,
                                        letterSpacing = 0.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp)
                                            .animateEnterExit(
                                                enter = mssWelcomeItemEnter(1),
                                                exit = fadeOut(spring(dampingRatio = 1.0f, stiffness = 400.0f)),
                                            ),
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    WireText(
                                        text = if (ru) {
                                            "Саммит разработчиков лекарственных препаратов\n20–22 мая 2027 · ФТ «Сириус»"
                                        } else {
                                            "Drug Developers Summit\nMay 20–22, 2027 · Sirius Federal Territory"
                                        },
                                        size = 14.sp,
                                        lineHeight = 20.sp,
                                        weight = FontWeight.Normal,
                                        color = mutedColor,
                                        letterSpacing = 0.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp)
                                            .animateEnterExit(
                                                enter = mssWelcomeItemEnter(2),
                                                exit = fadeOut(spring(dampingRatio = 1.0f, stiffness = 400.0f)),
                                            ),
                                    )
                                }

                                // Exact MSS bottom CTA stack (`spacedBy(8.dp)`)
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MssPrimaryButton(
                                        text = if (ru) "Войти" else "Sign in",
                                        onClick = { state.showLogin() },
                                        background = ctaColor,
                                    )
                                    MssSecondaryButton(
                                        text = if (ru) "Продолжить без входа" else "Continue as guest",
                                        onClick = { state.enterGuest() },
                                    )
                                    MssTextActionButton(
                                        text = if (ru) "О саммите" else "About the Summit",
                                        onClick = { transitionState = WelcomeTransitionState.Onboarding },
                                        contentColor = if (dark) SiriusColors.Primary else mutedColor,
                                    )
                                }
                            }
                        }
                    }

                    WelcomeTransitionState.Onboarding -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                                    .verticalScroll(rememberScrollState())
                                    .padding(bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp, BiasAlignment.Vertical(-0.4f)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Spacer(Modifier.height(20.dp))
                                Image(
                                    imageVector = WireIcons.AuthOnboarding,
                                    contentDescription = null,
                                    modifier = Modifier.size(120.dp),
                                )
                                Spacer(Modifier.height(20.dp))
                                WireText(
                                    text = if (ru) "Всё для работы на Саммите" else "Everything for the Summit",
                                    size = 24.sp,
                                    lineHeight = 32.sp,
                                    weight = FontWeight.Medium,
                                    color = inkColor,
                                    letterSpacing = 0.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                Spacer(Modifier.height(16.dp))
                                WireText(
                                    text = if (ru) {
                                        "Актуальная программа, персональный нетворкинг, назначение встреч 1:1 и карта площадки в одном приложении."
                                    } else {
                                        "Live schedule, tailored networking matches, 1:1 meeting booking, and venue map in one place."
                                    },
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Normal,
                                    color = mutedColor,
                                    letterSpacing = 0.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MssPrimaryButton(
                                    text = if (ru) "Войти" else "Sign in",
                                    onClick = { state.showLogin() },
                                    background = ctaColor,
                                )
                                MssSecondaryButton(
                                    text = if (ru) "Сделаю это позже" else "Later",
                                    onClick = { state.enterGuest() },
                                )
                                MssTextActionButton(
                                    text = if (ru) "Назад" else "Back",
                                    onClick = { transitionState = WelcomeTransitionState.Welcome },
                                    contentColor = if (dark) SiriusColors.Primary else mutedColor,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    MssLanguagesBottomSheet(
        visible = languageSheetOpen,
        currentLang = state.lang,
        onSelectLanguage = { code ->
            state.setLang(code)
            languageSheetOpen = false
        },
        onDismiss = { languageSheetOpen = false },
    )
}

// =============================================================================
// 3. MSS Login Screen (`AuthEnterPinScreen` + `AuthByLogin` + `PinAttendees`
//    + `event_privacy_view.xml` + `languages_sheet.xml`)
// =============================================================================

@Composable
fun LoginScreen(
    state: AppState,
    onAuthCandidateChosen: (AuthCandidate?) -> Unit = {},
) {
    val ru = state.lang != "en"
    val dark = SiriusColors.isDark
    val canvasColor = SiriusColors.Background
    val cardColor = SiriusColors.SurfaceContainerLowest
    val inkColor = SiriusColors.Ink
    val mutedColor = SiriusColors.Muted
    val ctaColor = SiriusColors.Dark
    val accentBlue = SiriusColors.Primary

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var participantCode by rememberSaveable { mutableStateOf("") }
    var consentChecked by rememberSaveable { mutableStateOf(false) }
    var showConsentSheet by remember { mutableStateOf(false) }
    var languageSheetOpen by remember { mutableStateOf(false) }

    var errorShakeTrigger by remember { mutableIntStateOf(0) }
    var lastErrorSeen by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.loginError) {
        val current = state.loginError
        if (!current.isNullOrBlank() && current != lastErrorSeen) {
            errorShakeTrigger += 1
        }
        lastErrorSeen = current
    }

    val pinFocusRequester = remember { FocusRequester() }
    val isPinMode = state.loginMethod == LoginMethod.ParticipantCode

    // P2-29: System Back in Email/Password mode returns to Participant ID (PIN) mode,
    // matching the top-bar Back arrow instead of jumping straight back to Welcome.
    PlatformBackHandler(enabled = !isPinMode) {
        state.selectLoginMethod(LoginMethod.ParticipantCode)
    }

    LaunchedEffect(isPinMode) {
        if (isPinMode) {
            delay(220)
            runCatching { pinFocusRequester.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
            .statusBarsPadding()
            .imePadding(),
    ) {
        MssAuthTopBar(
            title = if (isPinMode) {
                if (ru) "Вход" else "Sign in"
            } else {
                if (ru) "Вход по почте" else "Email sign in"
            },
            inkColor = inkColor,
            ru = ru,
            onBack = {
                if (isPinMode) {
                    state.backToWelcome()
                } else {
                    state.selectLoginMethod(LoginMethod.ParticipantCode)
                }
            },
            actions = {
                MssLanguagePillButton(
                    langCode = if (ru) "RU" else "EN",
                    ru = ru,
                    onClick = { languageSheetOpen = true },
                )
            },
        )

        // Exact MSS `ContentCard` shell
        MssAuthContentCard(
            modifier = Modifier.weight(1f),
            outerTopPadding = 1.dp,
            innerTopPadding = 0.dp,
            innerBottomPadding = 12.dp,
        ) {
            AnimatedContent(
                targetState = isPinMode,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { mssFadeTransition() },
                label = "MssAuthModeCrossfade",
            ) { pinMode ->
                if (pinMode) {
                    // Exact MSS `AuthEnterPinScreen` (`enterpin/i.java` case 0)
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val showHeroIllustration = maxHeight >= 440.dp
                        Column(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                                    .verticalScroll(rememberScrollState())
                                    .padding(top = 12.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp, BiasAlignment.Vertical(-0.4f)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (showHeroIllustration) {
                                    Image(
                                        imageVector = MssAuthEnvelopeIcon,
                                        contentDescription = null,
                                        modifier = Modifier.size(120.dp),
                                    )
                                }
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    WireText(
                                        text = if (ru) "Введите ID участника" else "Enter participant ID",
                                        size = 20.sp,
                                        lineHeight = 26.sp,
                                        weight = FontWeight.Medium,
                                        color = inkColor,
                                        letterSpacing = 0.sp,
                                        textAlign = TextAlign.Center,
                                    )
                                    WireText(
                                        text = if (ru) {
                                            "Мы отправляем 6-значный регистрационный ID на почту после подтверждения участия"
                                        } else {
                                            "Your 6-digit registration ID is sent by email after registration is confirmed"
                                        },
                                        size = 14.sp,
                                        lineHeight = 20.sp,
                                        weight = FontWeight.Normal,
                                        color = mutedColor,
                                        letterSpacing = 0.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.widthIn(max = 320.dp),
                                    )
                                }

                                // Authentic MSS 6-dot PIN input with scale pop, loading wave, eye toggle & MssShakeContainer
                                MssPinCodeInput(
                                    value = participantCode,
                                    onValueChange = { digits ->
                                        participantCode = digits
                                        state.forgetLoginError()
                                    },
                                    length = 6,
                                    isLoading = state.loginBusy,
                                    hasError = !state.loginError.isNullOrBlank(),
                                    shakeTrigger = errorShakeTrigger,
                                    initiallyMasked = true,
                                    ru = ru,
                                    focusRequester = pinFocusRequester,
                                    onComplete = {
                                        if (participantCode.length == 6 && !state.loginBusy) {
                                            state.login(participantCode)
                                        }
                                    },
                                )

                                AnimatedVisibility(
                                    visible = !state.loginError.isNullOrBlank(),
                                    enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                                    exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                                ) {
                                    WireText(
                                        text = state.loginError.orEmpty(),
                                        size = 13.sp,
                                        lineHeight = 18.sp,
                                        weight = FontWeight.Normal,
                                        color = SiriusColors.Danger,
                                        letterSpacing = 0.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp),
                                    )
                                }
                            }

                            // Pinned MSS bottom action stack (`spacedBy(8.dp)`)
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MssPrimaryButton(
                                    text = if (ru) "Войти" else "Sign in",
                                    onClick = { state.login(participantCode) },
                                    enabled = participantCode.length == 6 && !state.loginBusy,
                                    loading = state.loginBusy,
                                    background = ctaColor,
                                )
                                MssSecondaryButton(
                                    text = if (ru) "Войти по почте или паролю" else "Sign in with email or password",
                                    onClick = { state.selectLoginMethod(LoginMethod.EmailCode) },
                                    enabled = !state.loginBusy,
                                )
                                MssTextActionButton(
                                    text = if (ru) "Продолжить без входа" else "Continue as guest",
                                    onClick = { state.enterGuest() },
                                    enabled = !state.loginBusy,
                                    contentColor = if (dark) SiriusColors.Primary else mutedColor,
                                )
                            }
                        }
                    }
                } else {
                    // Exact MSS `AuthByLogin` (`login/o.java`, `enterpin/i.java` case 1)
                    Column(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                                .verticalScroll(rememberScrollState())
                                .padding(top = 12.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            // Exact MSS Compose `SegmentedControl` (`g1.c`)
                            SegmentedTabs(
                                options = listOf(
                                    if (ru) "Код на почту" else "Email code",
                                    if (ru) "Пароль" else "Password",
                                ),
                                selectedIndex = if (state.loginMethod == LoginMethod.Password) 1 else 0,
                                onSelect = { index ->
                                    state.selectLoginMethod(
                                        if (index == 1) LoginMethod.Password else LoginMethod.EmailCode,
                                    )
                                },
                            )

                            AnimatedContent(
                                targetState = state.loginMethod,
                                transitionSpec = { mssFadeTransition() },
                                label = "MssEmailPasswordSwitch",
                            ) { method ->
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (method == LoginMethod.EmailCode) {
                                        WireText(
                                            text = if (ru) {
                                                "Введите почту, указанную при регистрации — отправим одноразовый код."
                                            } else {
                                                "Enter your registration email to receive a one-time verification code."
                                            },
                                            size = 14.sp,
                                            lineHeight = 20.sp,
                                            color = mutedColor,
                                            letterSpacing = 0.sp,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        MssFlatField(
                                            label = if (ru) "Электронная почта" else "Email",
                                            value = email,
                                            onValueChange = {
                                                email = it
                                                state.forgetLoginError()
                                            },
                                            placeholder = "name@example.com",
                                            keyboardType = KeyboardType.Email,
                                            enabled = !state.loginBusy,
                                            isError = !state.loginError.isNullOrBlank(),
                                        )
                                        // Exact MSS `event_privacy_view.xml`
                                        MssEventPrivacyConsentRow(
                                            checked = consentChecked,
                                            ru = ru,
                                            onCheckedChange = { consentChecked = it },
                                            onOpenPrivacy = { showConsentSheet = true },
                                        )

                                        // Exact MSS `PinAttendees` multi-profile picker (`pin/attendees/n.java`)
                                        if (state.authCandidates.isNotEmpty()) {
                                            Spacer(Modifier.height(4.dp))
                                            WireText(
                                                text = if (ru) {
                                                    "Найдено несколько профилей. Выберите ваш:"
                                                } else {
                                                    "We found several profiles. Select yours:"
                                                },
                                                size = 14.sp,
                                                lineHeight = 20.sp,
                                                color = mutedColor,
                                                letterSpacing = 0.sp,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(MssShapes.Control)
                                                    .border(1.dp, SiriusColors.OutlineVariant, MssShapes.Control),
                                            ) {
                                                state.authCandidates.forEachIndexed { idx, candidate ->
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .mssMenuViewPress(enabled = !state.loginBusy)
                                                            .clickable(enabled = !state.loginBusy) {
                                                                onAuthCandidateChosen(candidate)
                                                                state.chooseAuthCandidate(candidate)
                                                            }
                                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        MssAvatar(
                                                            name = candidate.name,
                                                            size = 56.dp,
                                                        )
                                                        Spacer(Modifier.width(16.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            WireText(
                                                                text = candidate.name,
                                                                size = 16.sp,
                                                                lineHeight = 20.sp,
                                                                weight = FontWeight.Medium,
                                                                color = inkColor,
                                                                letterSpacing = 0.sp,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            if (candidate.contact.isNotBlank()) {
                                                                WireText(
                                                                    text = candidate.contact,
                                                                    size = 14.sp,
                                                                    lineHeight = 20.sp,
                                                                    weight = FontWeight.Medium,
                                                                    color = mutedColor,
                                                                    letterSpacing = 0.sp,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                    modifier = Modifier.padding(top = 2.dp),
                                                                )
                                                            }
                                                        }
                                                        Icon(
                                                            imageVector = WireIcons.ChevronRight,
                                                            contentDescription = null,
                                                            tint = mutedColor,
                                                            modifier = Modifier.size(24.dp),
                                                        )
                                                    }
                                                    if (idx < state.authCandidates.lastIndex) {
                                                        MssDivider(startIndent = 88.dp)
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        MssFlatField(
                                            label = if (ru) "Электронная почта" else "Email",
                                            value = email,
                                            onValueChange = {
                                                email = it
                                                state.forgetLoginError()
                                            },
                                            placeholder = "name@example.com",
                                            keyboardType = KeyboardType.Email,
                                            enabled = !state.loginBusy,
                                            isError = !state.loginError.isNullOrBlank(),
                                        )
                                        MssFlatField(
                                            label = if (ru) "Пароль" else "Password",
                                            value = password,
                                            onValueChange = {
                                                password = it
                                                state.forgetLoginError()
                                            },
                                            placeholder = if (ru) "Ваш пароль" else "Your password",
                                            keyboardType = KeyboardType.Password,
                                            isPassword = true,
                                            enabled = !state.loginBusy,
                                            isError = !state.loginError.isNullOrBlank(),
                                        )
                                        MssTextActionButton(
                                            text = if (ru) "Забыли пароль?" else "Forgot password?",
                                            onClick = { state.openRecovery() },
                                            enabled = !state.loginBusy,
                                            contentColor = accentBlue,
                                        )
                                    }
                                }
                            }

                            MssShakeContainer(triggerKey = errorShakeTrigger) {
                                AnimatedVisibility(
                                    visible = !state.loginError.isNullOrBlank(),
                                    enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                                    exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                                ) {
                                    WireText(
                                        text = state.loginError.orEmpty(),
                                        size = 13.sp,
                                        lineHeight = 18.sp,
                                        color = SiriusColors.Danger,
                                        letterSpacing = 0.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }

                        // Pinned MSS bottom action stack (`spacedBy(8.dp)`)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.loginMethod == LoginMethod.EmailCode) {
                                MssPrimaryButton(
                                    text = if (ru) "Получить код" else "Send code",
                                    onClick = {
                                        onAuthCandidateChosen(null)
                                        state.startEmailCode(email)
                                    },
                                    enabled = email.isNotBlank() && '@' in email && consentChecked && !state.loginBusy,
                                    loading = state.loginBusy,
                                    background = ctaColor,
                                )
                            } else {
                                MssPrimaryButton(
                                    text = if (ru) "Войти" else "Sign in",
                                    onClick = { state.passwordLogin(email, password) },
                                    enabled = email.isNotBlank() && password.isNotBlank() && !state.loginBusy,
                                    loading = state.loginBusy,
                                    background = ctaColor,
                                )
                            }
                            MssSecondaryButton(
                                text = if (ru) "Войти по ID участника" else "Sign in with ID",
                                onClick = { state.selectLoginMethod(LoginMethod.ParticipantCode) },
                                enabled = !state.loginBusy,
                            )
                            MssTextActionButton(
                                text = if (ru) "Продолжить без входа" else "Continue as guest",
                                onClick = { state.enterGuest() },
                                enabled = !state.loginBusy,
                                contentColor = if (dark) SiriusColors.Primary else mutedColor,
                            )
                        }
                    }
                }
            }
        }
    }

    MssPrivacyPolicySheet(
        visible = showConsentSheet,
        ru = ru,
        onDismiss = { showConsentSheet = false },
    )

    MssLanguagesBottomSheet(
        visible = languageSheetOpen,
        currentLang = state.lang,
        onSelectLanguage = { code ->
            state.setLang(code)
            languageSheetOpen = false
        },
        onDismiss = { languageSheetOpen = false },
    )
}

// =============================================================================
// 4. Exact MSS Languages Bottom Sheet (`languages_sheet.xml`, `languages_item_view.xml`, `kc/e.java`)
// =============================================================================

@Composable
internal fun MssLanguagesBottomSheet(
    visible: Boolean,
    currentLang: String,
    onSelectLanguage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ru = currentLang != "en"
    val languages = remember(ru) {
        listOf(
            "ru" to if (ru) "Русский" else "Русский (Russian)",
            "en" to if (ru) "English (Английский)" else "English",
        )
    }

    MssBottomSheet(
        visible = visible,
        onDismiss = onDismiss,
        useDialog = true,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Exact `@android:id/closeButton`: `end|top`, `margin=8dp`, `padding=12dp`, `icon_close_24` (48dp total)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 8.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .mssMenuViewPress()
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Close,
                    contentDescription = if (ru) "Закрыть" else "Close",
                    tint = SiriusColors.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }

            // Exact `languages_sheet.xml` LinearLayout (`gravity=center`, `paddingVertical=32dp`)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // `drawableTopCompat="@drawable/icon_language_80"` (`80dp × 80dp`, `drawableTint="?attr/colorPrimary"`)
                Icon(
                    imageVector = WireIcons.Language,
                    contentDescription = null,
                    tint = SiriusColors.Primary,
                    modifier = Modifier.size(80.dp),
                )
                // `drawablePadding="16dp"`
                Spacer(Modifier.height(16.dp))
                // Header `24sp`, `sans-serif-medium`, `?attr/colorOnSurface`, `marginBottom="32dp"`
                WireText(
                    text = if (ru) "Выберите язык" else "Choose language",
                    size = 24.sp,
                    lineHeight = 32.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(32.dp))

                // Exact `languages_item_view.xml`: `16sp`, centered, `paddingHorizontal=24dp`, `paddingVertical=16dp`
                languages.forEach { (code, displayLabel) ->
                    val selected = (code == "en" && currentLang == "en") || (code == "ru" && currentLang != "en")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) SiriusColors.PrimaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                            .mssMenuViewPress()
                            .clickable { onSelectLanguage(code) }
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = displayLabel,
                            size = 16.sp,
                            lineHeight = 24.sp,
                            weight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            color = if (selected) SiriusColors.Primary else SiriusColors.Ink,
                            letterSpacing = 0.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MssLanguagePillButton(
    langCode: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ru: Boolean = langCode != "EN",
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(MssShapes.FilterChip)
            .background(SiriusColors.SurfaceContainerLowest)
            .border(1.dp, SiriusColors.OutlineVariant, MssShapes.FilterChip)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = WireIcons.Language,
            contentDescription = if (ru) "Язык" else "Language",
            tint = SiriusColors.Primary,
            modifier = Modifier.size(18.dp),
        )
        WireText(
            text = langCode,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            softWrap = false,
        )
    }
}

// =============================================================================
// 5. Exact MSS 6-Dot PIN / OTP Input (`auth/common/k.java`, `x.java`, `pager/o.java`)
//    with Dot Scale Pop + Loading Wave + Eye Toggle + `MssShakeContainer`
// =============================================================================

@Composable
internal fun MssPinCodeInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 6,
    isLoading: Boolean = false,
    hasError: Boolean = false,
    shakeTrigger: Int = 0,
    initiallyMasked: Boolean = true,
    ru: Boolean = true,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onComplete: (() -> Unit)? = null,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    var isMasked by rememberSaveable(initiallyMasked) { mutableStateOf(initiallyMasked) }
    var isFocused by remember { mutableStateOf(false) }

    val onSurface = SiriusColors.Ink
    val outline = SiriusColors.Outline
    val dangerColor = SiriusColors.Danger
    val accentBlue = SiriusColors.Primary

    // Exact `com/eventicious/auth/common/x.java:215` PIN loading wave:
    // `1000ms`, `CubicBezierEasing(0f, 0.2f, 1f, 0.8f)`, `RepeatMode.Reverse`
    val waveIndex: Int = if (isLoading) {
        val infiniteTransition = rememberInfiniteTransition(label = "MssPinLoadingWave")
        val waveProgress by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = length.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 1000,
                    easing = MssMotion.AuthLoadingWave,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "MssPinWaveIndex",
        )
        waveProgress.toInt().coerceIn(0, (length - 1).coerceAtLeast(0))
    } else {
        -1
    }

    val eyeAlpha by animateFloatAsState(
        targetValue = if (isLoading || value.isEmpty()) 0f else 1f,
        animationSpec = tween(durationMillis = 150, easing = MssMotion.Standard),
        label = "MssPinEyeAlpha",
    )

    MssShakeContainer(
        triggerKey = shakeTrigger,
        modifier = modifier.fillMaxWidth(),
    ) {
        // Forced `LayoutDirection.Ltr` per MSS `k.b`
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                // Leading optical balance spacer matching trailing 44dp eye button
                Spacer(Modifier.size(44.dp))

                Box(
                    modifier = Modifier
                        .clip(MssShapes.Control)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = !isLoading,
                        ) {
                            runCatching { focusRequester.requestFocus() }
                            keyboardController?.show()
                        }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicTextField(
                        value = value,
                        onValueChange = { raw ->
                            if (!isLoading) {
                                val digits = raw.filter { it.isDigit() }.take(length)
                                onValueChange(digits)
                            }
                        },
                        modifier = Modifier
                            .size(1.dp)
                            .alpha(0f)
                            .focusRequester(focusRequester)
                            .onFocusChanged { isFocused = it.isFocused },
                        enabled = !isLoading,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = AppFontFamily,
                            fontSize = 1.sp,
                            color = Color.Transparent,
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (isMasked) KeyboardType.NumberPassword else KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { onComplete?.invoke() },
                        ),
                        cursorBrush = SolidColor(Color.Transparent),
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (index in 0 until length) {
                            val digit = value.getOrNull(index)
                            val filled = digit != null
                            val isActiveCursor = !isLoading && isFocused && index == value.length

                            // Tactile dot scale pop when a digit enters this slot
                            val popScale = remember { Animatable(1f) }
                            var prevFilled by remember { mutableStateOf(filled) }
                            LaunchedEffect(filled) {
                                if (filled && !prevFilled) {
                                    popScale.snapTo(0.65f)
                                    popScale.animateTo(
                                        targetValue = 1f,
                                        animationSpec = keyframes {
                                            durationMillis = 220
                                            1.42f at 85 using MssMotion.Decelerate
                                            0.94f at 165 using MssMotion.Standard
                                            1.0f at 220 using MssMotion.Standard
                                        },
                                    )
                                } else if (!filled && prevFilled) {
                                    popScale.animateTo(
                                        targetValue = 1f,
                                        animationSpec = tween(120, easing = MssMotion.Standard),
                                    )
                                }
                                prevFilled = filled
                            }

                            // Exact MSS `x.java`: `spring(stiffness = 50f)` glowing wave trail during loading
                            val loadingDotColor by animateColorAsState(
                                targetValue = if (index == waveIndex) onSurface else outline,
                                animationSpec = spring(dampingRatio = 1.0f, stiffness = 50.0f),
                                label = "MssPinLoadingDotColor",
                            )
                            val idleDotColor by animateColorAsState(
                                targetValue = when {
                                    hasError && filled -> dangerColor
                                    filled -> onSurface
                                    else -> outline
                                },
                                animationSpec = tween(140, easing = MssMotion.Standard),
                                label = "MssPinIdleDotColor",
                            )
                            val dotColor = if (isLoading) loadingDotColor else idleDotColor
                            val waveScale by animateFloatAsState(
                                targetValue = if (isLoading && index == waveIndex) 1.24f else 1f,
                                animationSpec = spring(dampingRatio = 1.0f, stiffness = 120.0f),
                                label = "MssPinWaveScale",
                            )

                            Column(
                                modifier = Modifier.width(30.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box(
                                    modifier = Modifier.size(30.dp, 34.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!isLoading && filled && !isMasked) {
                                        // Exact MSS unmasked digit (`26.sp`, `onSurface`, `TextAlign.Center`)
                                        WireText(
                                            text = digit.toString(),
                                            size = 26.sp,
                                            lineHeight = 30.sp,
                                            weight = FontWeight.Medium,
                                            color = if (hasError) dangerColor else onSurface,
                                            letterSpacing = 0.sp,
                                            textAlign = TextAlign.Center,
                                            softWrap = false,
                                            modifier = Modifier.graphicsLayer {
                                                scaleX = popScale.value
                                                scaleY = popScale.value
                                            },
                                        )
                                    } else {
                                        // Exact MSS `drawWithContent` centered dot (`4.dp` radius = `8.dp` diameter)
                                        val effectiveScale = if (isLoading) waveScale else popScale.value
                                        Canvas(modifier = Modifier.size(20.dp)) {
                                            val baseRadius = if (filled && !isLoading) 5.dp.toPx() else 4.dp.toPx()
                                            drawCircle(
                                                color = dotColor,
                                                radius = baseRadius * effectiveScale,
                                                center = Offset(size.width / 2f, size.height / 2f),
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .width(14.dp)
                                        .height(2.dp)
                                        .clip(CircleShape)
                                        .background(if (isActiveCursor) accentBlue else Color.Transparent),
                                )
                            }
                        }
                    }
                }

                // Trailing MSS Eye Toggle (`icon_eye_on_24` / `icon_eye_off_24`, tinted `outline`, `graphicsLayer alpha`)
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .graphicsLayer { alpha = eyeAlpha }
                        .clip(CircleShape)
                        .clickable(
                            enabled = !isLoading && value.isNotEmpty(),
                            onClick = { isMasked = !isMasked },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isMasked) WireIcons.Eye else WireIcons.EyeOff,
                        contentDescription = if (isMasked) {
                            if (ru) "Показать код" else "Show code"
                        } else {
                            if (ru) "Скрыть код" else "Hide code"
                        },
                        tint = outline,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

// =============================================================================
// 6. Exact MSS `ContentCard`, `fadeBottom`, `AuthAppBar`, `event_privacy_view.xml`,
//    Buttons & Filled TextFields
// =============================================================================

/**
 * Exact MSS Compose `ContentCard` (`com/eventicious/compose/q.java` `q.i` + `a0.java`):
 * - Outer margin: `10.dp` horizontal (`a0.a`), `outerTopPadding` top (`1.dp` default), `0.dp` bottom.
 * - Shape: `RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)` (`MssShapes.ContentCardTop`).
 * - Container: `surfaceContainerLowest` (`#FFFFFF` light / `#181C28` dark), `1.dp` shadow elevation.
 * - Inner padding: `12.dp` horizontal (`a0.b`), `navigationBarsPadding()` + `innerBottomPadding` bottom.
 */
@Composable
internal fun MssAuthContentCard(
    modifier: Modifier = Modifier,
    outerTopPadding: Dp = 1.dp,
    innerTopPadding: Dp = AppSpacing.contentCardPadding,
    innerBottomPadding: Dp = AppSpacing.contentCardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MssShapes.ContentCardTop
    val dark = SiriusColors.isDark
    val surfaceColor = SiriusColors.SurfaceContainerLowest

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = AppSpacing.contentCardMarginH,
                top = outerTopPadding,
                end = AppSpacing.contentCardMarginH,
                bottom = 0.dp,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!dark) Modifier.shadow(MssElevation.ContentCard, shape) else Modifier)
                .clip(shape)
                .background(surfaceColor)
                .then(if (dark) Modifier.border(1.dp, SiriusColors.OutlineVariant, shape) else Modifier)
                .navigationBarsPadding()
                .padding(
                    start = AppSpacing.contentCardPadding,
                    top = innerTopPadding,
                    end = AppSpacing.contentCardPadding,
                    bottom = innerBottomPadding,
                ),
            content = content,
        )
    }
}

/**
 * Exact MSS Compose `Modifier.fadeBottom` (`com/eventicious/compose/q.java` `q.H`, `g0.f15613a = 24.dp`):
 * renders a `24.dp` bottom fade into the card surface color above pinned bottom CTA stacks.
 */
internal fun Modifier.mssFadeBottom(
    fadeHeight: Dp = 24.dp,
    surfaceColor: Color,
): Modifier = drawWithContent {
    drawContent()
    val fadePx = fadeHeight.toPx().coerceAtMost(size.height)
    if (fadePx > 0f) {
        val topY = size.height - fadePx
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, surfaceColor),
                startY = topY,
                endY = size.height,
            ),
            topLeft = Offset(0f, topY),
            size = Size(size.width, fadePx),
        )
    }
}

/**
 * Exact MSS `AuthAppBar` (`com/eventicious/auth/common/c.java` + `g1.e`):
 * - `56.dp` height, transparent container over canvas.
 * - `48.dp` navigation Back target with authentic `icon_back_24` (`WireIcons.Back`, `24.dp`) + `mssMenuViewPress()`.
 * - `titleLargeEmphasized` (`20.sp / 26.sp Medium`, `letterSpacing = 0.sp`).
 */
@Composable
internal fun MssAuthTopBar(
    title: String,
    inkColor: Color,
    onBack: () -> Unit,
    ru: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(AppSpacing.actionBarSize)
            .padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(AppSpacing.touchTarget)
                .clip(CircleShape)
                .mssMenuViewPress()
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.Back,
                contentDescription = if (ru) "Назад" else "Back",
                tint = inkColor,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        WireText(
            text = title,
            size = 20.sp,
            lineHeight = 26.sp,
            weight = FontWeight.Medium,
            color = inkColor,
            letterSpacing = 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

/**
 * Exact MSS Compose Primary Filled Button (`com/eventicious/compose/n.java` `n.a` + `n.b` spinner):
 * - `12.dp` corner radius (`MssShapes.Control`).
 * - Disabled: `onSurface @ 12%` container, `onSurface @ 38%` content.
 * - Loading spinner: `18.dp`, `2.dp` stroke, `8.dp` trailing spacer.
 * - Label: `labelLarge` (`14.sp / 20.sp Medium`, `letterSpacing = 0.sp`).
 */
@Composable
internal fun MssPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    background: Color = if (SiriusColors.isDark) Color(0xFF356AFF) else Color(0xFF252650),
    height: Dp = 50.dp,
) {
    val active = enabled && !loading
    val containerColor by animateColorAsState(
        targetValue = if (active || loading) background else SiriusColors.Ink.copy(alpha = 0.12f),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssPrimaryBtnContainer",
    )
    val labelColor by animateColorAsState(
        targetValue = if (active || loading) Color.White else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssPrimaryBtnContent",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = height)
            .clip(MssShapes.Control)
            .background(containerColor)
            .mssMenuViewPress(enabled = active)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = labelColor,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            WireText(
                text = text,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = labelColor,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Exact MSS Compose Filled Tonal Button (`com/eventicious/compose/n.java` `n.c` + `n.f()`):
 * - Container: `accent @ 12%` (light/dark tonal surface), content: `accent`.
 * - Disabled: `onSurface @ 12%` container, `onSurface @ 38%` content.
 * - `12.dp` corners, `labelLarge` (`14.sp / 20.sp Medium`, `letterSpacing = 0.sp`).
 */
@Composable
internal fun MssSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = if (SiriusColors.isDark) SiriusColors.Primary.copy(alpha = 0.14f) else Color(0xFF252650).copy(alpha = 0.10f),
    contentColor: Color = if (SiriusColors.isDark) SiriusColors.Primary else Color(0xFF252650),
    height: Dp = 48.dp,
) {
    val containerColor by animateColorAsState(
        targetValue = if (enabled) background else SiriusColors.Ink.copy(alpha = 0.12f),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssTonalBtnContainer",
    )
    val labelColor by animateColorAsState(
        targetValue = if (enabled) contentColor else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssTonalBtnContent",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = height)
            .clip(MssShapes.Control)
            .background(containerColor)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = labelColor,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact MSS Compose Text Button (`com/eventicious/compose/n.java` `n.d`):
 * - Transparent container, `12.dp` clip, `44.dp` min interactive height, `labelLarge` (`14.sp/20.sp Medium`).
 */
@Composable
internal fun MssTextActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = SiriusColors.Primary,
) {
    val labelColor by animateColorAsState(
        targetValue = if (enabled) contentColor else SiriusColors.Ink.copy(alpha = MssMotion.DisabledAlpha),
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssTextBtnContent",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AppSpacing.minInteractive)
            .clip(MssShapes.Control)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Medium,
            color = labelColor,
            letterSpacing = 0.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact MSS Compose Filled TextField (`com/eventicious/compose/g1.java` `g1.d`, `n1.java`, `t6.java`):
 * - Shape: `RoundedCornerShape(8.dp)` (`MssShapes.Input` = `n1.c()`).
 * - Min height: `56.dp`.
 * - Container: `surfaceContainerHigh` (`#F4F5F7` light / `#222738` dark), no underline indicator.
 * - Text: `16.sp / 20.sp` (`bodyLarge`), disabled `onSurface @ 60%`, placeholder `onSurfaceVariant @ 50%`.
 * - Trailing clear button (`n1.a`, `WireIcons.Close`) or password eye toggle (`WireIcons.Eye` / `WireIcons.EyeOff`).
 */
@Composable
internal fun MssFlatField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    isError: Boolean = false,
) {
    val fillBg = SiriusColors.SurfaceContainerHigh
    val inkColor = SiriusColors.Ink
    val mutedColor = SiriusColors.Muted
    val focusBorder = SiriusColors.Primary
    val dangerColor = SiriusColors.Danger

    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    var passwordVisible by remember { mutableStateOf(false) }
    val hidden = isPassword && !passwordVisible
    val shape = MssShapes.Input

    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> dangerColor
            focused -> focusBorder
            else -> Color.Transparent
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssFlatFieldBorder",
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            isError -> dangerColor
            focused -> focusBorder
            else -> mutedColor
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssFlatFieldLabel",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            WireText(
                text = label,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = labelColor,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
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
                fontSize = 16.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
                color = if (enabled) inkColor else inkColor.copy(alpha = 0.6f),
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(mutedColor),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .clip(shape)
                        .background(if (enabled) fillBg else fillBg.copy(alpha = 0.7f))
                        .then(
                            if (borderColor != Color.Transparent) {
                                Modifier.border(1.5.dp, borderColor, shape)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 16.dp,
                                end = if (isPassword || (enabled && value.isNotEmpty())) 48.dp else 16.dp,
                                top = 16.dp,
                                bottom = 16.dp,
                            ),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty() && placeholder.isNotBlank()) {
                            WireText(
                                text = placeholder,
                                size = 16.sp,
                                lineHeight = 20.sp,
                                color = mutedColor.copy(alpha = 0.5f),
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                    if (isPassword) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 6.dp)
                                .size(40.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress(enabled = enabled)
                                .clickable(enabled = enabled) { passwordVisible = !passwordVisible },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) WireIcons.EyeOff else WireIcons.Eye,
                                contentDescription = if (passwordVisible) "Скрыть пароль" else "Показать пароль",
                                tint = mutedColor,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    } else {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = enabled && value.isNotEmpty() && singleLine,
                            enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f),
                            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f),
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .mssMenuViewPress()
                                    .clickable { onValueChange("") },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = WireIcons.Close,
                                    contentDescription = "Очистить",
                                    tint = mutedColor,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            },
        )
    }
}

/**
 * Exact MSS `res/layout/event_privacy_view.xml`:
 * - Horizontal Row:
 *   - `@+id/privacyCheckbox`: `32.dp × 32.dp` box centering the animated MSS checkbox (`20.dp`).
 *   - `@+id/privacyText`: `13.sp / 16.sp`, `colorOnSurface`, `paddingTop = 6.dp`, `marginBottom = 10.dp`,
 *     `maxLines = 4`, `ellipsize = end`, underlined `#356AFF` privacy policy link.
 */
@Suppress("DEPRECATION")
@Composable
internal fun MssEventPrivacyConsentRow(
    checked: Boolean,
    ru: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenPrivacy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accentColor = SiriusColors.Primary
    val textColor = SiriusColors.Ink
    val prefix = if (ru) "Я согласен с " else "I agree to the "
    val linkText = if (ru) "политикой обработки персональных данных" else "personal data processing policy"
    val annotated = buildAnnotatedString {
        append(prefix)
        withStyle(SpanStyle(color = accentColor, textDecoration = TextDecoration.Underline)) {
            append(linkText)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable { onCheckedChange(!checked) },
            contentAlignment = Alignment.Center,
        ) {
            WireCheckbox(checked = checked, onCheckedChange = onCheckedChange)
        }
        Spacer(Modifier.width(6.dp))
        ClickableText(
            text = annotated,
            style = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                letterSpacing = 0.sp,
                color = textColor,
            ),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(top = 6.dp, bottom = 10.dp),
            onClick = { offset ->
                if (offset >= prefix.length) onOpenPrivacy() else onCheckedChange(!checked)
            },
        )
    }
}

@Composable
internal fun MssConsentRow(
    checked: Boolean,
    ru: Boolean,
    @Suppress("UNUSED_PARAMETER") accentColor: Color,
    @Suppress("UNUSED_PARAMETER") mutedColor: Color,
    onCheckedChange: (Boolean) -> Unit,
    onOpenConsent: () -> Unit,
) {
    MssEventPrivacyConsentRow(
        checked = checked,
        ru = ru,
        onCheckedChange = onCheckedChange,
        onOpenPrivacy = onOpenConsent,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
internal fun MssPrivacyPolicySheet(
    visible: Boolean,
    ru: Boolean,
    onDismiss: () -> Unit,
) {
    MssBottomSheet(
        visible = visible,
        onDismiss = onDismiss,
        title = if (ru) "Обработка персональных данных" else "Personal data consent",
        showCloseButton = true,
        useDialog = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WireText(
                text = if (ru) {
                    "Данные профиля (имя, организация, должность, контакты и профессиональные интересы) используются для работы расписания, рекомендаций и встреч 1:1 на Саммите «Сириус.БИОТЕХ 2027»."
                } else {
                    "Profile details (name, organization, title, contacts, and professional interests) are used for Sirius.BIOTECH 2027 scheduling, networking recommendations, and 1:1 meetings."
                },
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
            WireText(
                text = if (ru) {
                    "Доступ к профилю получают только авторизованные участники и организаторы в рамках приложения. Вы можете изменить видимость контактов или удалить профиль в разделе «Настройки»."
                } else {
                    "Only authenticated Summit participants and organizers can view your profile inside the app. You can adjust contact visibility or delete your profile anytime in Settings."
                },
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
            )
            Spacer(Modifier.height(4.dp))
            MssPrimaryButton(
                text = if (ru) "Понятно" else "Got it",
                onClick = onDismiss,
                background = SiriusColors.Dark,
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

/**
 * Exact authentic MSS PIN envelope illustration (`image_auth_start_120.xml`).
 */
internal val MssAuthEnvelopeIcon: ImageVector
    get() = WireIcons.AuthStartEnvelope
