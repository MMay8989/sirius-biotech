package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.PlatformBackHandler
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.AuthCandidate
import ru.siriusbiotech.app.data.BIOPHARMA_INTERESTS
import ru.siriusbiotech.app.data.ONBOARDING_CATEGORIES
import ru.siriusbiotech.app.data.normalizeInterestTag
import ru.siriusbiotech.app.data.normalizeInterestTags
import ru.siriusbiotech.app.design.DashedAddButton
import ru.siriusbiotech.app.design.MssAnimatedProgressBar
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssShakeContainer
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssFadeTransition
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.rememberPhotoPicker

// =============================================================================
// 1. MSS Verify OTP Screen (`com/eventicious/auth/login/verifyotp/i.java`
//    + `auth/common/j.java` case 1)
// =============================================================================

@Composable
fun OtpScreen(
    state: AppState,
    selectedCandidate: AuthCandidate? = null,
) {
    val ru = state.lang != "en"
    val canvasColor = SiriusColors.Background
    val cardColor = SiriusColors.SurfaceContainerLowest
    val inkColor = SiriusColors.Ink
    val mutedColor = SiriusColors.Muted
    val ctaColor = SiriusColors.Dark

    var code by rememberSaveable { mutableStateOf("") }
    // P2-30: Persist wall-clock deadline so recomposition doesn't reset countdown to 60s,
    // and only restart 60s lockout when resend actually succeeds (no loginError).
    var cooldownUntilMs by rememberSaveable(state.otpContact) {
        mutableStateOf(currentMoscowMillis() + 60_000L)
    }
    var secondsLeft by remember {
        mutableIntStateOf(((cooldownUntilMs - currentMoscowMillis() + 999L) / 1000L).toInt().coerceAtLeast(0))
    }
    var resendPending by remember { mutableStateOf(false) }
    var showHelpSheet by remember { mutableStateOf(false) }

    var errorShakeTrigger by remember { mutableIntStateOf(0) }
    var lastErrorSeen by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(state.loginError) {
        val current = state.loginError
        if (!current.isNullOrBlank() && current != lastErrorSeen) {
            errorShakeTrigger += 1
        }
        lastErrorSeen = current
    }

    LaunchedEffect(state.loginBusy, resendPending) {
        if (resendPending && !state.loginBusy) {
            resendPending = false
            if (state.loginError.isNullOrBlank()) {
                cooldownUntilMs = currentMoscowMillis() + 60_000L
            }
        }
    }

    LaunchedEffect(cooldownUntilMs) {
        while (true) {
            val rem = ((cooldownUntilMs - currentMoscowMillis() + 999L) / 1000L).toInt().coerceAtLeast(0)
            secondsLeft = rem
            if (rem <= 0) break
            delay(500L)
        }
    }

    LaunchedEffect(Unit) {
        delay(220L)
        runCatching { focusRequester.requestFocus() }
    }

    val contactTarget = state.otpContact.ifBlank {
        if (ru) "вашу почту" else "your email"
    }
    val sentLine = remember(ru, contactTarget, mutedColor, inkColor) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = mutedColor, fontWeight = FontWeight.Normal)) {
                append(if (ru) "Код отправлен на электронную почту: " else "Code has been sent to the email: ")
            }
            withStyle(SpanStyle(color = inkColor, fontWeight = FontWeight.Medium)) {
                append(contactTarget)
            }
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
            title = if (ru) "Подтверждение" else "Verification",
            inkColor = inkColor,
            ru = ru,
            onBack = { state.backToLoginScreen() },
        )

        MssAuthContentCard(
            modifier = Modifier.weight(1f),
            outerTopPadding = 1.dp,
            innerTopPadding = 0.dp,
            innerBottomPadding = 12.dp,
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val showFullHero = maxHeight >= 440.dp
                Column(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                            .verticalScroll(rememberScrollState())
                            .padding(top = 12.dp, bottom = 24.dp),
                        // Exact MSS `j.java` case 1 vertical bias `-0.5f` & `spacedBy(24.dp)`
                        verticalArrangement = Arrangement.spacedBy(22.dp, BiasAlignment.Vertical(-0.5f)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(
                            imageVector = MssAuthEnvelopeIcon,
                            contentDescription = null,
                            modifier = Modifier.size(if (showFullHero) 120.dp else 88.dp),
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WireText(
                                text = if (ru) "Введите код подтверждения" else "Enter verification code",
                                size = 20.sp,
                                lineHeight = 26.sp,
                                weight = FontWeight.Medium,
                                color = inkColor,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                            )
                            androidx.compose.material3.Text(
                                text = sentLine,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = 320.dp),
                            )
                        }

                        // Exact MSS 6-slot OTP PinInput with dot scale pop, wave loading, eye toggle & shake
                        MssPinCodeInput(
                            value = code,
                            onValueChange = { digits ->
                                code = digits
                                state.forgetLoginError()
                            },
                            length = 6,
                            isLoading = state.loginBusy,
                            hasError = !state.loginError.isNullOrBlank(),
                            shakeTrigger = errorShakeTrigger,
                            initiallyMasked = false,
                            ru = ru,
                            focusRequester = focusRequester,
                            onComplete = {
                                if (code.length == 6 && !state.loginBusy) {
                                    state.verifyOtp(code)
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
                            text = if (ru) "Подтвердить" else "Verify",
                            onClick = { state.verifyOtp(code) },
                            enabled = code.length == 6 && !state.loginBusy,
                            loading = state.loginBusy,
                            background = ctaColor,
                        )
                        // Exact MSS countdown resend tonal button (`auth_otp_resend` / `Resend in %d sec.`)
                        MssSecondaryButton(
                            text = if (secondsLeft > 0) {
                                if (ru) "Отправить повторно через $secondsLeft с" else "Resend in $secondsLeft sec."
                            } else {
                                if (ru) "Отправить код повторно" else "Resend code"
                            },
                            onClick = {
                                resendPending = true
                                if (selectedCandidate != null) {
                                    state.chooseAuthCandidate(selectedCandidate)
                                } else {
                                    state.resendOtpCode()
                                }
                            },
                            enabled = secondsLeft == 0 && !state.loginBusy,
                        )
                        // Exact MSS `auth_otp_hint` help trigger
                        MssTextActionButton(
                            text = if (ru) "Не пришёл код?" else "Didn't receive a code?",
                            onClick = { showHelpSheet = true },
                            enabled = !state.loginBusy,
                            contentColor = SiriusColors.Primary,
                        )
                    }
                }
            }
        }
    }

    MssBottomSheet(
        visible = showHelpSheet,
        onDismiss = { showHelpSheet = false },
        title = if (ru) "Не пришёл код подтверждения?" else "Didn't receive a verification code?",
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
                    "Проверьте папку «Спам» и убедитесь, что указана почта из заявки на участие. Если письмо не пришло, напишите в службу поддержки: support@siriusbiotech.ru"
                } else {
                    "Check your Spam folder and make sure you used your registration email. If you still do not receive a code, contact support: support@siriusbiotech.ru"
                },
                size = 14.sp,
                lineHeight = 20.sp,
                color = mutedColor,
                letterSpacing = 0.sp,
            )
            Spacer(Modifier.height(4.dp))
            MssPrimaryButton(
                text = if (ru) "Понятно" else "Got it",
                onClick = { showHelpSheet = false },
                background = ctaColor,
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

// =============================================================================
// 2. MSS No Access / Participant Not Found Screen
// =============================================================================

@Composable
fun NoAccessScreen(state: AppState) {
    val ru = state.lang != "en"
    val canvasColor = SiriusColors.Background
    val cardColor = SiriusColors.SurfaceContainerLowest
    val inkColor = SiriusColors.Ink
    val mutedColor = SiriusColors.Muted
    val ctaColor = SiriusColors.Dark

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
            .statusBarsPadding(),
    ) {
        MssAuthTopBar(
            title = if (ru) "Нет доступа" else "No access",
            inkColor = inkColor,
            ru = ru,
            onBack = { state.backToLoginScreen() },
        )

        MssAuthContentCard(
            modifier = Modifier.weight(1f),
            outerTopPadding = 1.dp,
            innerTopPadding = 0.dp,
            innerBottomPadding = 12.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, BiasAlignment.Vertical(-0.35f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(SiriusColors.AvatarPlaceholderBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = WireIcons.Attention,
                            contentDescription = null,
                            tint = SiriusColors.Primary,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    WireText(
                        text = if (ru) "Участник не найден" else "Participant not found",
                        size = 20.sp,
                        lineHeight = 26.sp,
                        weight = FontWeight.Medium,
                        color = inkColor,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    WireText(
                        text = if (ru) {
                            "Проверьте почту или обратитесь к организаторам: support@siriusbiotech.ru"
                        } else {
                            "Check your email or contact support@siriusbiotech.ru"
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = mutedColor,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 320.dp),
                    )
                }

                MssPrimaryButton(
                    text = if (ru) "Назад ко входу" else "Back to sign in",
                    onClick = { state.backToLoginScreen() },
                    background = ctaColor,
                )
            }
        }
    }
}

// =============================================================================
// 3. MSS Password Recovery Screen (3 stages with `TransitionReplace` crossfade,
//    6-digit PIN input + `MssShakeContainer` + `image_auth_complete_120`)
// =============================================================================

@Composable
fun RecoveryScreen(state: AppState) {
    val ru = state.lang != "en"
    val canvasColor = SiriusColors.Background
    val cardColor = SiriusColors.SurfaceContainerLowest
    val inkColor = SiriusColors.Ink
    val mutedColor = SiriusColors.Muted
    val ctaColor = SiriusColors.Dark

    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeatPassword by rememberSaveable { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    var errorShakeTrigger by remember { mutableIntStateOf(0) }
    var lastErrorSeen by remember { mutableStateOf<String?>(null) }

    val stage = state.recoveryStage.coerceIn(0, 2)
    val activeError = localError ?: state.recoveryError

    LaunchedEffect(activeError) {
        if (!activeError.isNullOrBlank() && activeError != lastErrorSeen) {
            errorShakeTrigger += 1
        }
        lastErrorSeen = activeError
    }

    // P2-29: System Back on stage 1 (code + new password) returns to stage 0 (email entry).
    PlatformBackHandler(enabled = stage == 1 && !state.recoveryBusy) {
        code = ""
        password = ""
        repeatPassword = ""
        localError = null
        state.editRecoveryEmail()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
            .statusBarsPadding()
            .imePadding(),
    ) {
        MssAuthTopBar(
            title = if (ru) "Восстановление" else "Recovery",
            inkColor = inkColor,
            ru = ru,
            onBack = {
                if (stage == 1 && !state.recoveryBusy) {
                    code = ""
                    password = ""
                    repeatPassword = ""
                    localError = null
                    state.editRecoveryEmail()
                } else {
                    state.backToLoginScreen()
                }
            },
        )

        MssAuthContentCard(
            modifier = Modifier.weight(1f),
            outerTopPadding = 1.dp,
            innerTopPadding = 0.dp,
            innerBottomPadding = 12.dp,
        ) {
            AnimatedContent(
                targetState = stage,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { mssFadeTransition() },
                label = "MssRecoveryStageTransition",
            ) { currentStage ->
                when (currentStage) {
                    0 -> {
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
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    WireText(
                                        text = if (ru) "Восстановление пароля" else "Reset password",
                                        size = 20.sp,
                                        lineHeight = 26.sp,
                                        weight = FontWeight.Medium,
                                        color = inkColor,
                                        letterSpacing = 0.sp,
                                    )
                                    WireText(
                                        text = if (ru) {
                                            "Отправим одноразовый код на почту, указанную при регистрации."
                                        } else {
                                            "We'll send a verification code to your registration email."
                                        },
                                        size = 14.sp,
                                        lineHeight = 20.sp,
                                        color = mutedColor,
                                        letterSpacing = 0.sp,
                                    )
                                }

                                MssFlatField(
                                    label = if (ru) "Электронная почта" else "Email",
                                    value = email,
                                    onValueChange = {
                                        email = it
                                        localError = null
                                    },
                                    placeholder = "name@example.com",
                                    keyboardType = KeyboardType.Email,
                                    enabled = !state.recoveryBusy,
                                    isError = !activeError.isNullOrBlank(),
                                )

                                MssShakeContainer(triggerKey = errorShakeTrigger) {
                                    AnimatedVisibility(
                                        visible = !activeError.isNullOrBlank(),
                                        enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                                        exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                                    ) {
                                        WireText(
                                            text = activeError.orEmpty(),
                                            size = 13.sp,
                                            lineHeight = 18.sp,
                                            color = SiriusColors.Danger,
                                            letterSpacing = 0.sp,
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MssPrimaryButton(
                                    text = if (ru) "Получить код" else "Send code",
                                    onClick = {
                                        localError = if (email.isBlank() || '@' !in email) {
                                            if (ru) "Введите почту, указанную при регистрации" else "Enter your registration email"
                                        } else {
                                            null
                                        }
                                        if (localError == null) {
                                            state.requestPasswordReset(email)
                                        }
                                    },
                                    enabled = !state.recoveryBusy,
                                    loading = state.recoveryBusy,
                                    background = ctaColor,
                                )
                                MssSecondaryButton(
                                    text = if (ru) "Назад" else "Back",
                                    onClick = { state.backToLoginScreen() },
                                    enabled = !state.recoveryBusy,
                                )
                            }
                        }
                    }

                    1 -> {
                        val contactLine = remember(ru, state.recoveryContact, mutedColor, inkColor) {
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = mutedColor)) {
                                    append(if (ru) "Код отправлен на " else "Code sent to ")
                                }
                                withStyle(SpanStyle(color = inkColor, fontWeight = FontWeight.Medium)) {
                                    append(state.recoveryContact.ifBlank { state.recoveryEmail })
                                }
                            }
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                                    .verticalScroll(rememberScrollState())
                                    .padding(top = 12.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    WireText(
                                        text = if (ru) "Новый пароль" else "New password",
                                        size = 20.sp,
                                        lineHeight = 26.sp,
                                        weight = FontWeight.Medium,
                                        color = inkColor,
                                        letterSpacing = 0.sp,
                                    )
                                    androidx.compose.material3.Text(
                                        text = contactLine,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        letterSpacing = 0.sp,
                                    )
                                }

                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    WireText(
                                        text = if (ru) "Код из письма" else "Code from email",
                                        size = 12.sp,
                                        lineHeight = 16.sp,
                                        weight = FontWeight.Medium,
                                        color = mutedColor,
                                        letterSpacing = 0.sp,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    MssPinCodeInput(
                                        value = code,
                                        onValueChange = { digits ->
                                            code = digits
                                            localError = null
                                        },
                                        length = 6,
                                        isLoading = state.recoveryBusy,
                                        hasError = !activeError.isNullOrBlank() && code.length < 6,
                                        shakeTrigger = errorShakeTrigger,
                                        initiallyMasked = false,
                                        ru = ru,
                                    )
                                }

                                MssFlatField(
                                    label = if (ru) "Новый пароль" else "New password",
                                    value = password,
                                    onValueChange = {
                                        password = it
                                        localError = null
                                    },
                                    placeholder = if (ru) "12–128 символов" else "12–128 characters",
                                    keyboardType = KeyboardType.Password,
                                    isPassword = true,
                                    enabled = !state.recoveryBusy,
                                )
                                MssFlatField(
                                    label = if (ru) "Повторите пароль" else "Confirm password",
                                    value = repeatPassword,
                                    onValueChange = {
                                        repeatPassword = it
                                        localError = null
                                    },
                                    placeholder = if (ru) "Повторите пароль" else "Repeat password",
                                    keyboardType = KeyboardType.Password,
                                    isPassword = true,
                                    enabled = !state.recoveryBusy,
                                )

                                MssShakeContainer(triggerKey = errorShakeTrigger) {
                                    AnimatedVisibility(
                                        visible = !activeError.isNullOrBlank(),
                                        enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                                        exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                                    ) {
                                        WireText(
                                            text = activeError.orEmpty(),
                                            size = 13.sp,
                                            lineHeight = 18.sp,
                                            color = SiriusColors.Danger,
                                            letterSpacing = 0.sp,
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MssPrimaryButton(
                                    text = if (ru) "Сохранить пароль" else "Save password",
                                    onClick = {
                                        localError = when {
                                            code.length != 6 -> if (ru) "Введите 6-значный код" else "Enter 6-digit code"
                                            password.isBlank() -> if (ru) "Пароль не может состоять только из пробелов" else "Password cannot be only spaces"
                                            password.length !in 12..128 -> if (ru) "Пароль должен содержать 12–128 символов" else "Password must be 12–128 characters"
                                            password != repeatPassword -> if (ru) "Пароли не совпадают" else "Passwords don't match"
                                            else -> null
                                        }
                                        if (localError == null) {
                                            state.confirmPasswordReset(code, password)
                                        }
                                    },
                                    enabled = !state.recoveryBusy,
                                    loading = state.recoveryBusy,
                                    background = ctaColor,
                                )
                                MssSecondaryButton(
                                    text = if (ru) "Изменить почту" else "Change email",
                                    onClick = {
                                        code = ""
                                        password = ""
                                        repeatPassword = ""
                                        localError = null
                                        state.editRecoveryEmail()
                                    },
                                    enabled = !state.recoveryBusy,
                                )
                            }
                        }
                    }

                    else -> {
                        // Exact MSS `WelcomeScreenKt` completion visual (`image_auth_complete_120`, `24sp/32sp`)
                        Column(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp, BiasAlignment.Vertical(-0.4f)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Spacer(Modifier.height(20.dp))
                                Image(
                                    imageVector = WireIcons.AuthComplete,
                                    contentDescription = null,
                                    modifier = Modifier.size(120.dp),
                                )
                                Spacer(Modifier.height(20.dp))
                                WireText(
                                    text = if (ru) "Пароль изменён" else "Password updated",
                                    size = 24.sp,
                                    lineHeight = 32.sp,
                                    weight = FontWeight.Medium,
                                    color = inkColor,
                                    letterSpacing = 0.sp,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(16.dp))
                                WireText(
                                    text = if (ru) {
                                        "Пароль для ${state.recoveryEmail} обновлён. Теперь можно войти."
                                    } else {
                                        "Password for ${state.recoveryEmail} has been updated. You can now sign in."
                                    },
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    color = mutedColor,
                                    letterSpacing = 0.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }

                            MssPrimaryButton(
                                text = if (ru) "Ко входу" else "Back to sign in",
                                onClick = { state.backToLoginScreen() },
                                background = ctaColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// 4. MSS Registration & Profile Onboarding Screen (`auth/common/v.java`
//    + `event_privacy_view.xml` + MSS `ContentCard`)
// =============================================================================

@Composable
fun OnboardingScreen(state: AppState) {
    val ru = state.lang != "en"
    val canvasColor = SiriusColors.Background
    val cardColor = SiriusColors.SurfaceContainerLowest
    val inkColor = SiriusColors.Ink
    val mutedColor = SiriusColors.Muted
    val ctaColor = SiriusColors.Dark
    val accentBlue = SiriusColors.Primary

    val step = state.onboardingStep.coerceIn(0, 4)
    val sectionLabels = listOf(
        if (ru) "Основные данные" else "Basic details",
        if (ru) "Организация" else "Organization",
        if (ru) "Контакты" else "Contacts",
        if (ru) "Интересы и фото" else "Interests & photo",
    )

    var password by rememberSaveable { mutableStateOf("") }
    var repeatPassword by rememberSaveable { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var interestsSheetOpen by remember { mutableStateOf(false) }
    var consentSheetOpen by remember { mutableStateOf(false) }
    var customInterest by remember { mutableStateOf("") }

    var errorShakeTrigger by remember { mutableIntStateOf(0) }
    var lastErrorSeen by remember { mutableStateOf<String?>(null) }

    val activeError = localError ?: state.onboardingError

    LaunchedEffect(activeError) {
        if (!activeError.isNullOrBlank() && activeError != lastErrorSeen) {
            errorShakeTrigger += 1
        }
        lastErrorSeen = activeError
    }

    val pickPhoto = rememberPhotoPicker { picked ->
        if (picked != null) state.uploadAvatar(picked)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
            .statusBarsPadding()
            .imePadding(),
    ) {
        MssAuthTopBar(
            title = if (step < 4) {
                if (ru) "Профиль · ${step + 1}/4" else "Profile · ${step + 1}/4"
            } else {
                if (ru) "Пароль" else "Password"
            },
            inkColor = inkColor,
            ru = ru,
            onBack = { state.onboardingBack() },
        )

        MssAuthContentCard(
            modifier = Modifier.weight(1f),
            outerTopPadding = 1.dp,
            innerTopPadding = 12.dp,
            innerBottomPadding = 12.dp,
        ) {
            MssAnimatedProgressBar(
                progress = (step + 1) / 5f,
                trackColor = SiriusColors.SurfaceDim,
                fillColor = SiriusColors.Primary,
            )
            Spacer(Modifier.height(14.dp))

            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { mssFadeTransition() },
                label = "MssOnboardingStepCrossfade",
            ) { currentStep ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .mssFadeBottom(fadeHeight = 24.dp, surfaceColor = cardColor)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.needsEmailVerificationForOnboarding && (currentStep == 0 || currentStep == 2)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MssShapes.Control)
                                .background(SiriusColors.PrimaryContainer)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = WireIcons.Info,
                                    contentDescription = null,
                                    tint = SiriusColors.Primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                WireText(
                                    text = if (ru) {
                                        "Для завершения входа требуется подтвердить электронную почту одноразовым кодом."
                                    } else {
                                        "Verify your email with a one-time code to finish signing in."
                                    },
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    color = inkColor,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            MssSecondaryButton(
                                text = if (ru) "Подтвердить почту кодом" else "Verify email with code",
                                onClick = {
                                    state.startOnboardingEmailVerification(
                                        state.draftEmail.ifBlank { state.profile?.email.orEmpty() },
                                    )
                                },
                                enabled = !state.onboardingBusy && !state.loginBusy,
                                height = 42.dp,
                            )
                        }
                    } else if (!state.onboardingNotice.isNullOrBlank() && currentStep == 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MssShapes.Control)
                                .background(SiriusColors.PrimaryContainer)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = WireIcons.Info,
                                contentDescription = null,
                                tint = SiriusColors.Primary,
                                modifier = Modifier.size(20.dp),
                            )
                            WireText(
                                text = state.onboardingNotice.orEmpty(),
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = inkColor,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        WireText(
                            text = if (currentStep < 4) {
                                if (ru) "Заполните профиль" else "Complete profile"
                            } else {
                                if (ru) "Установите пароль" else "Set password"
                            },
                            size = 20.sp,
                            lineHeight = 26.sp,
                            weight = FontWeight.Medium,
                            color = inkColor,
                            letterSpacing = 0.sp,
                        )
                        WireText(
                            text = if (currentStep < 4) {
                                sectionLabels[currentStep]
                            } else {
                                if (ru) "Чтобы входить без одноразового кода." else "For quick sign-in without a code."
                            },
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = mutedColor,
                            letterSpacing = 0.sp,
                        )
                    }

                    when (currentStep) {
                        0 -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                MssFlatField(
                                    label = if (ru) "Фамилия" else "Last name",
                                    value = state.draftSurname,
                                    onValueChange = {
                                        state.draftSurname = it
                                        localError = null
                                    },
                                    placeholder = if (ru) "Петрова" else "Petrova",
                                    modifier = Modifier.weight(1f),
                                )
                                MssFlatField(
                                    label = if (ru) "Имя" else "First name",
                                    value = state.draftGivenName,
                                    onValueChange = {
                                        state.draftGivenName = it
                                        localError = null
                                    },
                                    placeholder = if (ru) "Анна" else "Anna",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            MssFlatField(
                                label = if (ru) "Отчество" else "Middle name",
                                value = state.draftPatronymic,
                                onValueChange = { state.draftPatronymic = it },
                                placeholder = if (ru) "Сергеевна" else "Sergeevna",
                            )

                            Spacer(Modifier.height(2.dp))
                            WireText(
                                text = if (ru) "Категория участника" else "Category",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = mutedColor,
                                letterSpacing = 0.sp,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ONBOARDING_CATEGORIES.forEach { category ->
                                    val selected = state.draftCategory == category
                                    val rowBg by animateColorAsState(
                                        targetValue = if (selected) SiriusColors.PrimaryContainer else SiriusColors.SurfaceContainerHigh,
                                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                        label = "OnboardingCategoryBg",
                                    )
                                    val rowBorder by animateColorAsState(
                                        targetValue = if (selected) accentBlue else Color.Transparent,
                                        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
                                        label = "OnboardingCategoryBorder",
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(MssShapes.Control)
                                            .background(rowBg)
                                            .then(
                                                if (rowBorder != Color.Transparent) {
                                                    Modifier.border(1.dp, rowBorder, MssShapes.Control)
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .mssMenuViewPress()
                                            .clickable {
                                                state.draftCategory = category
                                                localError = null
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        WireText(
                                            text = category,
                                            size = 14.sp,
                                            lineHeight = 20.sp,
                                            weight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                            color = inkColor,
                                            letterSpacing = 0.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(if (selected) accentBlue else Color.Transparent)
                                                .border(
                                                    width = 1.5.dp,
                                                    color = if (selected) accentBlue else SiriusColors.Outline,
                                                    shape = CircleShape,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = WireIcons.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (state.onboardingRequiresConsent) {
                                MssEventPrivacyConsentRow(
                                    checked = state.onboardingConsentAccepted,
                                    ru = ru,
                                    onCheckedChange = {
                                        state.onboardingConsentAccepted = it
                                        localError = null
                                    },
                                    onOpenPrivacy = { consentSheetOpen = true },
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }

                        1 -> {
                            MssFlatField(
                                label = if (ru) "Организация" else "Organization",
                                value = state.draftCompany,
                                onValueChange = {
                                    state.draftCompany = it
                                    localError = null
                                },
                                placeholder = "BIOCAD",
                            )
                            MssFlatField(
                                label = if (ru) "Должность или статус" else "Role / Title",
                                value = state.draftPosition,
                                onValueChange = {
                                    state.draftPosition = it
                                    localError = null
                                },
                                placeholder = if (ru) "Руководитель направления" else "Head of R&D",
                            )
                        }

                        2 -> {
                            val verifiedEmail = state.profile?.takeIf { it.emailVerified }?.email.orEmpty()
                            MssFlatField(
                                label = if (ru) "Электронная почта" else "Email",
                                value = if (verifiedEmail.isNotBlank()) verifiedEmail else state.draftEmail,
                                onValueChange = { state.draftEmail = it },
                                placeholder = "name@example.com",
                                keyboardType = KeyboardType.Email,
                                enabled = verifiedEmail.isBlank(),
                            )
                            MssFlatField(
                                label = if (ru) "Телефон" else "Phone",
                                value = state.draftPhone,
                                onValueChange = { state.draftPhone = it.take(40) },
                                placeholder = "+7 (999) 123-45-67",
                                keyboardType = KeyboardType.Phone,
                            )
                        }

                        3 -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MssShapes.Control)
                                    .background(SiriusColors.SurfaceContainerHigh)
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MssAvatar(
                                    name = listOf(state.draftGivenName, state.draftSurname)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" "),
                                    avatarUrl = state.profile?.avatarUrl,
                                    size = 56.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    WireText(
                                        text = if (ru) "Фото профиля" else "Profile photo",
                                        size = 15.sp,
                                        lineHeight = 20.sp,
                                        weight = FontWeight.Medium,
                                        color = inkColor,
                                        letterSpacing = 0.sp,
                                    )
                                    WireText(
                                        text = if (ru) "Поможет участникам узнать вас" else "Helps others recognize you",
                                        size = 12.sp,
                                        lineHeight = 16.sp,
                                        color = mutedColor,
                                        letterSpacing = 0.sp,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                PillButton(
                                    text = if (state.profile?.avatarUrl.isNullOrBlank()) {
                                        if (ru) "Добавить" else "Add"
                                    } else {
                                        if (ru) "Заменить" else "Replace"
                                    },
                                    onClick = pickPhoto,
                                    primary = false,
                                    enabled = !state.avatarUploading,
                                    loading = state.avatarUploading,
                                    height = 38.dp,
                                    horizontalPadding = 12.dp,
                                    fontSize = 13.sp,
                                )
                            }

                            MssFlatField(
                                label = if (ru) "О себе" else "Bio",
                                value = state.draftBio,
                                onValueChange = { state.draftBio = it.take(600) },
                                placeholder = if (ru) "Кратко о вашем опыте и задачах" else "Briefly about your work",
                                singleLine = false,
                            )

                            WireText(
                                text = if (ru) "Интересы" else "Interests",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = mutedColor,
                                letterSpacing = 0.sp,
                            )
                            InterestTagsRow(
                                interests = normalizeInterestTags(state.draftInterests, ru = ru),
                                ru = ru,
                                chipBg = SiriusColors.PrimaryContainer,
                                chipInk = inkColor,
                                addLabel = if (ru) "+ Добавить" else "+ Add",
                                onRemove = { value ->
                                    val removeKey = normalizeInterestTag(value, ru = ru).lowercase().replace('ё', 'е')
                                    state.draftInterests = state.draftInterests.filterNot {
                                        normalizeInterestTag(it, ru = ru).lowercase().replace('ё', 'е') == removeKey
                                    }
                                },
                                onAdd = { interestsSheetOpen = true },
                            )
                        }

                        else -> {
                            MssFlatField(
                                label = if (ru) "Пароль" else "Password",
                                value = password,
                                onValueChange = {
                                    password = it
                                    localError = null
                                },
                                placeholder = if (ru) "12–128 символов" else "12–128 characters",
                                keyboardType = KeyboardType.Password,
                                isPassword = true,
                                enabled = !state.onboardingBusy,
                            )
                            MssFlatField(
                                label = if (ru) "Повторите пароль" else "Confirm password",
                                value = repeatPassword,
                                onValueChange = {
                                    repeatPassword = it
                                    localError = null
                                },
                                placeholder = if (ru) "Повторите пароль" else "Repeat password",
                                keyboardType = KeyboardType.Password,
                                isPassword = true,
                                enabled = !state.onboardingBusy,
                            )
                        }
                    }

                    MssShakeContainer(triggerKey = errorShakeTrigger) {
                        AnimatedVisibility(
                            visible = !activeError.isNullOrBlank(),
                            enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                            exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                        ) {
                            WireText(
                                text = activeError.orEmpty(),
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Danger,
                                letterSpacing = 0.sp,
                            )
                        }
                    }
                }
            }

            // Pinned MSS bottom action stack (`spacedBy(8.dp)`)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (step) {
                    0, 1 -> {
                        MssPrimaryButton(
                            text = if (ru) "Далее" else "Continue",
                            onClick = { state.onboardingNext() },
                            enabled = !state.onboardingBusy,
                            background = ctaColor,
                        )
                    }

                    2 -> {
                        MssPrimaryButton(
                            text = if (ru) "Далее" else "Continue",
                            onClick = { state.onboardingNext() },
                            enabled = !state.onboardingBusy,
                            background = ctaColor,
                        )
                        MssSecondaryButton(
                            text = if (ru) "Пропустить" else "Skip",
                            onClick = { state.onboardingStepNext() },
                            enabled = !state.onboardingBusy,
                        )
                    }

                    3 -> {
                        MssPrimaryButton(
                            text = if (ru) "Далее" else "Continue",
                            onClick = { state.onboardingStepNext() },
                            enabled = !state.onboardingBusy,
                            background = ctaColor,
                        )
                        // P1-42: Skipping step 3 advances without erasing pre-filled/existing bio & interests.
                        MssSecondaryButton(
                            text = if (ru) "Пропустить" else "Skip",
                            onClick = { state.onboardingStepNext() },
                            enabled = !state.onboardingBusy,
                        )
                    }

                    else -> {
                        MssPrimaryButton(
                            text = if (ru) "Установить пароль" else "Set password",
                            onClick = {
                                localError = when {
                                    password.isBlank() -> if (ru) "Пароль не может состоять только из пробелов" else "Password cannot be only spaces"
                                    password.length !in 12..128 -> if (ru) "Пароль должен содержать 12–128 символов" else "Password must be 12–128 characters"
                                    password != repeatPassword -> if (ru) "Пароли не совпадают" else "Passwords don't match"
                                    else -> null
                                }
                                if (localError == null) {
                                    state.finishOnboarding(password)
                                }
                            },
                            enabled = !state.onboardingBusy,
                            loading = state.onboardingBusy,
                            background = ctaColor,
                        )
                        MssSecondaryButton(
                            text = if (ru) "Сделаю это позже" else "Later",
                            onClick = { state.finishOnboarding(null) },
                            enabled = !state.onboardingBusy,
                        )
                    }
                }
            }
        }
    }

    MssBottomSheet(
        visible = interestsSheetOpen,
        onDismiss = { interestsSheetOpen = false },
        title = if (ru) "Добавить интерес" else "Add interest",
        showCloseButton = true,
        useDialog = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MssFlatField(
                    label = "",
                    value = customInterest,
                    onValueChange = { customInterest = it.take(60) },
                    placeholder = if (ru) "Свой интерес" else "Custom topic",
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                PillButton(
                    text = "+",
                    onClick = {
                        val clean = normalizeInterestTag(customInterest.trim(), ru = ru)
                        val cleanKey = clean.lowercase().replace('ё', 'е')
                        val existingKeys = state.draftInterests.map {
                            normalizeInterestTag(it, ru = ru).lowercase().replace('ё', 'е')
                        }.toSet()
                        if (clean.isNotEmpty() && cleanKey !in existingKeys && state.draftInterests.size < 20) {
                            state.draftInterests = normalizeInterestTags(state.draftInterests + clean, ru = ru)
                        }
                        customInterest = ""
                    },
                    enabled = customInterest.isNotBlank(),
                    height = 56.dp,
                    horizontalPadding = 18.dp,
                    fontSize = 18.sp,
                )
            }

            WireText(
                text = if (ru) "Популярные темы" else "Popular topics",
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = mutedColor,
                letterSpacing = 0.sp,
            )
            InterestSuggestionChips(
                selected = normalizeInterestTags(state.draftInterests, ru = ru),
                ru = ru,
                onToggle = { value ->
                    val normalizedValue = normalizeInterestTag(value, ru = ru)
                    val valueKey = normalizedValue.lowercase().replace('ё', 'е')
                    val currentNormalized = normalizeInterestTags(state.draftInterests, ru = ru)
                    val isSelected = currentNormalized.any { it.lowercase().replace('ё', 'е') == valueKey }
                    state.draftInterests = when {
                        isSelected -> currentNormalized.filterNot { it.lowercase().replace('ё', 'е') == valueKey }
                        currentNormalized.size >= 20 -> currentNormalized
                        else -> currentNormalized + normalizedValue
                    }
                },
            )
            Spacer(Modifier.height(4.dp))
            MssPrimaryButton(
                text = if (ru) "Готово" else "Done",
                onClick = { interestsSheetOpen = false },
                background = ctaColor,
            )
            Spacer(Modifier.height(4.dp))
        }
    }

    MssPrivacyPolicySheet(
        visible = consentSheetOpen,
        ru = ru,
        onDismiss = { consentSheetOpen = false },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterestTagsRow(
    interests: List<String>,
    ru: Boolean,
    chipBg: Color,
    chipInk: Color,
    addLabel: String,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        interests.forEach { interest ->
            Row(
                modifier = Modifier
                    .clip(MssShapes.FilterChip)
                    .background(chipBg)
                    .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = normalizeInterestTag(interest, ru = ru),
                    size = 13.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = chipInk,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .mssMenuViewPress()
                        .clickable { onRemove(interest) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.Close,
                        contentDescription = if (ru) "Удалить" else "Remove",
                        tint = chipInk,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        DashedAddButton(text = addLabel, onClick = onAdd)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterestSuggestionChips(
    selected: List<String>,
    ru: Boolean,
    onToggle: (String) -> Unit,
) {
    val localizedCatalog = remember(ru) { normalizeInterestTags(BIOPHARMA_INTERESTS, ru = ru) }
    val selectedKeys = remember(selected, ru) {
        selected.map { normalizeInterestTag(it, ru = ru).lowercase().replace('ё', 'е') }.toSet()
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        localizedCatalog.forEach { item ->
            WireChip(
                text = item,
                selected = item.lowercase().replace('ё', 'е') in selectedKeys,
                onClick = { onToggle(item) },
            )
        }
    }
}
