package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.OtpVerifyStatus
import ru.siriusbiotech.app.data.formatPhoneStorage
import ru.siriusbiotech.app.data.parsePhoneParts
import ru.siriusbiotech.app.rememberPhotoPicker
import ru.siriusbiotech.app.data.BIOPHARMA_INTERESTS
import ru.siriusbiotech.app.data.ONBOARDING_CATEGORIES
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DashedAddButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.PhoneNumberFields
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.appTween
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireCheckbox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.onboardingGradientColors
import ru.siriusbiotech.app.design.brandGradientMesh
import ru.siriusbiotech.app.design.rememberImeMirrorModifier
import ru.siriusbiotech.app.design.WireText

@Composable
fun OtpScreen(state: AppState) {
    var code by rememberSaveable { mutableStateOf("") }
    var secondsLeft by rememberSaveable { mutableStateOf(60) }
    var resendTick by remember { mutableStateOf(0) }
    var otpFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val otpStatus = state.otpVerifyStatus
    val busy = state.loginBusy || otpStatus == OtpVerifyStatus.Verifying
    val inputEnabled = !busy && otpStatus != OtpVerifyStatus.Success
    val successColor = Color(0xFF39D98A)
    val errorColor = Color(0xFFFF6B6B)
    val highlightColor = if (otpStatus == OtpVerifyStatus.Success) successColor else errorColor
    val cellHighlights = remember { List(6) { mutableStateOf(false) } }
    val imeMirrorModifier = rememberImeMirrorModifier(
        value = code,
        isPassword = false,
        focused = otpFocused,
        label = "Код подтверждения",
        placeholder = "— — — — — —",
        onDark = true,
        singleLine = true,
    )

    LaunchedEffect(otpStatus, state.otpFailureNonce) {
        when (otpStatus) {
            OtpVerifyStatus.Success -> {
                cellHighlights.forEach { it.value = false }
                delay(24)
                for (index in 0 until 6) {
                    cellHighlights[index].value = true
                    delay(32)
                }
                delay(130)
                state.completeOtpSuccess()
            }
            OtpVerifyStatus.Error -> {
                cellHighlights.forEach { it.value = false }
                delay(16)
                for (index in 0 until 6) {
                    cellHighlights[index].value = true
                    delay(32)
                }
            }
            else -> cellHighlights.forEach { it.value = false }
        }
    }

    LaunchedEffect(resendTick) {
        secondsLeft = 60
        while (secondsLeft > 0) {
            delay(1000)
            secondsLeft -= 1
        }
    }
    LaunchedEffect(Unit) {
        delay(250)
        runCatching { focusRequester.requestFocus() }
    }

    Column(Modifier.fillMaxSize().brandGradientMesh()) {
        DetailTopBar(title = "Подтверждение", onBack = { state.backToLoginScreen() }, onDark = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText(
                text = "Введите код",
                size = 25.sp,
                lineHeight = 29.sp,
                weight = FontWeight.Bold,
                color = Color.White,
                letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(7.dp))
            WireText(
                text = "Мы отправили 6-значный код на ${state.otpContact.ifBlank { "вашу почту" }}. Он действует 10 минут.",
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.88f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth()) {
                BasicTextField(
                    value = code,
                    onValueChange = { value ->
                        state.clearOtpVerification()
                        code = value.filter { it.isDigit() }.take(6)
                    },
                    modifier = Modifier
                        .size(1.dp)
                        .alpha(0f)
                        .focusRequester(focusRequester)
                        .onFocusChanged { otpFocused = it.isFocused }
                        .then(imeMirrorModifier),
                    enabled = inputEnabled,
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = AppFontFamily, fontSize = 1.sp, color = Color.Transparent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    cursorBrush = SolidColor(Color.Transparent),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    repeat(6) { index ->
                        val digit = code.getOrNull(index)?.toString().orEmpty()
                        val focused = inputEnabled && index == code.length.coerceAtMost(5)
                        val shape = SiriusShape
                        val highlighted = cellHighlights[index].value
                        val borderColor by animateColorAsState(
                            targetValue = when {
                                highlighted -> highlightColor
                                focused -> Color.White
                                digit.isNotEmpty() -> Color.White.copy(alpha = 0.55f)
                                else -> Color.White.copy(alpha = 0.45f)
                            },
                            animationSpec = appTween(durationMillis = 120),
                            label = "otpCellBorder",
                        )
                        val borderWidth by animateDpAsState(
                            targetValue = if (highlighted || focused) 2.dp else 1.5.dp,
                            animationSpec = appTween(durationMillis = 120),
                            label = "otpCellBorderWidth",
                        )
                        val cellFill by animateColorAsState(
                            targetValue = if (digit.isNotEmpty()) Color.White.copy(alpha = 0.97f) else Color.White.copy(alpha = 0.14f),
                            animationSpec = appTween(durationMillis = 150),
                            label = "otpCellFill",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(shape)
                                .background(cellFill)
                                .border(borderWidth, borderColor, shape)
                                .clickable(enabled = inputEnabled) {
                                    runCatching { focusRequester.requestFocus() }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedContent(
                                targetState = digit,
                                transitionSpec = {
                                    (fadeIn(appTween(durationMillis = 140)) +
                                        scaleIn(appTween(durationMillis = 140), initialScale = 0.72f)) togetherWith
                                        fadeOut(appTween(durationMillis = 90))
                                },
                                label = "otpDigit",
                            ) { currentDigit ->
                                if (currentDigit.isNotEmpty()) {
                                    WireText(
                                        currentDigit,
                                        size = 19.sp,
                                        lineHeight = 22.sp,
                                        weight = FontWeight.Bold,
                                        color = Color(0xFF1F2A2C),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                if (secondsLeft > 0) {
                    WireText(
                        text = "Повторно через $secondsLeft с",
                        size = 12.sp,
                        lineHeight = 15.sp,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .clip(SiriusShape)
                            .clickable(enabled = inputEnabled) {
                                resendTick += 1
                                state.resendOtpCode()
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        WireText(
                            text = "Отправить код",
                            size = 12.sp,
                            lineHeight = 15.sp,
                            weight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
            if (!state.loginError.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                WireText(
                    text = state.loginError.orEmpty(),
                    size = 12.5.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = Color(0xFFFFD8D8),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(18.dp))
            SiriusButton(
                text = "Подтвердить",
                onClick = { state.verifyOtp(code) },
                enabled = code.length == 6 && !busy && otpStatus != OtpVerifyStatus.Success,
                loading = busy,
                height = 52.dp,
                onDark = true,
            )
            Spacer(Modifier.height(10.dp))
            WireText(
                text = "Нет письма? Проверьте «Спам» или напишите организатору.",
                size = 12.sp,
                lineHeight = 16.sp,
                color = Color.White.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun NoAccessScreen(state: AppState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .brandGradientMesh(),
    ) {
        DetailTopBar(title = "Нет доступа", onBack = { state.backToLoginScreen() }, onDark = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 17.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(58.dp))
            WireText(":(", size = 34.sp, lineHeight = 36.sp, weight = FontWeight.ExtraBold, color = Color.White)
            Spacer(Modifier.height(14.dp))
            WireText(
                text = "Участник не найден",
                size = 22.sp,
                lineHeight = 27.sp,
                weight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            WireText(
                text = "Проверьте написание почты. Если вы регистрировались на Саммит, но доступ ещё не открыт, напишите организаторам: support@example.ru",
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.88f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            SiriusButton(
                text = "Назад ко входу",
                onClick = { state.backToLoginScreen() },
                height = 52.dp,
                onDark = true,
            )
        }
    }
}

@Composable
fun RecoveryScreen(state: AppState) {
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeatPassword by rememberSaveable { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val stage = state.recoveryStage.coerceIn(0, 2)

    BoxWithConstraints(Modifier.fillMaxSize().siriusBackground()) {
        val compact = maxWidth < 340.dp
        Column(Modifier.fillMaxSize()) {
            DetailTopBar(title = "Восстановление доступа", onBack = { state.backToLoginScreen() })
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 17.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                WireText(
                    text = if (stage == 2) "Пароль изменён" else "Восстановите пароль",
                    size = if (compact) 22.sp else 25.sp,
                    lineHeight = 29.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                )
                Spacer(Modifier.height(8.dp))
                WireText(
                    text = when (stage) {
                        0 -> "Отправим код на почту, указанную при регистрации."
                        1 -> "Введите код из письма и придумайте новый пароль."
                        else -> "Теперь можно войти с почтой и новым паролем."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
                Spacer(Modifier.height(18.dp))
                when (stage) {
                    0 -> {
                        SiriusTextField(
                            label = "Электронная почта",
                            value = email,
                            onValueChange = { email = it; localError = null },
                            placeholder = "name@example.com",
                            keyboardType = KeyboardType.Email,
                        )
                    }
                    1 -> {
                        WireText(
                            text = "Код отправлен на ${state.recoveryContact}",
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.TealDark,
                        )
                        Spacer(Modifier.height(12.dp))
                        SiriusTextField(
                            label = "Код из письма",
                            value = code,
                            onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6); localError = null },
                            placeholder = "6 цифр",
                            keyboardType = KeyboardType.NumberPassword,
                        )
                        Spacer(Modifier.height(12.dp))
                        SiriusTextField(
                            label = "Новый пароль",
                            value = password,
                            onValueChange = { password = it; localError = null },
                            placeholder = "12–128 символов",
                            keyboardType = KeyboardType.Password,
                            isPassword = true,
                        )
                        Spacer(Modifier.height(12.dp))
                        SiriusTextField(
                            label = "Повторите пароль",
                            value = repeatPassword,
                            onValueChange = { repeatPassword = it; localError = null },
                            placeholder = "Повторите пароль",
                            keyboardType = KeyboardType.Password,
                            isPassword = true,
                        )
                    }
                    else -> {
                        AppCard(
                            background = SiriusColors.TealTint,
                            borderColor = Color(0xFFBFDCDC),
                            padding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                        ) {
                            WireText("Доступ восстановлен", size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.TealDark)
                            WireText(
                                text = "Пароль для ${state.recoveryEmail} обновлён. Войдите с почтой и новым паролем.",
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Ink,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                val error = localError ?: state.recoveryError
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    WireText(error, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
                }
                Spacer(Modifier.height(18.dp))
                when (stage) {
                    0 -> {
                        SiriusButton(
                            text = "Получить код",
                            onClick = {
                                localError = if (email.isBlank() || '@' !in email) "Введите почту, указанную при регистрации" else null
                                if (localError == null) state.requestPasswordReset(email)
                            },
                            enabled = !state.recoveryBusy,
                            loading = state.recoveryBusy,
                            height = 52.dp,
                        )
                    }
                    1 -> {
                        SiriusButton(
                            text = "Сохранить пароль",
                            onClick = {
                                localError = when {
                                    code.length != 6 -> "Введите 6-значный код из письма"
                                    password.length < 12 -> "Пароль должен содержать 12–128 символов"
                                    password != repeatPassword -> "Пароли не совпадают"
                                    else -> null
                                }
                                if (localError == null) state.confirmPasswordReset(code, password)
                            },
                            enabled = !state.recoveryBusy,
                            loading = state.recoveryBusy,
                            height = 52.dp,
                        )
                        CenteredTextLink("Изменить почту", onClick = {
                            code = ""
                            password = ""
                            repeatPassword = ""
                            localError = null
                            state.editRecoveryEmail()
                        })
                    }
                    else -> {
                        SiriusButton(
                            text = "Ко входу",
                            onClick = { state.backToLoginScreen() },
                            height = 52.dp,
                        )
                    }
                }
                if (stage != 2) {
                    Spacer(Modifier.height(8.dp))
                    SiriusButton(
                        text = "Назад",
                        onClick = { state.backToLoginScreen() },
                        kind = SiriusButtonKind.Secondary,
                        height = 50.dp,
                        enabled = !state.recoveryBusy,
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun OnboardingTopBar(stepLabel: String?, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 17.dp, end = 17.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(SiriusShape)
                .background(Color.White.copy(alpha = 0.14f))
                .border(1.5.dp, Color.White.copy(alpha = 0.38f), SiriusShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            WireText("←", size = 20.sp, lineHeight = 22.sp, color = Color.White, softWrap = false)
        }
        if (stepLabel != null) {
            Spacer(Modifier.width(12.dp))
            WireText(
                text = stepLabel.uppercase(),
                size = 11.5.sp,
                lineHeight = 14.sp,
                weight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.86f),
                letterSpacing = 0.4.sp,
            )
        }
    }
}

@Composable
fun OnboardingScreen(state: AppState) {
    val step = state.onboardingStep.coerceIn(0, 4)
    val sectionLabels = listOf(
        "Основные данные",
        "Сведения об организации",
        "Контакты для связи",
        "Интересы и фото",
    )
    var password by rememberSaveable { mutableStateOf("") }
    var repeatPassword by rememberSaveable { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var interestsSheetOpen by remember { mutableStateOf(false) }
    var customInterest by remember { mutableStateOf("") }
    val pickPhoto = rememberPhotoPicker { picked ->
        if (picked != null) state.uploadAvatar(picked) else state.showPhotoPickFailed()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .brandGradientMesh(
                colors = onboardingGradientColors(step + 1),
                meshAlpha = 0.075f,
                meshVariant = step + 1,
                animateBackground = true,
            ),
    ) {
        OnboardingTopBar(
            stepLabel = if (step < 4) "Шаг ${step + 1} из 4" else null,
            onBack = { state.onboardingBack() },
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 340.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 17.dp),
            ) {
                Spacer(Modifier.height(2.dp))
                WireText(
                    text = if (step < 4) "Заполните профиль" else "Установите пароль",
                    size = if (compact) 23.sp else 26.sp,
                    lineHeight = if (compact) 27.sp else 30.sp,
                    weight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(5.dp))
                WireText(
                    text = if (step < 4) sectionLabels[step] else "Так можно будет входить без кода из письма.",
                    size = 14.sp,
                    lineHeight = 19.sp,
                    weight = if (step < 4) FontWeight.SemiBold else FontWeight.Normal,
                    color = Color.White.copy(alpha = if (step < 4) 0.94f else 0.8f),
                )
                Spacer(Modifier.height(14.dp))

                when (step) {
                    0 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            SiriusTextField(
                                label = "Фамилия",
                                value = state.draftSurname,
                                onValueChange = { state.draftSurname = it; localError = null },
                                placeholder = "Петрова",
                                onDark = true,
                                modifier = Modifier.weight(1f),
                            )
                            SiriusTextField(
                                label = "Имя",
                                value = state.draftGivenName,
                                onValueChange = { state.draftGivenName = it; localError = null },
                                placeholder = "Анна",
                                onDark = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        SiriusTextField(
                            label = "Отчество",
                            value = state.draftPatronymic,
                            onValueChange = { state.draftPatronymic = it },
                            placeholder = "Сергеевна",
                            onDark = true,
                        )
                        Spacer(Modifier.height(14.dp))
                        WireText("Категория участника", size = 12.5.sp, lineHeight = 16.sp, weight = FontWeight.Medium, color = Color.White.copy(alpha = 0.94f))
                        Spacer(Modifier.height(7.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ONBOARDING_CATEGORIES.forEach { category ->
                                val selected = state.draftCategory == category
                                val shape = SiriusShape
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(shape)
                                        .background(if (selected) SiriusColors.TealTint else SiriusColors.Surface)
                                        .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.Line, shape)
                                        .clickable {
                                            state.draftCategory = category
                                            localError = null
                                        }
                                        .padding(horizontal = 14.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    WireText(
                                        text = category,
                                        size = 13.5.sp,
                                        lineHeight = 18.sp,
                                        weight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = SiriusColors.Ink,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(SiriusShape)
                                            .background(if (selected) SiriusColors.TealDark else SiriusColors.Surface)
                                            .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.LineStrong, SiriusShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = WireIcons.Check,
                                                contentDescription = "Выбрано",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (state.onboardingRequiresConsent) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SiriusShape)
                                    .clickable {
                                        state.onboardingConsentAccepted = !state.onboardingConsentAccepted
                                        localError = null
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WireCheckbox(
                                    checked = state.onboardingConsentAccepted,
                                    onCheckedChange = {
                                        state.onboardingConsentAccepted = it
                                        localError = null
                                    },
                                    onDark = true,
                                )
                                Spacer(Modifier.width(10.dp))
                                WireText(
                                    text = "Я согласен на обработку персональных данных",
                                    size = 12.5.sp,
                                    lineHeight = 17.sp,
                                    weight = FontWeight.Medium,
                                    color = Color.White.copy(alpha = 0.92f),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    1 -> {
                        SiriusTextField(
                            label = "Организация",
                            value = state.draftCompany,
                            onValueChange = { state.draftCompany = it; localError = null },
                            placeholder = "BIOCAD",
                            onDark = true,
                        )
                        Spacer(Modifier.height(10.dp))
                        SiriusTextField(
                            label = "Должность или статус",
                            value = state.draftPosition,
                            onValueChange = { state.draftPosition = it; localError = null },
                            placeholder = "Руководитель направления",
                            onDark = true,
                        )
                    }
                    2 -> {
                        SiriusTextField(
                            label = "Электронная почта",
                            value = state.profile?.email.orEmpty(),
                            onValueChange = {},
                            placeholder = "Почта подтверждена",
                            onDark = true,
                            enabled = false,
                        )
                        Spacer(Modifier.height(10.dp))
                        val initialPhone = remember { parsePhoneParts(state.draftPhone) }
                        var phoneCountry by remember { mutableStateOf(initialPhone.countryCode) }
                        var phoneNational by remember { mutableStateOf(initialPhone.nationalDigits) }
                        PhoneNumberFields(
                            countryCode = phoneCountry,
                            nationalDigits = phoneNational,
                            onCountryChange = { next ->
                                phoneCountry = next
                                state.draftPhone = formatPhoneStorage(next, phoneNational)
                                localError = null
                            },
                            onNationalDigitsChange = { next ->
                                phoneNational = next
                                state.draftPhone = formatPhoneStorage(phoneCountry, next)
                                localError = null
                            },
                            label = "Телефон",
                            onDark = true,
                            compact = compact,
                        )
                    }
                    3 -> {
                        AppCard(padding = androidx.compose.foundation.layout.PaddingValues(13.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RemotePhoto(url = state.profile?.avatarUrl, size = if (compact) 48.dp else 54.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    WireText(
                                        text = "Фото профиля",
                                        size = 14.5.sp,
                                        lineHeight = 18.sp,
                                        weight = FontWeight.Bold,
                                        color = SiriusColors.Ink,
                                    )
                                    WireText(
                                        text = "Поможет участникам узнать вас",
                                        size = 12.sp,
                                        lineHeight = 15.sp,
                                        color = SiriusColors.Muted,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                PillButton(
                                    text = if (state.profile?.avatarUrl.isNullOrBlank()) "Добавить" else "Заменить",
                                    onClick = pickPhoto,
                                    primary = false,
                                    enabled = !state.avatarUploading,
                                    loading = state.avatarUploading,
                                    height = 36.dp,
                                    horizontalPadding = 11.dp,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        WireText("О себе", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        SiriusTextField(
                            label = "",
                            value = state.draftBio,
                            onValueChange = { state.draftBio = it.take(600) },
                            placeholder = "Расскажите о своём опыте и интересах",
                            onDark = true,
                            singleLine = false,
                        )
                        Spacer(Modifier.height(16.dp))
                        WireText("Интересы", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(9.dp))
                        InterestTagsRow(
                            interests = state.draftInterests,
                            onRemove = { value -> state.draftInterests = state.draftInterests - value },
                            onAdd = { interestsSheetOpen = true },
                            onDark = true,
                        )
                    }
                    else -> {
                        SiriusTextField(
                            label = "Пароль",
                            value = password,
                            onValueChange = { password = it; localError = null },
                            placeholder = "12–128 символов",
                            onDark = true,
                            keyboardType = KeyboardType.Password,
                            isPassword = true,
                        )
                        Spacer(Modifier.height(10.dp))
                        SiriusTextField(
                            label = "Повторите пароль",
                            value = repeatPassword,
                            onValueChange = { repeatPassword = it; localError = null },
                            placeholder = "Повторите пароль",
                            onDark = true,
                            keyboardType = KeyboardType.Password,
                            isPassword = true,
                        )
                    }
                }

                val error = localError ?: state.onboardingError
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    WireText(error, size = 12.5.sp, lineHeight = 17.sp, weight = FontWeight.Medium, color = Color(0xFFFFD8D8))
                }
                Spacer(Modifier.height(16.dp))
                when (step) {
                    0, 1, 2 -> {
                        SiriusButton(
                            text = "Далее",
                            onClick = { state.onboardingNext() },
                            enabled = !state.onboardingBusy,
                            height = 52.dp,
                            onDark = true,
                        )
                        if (step == 2) {
                            CenteredTextLink("Пропустить", onDark = true, onClick = { state.onboardingStepNext() })
                        }
                    }
                    3 -> {
                        SiriusButton(
                            text = "Далее",
                            onClick = { state.onboardingStepNext() },
                            enabled = !state.onboardingBusy,
                            height = 52.dp,
                            onDark = true,
                        )
                        CenteredTextLink(
                            text = "Пропустить",
                            onDark = true,
                            onClick = {
                                state.draftBio = ""
                                state.draftInterests = emptyList()
                                state.onboardingStepNext()
                            },
                        )
                    }
                    else -> {
                        SiriusButton(
                            text = "Установить пароль",
                            onClick = {
                                localError = when {
                                    password.length < 12 -> "Пароль должен содержать 12–128 символов"
                                    password != repeatPassword -> "Пароли не совпадают"
                                    else -> null
                                }
                                if (localError == null) state.finishOnboarding(password)
                            },
                            enabled = !state.onboardingBusy,
                            loading = state.onboardingBusy,
                            height = 52.dp,
                            onDark = true,
                        )
                        CenteredTextLink("Позже", onDark = true, onClick = { state.finishOnboarding(null) })
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    if (interestsSheetOpen) {
        WireBottomSheet(onDismiss = { interestsSheetOpen = false }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    WireText("Добавить интерес", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                    WireText(
                        text = "Выберите из подборки или введите свой",
                        size = 12.5.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                CloseButton(onClick = { interestsSheetOpen = false })
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SiriusTextField(
                    label = "",
                    value = customInterest,
                    onValueChange = { customInterest = it.take(60) },
                    placeholder = "Свой интерес",
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                PillButton(
                    text = "+",
                    onClick = {
                        val clean = customInterest.trim()
                        if (clean.isNotEmpty() && clean !in state.draftInterests && state.draftInterests.size < 20) {
                            state.draftInterests = state.draftInterests + clean
                        }
                        customInterest = ""
                    },
                    enabled = customInterest.isNotBlank(),
                    height = 50.dp,
                    horizontalPadding = 16.dp,
                    fontSize = 18.sp,
                )
            }
            Spacer(Modifier.height(14.dp))
            WireText("Популярные темы", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(8.dp))
            InterestSuggestionChips(
                selected = state.draftInterests,
                onToggle = { value ->
                    state.draftInterests = when {
                        value in state.draftInterests -> state.draftInterests - value
                        state.draftInterests.size >= 20 -> state.draftInterests
                        else -> state.draftInterests + value
                    }
                },
            )
            Spacer(Modifier.height(16.dp))
            SiriusButton(
                text = "Готово",
                onClick = { interestsSheetOpen = false },
                height = 50.dp,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun InterestTagsRow(
    interests: List<String>,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
    onDark: Boolean = false,
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        interests.forEach { interest ->
            val shape = SiriusShape
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(SiriusColors.TealTint)
                    .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(interest, size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.TealDeep, maxLines = 1)
                Spacer(Modifier.width(5.dp))
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(SiriusShape)
                        .clickable { onRemove(interest) },
                    contentAlignment = Alignment.Center,
                ) {
                    WireText("×", size = 16.sp, lineHeight = 17.sp, color = SiriusColors.TealDeep, softWrap = false)
                }
            }
        }
        DashedAddButton(text = "+ Добавить", onClick = onAdd, onDark = onDark)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun InterestSuggestionChips(
    selected: List<String>,
    onToggle: (String) -> Unit,
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        BIOPHARMA_INTERESTS.forEach { item ->
            WireChip(
                text = item,
                selected = item in selected,
                onClick = { onToggle(item) },
            )
        }
    }
}

@Composable
private fun CenteredTextLink(text: String, onClick: () -> Unit, onDark: Boolean = false) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SiriusShape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 13.5.sp,
            lineHeight = 17.sp,
            weight = FontWeight.SemiBold,
            color = if (onDark) Color.White else SiriusColors.Accent,
            textAlign = TextAlign.Center,
        )
    }
}
