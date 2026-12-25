package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.formatMoscowDateTime
import ru.siriusbiotech.app.data.NotificationSettings
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.LoadingBlock
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.formatUiScale
import ru.siriusbiotech.app.design.onboardingGradientColors
import ru.siriusbiotech.app.design.brandGradientMesh

@Composable
fun SettingsScreen(state: AppState) {
    if (state.isGuest) {
        Column(Modifier.fillMaxSize().siriusBackground()) {
            DetailTopBar(title = "Настройки", onBack = { state.handleBack() })
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 17.dp),
            ) {
                SettingsSectionTitle("Уведомления")
                SettingsCardGroup {
                    SettingsRow("Настройки уведомлений", onClick = { state.openNotificationSettings() })
                }
                SettingsSectionTitle("Интерфейс")
                SettingsCardGroup {
                    SettingsRow(
                        title = "Масштаб интерфейса",
                        subtitle = formatUiScale(state.uiScale),
                        onClick = { state.openUiScale() },
                    )
                    SettingsDivider()
                    ThemeSettingRow(state)
                }
                SettingsSectionTitle("О приложении")
                SettingsCardGroup {
                    SettingsRow("О приложении / версия", onClick = { state.openAboutApp() })
                }
                Spacer(Modifier.height(28.dp))
            }
        }
        return
    }
    val profile = state.profile
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Настройки", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            AppCard(
                onClick = { state.openEditProfile() },
                padding = PaddingValues(17.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RemotePhoto(url = profile?.avatarUrl, size = 50.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        WireText(
                            profile?.name.orEmpty().ifBlank { "Профиль участника" },
                            size = 16.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                        )
                        if (!profile?.email.isNullOrBlank()) {
                            WireText(
                                profile?.email.orEmpty(),
                                size = 12.5.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        } else if (!profile?.subtitle.isNullOrBlank()) {
                            WireText(
                                profile?.subtitle.orEmpty(),
                                size = 12.5.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    WireText("›", size = 18.sp, lineHeight = 20.sp, color = SiriusColors.Muted, softWrap = false)
                }
            }

            SettingsSectionTitle("Приватность")
            SettingsCardGroup {
                SettingsRow("Видимость контактов", onClick = { state.openContactVisibility() })
                SettingsDivider()
                SettingsRow("Заблокированные пользователи", onClick = { state.openBlockedUsers() })
                SettingsDivider()
                SettingsRow(
                    title = "Пароль",
                    subtitle = if (profile?.passwordSet == true && !profile.passwordChangedAt.isBlank()) {
                        "Изменён ${formatMoscowDateTime(profile.passwordChangedAt)}"
                    } else {
                        "Не установлен"
                    },
                    onClick = { state.openPasswordSetup() },
                )
                SettingsDivider()
                SettingsRow("Скрытые рекомендации", onClick = { state.openHiddenRecommendations() })
            }

            SettingsSectionTitle("Уведомления")
            SettingsCardGroup {
                SettingsRow("Настройки уведомлений", onClick = { state.openNotificationSettings() })
            }

            SettingsSectionTitle("Интерфейс")
            SettingsCardGroup {
                SettingsRow(
                    title = "Масштаб интерфейса",
                    subtitle = formatUiScale(state.uiScale),
                    onClick = { state.openUiScale() },
                )
                SettingsDivider()
                ThemeSettingRow(state)
            }

            SettingsSectionTitle("О приложении")
            SettingsCardGroup {
                SettingsRow("Политика конфиденциальности", onClick = { state.openPrivacyPolicy() })
                SettingsDivider()
                SettingsRow("Помощь и поддержка", onClick = { state.openSupport() })
                SettingsDivider()
                SettingsRow("О приложении / версия", onClick = { state.openAboutApp() })
            }

            SettingsSectionTitle("Аккаунт")
            SettingsCardGroup {
                SettingsRow("Активные сеансы", onClick = { state.openSessions() })
                SettingsDivider()
                SettingsRow("Удалить аккаунт", onClick = { state.openDeleteAccount() }, danger = true)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Spacer(Modifier.height(18.dp))
    WireText(title, size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun SettingsCardGroup(content: @Composable () -> Unit) {
    AppCard(padding = PaddingValues(horizontal = 17.dp, vertical = 3.dp)) {
        content()
    }
}

@Composable
private fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
}

@Composable
private fun ThemeSettingRow(state: AppState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { state.toggleDarkTheme() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            WireText(
                text = "Тёмная тема",
                size = 14.5.sp,
                lineHeight = 19.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
            )
            WireText(
                text = if (state.darkTheme) "Включена" else "Выключена",
                size = 11.5.sp,
                lineHeight = 15.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        WireSwitch(checked = state.darkTheme, onCheckedChange = { state.setDarkTheme(it) })
    }
}

@Composable
private fun SettingsRow(
    title: String,
    onClick: () -> Unit,
    danger: Boolean = false,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            WireText(
                text = title,
                size = 14.5.sp,
                lineHeight = 19.sp,
                weight = FontWeight.Medium,
                color = if (danger) SiriusColors.Danger else SiriusColors.Ink,
            )
            if (!subtitle.isNullOrBlank()) {
                WireText(
                    text = subtitle,
                    size = 11.5.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        WireText("›", size = 18.sp, lineHeight = 20.sp, color = if (danger) SiriusColors.Danger else SiriusColors.Muted, softWrap = false)
    }
}

@Composable
fun BlockedUsersScreen(state: AppState) {
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Заблокированные", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText(
                "Заблокированные пользователи не могут писать вам и отправлять заявки.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(12.dp))
            if (state.blockedUsers.isEmpty()) {
                WireText(
                    "Заблокированных пользователей нет",
                    size = 13.5.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    state.blockedUsers.forEach { person ->
                        BlockedUserRow(person = person, onUnblock = { state.unblockPerson(person.id) })
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun HiddenRecommendationsScreen(state: AppState) {
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Скрытые рекомендации", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText(
                "Люди, которых вы скрыли из рекомендаций. Верните их, чтобы снова видеть в подборке.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(12.dp))
            if (state.hiddenRecommendations.isEmpty()) {
                WireText(
                    "Скрытых рекомендаций нет",
                    size = 13.5.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    state.hiddenRecommendations.forEach { person ->
                        AppCard(padding = PaddingValues(17.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RemotePhoto(url = person.avatarUrl, size = 46.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    WireText(person.name, size = 15.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                                    WireText(
                                        listOf(person.position, person.company).filter { it.isNotBlank() }.joinToString(", ").ifBlank { person.categoryLabel },
                                        size = 12.sp,
                                        lineHeight = 15.sp,
                                        color = SiriusColors.Muted,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                PillButton(
                                    text = "Вернуть",
                                    onClick = { state.restoreRecommendation(person.id) },
                                    primary = false,
                                    height = 36.dp,
                                    horizontalPadding = 11.dp,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun PrivacyPolicyScreen(state: AppState) {
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Конфиденциальность", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            AppCard(padding = PaddingValues(17.dp)) {
                WireText("Политика конфиденциальности", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                WireText(
                    "Мы обрабатываем данные участников только для организации саммита, работы профиля, встреч и чатов.",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 9.dp),
                )
                WireText(
                    "Данные не передаются третьим лицам, кроме случаев, предусмотренных законом. Вы можете скрыть контакты в настройках видимости.",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 9.dp),
                )
                WireText(
                    "Сроки хранения данных — текст будет уточнён юридически.",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    modifier = Modifier.padding(top = 9.dp),
                )
            }
            WireText(
                "Редакция: placeholder, 2026",
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 12.dp),
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun SupportScreen(state: AppState) {
    val uriHandler = LocalUriHandler.current
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Помощь", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            AppCard(padding = PaddingValues(17.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WireText("Поддержка", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted, modifier = Modifier.weight(1f))
                    WireText(
                        "support@example.ru",
                        size = 13.5.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.TealDark,
                        modifier = Modifier
                            .clip(SiriusShape)
                            .clickable {
                                runCatching { uriHandler.openUri("mailto:support@example.ru") }
                                    .onFailure { state.showSupportUnavailable() }
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WireText("Версия", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted, modifier = Modifier.weight(1f))
                    WireText(state.appVersionName(), size = 13.5.sp, lineHeight = 17.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                }
            }
            Spacer(Modifier.height(18.dp))
            WireText("О форуме", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
            Spacer(Modifier.height(8.dp))
            WireText(
                "Сириус.Биотех — ежегодный саммит разработчиков лекарственных препаратов, который проходит на федеральной территории «Сириус».",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            WireText(
                "Участники — представители университетов, академических институтов и высокотехнологичных компаний, студенты и молодые учёные. Площадка помогает обмениваться опытом, находить партнёров, коллег, инвесторов и лицензиатов, обсуждать научные задачи и технологические аспекты разработки лекарств.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 9.dp),
            )
            WireText(
                "В программе — технологические платформы, тренды индустрии, проекты команд, постерная сессия и нетворкинг. В 2025 году саммит собрал более 1500 участников.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 9.dp),
            )
            WireText(
                "Даты Саммита: 17–21 мая 2027 года.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 9.dp),
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun WireSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(26.dp)
            .clip(SiriusShape)
            .background(if (checked) SiriusColors.Dark else SiriusColors.SoftBg)
            .border(1.5.dp, if (checked) SiriusColors.Dark else SiriusColors.Line, SiriusShape)
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(SiriusShape)
                .background(Color.White),
        )
    }
}

@Composable
fun NotificationSettingsScreen(state: AppState) {
    val current = state.notificationSettings
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Уведомления", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText(
                "Выберите, о чём присылать уведомления. Push-уведомления появятся в demo backend.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(12.dp))
            AppCard(padding = PaddingValues(horizontal = 17.dp, vertical = 3.dp)) {
                NotificationToggleRow("Встречи", current.meetings) { state.updateNotificationSettings(current.copy(meetings = it)) }
                SettingsDivider()
                NotificationToggleRow("Сообщения", current.messages) { state.updateNotificationSettings(current.copy(messages = it)) }
                SettingsDivider()
                NotificationToggleRow("Программа", current.program) { state.updateNotificationSettings(current.copy(program = it)) }
                SettingsDivider()
                NotificationToggleRow("Новости", current.news) { state.updateNotificationSettings(current.copy(news = it)) }
                SettingsDivider()
                NotificationToggleRow("Напоминания о встречах", current.reminders) { state.updateNotificationSettings(current.copy(reminders = it)) }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun NotificationToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(label, size = 14.5.sp, lineHeight = 19.sp, weight = FontWeight.Medium, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        WireSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun AboutAppScreen(state: AppState) {
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "О приложении", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            AppCard(padding = PaddingValues(15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar("Сириус Биотех", size = 54.dp, fontSize = 15)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        WireText("Сириус.Биотех", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                        WireText(
                            "Саммит разработчиков лекарственных препаратов",
                            size = 12.sp,
                            lineHeight = 16.sp,
                            color = SiriusColors.Muted,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            AppCard(padding = PaddingValues(17.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WireText("Версия", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted, modifier = Modifier.weight(1f))
                    WireText("${state.appVersionName()}, demo", size = 13.sp, lineHeight = 17.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WireText("Сборка", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted, modifier = Modifier.weight(1f))
                    WireText(state.appVersionCode().toString(), size = 13.sp, lineHeight = 17.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                }
            }
            WireText(
                "Поддержка и информация о форуме находятся в разделе «Помощь и поддержка».",
                size = 13.sp,
                lineHeight = 18.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 12.dp),
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun SessionsScreen(state: AppState) {
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Сеансы", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText(
                "Активные входы в аккаунт. Текущий сеанс завершать отдельно не нужно.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(12.dp))
            val current = state.accountSessions.firstOrNull { it.current }
            val others = state.accountSessions.filterNot { it.current }
            if (state.sessionsLoading && state.accountSessions.isEmpty()) {
                LoadingBlock("Загружаем сеансы…")
            } else {
                if (current != null) {
                    AppCard(padding = PaddingValues(17.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                WireText(current.device, size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                                WireText("Это устройство, сейчас", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, modifier = Modifier.padding(top = 3.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Tag("Текущий", background = SiriusColors.TealTint, color = SiriusColors.TealDark)
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                }
                if (others.isEmpty()) {
                    WireText(
                        "Других активных сеансов нет",
                        size = 13.5.sp,
                        lineHeight = 18.sp,
                        color = SiriusColors.Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        others.forEach { item ->
                            AppCard(padding = PaddingValues(17.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        WireText(item.device, size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                                        if (item.createdLabel.isNotBlank()) {
                                            WireText("Вход: ${item.createdLabel}", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, modifier = Modifier.padding(top = 3.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    PillButton(
                                        text = "Завершить",
                                        onClick = { state.revokeSession(item.id) },
                                        primary = false,
                                        enabled = !state.settingsBusy,
                                        height = 36.dp,
                                        horizontalPadding = 11.dp,
                                        fontSize = 11.5.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                val error = state.settingsError
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    WireText(error, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
                }
                Spacer(Modifier.height(16.dp))
                SiriusButton(
                    text = "Выйти на всех устройствах",
                    onClick = { state.revokeOtherSessions() },
                    kind = SiriusButtonKind.Danger,
                    enabled = others.isNotEmpty() && !state.settingsBusy,
                    loading = state.settingsBusy,
                    height = 50.dp,
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun DeleteAccountScreen(state: AppState) {
    val profile = state.profile
    val challenge = state.deleteChallenge
    var code by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Удаление аккаунта", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText("Удалить аккаунт?", size = 24.sp, lineHeight = 28.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
            Spacer(Modifier.height(6.dp))
            WireText(
                "Это действие необратимо. Отменить его после подтверждения нельзя.",
                size = 14.sp,
                lineHeight = 20.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(14.dp))
            AppCard(
                background = SiriusColors.DangerBg,
                borderColor = SiriusColors.DangerLine,
                padding = PaddingValues(17.dp),
            ) {
                WireText("Будут удалены", size = 13.sp, lineHeight = 17.sp, weight = FontWeight.Bold, color = SiriusColors.Danger)
                Spacer(Modifier.height(8.dp))
                listOf(
                    "профиль, контакты и интересы;",
                    "встречи и заявки;",
                    "доступ к чатам;",
                    "все активные сеансы.",
                ).forEach { line ->
                    WireText(line, size = 13.5.sp, lineHeight = 19.sp, color = SiriusColors.Ink)
                }
            }
            Spacer(Modifier.height(14.dp))
            SiriusTextField(
                label = "Почта регистрации",
                value = profile?.email.orEmpty(),
                onValueChange = {},
                placeholder = "Почта не указана",
                enabled = false,
            )
            if (challenge == null) {
                Spacer(Modifier.height(14.dp))
                SiriusButton(
                    text = "Получить код",
                    onClick = { state.requestDeleteAccountCode() },
                    kind = SiriusButtonKind.Danger,
                    enabled = !state.deleteBusy,
                    loading = state.deleteBusy,
                    height = 52.dp,
                )
            } else {
                Spacer(Modifier.height(14.dp))
                WireText(
                    "Код отправлен на ${challenge.contact}",
                    size = 13.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                )
                Spacer(Modifier.height(8.dp))
                SiriusTextField(
                    label = "Код из письма",
                    value = code,
                    onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
                    placeholder = "6 цифр",
                    keyboardType = KeyboardType.NumberPassword,
                )
                val error = state.deleteError
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    WireText(error, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
                }
                Spacer(Modifier.height(14.dp))
                SiriusButton(
                    text = "Удалить аккаунт",
                    onClick = { state.confirmDeleteAccount(code) },
                    kind = SiriusButtonKind.Danger,
                    enabled = code.length == 6 && !state.deleteBusy,
                    loading = state.deleteBusy,
                    height = 52.dp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .clickable(enabled = !state.deleteBusy) { state.requestDeleteAccountCode() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WireText(
                        "Отправить код повторно",
                        size = 13.5.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.Accent,
                        textAlign = TextAlign.Center,
                    )
                }
                if (challenge.demoCode.isNotBlank()) {
                    WireText(
                        "Демо-код: ${challenge.demoCode}",
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            val generalError = state.deleteError
            if (challenge == null && !generalError.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                WireText(generalError, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .clickable(enabled = !state.deleteBusy) { state.handleBack() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText("Отмена", size = 13.5.sp, lineHeight = 17.sp, weight = FontWeight.SemiBold, color = SiriusColors.Accent)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun PasswordSetupScreen(state: AppState) {
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeatPassword by rememberSaveable { mutableStateOf("") }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }
    val hasPassword = state.profile?.passwordSet == true
    val challenge = state.passwordChangeChallenge
    val codeSent = hasPassword && challenge != null
    var secondsLeft by rememberSaveable { mutableStateOf(0) }
    var resendNonce by rememberSaveable { mutableStateOf(0) }

    LaunchedEffect(challenge, resendNonce) {
        if (challenge != null) {
            secondsLeft = 60
            while (secondsLeft > 0) {
                delay(1000)
                secondsLeft -= 1
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .brandGradientMesh(
                colors = onboardingGradientColors(5),
                meshAlpha = 0.075f,
                meshVariant = 5,
            ),
    ) {
        DetailTopBar(title = "Пароль", onBack = { state.handleBack() }, onDark = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText(
                if (hasPassword) "Изменить пароль" else "Установите пароль",
                size = 26.sp,
                lineHeight = 30.sp,
                weight = FontWeight.Bold,
                color = Color.White,
                letterSpacing = (-0.5).sp,
            )
            Spacer(Modifier.height(6.dp))
            WireText(
                if (hasPassword) {
                    val changed = state.profile?.passwordChangedAt.orEmpty()
                    if (changed.isNotBlank()) "Последний раз изменён: ${formatMoscowDateTime(changed)}. Для смены пароля подтвердите почту кодом."
                    else "Для смены пароля подтвердите почту кодом."
                } else {
                    "Так можно будет входить без кода из письма."
                },
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.86f),
            )
            Spacer(Modifier.height(16.dp))
            SiriusTextField(
                label = if (hasPassword) "Новый пароль" else "Пароль",
                value = password,
                onValueChange = { password = it; localError = null; state.clearPasswordSetupError() },
                placeholder = "12–128 символов",
                onDark = true,
                keyboardType = KeyboardType.Password,
                isPassword = true,
            )
            Spacer(Modifier.height(10.dp))
            SiriusTextField(
                label = "Повторите пароль",
                value = repeatPassword,
                onValueChange = { repeatPassword = it; localError = null; state.clearPasswordSetupError() },
                placeholder = "Повторите пароль",
                onDark = true,
                keyboardType = KeyboardType.Password,
                isPassword = true,
            )

            if (hasPassword) {
                Spacer(Modifier.height(12.dp))
                WireText(
                    "Код из письма",
                    size = 11.sp,
                    lineHeight = 14.sp,
                    weight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Box(Modifier.fillMaxWidth()) {
                    SiriusTextField(
                        label = "",
                        value = code,
                        onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6); localError = null; state.clearPasswordSetupError() },
                        placeholder = "6 цифр",
                        onDark = true,
                        keyboardType = KeyboardType.NumberPassword,
                    )
                    val resendAllowed = !state.passwordSetupBusy && (!codeSent || secondsLeft == 0)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 10.dp)
                            .clickable(enabled = resendAllowed) {
                                localError = null
                                resendNonce += 1
                                state.requestPasswordChangeCode()
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText(
                            text = when {
                                state.passwordSetupBusy -> "Отправка…"
                                !codeSent -> "Получить код"
                                secondsLeft > 0 -> "Повторно через $secondsLeft с"
                                else -> "Отправить снова"
                            },
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.SemiBold,
                            color = if (resendAllowed) Color.White else Color.White.copy(alpha = 0.55f),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                if (codeSent) {
                    Spacer(Modifier.height(6.dp))
                    WireText(
                        text = "Код отправлен на ${challenge?.contact.orEmpty()}",
                        size = 12.5.sp,
                        lineHeight = 17.sp,
                        weight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.86f),
                    )
                    if (!challenge?.demoCode.isNullOrBlank()) {
                        WireText(
                            text = "Демо-код: ${challenge?.demoCode.orEmpty()}",
                            size = 12.5.sp,
                            lineHeight = 17.sp,
                            weight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            val error = localError ?: state.passwordSetupError
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                WireText(error, size = 12.5.sp, lineHeight = 17.sp, weight = FontWeight.Medium, color = Color(0xFFFFD8D8))
            }
            Spacer(Modifier.height(16.dp))
            SiriusButton(
                text = if (hasPassword) "Заменить пароль" else "Установить пароль",
                onClick = {
                    localError = when {
                        hasPassword && code.length != 6 -> "Введите 6-значный код из письма"
                        password.length < 12 -> "Пароль должен содержать 12–128 символов"
                        password != repeatPassword -> "Пароли не совпадают"
                        else -> null
                    }
                    if (localError == null) {
                        if (hasPassword) state.changePasswordWithCode(code, password)
                        else state.setPasswordFromSettings(password)
                    }
                },
                enabled = !state.passwordSetupBusy,
                loading = state.passwordSetupBusy,
                height = 52.dp,
                onDark = true,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .clickable(enabled = !state.passwordSetupBusy) { state.handleBack() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText("Отмена", size = 13.5.sp, lineHeight = 17.sp, weight = FontWeight.SemiBold, color = Color.White)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
