package ru.siriusbiotech.app.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.Route
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheetScrimAndPanel
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssShakeContainer
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireCheckbox
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.formatMoscowDateTime

// =============================================================================
// Authentic MSS Settings Screen (`com/eventicious/profile/ui/settings/a.java`)
// =============================================================================

@Composable
fun SettingsScreen(state: AppState) {
    val ru = state.lang != "en"
    val profile = state.profile
    val scrollState = rememberScrollState()
    var languageSheetOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Настройки" else "Settings",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )

        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // 1. Notifications (`notifications_settings_title`)
                MssSettingsRow(
                    title = if (ru) "Уведомления" else "Notifications",
                    onClick = { if (state.currentRoute != Route.NotificationSettings) state.openNotificationSettings() },
                )

                // 2. Language (`settings_language` -> opens exact `languages_sheet.xml`)
                MssSettingsRow(
                    title = if (ru) "Язык интерфейса" else "Language",
                    value = if (ru) "Русский" else "English",
                    onClick = { languageSheetOpen = true },
                )

                // 3. Appearance theme switch
                MssSettingsToggleRow(
                    title = if (ru) "Тёмная тема" else "Dark theme",
                    checked = state.darkTheme,
                    onCheckedChange = { state.setDarkTheme(it) },
                )

                if (!state.isGuest) {
                    MssDivider(modifier = Modifier.padding(vertical = 6.dp))
                    MssSettingsRow(
                        title = if (ru) "Видимость контактов" else "Contact visibility",
                        onClick = { if (state.currentRoute != Route.ContactVisibility) state.openContactVisibility() },
                    )
                    MssSettingsRow(
                        title = if (ru) "Заблокированные пользователи" else "Blocked users",
                        onClick = { if (state.currentRoute != Route.BlockedUsers) state.openBlockedUsers() },
                    )
                    MssSettingsRow(
                        title = if (ru) "Пароль" else "Password",
                        value = if (profile?.passwordSet == true) {
                            if (ru) "Установлен" else "Set"
                        } else {
                            if (ru) "Не задан" else "Not set"
                        },
                        onClick = { if (state.currentRoute != Route.PasswordSetup) state.openPasswordSetup() },
                    )
                    MssSettingsRow(
                        title = if (ru) "Скрытые рекомендации" else "Hidden recommendations",
                        onClick = { if (state.currentRoute != Route.HiddenRecommendations) state.openHiddenRecommendations() },
                    )
                }

                MssDivider(modifier = Modifier.padding(vertical = 6.dp))

                // 4. Terms & Privacy (`settings_privacy_policy`)
                MssSettingsRow(
                    title = if (ru) {
                        "Условия использования и Политика конфиденциальности"
                    } else {
                        "Terms & Conditions and Privacy Policy"
                    },
                    onClick = { if (state.currentRoute != Route.PrivacyPolicy) state.openPrivacyPolicy() },
                )

                // 5. Support (`about_support`)
                MssSettingsRow(
                    title = if (ru) "Поддержка" else "Support",
                    onClick = { if (state.currentRoute != Route.Support) state.openSupport() },
                )

                // 6. About (`about_title`)
                MssSettingsRow(
                    title = if (ru) "О приложении" else "About",
                    value = state.appVersionName(),
                    onClick = { if (state.currentRoute != Route.AboutApp) state.openAboutApp() },
                )

                if (!state.isGuest) {
                    MssDivider(modifier = Modifier.padding(vertical = 6.dp))
                    MssSettingsRow(
                        title = if (ru) "Сеансы" else "Sessions",
                        onClick = { if (state.currentRoute != Route.Sessions) state.openSessions() },
                    )
                    MssSettingsRow(
                        title = if (ru) "Удалить аккаунт" else "Delete account",
                        onClick = { if (state.currentRoute != Route.DeleteAccount) state.openDeleteAccount() },
                        destructive = true,
                    )
                }
            }
        }
    }

    if (languageSheetOpen) {
        MssLanguagesSheet(
            currentLang = state.lang,
            onSelectLanguage = { code ->
                state.setLang(code)
                languageSheetOpen = false
            },
            onDismiss = { languageSheetOpen = false },
        )
    }
}

// =============================================================================
// Exact MSS `res/layout/languages_sheet.xml` + `languages_item_view.xml` (`kc/e.java`)
// =============================================================================

data class MssLanguageOption(
    val code: String,
    val nativeName: String,
    val displayNameRu: String,
    val displayNameEn: String,
) {
    /** Exact `kc/e.java` formatting: `"NativeName (LocalizedName)"` when distinct. */
    fun formattedLabel(activeLang: String): String {
        val localized = if (activeLang == "en") displayNameEn else displayNameRu
        return if (nativeName.equals(localized, ignoreCase = true)) {
            nativeName
        } else {
            "$nativeName ($localized)"
        }
    }
}

private val DefaultMssLanguages = listOf(
    MssLanguageOption(
        code = "ru",
        nativeName = "Русский",
        displayNameRu = "Русский",
        displayNameEn = "Russian",
    ),
    MssLanguageOption(
        code = "en",
        nativeName = "English",
        displayNameRu = "Английский",
        displayNameEn = "English",
    ),
)

/**
 * 100% exact Compose replication of `res/layout/languages_sheet.xml` & `languages_item_view.xml`
 * (`kc/e.java`):
 * - `icon_language_80` (`80dp`) tinted `colorPrimary` (`#356AFF`), `16dp` spacing below icon.
 * - `"Выберите язык"` / `"Choose language"` (`24sp`, `FontWeight.Medium`, `colorOnSurface`, `32dp` bottom margin).
 * - Full-width centered language rows (`16sp`, `paddingHorizontal = 24dp`, `paddingVertical = 16dp`).
 * - Top-end close button (`icon_close_24`, `12dp` padding, `8dp` margin, `24dp` radius = `48dp` circle).
 */
@Composable
fun MssLanguagesSheet(
    currentLang: String,
    onSelectLanguage: (String) -> Unit,
    onDismiss: () -> Unit,
    languages: List<MssLanguageOption> = DefaultMssLanguages,
    cancelable: Boolean = true,
) {
    val ru = currentLang != "en"

    Dialog(
        onDismissRequest = { if (cancelable) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = cancelable,
            dismissOnClickOutside = cancelable,
            usePlatformDefaultWidth = false,
        ),
    ) {
        MssBottomSheetScrimAndPanel(
            visible = true,
            onDismiss = { if (cancelable) onDismiss() },
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = WireIcons.Language,
                        contentDescription = null,
                        tint = SiriusColors.Accent,
                        modifier = Modifier.size(80.dp),
                    )
                    Spacer(Modifier.height(16.dp))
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

                    languages.forEach { option ->
                        val selected = (option.code == "en") == (currentLang == "en")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .mssMenuViewPress()
                                .clickable { onSelectLanguage(option.code) }
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            WireText(
                                text = option.formattedLabel(currentLang),
                                size = 16.sp,
                                lineHeight = 22.sp,
                                weight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                color = if (selected) SiriusColors.Accent else SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                            )
                            if (selected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = WireIcons.CheckSingle,
                                    contentDescription = null,
                                    tint = SiriusColors.Accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                if (cancelable) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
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
                }
            }
        }
    }
}

// =============================================================================
// Exact MSS `res/layout/event_privacy_view.xml` (`EventPresenter$bind$1.java`)
// =============================================================================

/**
 * 100% exact Compose replication of `res/layout/event_privacy_view.xml`:
 * - `32dp × 32dp` checkbox slot (locked & checked when `lockedConsented == true`).
 * - `13sp` `colorOnSurface` consent text (`paddingTop = 6dp`, `marginBottom = 10dp`, `maxLines = 4`,
 *   `ellipsize = end`) with clickable blue link action opening the privacy document.
 */
@Composable
fun MssEventPrivacyView(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    ru: Boolean = true,
    lockedConsented: Boolean = false,
    text: String = if (ru) {
        "Я даю согласие на передачу персональных данных организаторам и другим лицам, участвующим в организации события"
    } else {
        "I give consent to the transfer of personal data to organizers and other parties involved in the event"
    },
    onOpenPolicy: (() -> Unit)? = null,
) {
    val effectiveChecked = if (lockedConsented) true else checked
    val interactive = !lockedConsented

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .then(
                    if (interactive) {
                        Modifier
                            .mssMenuViewPress()
                            .clickable { onCheckedChange(!effectiveChecked) }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            WireCheckbox(
                checked = effectiveChecked,
                onCheckedChange = { if (interactive) onCheckedChange(it) },
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 6.dp, bottom = 10.dp),
        ) {
            WireText(
                text = text,
                size = 13.sp,
                lineHeight = 18.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = if (onOpenPolicy != null) {
                    Modifier.clickable(onClick = onOpenPolicy)
                } else {
                    Modifier
                },
            )
            if (onOpenPolicy != null) {
                Spacer(Modifier.height(4.dp))
                WireText(
                    text = if (ru) "Согласие на сбор и обработку данных" else "Personal data sharing agreement",
                    size = 13.sp,
                    lineHeight = 18.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Accent,
                    letterSpacing = 0.sp,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .clip(MssShapes.Badge)
                        .mssMenuViewPress()
                        .clickable(onClick = onOpenPolicy),
                )
            }
        }
    }
}

// =============================================================================
// Blocked Users Screen (`Settings -> Заблокированные пользователи`)
// =============================================================================

@Composable
fun BlockedUsersScreen(state: AppState) {
    val ru = state.lang != "en"
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Заблокированные" else "Blocked users",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            if (state.blockedUsers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    MssEmptyState(
                        message = if (ru) "Нет заблокированных пользователей" else "No blocked users",
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .navigationBarsPadding()
                        .padding(vertical = 8.dp),
                ) {
                    state.blockedUsers.forEachIndexed { index, person ->
                        if (index > 0) {
                            MssDivider(startIndent = 76.dp)
                        }
                        BlockedUserRow(
                            person = person,
                            onUnblock = { state.unblockPerson(person.id) },
                        )
                    }
                }
            }
        }
    }
}

// =============================================================================
// Hidden Recommendations Screen (`Settings -> Скрытые рекомендации`)
// =============================================================================

@Composable
fun HiddenRecommendationsScreen(state: AppState) {
    val ru = state.lang != "en"
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Скрытые рекомендации" else "Hidden matches",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            if (state.hiddenRecommendations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    MssEmptyState(
                        message = if (ru) "Скрытых рекомендаций нет" else "No hidden recommendations",
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .navigationBarsPadding()
                        .padding(vertical = 8.dp),
                ) {
                    state.hiddenRecommendations.forEachIndexed { index, person ->
                        if (index > 0) {
                            MssDivider(startIndent = 76.dp)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MssAvatar(
                                name = person.name,
                                avatarUrl = person.avatarUrl,
                                size = 56.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                WireText(
                                    text = person.name,
                                    size = 16.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                WireText(
                                    text = listOf(person.position, person.company)
                                        .filter { it.isNotBlank() }
                                        .joinToString(", ")
                                        .ifBlank { person.categoryLabel },
                                    size = 13.sp,
                                    lineHeight = 17.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            WireText(
                                text = if (ru) "Вернуть" else "Restore",
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Accent,
                                letterSpacing = 0.sp,
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .mssMenuViewPress()
                                    .clickable { state.restoreRecommendation(person.id) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// Privacy Policy & Personal Data Screen (`settings_privacy_policy` + `event_privacy_view.xml`)
// =============================================================================

@Composable
fun PrivacyPolicyScreen(state: AppState) {
    val ru = state.lang != "en"
    val scrollState = rememberScrollState()
    var consentChecked by rememberSaveable { mutableStateOf(!state.isGuest) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Конфиденциальность" else "Privacy policy",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                WireText(
                    text = if (ru) {
                        "Условия использования и Политика конфиденциальности"
                    } else {
                        "Terms & Conditions and Privacy Policy"
                    },
                    size = 18.sp,
                    lineHeight = 24.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(12.dp))
                WireText(
                    text = if (ru) {
                        "Мы обрабатываем данные участников только для организации саммита «Сириус.Биотех 2027», работы профиля, деловых встреч и чатов."
                    } else {
                        "We process participant data solely to organize Sirius Biotech 2027, operate your profile, schedule 1:1 meetings, and deliver chats."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(10.dp))
                WireText(
                    text = if (ru) {
                        "Данные не передаются третьим лицам, кроме случаев, предусмотренных законом. Вы можете ограничить показ контактов в разделе «Видимость контактов»."
                    } else {
                        "Personal data is not shared with third parties except as required by law. You can restrict contact display at any time under Contact visibility."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(10.dp))
                WireText(
                    text = if (ru) {
                        "Персональные данные хранятся на период проведения саммита и удаляются по запросу участника в разделе «Удалить аккаунт»."
                    } else {
                        "Personal data is retained for the duration of the summit and deleted upon request under Delete account."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(18.dp))
                MssDivider()
                Spacer(Modifier.height(14.dp))

                // Exact MSS `event_privacy_view.xml` consent row
                MssEventPrivacyView(
                    checked = consentChecked,
                    onCheckedChange = { consentChecked = it },
                    ru = ru,
                    lockedConsented = !state.isGuest,
                )

                Spacer(Modifier.height(8.dp))
                WireText(
                    text = if (ru) {
                        "Редакция 2027 · Федеральная территория «Сириус»"
                    } else {
                        "2027 Edition · Sirius Federal Territory"
                    },
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                )
            }
        }
    }
}

// =============================================================================
// Support Screen (`about_support`)
// =============================================================================

@Composable
fun SupportScreen(state: AppState) {
    val ru = state.lang != "en"
    val uriHandler = LocalUriHandler.current
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Поддержка" else "Support",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MssShapes.Control)
                        .background(SiriusColors.SurfaceContainer)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MssShapes.Badge)
                            .mssMenuViewPress()
                            .clickable {
                                runCatching { uriHandler.openUri("mailto:support@siriusbiotech.ru") }
                                    .onFailure { state.showSupportUnavailable() }
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = WireIcons.Email,
                            contentDescription = null,
                            tint = SiriusColors.Accent,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            WireText(
                                text = if (ru) "Почта поддержки" else "Support email",
                                size = 12.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                            )
                            WireText(
                                text = "support@siriusbiotech.ru",
                                size = 16.sp,
                                lineHeight = 22.sp,
                                weight = FontWeight.Normal,
                                color = SiriusColors.Accent,
                                letterSpacing = 0.sp,
                            )
                        }
                        Icon(
                            imageVector = WireIcons.ChevronRightSmall,
                            contentDescription = null,
                            tint = SiriusColors.Muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    MssDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = if (ru) "Версия" else "Version",
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            modifier = Modifier.weight(1f),
                        )
                        WireText(
                            text = state.appVersionName(),
                            size = 14.sp,
                            lineHeight = 20.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WireText(
                        text = if (ru) "О саммите" else "About the summit",
                        size = 16.sp,
                        lineHeight = 24.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                    )
                    WireText(
                        text = if (ru) {
                            "Сириус.Биотех — ежегодный саммит разработчиков лекарственных препаратов на федеральной территории «Сириус»."
                        } else {
                            "Sirius Biotech is the annual Drug Developers Summit held at Sirius Federal Territory."
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                    WireText(
                        text = if (ru) {
                            "Даты проведения: 20–22 мая 2027 года."
                        } else {
                            "Dates: May 20–22, 2027."
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                }
            }
        }
    }
}

// =============================================================================
// Exact MSS Notification Settings (`com/eventicious/profile/ui/notifications/a.java`)
// Each channel is a `colorSurfaceContainer` (#F6F7F8) card with 16dp padding,
// top channel description, 1dp HorizontalDivider, and bottom toggle row + Switch.
// =============================================================================

@Composable
fun NotificationSettingsScreen(state: AppState) {
    val ru = state.lang != "en"
    val current = state.notificationSettings
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Уведомления" else "Notifications",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MssNotificationChannelCard(
                    description = if (ru) {
                        "Push-уведомления о заявках и подтверждениях встреч"
                    } else {
                        "Push notifications about meeting requests and confirmations"
                    },
                    toggleLabel = if (ru) "Встречи" else "Meetings",
                    checked = current.meetings,
                    onCheckedChange = { state.updateNotificationSettings(current.copy(meetings = it)) },
                )
                MssNotificationChannelCard(
                    description = if (ru) {
                        "Push-уведомления о сообщениях в личных и групповых чатах"
                    } else {
                        "Push notifications on chat messages"
                    },
                    toggleLabel = if (ru) "Сообщения" else "Messages",
                    checked = current.messages,
                    onCheckedChange = { state.updateNotificationSettings(current.copy(messages = it)) },
                )
                MssNotificationChannelCard(
                    description = if (ru) {
                        "Уведомления об изменениях в программе и избранных сессиях"
                    } else {
                        "Notifications about schedule updates and favorite sessions"
                    },
                    toggleLabel = if (ru) "Программа" else "Schedule",
                    checked = current.program,
                    onCheckedChange = { state.updateNotificationSettings(current.copy(program = it)) },
                )
                MssNotificationChannelCard(
                    description = if (ru) {
                        "Важные объявления и новости организаторов саммита"
                    } else {
                        "Important organizer announcements and summit news"
                    },
                    toggleLabel = if (ru) "Новости" else "News",
                    checked = current.news,
                    onCheckedChange = { state.updateNotificationSettings(current.copy(news = it)) },
                )
                MssNotificationChannelCard(
                    description = if (ru) {
                        "Напоминания перед началом подтверждённых встреч 1:1"
                    } else {
                        "Reminders before confirmed 1:1 meetings start"
                    },
                    toggleLabel = if (ru) "Напоминания о встречах" else "Meeting reminders",
                    checked = current.reminders,
                    onCheckedChange = { state.updateNotificationSettings(current.copy(reminders = it)) },
                )
            }
        }
    }
}

@Composable
private fun MssNotificationChannelCard(
    description: String,
    toggleLabel: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MssShapes.Control)
            .background(SiriusColors.SurfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        WireText(
            text = description,
            size = 16.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
        )
        MssDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            WireText(
                text = toggleLabel,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
            MssSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

// =============================================================================
// Exact MSS About App Screen (`com/eventicious/profile/ui/about/c.java`)
// =============================================================================

@Composable
fun AboutAppScreen(state: AppState) {
    val ru = state.lang != "en"
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "О приложении" else "About",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MssShapes.Control)
                        .background(SiriusColors.SurfaceContainer)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MssAvatar(
                        name = if (ru) "Сириус Биотех" else "Sirius Biotech",
                        avatarUrl = null,
                        size = 52.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        WireText(
                            text = if (ru) "Сириус.Биотех 2027" else "Sirius.Biotech 2027",
                            size = 18.sp,
                            lineHeight = 24.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                        )
                        WireText(
                            text = if (ru) {
                                "Саммит разработчиков лекарственных препаратов"
                            } else {
                                "Drug Developers Summit"
                            },
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Exact MSS `about_version` row (`padding(horizontal = 12dp, vertical = 16dp)`)
                WireText(
                    text = if (ru) {
                        "Версия: ${state.appVersionName()}"
                    } else {
                        "Version: ${state.appVersionName()}"
                    },
                    size = 16.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Normal,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                )

                MssDivider()
                Spacer(Modifier.height(4.dp))

                // Exact MSS `about_support` row (`settings/a.c()`)
                MssSettingsRow(
                    title = if (ru) "Поддержка" else "Support",
                    onClick = { state.openSupport() },
                )

                Spacer(Modifier.height(16.dp))
                WireText(
                    text = if (ru) {
                        "Федеральная территория «Сириус» · 20–22 мая 2027"
                    } else {
                        "Sirius Federal Territory · May 20–22, 2027"
                    },
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
}

// =============================================================================
// Active Sessions Screen (`Settings -> Сеансы`)
// =============================================================================

@Composable
fun SessionsScreen(state: AppState) {
    val ru = state.lang != "en"
    val scrollState = rememberScrollState()
    val current = state.accountSessions.firstOrNull { it.current }
    val others = state.accountSessions.filterNot { it.current }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Сеансы" else "Sessions",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(AppSpacing.contentCardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.sessionsLoading && state.accountSessions.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = SiriusColors.Accent,
                            strokeWidth = 4.dp,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                } else {
                    if (current != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MssShapes.Control)
                                .background(SiriusColors.SurfaceContainer)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                WireText(
                                    text = current.device,
                                    size = 15.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                                WireText(
                                    text = if (ru) "Это устройство" else "This device",
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .background(SiriusColors.TertiaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            ) {
                                WireText(
                                    text = if (ru) "Текущий" else "Current",
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.OnTertiaryContainer,
                                    letterSpacing = 0.sp,
                                )
                            }
                        }
                    }

                    if (others.isEmpty()) {
                        MssEmptyState(
                            message = if (ru) "Других активных сеансов нет" else "No other active sessions",
                            icon = null,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            others.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MssShapes.Control)
                                        .background(SiriusColors.SurfaceContainer)
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        WireText(
                                            text = item.device,
                                            size = 15.sp,
                                            lineHeight = 20.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Ink,
                                            letterSpacing = 0.sp,
                                        )
                                        if (item.createdLabel.isNotBlank()) {
                                            WireText(
                                                text = item.createdLabel,
                                                size = 12.sp,
                                                lineHeight = 16.sp,
                                                color = SiriusColors.Muted,
                                                letterSpacing = 0.sp,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    WireText(
                                        text = if (ru) "Завершить" else "Sign out",
                                        size = 14.sp,
                                        lineHeight = 20.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Danger,
                                        letterSpacing = 0.sp,
                                        modifier = Modifier
                                            .clip(MssShapes.Badge)
                                            .mssMenuViewPress(enabled = !state.settingsBusy)
                                            .clickable(enabled = !state.settingsBusy) { state.revokeSession(item.id) }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    val error = state.settingsError
                    if (!error.isNullOrBlank()) {
                        WireText(
                            text = error,
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.Danger,
                            letterSpacing = 0.sp,
                        )
                    }
                }
            }

            if (others.isNotEmpty()) {
                MssDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(AppSpacing.contentCardPadding),
                ) {
                    SiriusButton(
                        text = if (ru) "Завершить другие сеансы" else "Sign out other devices",
                        onClick = { state.revokeOtherSessions() },
                        kind = SiriusButtonKind.Danger,
                        enabled = !state.settingsBusy,
                        loading = state.settingsBusy,
                    )
                }
            } else {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

// =============================================================================
// Delete Account Screen (`com/eventicious/profile/ui/delete/e.java`)
// =============================================================================

@Composable
fun DeleteAccountScreen(state: AppState) {
    val ru = state.lang != "en"
    val profile = state.profile
    val challenge = state.deleteChallenge
    val scrollState = rememberScrollState()
    var code by rememberSaveable { mutableStateOf("") }
    var shakeKey by remember { mutableIntStateOf(0) }
    // P2-30: Success-gated persistent 60s resend cooldown for account deletion OTP
    var cooldownUntilMs by rememberSaveable { mutableStateOf(0L) }
    var secondsLeft by remember {
        mutableIntStateOf(((cooldownUntilMs - currentMoscowMillis() + 999L) / 1000L).toInt().coerceAtLeast(0))
    }
    var sendPending by remember { mutableStateOf(false) }

    LaunchedEffect(state.deleteError) {
        if (!state.deleteError.isNullOrBlank()) shakeKey += 1
    }

    LaunchedEffect(state.deleteBusy, sendPending) {
        if (sendPending && !state.deleteBusy) {
            sendPending = false
            if (state.deleteError.isNullOrBlank() && state.deleteChallenge != null) {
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background)
            .imePadding(),
    ) {
        MssTopBar(
            title = if (ru) "Удаление аккаунта" else "Delete account",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                WireText(
                    text = if (ru) "Удалить аккаунт?" else "Delete your account?",
                    size = 20.sp,
                    lineHeight = 26.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(6.dp))
                WireText(
                    text = if (ru) {
                        "Это действие необратимо. После подтверждения данные восстановить нельзя."
                    } else {
                        "This action is permanent and cannot be undone."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(16.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MssShapes.Control)
                        .background(SiriusColors.ErrorContainer)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WireText(
                        text = if (ru) "Будут удалены" else "Will be removed",
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.OnErrorContainer,
                        letterSpacing = 0.sp,
                    )
                    val lines = if (ru) {
                        listOf(
                            "профиль, контакты и интересы;",
                            "встречи и заявки;",
                            "доступ к чатам и все активные сеансы.",
                        )
                    } else {
                        listOf(
                            "profile, contacts, and interests;",
                            "meetings and requests;",
                            "chat access and all active sessions.",
                        )
                    }
                    lines.forEach { line ->
                        WireText(
                            text = line,
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Ink,
                            letterSpacing = 0.sp,
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                SiriusTextField(
                    label = if (ru) "Почта регистрации" else "Account email",
                    value = profile?.email.orEmpty(),
                    onValueChange = {},
                    placeholder = if (ru) "Почта не указана" else "No email",
                    enabled = false,
                )

                if (challenge != null) {
                    Spacer(Modifier.height(14.dp))
                    WireText(
                        text = if (ru) {
                            "Код подтверждения отправлен на ${challenge.contact}"
                        } else {
                            "Verification code sent to ${challenge.contact}"
                        },
                        size = 13.sp,
                        lineHeight = 18.sp,
                        color = SiriusColors.Muted,
                        letterSpacing = 0.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    MssShakeContainer(triggerKey = shakeKey) {
                        SiriusTextField(
                            label = if (ru) "Код из письма" else "Email code",
                            value = code,
                            onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
                            placeholder = if (ru) "6 цифр" else "6 digits",
                            keyboardType = KeyboardType.NumberPassword,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val resendEnabled = !state.deleteBusy && secondsLeft == 0
                    WireText(
                        text = if (secondsLeft > 0) {
                            if (ru) "Отправить повторно через $secondsLeft с" else "Resend in ${secondsLeft}s"
                        } else {
                            if (ru) "Отправить код повторно" else "Resend code"
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = if (resendEnabled) SiriusColors.Accent else SiriusColors.Muted,
                        letterSpacing = 0.sp,
                        modifier = Modifier
                            .clip(MssShapes.Badge)
                            .mssMenuViewPress(enabled = resendEnabled)
                            .clickable(enabled = resendEnabled) {
                                sendPending = true
                                state.requestDeleteAccountCode()
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }

                val error = state.deleteError
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    WireText(
                        text = error,
                        size = 13.sp,
                        lineHeight = 18.sp,
                        color = SiriusColors.Danger,
                        letterSpacing = 0.sp,
                    )
                }
            }

            MssDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (challenge == null) {
                    SiriusButton(
                        text = if (ru) "Получить код" else "Send code",
                        onClick = {
                            sendPending = true
                            state.requestDeleteAccountCode()
                        },
                        kind = SiriusButtonKind.Danger,
                        enabled = !state.deleteBusy,
                        loading = state.deleteBusy,
                    )
                } else {
                    SiriusButton(
                        text = if (ru) "Удалить аккаунт" else "Delete account",
                        onClick = { state.confirmDeleteAccount(code) },
                        kind = SiriusButtonKind.Danger,
                        enabled = code.length == 6 && !state.deleteBusy,
                        loading = state.deleteBusy,
                    )
                }
                SiriusButton(
                    text = if (ru) "Отмена" else "Cancel",
                    onClick = { state.handleBack() },
                    kind = SiriusButtonKind.Ghost,
                    enabled = !state.deleteBusy,
                    height = 44.dp,
                )
            }
        }
    }
}

// =============================================================================
// Password Setup Screen (`Settings -> Пароль`)
// =============================================================================

@Composable
fun PasswordSetupScreen(state: AppState) {
    val ru = state.lang != "en"
    val scrollState = rememberScrollState()
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeatPassword by rememberSaveable { mutableStateOf("") }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }
    var shakeKey by remember { mutableIntStateOf(0) }

    val hasPassword = state.profile?.passwordSet == true
    val challenge = state.passwordChangeChallenge
    val codeSent = hasPassword && challenge != null
    // P2-30: Persist wall-clock deadline and start 60s lockout ONLY when code request succeeds
    var cooldownUntilMs by rememberSaveable { mutableStateOf(0L) }
    var secondsLeft by remember {
        mutableIntStateOf(((cooldownUntilMs - currentMoscowMillis() + 999L) / 1000L).toInt().coerceAtLeast(0))
    }
    var sendPending by remember { mutableStateOf(false) }

    LaunchedEffect(state.passwordSetupBusy, sendPending) {
        if (sendPending && !state.passwordSetupBusy) {
            sendPending = false
            if (state.passwordSetupError.isNullOrBlank() && state.passwordChangeChallenge != null) {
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

    LaunchedEffect(state.passwordSetupError) {
        if (!state.passwordSetupError.isNullOrBlank()) shakeKey += 1
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background)
            .imePadding(),
    ) {
        MssTopBar(
            title = if (ru) "Пароль" else "Password",
            onBack = { state.handleBack() },
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
        )
        SettingsContentCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                WireText(
                    text = if (hasPassword) {
                        if (ru) "Изменить пароль" else "Change password"
                    } else {
                        if (ru) "Установить пароль" else "Set password"
                    },
                    size = 20.sp,
                    lineHeight = 26.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(6.dp))
                WireText(
                    text = if (hasPassword) {
                        val changed = state.profile?.passwordChangedAt.orEmpty()
                        if (changed.isNotBlank()) {
                            if (ru) {
                                "Изменён ${formatMoscowDateTime(changed)}. Подтвердите почту кодом из письма."
                            } else {
                                "Updated ${formatMoscowDateTime(changed)}. Confirm with an email code."
                            }
                        } else {
                            if (ru) "Для смены пароля подтвердите почту кодом."
                            else "Confirm your email with a code to change your password."
                        }
                    } else {
                        if (ru) "Пароль позволяет входить без одноразового кода."
                        else "Allows signing in without a one-time code."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                    letterSpacing = 0.sp,
                )
                Spacer(Modifier.height(16.dp))

                MssShakeContainer(triggerKey = shakeKey) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SiriusTextField(
                            label = if (hasPassword) {
                                if (ru) "Новый пароль" else "New password"
                            } else {
                                if (ru) "Пароль" else "Password"
                            },
                            value = password,
                            onValueChange = {
                                password = it
                                localError = null
                                state.clearPasswordSetupError()
                            },
                            placeholder = if (ru) "12–128 символов" else "12–128 characters",
                            keyboardType = KeyboardType.Password,
                            isPassword = true,
                        )
                        SiriusTextField(
                            label = if (ru) "Повторите пароль" else "Repeat password",
                            value = repeatPassword,
                            onValueChange = {
                                repeatPassword = it
                                localError = null
                                state.clearPasswordSetupError()
                            },
                            placeholder = if (ru) "Повторите пароль" else "Repeat password",
                            keyboardType = KeyboardType.Password,
                            isPassword = true,
                        )

                        if (hasPassword) {
                            val resendAllowed = !state.passwordSetupBusy && (!codeSent || secondsLeft == 0)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SiriusTextField(
                                    label = if (ru) "Код из письма" else "Email code",
                                    value = code,
                                    onValueChange = {
                                        code = it.filter { ch -> ch.isDigit() }.take(6)
                                        localError = null
                                        state.clearPasswordSetupError()
                                    },
                                    placeholder = if (ru) "6 цифр" else "6 digits",
                                    keyboardType = KeyboardType.NumberPassword,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 52.dp)
                                        .clip(MssShapes.Input)
                                        .background(SiriusColors.SurfaceContainerHigh)
                                        .mssMenuViewPress(enabled = resendAllowed)
                                        .clickable(enabled = resendAllowed) {
                                            localError = null
                                            sendPending = true
                                            state.requestPasswordChangeCode()
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WireText(
                                        text = when {
                                            state.passwordSetupBusy -> if (ru) "Отправка…" else "Sending…"
                                            !codeSent -> if (ru) "Получить код" else "Send code"
                                            secondsLeft > 0 -> if (ru) "${secondsLeft} с" else "${secondsLeft}s"
                                            else -> if (ru) "Повторить" else "Resend"
                                        },
                                        size = 13.sp,
                                        lineHeight = 16.sp,
                                        weight = FontWeight.Medium,
                                        color = if (resendAllowed) SiriusColors.Accent else SiriusColors.Muted,
                                        letterSpacing = 0.sp,
                                        softWrap = false,
                                    )
                                }
                            }
                            if (codeSent) {
                                WireText(
                                    text = if (ru) {
                                        "Код отправлен на ${challenge?.contact.orEmpty()}"
                                    } else {
                                        "Code sent to ${challenge?.contact.orEmpty()}"
                                    },
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.OnTertiaryContainer,
                                    letterSpacing = 0.sp,
                                )
                            }
                        }
                    }
                }

                val error = localError ?: state.passwordSetupError
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    WireText(
                        text = error,
                        size = 13.sp,
                        lineHeight = 18.sp,
                        color = SiriusColors.Danger,
                        letterSpacing = 0.sp,
                    )
                }
            }

            MssDivider()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
            ) {
                SiriusButton(
                    text = if (hasPassword) {
                        if (ru) "Сохранить пароль" else "Save password"
                    } else {
                        if (ru) "Установить пароль" else "Set password"
                    },
                    onClick = {
                        localError = when {
                            hasPassword && code.length != 6 ->
                                if (ru) "Введите 6-значный код из письма" else "Enter the 6-digit code"
                            password.isBlank() ->
                                if (ru) "Пароль не может состоять только из пробелов" else "Password cannot be only spaces"
                            password.length !in 12..128 ->
                                if (ru) "Пароль должен содержать 12–128 символов" else "Password must be 12–128 characters"
                            password != repeatPassword ->
                                if (ru) "Пароли не совпадают" else "Passwords do not match"
                            else -> null
                        }
                        if (localError != null) {
                            shakeKey += 1
                        } else {
                            if (hasPassword) state.changePasswordWithCode(code, password)
                            else state.setPasswordFromSettings(password)
                        }
                    },
                    enabled = !state.passwordSetupBusy,
                    loading = state.passwordSetupBusy,
                )
            }
        }
    }
}

// =============================================================================
// Private MSS Settings Layout Helpers (`Widget.Eventicious.ContentCard` / `settings/a.c`)
// =============================================================================

@Composable
private fun SettingsContentCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.contentCardMarginH, end = AppSpacing.contentCardMarginH, top = 1.dp)
            .then(
                if (!SiriusColors.isDark) {
                    Modifier.shadow(MssElevation.ContentCard, MssShapes.ContentCardTop)
                } else {
                    Modifier
                },
            )
            .clip(MssShapes.ContentCardTop)
            .background(SiriusColors.Surface),
        content = content,
    )
}

/**
 * Exact MSS `com/eventicious/profile/ui/settings/a.java` `c()` settings row:
 * `padding(horizontal = 12dp, vertical = 16dp)`, `spacedBy(8dp)`, `16sp/20sp Regular`,
 * optional trailing muted value (`maxLines = 1`), and trailing `icon_chevron_16` (`16dp`).
 */
@Composable
private fun MssSettingsRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MssShapes.Badge)
            .mssMenuViewPress(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WireText(
            text = title,
            size = 16.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = if (destructive) SiriusColors.Danger else SiriusColors.Ink,
            letterSpacing = 0.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            WireText(
                text = value,
                size = 14.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = WireIcons.ChevronRightSmall,
            contentDescription = null,
            tint = if (destructive) SiriusColors.Danger.copy(alpha = 0.7f) else SiriusColors.Muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun MssSettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MssShapes.Badge)
            .mssMenuViewPress()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WireText(
            text = title,
            size = 16.sp,
            lineHeight = 20.sp,
            weight = FontWeight.Normal,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            modifier = Modifier.weight(1f),
        )
        MssSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

/**
 * Exact MSS Compose Switch (`g1.f` — checked track tinted `eventColor` `#356AFF`,
 * smooth `200ms` thumb translation & track tint animation).
 */
@Composable
private fun MssSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) {
            SiriusColors.Accent
        } else {
            SiriusColors.Outline.copy(alpha = 0.45f)
        },
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard),
        label = "MssSwitchTrack",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = tween(MssMotion.ShortAnimMs, easing = MssMotion.FastOutExtraSlowIn),
        label = "MssSwitchThumbOffset",
    )

    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .shadow(1.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}
