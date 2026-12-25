package ru.siriusbiotech.app.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.AppFontFamily
import ru.siriusbiotech.app.FederalLogo
import ru.siriusbiotech.app.UniversityLogo
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.LoginMethod
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireCheckbox
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.brandGradientMesh

@Composable
fun WelcomeScreen(state: AppState) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Surface),
    ) {
        val compact = maxWidth < 340.dp
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.52f)
                    .brandGradientMesh(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(
                            start = if (compact) 18.dp else 22.dp,
                            end = if (compact) 18.dp else 22.dp,
                            top = if (compact) 10.dp else 14.dp,
                            bottom = if (compact) 20.dp else 26.dp,
                        ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        FederalLogo(width = if (compact) 132.dp else 156.dp)
                        UniversityLogo(width = if (compact) 114.dp else 134.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    val titleSize = if (compact) 36.sp else 45.sp
                    WelcomeTitleLine("Сириус", titleSize)
                    Row(verticalAlignment = Alignment.Bottom) {
                        WelcomeTitleLine("БИОТЕХ", titleSize)
                        Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
                        WireText(
                            text = "2027",
                            size = titleSize,
                            lineHeight = (titleSize.value * 0.96f).sp,
                            weight = FontWeight.Light,
                            color = Color.White,
                            letterSpacing = (-0.6).sp,
                            softWrap = false,
                            modifier = Modifier.drawBehind {
                                val stroke = 1.5.dp.toPx()
                                val lineY = size.height - 3.dp.toPx()
                                drawLine(
                                    color = Color.White.copy(alpha = 0.94f),
                                    start = Offset(0f, lineY),
                                    end = Offset(size.width, lineY),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                            },
                        )
                    }
                    WireText(
                        text = "Саммит разработчиков\nлекарственных препаратов",
                        size = if (compact) 15.sp else 17.sp,
                        lineHeight = if (compact) 21.sp else 23.5.sp,
                        weight = FontWeight.Medium,
                        color = Color.White,
                        letterSpacing = 0.22.sp,
                        modifier = Modifier.padding(top = 16.dp).widthIn(max = 310.dp),
                    )
                    WireText(
                        text = "17–21 мая 2027",
                        size = if (compact) 13.sp else 14.sp,
                        lineHeight = if (compact) 17.sp else 18.5.sp,
                        weight = FontWeight.Normal,
                        color = Color.White.copy(alpha = 0.82f),
                        letterSpacing = 0.45.sp,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.48f)
                    .background(SiriusColors.Surface)
                    .navigationBarsPadding()
                    .padding(
                        start = if (compact) 18.dp else 22.dp,
                        end = if (compact) 18.dp else 22.dp,
                        top = if (compact) 19.dp else 23.dp,
                        bottom = if (compact) 38.dp else 44.dp,
                    ),
            ) {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(if (compact) 13.dp else 16.dp)) {
                    WelcomeFeature("Ищите новые связи и партнерства", compact)
                    WelcomeFeature("Назначайте встречи", compact)
                    WelcomeFeature("Общайтесь!", compact)
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(SiriusShape)
                        .background(SiriusColors.TealDark)
                        .clickable { state.showLogin() },
                    contentAlignment = Alignment.Center,
                ) {
                    WireText("Войти в аккаунт", size = 15.sp, lineHeight = 19.sp, weight = FontWeight.Bold, color = Color.White)
                }
                Spacer(Modifier.height(7.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .clickable { state.enterGuest() }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        text = "Продолжить без входа",
                        size = if (compact) 13.5.sp else 14.5.sp,
                        lineHeight = 18.5.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.TealDark,
                        letterSpacing = 0.2.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeTitleLine(text: String, size: androidx.compose.ui.unit.TextUnit) {
    WireText(
        text = text,
        size = size,
        lineHeight = (size.value * 0.96f).sp,
        weight = FontWeight.ExtraBold,
        color = Color.White,
        letterSpacing = (-1.2).sp,
        softWrap = false,
    )
}

@Composable
private fun WelcomeFeature(text: String, compact: Boolean) {
    WireText(
        text = text,
        size = if (compact) 15.5.sp else 17.5.sp,
        lineHeight = if (compact) 20.5.sp else 23.5.sp,
        weight = FontWeight.Medium,
        color = SiriusColors.TealDark,
        letterSpacing = 0.31.sp,
    )
}

@Composable
fun SplashScreen(progress: Float = 0f) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "splashProgress",
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .brandGradientMesh(),
    ) {
        val compact = maxWidth < 340.dp
        val titleGap = maxHeight * 0.15f
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(top = 28.dp, bottom = 30.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                FederalLogo(width = if (compact) 100.dp else 118.dp)
                UniversityLogo(width = if (compact) 86.dp else 100.dp)
            }
            Spacer(Modifier.height(titleGap))
            val titleSize = if (compact) 36.sp else 46.sp
            val titleLine = (titleSize.value * 0.94f).sp
            WireText(
                text = "Сириус",
                size = titleSize,
                lineHeight = titleLine,
                weight = FontWeight.ExtraBold,
                color = Color.White,
                letterSpacing = (-1.2).sp,
                softWrap = false,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                WireText(
                    text = "БИОТЕХ",
                    size = titleSize,
                    lineHeight = titleLine,
                    weight = FontWeight.ExtraBold,
                    color = Color.White,
                    letterSpacing = (-1.2).sp,
                    softWrap = false,
                )
                Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
                WireText(
                    text = "2027",
                    size = titleSize,
                    lineHeight = titleLine,
                    weight = FontWeight.Light,
                    color = Color.White,
                    letterSpacing = (-0.5).sp,
                    softWrap = false,
                )
            }
            WireText(
                text = "Саммит разработчиков\nлекарственных препаратов",
                size = if (compact) 14.sp else 15.5.sp,
                lineHeight = if (compact) 18.5.sp else 20.5.sp,
                weight = FontWeight.Normal,
                color = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.padding(top = 15.dp).widthIn(max = 310.dp),
            )
            Column(modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
                WireText(
                    text = "17–21 МАЯ",
                    size = if (compact) 20.sp else 23.sp,
                    lineHeight = if (compact) 24.sp else 27.sp,
                    weight = FontWeight.Light,
                    color = Color.White,
                    letterSpacing = 0.4.sp,
                )
                Spacer(Modifier.height(9.dp))
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(Color.White.copy(alpha = 0.92f)))
            }
            WireText(
                text = "Добро пожаловать!",
                size = if (compact) 20.sp else 23.sp,
                lineHeight = if (compact) 25.sp else 28.5.sp,
                weight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.96f),
                letterSpacing = 0.2.sp,
                modifier = Modifier.padding(top = if (compact) 14.dp else 16.dp),
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(SiriusShape)
                    .background(Color.White.copy(alpha = 0.22f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .height(4.dp)
                        .clip(SiriusShape)
                        .background(Color.White),
                )
            }
            WireText(
                text = "Загрузка приложения",
                size = 11.5.sp,
                lineHeight = 15.sp,
                color = Color.White.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 13.dp),
            )
        }
    }
}

@Composable
fun LoginScreen(state: AppState) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var participantCode by rememberSaveable { mutableStateOf("") }
    var consentChecked by rememberSaveable { mutableStateOf(false) }
    var showConsent by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    val selectedIndex = LoginMethod.entries.indexOf(state.loginMethod)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .brandGradientMesh(),
    ) {
        val compact = maxWidth < 340.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 17.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            val titleSize = if (compact) 21.sp else 24.sp
            WireText(
                text = "Вход в аккаунт саммита",
                size = titleSize,
                lineHeight = (titleSize.value * 1.08f).sp,
                weight = FontWeight.ExtraBold,
                color = Color.White,
                letterSpacing = if (compact) 0.22.sp else 0.35.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(22.dp))
            SegmentedTabs(
                options = if (compact) {
                    listOf("По коду", "По паролю", "Участник")
                } else {
                    LoginMethod.entries.map { it.label }
                },
                selectedIndex = selectedIndex,
                onSelect = { state.selectLoginMethod(LoginMethod.entries[it]) },
                onDark = true,
            )

            when (state.loginMethod) {
                LoginMethod.EmailCode -> {
                    Spacer(Modifier.height(18.dp))
                    WireText(
                        text = "Введите почту, указанную при регистрации, и мы отправим код подтверждения.",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.95f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    SiriusTextField(
                        label = "Электронная почта",
                        value = email,
                        onValueChange = {
                            email = it
                            state.forgetLoginError()
                        },
                        placeholder = "name@example.com",
                        keyboardType = KeyboardType.Email,
                        onDark = true,
                    )
                    ConsentRow(
                        checked = consentChecked,
                        onCheckedChange = { consentChecked = it },
                        onOpenConsent = { showConsent = true },
                        onDark = true,
                    )
                    SiriusButton(
                        text = "Получить код",
                        onClick = { state.startEmailCode(email) },
                        enabled = email.isNotBlank() && '@' in email && consentChecked && !state.loginBusy,
                        loading = state.loginBusy,
                        onDark = true,
                    )
                    if (state.authCandidates.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        WireText(
                            text = "Найдено несколько участников, выберите себя",
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.9f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.authCandidates.forEach { candidate ->
                                AppCard(
                                    onClick = { state.chooseAuthCandidate(candidate) },
                                    padding = PaddingValues(13.dp),
                                ) {
                                    WireText(
                                        text = candidate.name,
                                        size = 14.5.sp,
                                        lineHeight = 18.sp,
                                        weight = FontWeight.Bold,
                                        color = SiriusColors.Ink,
                                    )
                                    if (candidate.contact.isNotBlank()) {
                                        WireText(
                                            text = candidate.contact,
                                            size = 12.sp,
                                            lineHeight = 15.sp,
                                            color = SiriusColors.Muted,
                                            modifier = Modifier.padding(top = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!state.loginError.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        WireText(
                            text = state.loginError.orEmpty(),
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = Color(0xFFFFD8D8),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    LoginLink("Продолжить без входа", topPadding = 6.dp, onDark = true, onClick = { state.enterGuest() })
                }

                LoginMethod.Password -> {
                    Spacer(Modifier.height(18.dp))
                    WireText(
                        text = "Введите почту и пароль, чтобы войти в аккаунт.",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.95f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    SiriusTextField(
                        label = "Электронная почта",
                        value = email,
                        onValueChange = {
                            email = it
                            state.forgetLoginError()
                        },
                        placeholder = "name@example.com",
                        keyboardType = KeyboardType.Email,
                        onDark = true,
                    )
                    Spacer(Modifier.height(12.dp))
                    SiriusTextField(
                        label = "Пароль",
                        value = password,
                        onValueChange = {
                            password = it
                            state.forgetLoginError()
                        },
                        placeholder = "Ваш пароль",
                        keyboardType = KeyboardType.Password,
                        isPassword = true,
                        onDark = true,
                    )
                    Spacer(Modifier.height(18.dp))
                    SiriusButton(
                        text = "Войти",
                        onClick = { state.passwordLogin(email, password) },
                        enabled = email.isNotBlank() && password.isNotBlank() && !state.loginBusy,
                        loading = state.loginBusy,
                        onDark = true,
                    )
                    if (!state.loginError.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        WireText(
                            text = state.loginError.orEmpty(),
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = Color(0xFFFFD8D8),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    LoginLink("Забыли пароль?", topPadding = 6.dp, onDark = true, onClick = { state.openRecovery() })
                }

                LoginMethod.ParticipantCode -> {
                    Spacer(Modifier.height(18.dp))
                    WireText(
                        text = "Введите шестизначный код, который выдал организатор. Этот способ временный, для работы с demo backend.",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.95f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(18.dp))
                    SiriusTextField(
                        label = "Код участника",
                        value = participantCode,
                        onValueChange = { value ->
                            participantCode = value.filter { it.isDigit() }.take(6)
                            state.forgetLoginError()
                        },
                        placeholder = "6 цифр",
                        keyboardType = KeyboardType.NumberPassword,
                        onDark = true,
                    )
                    Spacer(Modifier.height(18.dp))
                    SiriusButton(
                        text = "Войти",
                        onClick = { state.login(participantCode) },
                        enabled = participantCode.length == 6,
                        loading = state.loginBusy,
                        onDark = true,
                    )
                    if (!state.loginError.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        WireText(
                            text = state.loginError.orEmpty(),
                            size = 12.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = Color(0xFFFFD8D8),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    DemoCodesNote(onDark = true)
                }
            }

            Spacer(Modifier.height(24.dp))
            WireText(
                text = "Сервер: ${state.serverUrl}",
                size = 11.sp,
                lineHeight = 14.sp,
                weight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .clickable { showServerDialog = true }
                    .padding(vertical = 8.dp),
            )
            WireText(
                text = "Нажмите, чтобы изменить адрес backend",
                size = 10.sp,
                lineHeight = 13.sp,
                color = Color.White.copy(alpha = 0.58f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable { showServerDialog = true }.padding(bottom = 4.dp),
            )
            }
        }
    }

    if (showServerDialog) {
        ServerAddressDialog(
            current = state.serverUrl,
            suggestions = state.getSuggestedServerUrls(),
            onDismiss = { showServerDialog = false },
            onConfirm = {
                state.updateServerUrl(it)
                showServerDialog = false
            },
        )
    }

    if (showConsent) {
        WireBottomSheet(onDismiss = { showConsent = false }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(
                    text = "Обработка персональных данных",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { showConsent = false })
            }
            Spacer(Modifier.height(10.dp))
            WireText(
                text = "Данные профиля (имя, организация, должность, контакты и интересы) используются для работы расписания, рекомендаций и встреч на Саммите. Доступ к ним получают только участники и организаторы в рамках приложения.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(16.dp))
            SiriusButton(
                text = "Понятно",
                onClick = { showConsent = false },
                height = 50.dp,
            )
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun ConsentRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenConsent: () -> Unit,
    onDark: Boolean = false,
) {
    val prefix = "Я согласен на "
    val linkText = "обработку персональных данных"
    val baseColor = if (onDark) Color.White.copy(alpha = 0.92f) else SiriusColors.Muted
    val linkColor = if (onDark) Color.White else SiriusColors.TealDark
    val text = buildAnnotatedString {
        append(prefix)
        withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold)) {
            append(linkText)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireCheckbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            onDark = onDark,
        )
        Spacer(Modifier.width(10.dp))
        ClickableText(
            text = text,
            style = TextStyle(
                fontFamily = AppFontFamily,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                color = baseColor,
            ),
            modifier = Modifier.weight(1f),
            onClick = { offset ->
                if (offset >= prefix.length) onOpenConsent()
            },
        )
    }
}

@Composable
private fun LoginLink(
    text: String,
    topPadding: Dp = 0.dp,
    onDark: Boolean = false,
    onClick: () -> Unit,
) {
    Spacer(Modifier.height(topPadding))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SiriusShape)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 14.sp,
            lineHeight = 18.sp,
            weight = FontWeight.SemiBold,
            color = if (onDark) Color.White else SiriusColors.Accent,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DemoCodesNote(onDark: Boolean = false) {
    val shape = SiriusShape
    val background = if (onDark) Color.White.copy(alpha = 0.12f) else Color(0xFFF6F8F8)
    val border = if (onDark) Color.White.copy(alpha = 0.3f) else SiriusColors.LineStrong
    val titleColor = if (onDark) Color.White else SiriusColors.Ink
    val bodyColor = if (onDark) Color.White.copy(alpha = 0.86f) else SiriusColors.Muted
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(1.5.dp, border, shape)
            .padding(12.dp),
    ) {
        WireText(
            "Демо-коды для теста",
            size = 12.sp,
            lineHeight = 15.sp,
            weight = FontWeight.Bold,
            color = titleColor,
        )
        WireText(
            text = "111111 — Анна Петрова\n222222 — Марк Левин\n333333 — Дмитрий Волков\n444444 — Елена Соколова\n555555 — Игорь Смирнов\n666666 — Ольга Кузнецова\n777777 — Мария Ким",
            size = 12.sp,
            lineHeight = 17.sp,
            weight = FontWeight.Medium,
            color = bodyColor,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun ServerAddressDialog(
    current: String,
    suggestions: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(current) { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { WireText("Адрес backend", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
        text = {
            Column {
                SiriusTextField(
                    label = "Базовый URL",
                    value = value,
                    onValueChange = { value = it },
                    placeholder = "http://10.0.2.2:8080",
                    keyboardType = KeyboardType.Uri,
                )
                WireText(
                    text = "Эмулятор: http://10.0.2.2:8080\nТелефон по USB (adb reverse): http://127.0.0.1:8080\nТелефон по Wi-Fi: http://<IP компьютера>:8080",
                    size = 11.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 12.dp),
                )
                suggestions.forEach { suggestion ->
                    if (suggestion != value) {
                        WireText(
                            text = suggestion,
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.SemiBold,
                            color = SiriusColors.TealDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(SiriusShape)
                                .clickable { value = suggestion }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            DialogActionButton("Сохранить", SiriusColors.TealDark, onClick = { onConfirm(value) })
        },
        dismissButton = {
            DialogActionButton("Отмена", SiriusColors.Muted, onDismiss)
        },
        containerColor = SiriusColors.Surface,
        shape = SiriusShape,
    )
}
