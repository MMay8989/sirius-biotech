package ru.siriusbiotech.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.BIOPHARMA_INTERESTS
import ru.siriusbiotech.app.data.ONBOARDING_CATEGORIES
import ru.siriusbiotech.app.data.OwnProfilePatch
import ru.siriusbiotech.app.data.PortfolioItem
import ru.siriusbiotech.app.data.formatPhoneDisplay
import ru.siriusbiotech.app.data.formatPhoneStorage
import ru.siriusbiotech.app.data.parsePhoneParts
import ru.siriusbiotech.app.data.formatPortfolioFileSize
import ru.siriusbiotech.app.data.normalizeProfileCategory
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DashedAddButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.PhoneNumberFields
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.rememberFilePicker
import ru.siriusbiotech.app.rememberPhotoPicker

@Composable
fun EditProfileScreen(state: AppState) {
    val profile = state.profile
    if (profile == null) {
        Column(Modifier.fillMaxSize().siriusBackground()) {
            DetailTopBar(title = "Редактировать", onBack = { state.handleBack() })
            EmptyState("Профиль недоступен", "Войдите в аккаунт ещё раз.")
        }
        return
    }
    var surname by rememberSaveable { mutableStateOf(profile.surname.ifBlank { profile.name.split(" ").lastOrNull().orEmpty() }) }
    var givenName by rememberSaveable { mutableStateOf(profile.givenName.ifBlank { profile.name.split(" ").firstOrNull().orEmpty() }) }
    var patronymic by rememberSaveable { mutableStateOf(profile.patronymic) }
    var category by rememberSaveable { mutableStateOf(normalizeProfileCategory(profile.category)) }
    var company by rememberSaveable { mutableStateOf(profile.company) }
    var position by rememberSaveable { mutableStateOf(profile.position) }
    val initialPhone = remember(profile.id, profile.phone) { parsePhoneParts(profile.phone) }
    var phoneCountry by rememberSaveable { mutableStateOf(initialPhone.countryCode) }
    var phoneNational by rememberSaveable { mutableStateOf(initialPhone.nationalDigits) }
    var bio by rememberSaveable { mutableStateOf(profile.bio) }
    var interests by rememberSaveable { mutableStateOf(profile.interests) }
    val portfolioAvailable = state.portfolioEnabled
    var portfolio by remember(profile.id) { mutableStateOf(profile.portfolio) }
    var portfolioSheet by remember { mutableStateOf(false) }
    var portfolioEditIndex by remember { mutableStateOf<Int?>(null) }
    var portfolioTitle by remember { mutableStateOf("") }
    var portfolioDescription by remember { mutableStateOf("") }
    var portfolioUrl by remember { mutableStateOf("") }
    var portfolioFileId by remember { mutableStateOf("") }
    var portfolioFileName by remember { mutableStateOf("") }
    var portfolioFileMime by remember { mutableStateOf("") }
    var portfolioFileSize by remember { mutableStateOf(0L) }
    var categorySheet by remember { mutableStateOf(false) }
    var interestSheet by remember { mutableStateOf(false) }
    var customInterest by remember { mutableStateOf("") }
    val pickPhoto = rememberPhotoPicker { picked ->
        if (picked != null) state.uploadAvatar(picked) else state.showPhotoPickFailed()
    }
    val pickPortfolioFile = rememberFilePicker { picked ->
        if (picked != null) {
            state.uploadPortfolioFile(picked) { uploaded ->
                if (uploaded != null) {
                    portfolioFileId = uploaded.fileId
                    portfolioFileName = uploaded.fileName
                    portfolioFileMime = uploaded.fileMime
                    portfolioFileSize = uploaded.fileSize
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Редактировать", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            AppCard(padding = PaddingValues(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RemotePhoto(url = profile.avatarUrl, size = 56.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        WireText("Фото профиля", size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                        WireText(
                            "JPG или PNG, до 10 МБ",
                            size = 12.sp,
                            lineHeight = 15.sp,
                            color = SiriusColors.Muted,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PillButton(
                        text = if (profile.avatarUrl.isBlank()) "Добавить" else "Заменить",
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

            ProfileSection("Личные данные")
            SiriusTextField("Фамилия", surname, { surname = it }, placeholder = "Петрова")
            Spacer(Modifier.height(8.dp))
            SiriusTextField("Имя", givenName, { givenName = it }, placeholder = "Анна")
            Spacer(Modifier.height(8.dp))
            SiriusTextField("Отчество", patronymic, { patronymic = it }, placeholder = "Сергеевна")
            Spacer(Modifier.height(8.dp))
            ProfileSelectField(label = "Категория", value = category, onClick = { categorySheet = true })

            ProfileSection("Работа")
            SiriusTextField("Организация", company, { company = it }, placeholder = "BIOCAD")
            Spacer(Modifier.height(8.dp))
            SiriusTextField("Должность", position, { position = it }, placeholder = "Руководитель направления")

            ProfileSection("Контакты")
            SiriusTextField("Почта", profile.email, {}, placeholder = "name@example.com", enabled = false)
            Spacer(Modifier.height(8.dp))
            PhoneNumberFields(
                countryCode = phoneCountry,
                nationalDigits = phoneNational,
                onCountryChange = { phoneCountry = it },
                onNationalDigitsChange = { phoneNational = it },
                label = "Телефон",
            )

            ProfileSection("О себе")
            SiriusTextField("", bio, { bio = it.take(600) }, placeholder = "Расскажите о своём опыте и интересах", singleLine = false)

            ProfileSection("Интересы")
            EditInterestTags(
                interests = interests,
                onRemove = { value -> interests = interests - value },
                onAdd = { interestSheet = true },
            )

            if (portfolioAvailable) {
                ProfileSection("Портфолио")
                if (portfolio.isEmpty()) {
                    AppCard(padding = PaddingValues(15.dp)) {
                        WireText(
                            "Добавьте проекты, публикации или ссылки на материалы",
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.Muted,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        portfolio.forEachIndexed { index, item ->
                            AppCard(
                                onClick = {
                                    portfolioEditIndex = index
                                    portfolioTitle = item.title
                                    portfolioDescription = item.description
                                    portfolioUrl = item.url
                                    portfolioFileId = item.fileId
                                    portfolioFileName = item.fileName
                                    portfolioFileMime = item.fileMime
                                    portfolioFileSize = item.fileSize
                                    portfolioSheet = true
                                },
                                padding = PaddingValues(14.dp),
                            ) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Column(Modifier.weight(1f)) {
                                        WireText(
                                            item.title,
                                            size = 15.sp,
                                            lineHeight = 19.sp,
                                            weight = FontWeight.Bold,
                                            color = SiriusColors.Ink,
                                        )
                                        if (item.description.isNotBlank()) {
                                            WireText(
                                                item.description,
                                                size = 12.5.sp,
                                                lineHeight = 17.sp,
                                                color = SiriusColors.Muted,
                                                modifier = Modifier.padding(top = 3.dp),
                                            )
                                        }
                                        if (item.url.isNotBlank()) {
                                            WireText(
                                                item.url,
                                                size = 12.sp,
                                                lineHeight = 16.sp,
                                                weight = FontWeight.Medium,
                                                color = SiriusColors.TealDark,
                                                modifier = Modifier.padding(top = 4.dp),
                                                maxLines = 2,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (item.fileId.isNotBlank()) {
                                            Row(
                                                modifier = Modifier.padding(top = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(
                                                    imageVector = WireIcons.FileText,
                                                    contentDescription = null,
                                                    tint = SiriusColors.TealDark,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                                Spacer(Modifier.width(5.dp))
                                                WireText(
                                                    text = item.fileName.ifBlank { "Файл" },
                                                    size = 12.sp,
                                                    lineHeight = 16.sp,
                                                    weight = FontWeight.Medium,
                                                    color = SiriusColors.TealDark,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                )
                                                if (item.fileSize > 0) {
                                                    Spacer(Modifier.width(5.dp))
                                                    WireText(
                                                        text = formatPortfolioFileSize(item.fileSize),
                                                        size = 11.sp,
                                                        lineHeight = 14.sp,
                                                        color = SiriusColors.Muted,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(SiriusShape)
                                            .clickable { portfolio = portfolio.filterIndexed { i, _ -> i != index } },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        WireText("×", size = 20.sp, lineHeight = 21.sp, color = SiriusColors.Muted, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                DashedAddButton(
                    text = "+ Добавить",
                    onClick = {
                        portfolioEditIndex = null
                        portfolioTitle = ""
                        portfolioDescription = ""
                        portfolioUrl = ""
                        portfolioFileId = ""
                        portfolioFileName = ""
                        portfolioFileMime = ""
                        portfolioFileSize = 0L
                        portfolioSheet = true
                    },
                )

            }
            val error = state.profileError
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                WireText(error, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
            }
            Spacer(Modifier.height(16.dp))
            SiriusButton(
                text = "Сохранить",
                onClick = {
                    state.saveOwnProfile(
                        OwnProfilePatch(
                            surname = surname.trim(),
                            givenName = givenName.trim(),
                            patronymic = patronymic.trim(),
                            category = category,
                            company = company.trim(),
                            position = position.trim(),
                            phone = formatPhoneStorage(phoneCountry, phoneNational),
                            bio = bio.trim(),
                            interests = interests,
                            portfolio = if (portfolioAvailable) portfolio else null,
                        ),
                        successMessage = "Профиль сохранён",
                    ) { state.handleBack() }
                },
                enabled = surname.isNotBlank() && givenName.isNotBlank() && category.isNotBlank() && !state.profileSaving,
                loading = state.profileSaving,
                height = 52.dp,
            )
            Spacer(Modifier.height(28.dp))
        }
    }

    if (portfolioSheet && portfolioAvailable) {
        WireBottomSheet(onDismiss = { portfolioSheet = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    if (portfolioEditIndex == null) "Новый проект" else "Изменить запись",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { portfolioSheet = false })
            }
            Spacer(Modifier.height(12.dp))
            SiriusTextField(
                "Название",
                portfolioTitle,
                { portfolioTitle = it.take(200) },
                placeholder = "Название проекта или публикации",
            )
            Spacer(Modifier.height(8.dp))
            SiriusTextField(
                "Описание",
                portfolioDescription,
                { portfolioDescription = it.take(2000) },
                placeholder = "Кратко опишите проект",
                singleLine = false,
            )
            Spacer(Modifier.height(8.dp))
            SiriusTextField(
                "Ссылка",
                portfolioUrl,
                { portfolioUrl = it.take(1000) },
                placeholder = "https://...",
                keyboardType = KeyboardType.Uri,
            )
            Spacer(Modifier.height(12.dp))
            WireText(
                text = "Файл",
                size = 11.sp,
                lineHeight = 14.sp,
                weight = FontWeight.SemiBold,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(6.dp))
            if (portfolioFileId.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .background(SiriusColors.SoftBg)
                        .border(1.5.dp, SiriusColors.Line, SiriusShape)
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.FileText,
                        contentDescription = null,
                        tint = SiriusColors.TealDark,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        WireText(
                            text = portfolioFileName.ifBlank { "Файл" },
                            size = 13.sp,
                            lineHeight = 17.sp,
                            weight = FontWeight.Bold,
                            color = SiriusColors.Ink,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        if (portfolioFileSize > 0) {
                            WireText(
                                text = formatPortfolioFileSize(portfolioFileSize),
                                size = 11.sp,
                                lineHeight = 14.sp,
                                color = SiriusColors.Muted,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(SiriusShape)
                            .clickable {
                                portfolioFileId = ""
                                portfolioFileName = ""
                                portfolioFileMime = ""
                                portfolioFileSize = 0L
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        WireText("×", size = 20.sp, lineHeight = 21.sp, color = SiriusColors.Muted, softWrap = false)
                    }
                }
            } else {
                PillButton(
                    text = if (state.portfolioUploading) "Загрузка файла…" else "Прикрепить файл",
                    onClick = pickPortfolioFile,
                    primary = false,
                    enabled = !state.portfolioUploading,
                    loading = state.portfolioUploading,
                    height = 44.dp,
                    horizontalPadding = 14.dp,
                    fontSize = 12.5.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
            SiriusButton(
                text = if (portfolioEditIndex == null) "Добавить" else "Сохранить",
                onClick = {
                    val cleanTitle = portfolioTitle.trim()
                    if (cleanTitle.isNotEmpty()) {
                        val item = PortfolioItem(
                            title = cleanTitle,
                            description = portfolioDescription.trim(),
                            url = portfolioUrl.trim(),
                            fileId = portfolioFileId,
                            fileName = portfolioFileName,
                            fileMime = portfolioFileMime,
                            fileSize = portfolioFileSize,
                        )
                        val index = portfolioEditIndex
                        portfolio = if (index == null) {
                            portfolio + item
                        } else {
                            portfolio.mapIndexed { i, old -> if (i == index) item else old }
                        }
                    }
                    portfolioSheet = false
                },
                enabled = portfolioTitle.isNotBlank() && portfolio.size < 30 && !state.portfolioUploading,
                height = 50.dp,
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    if (categorySheet) {
        WireBottomSheet(onDismiss = { categorySheet = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    "Категория участника",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { categorySheet = false })
            }
            Spacer(Modifier.height(12.dp))
            ONBOARDING_CATEGORIES.forEach { value ->
                val selected = category == value
                val shape = SiriusShape
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 7.dp)
                        .clip(shape)
                        .background(if (selected) SiriusColors.TealTint else SiriusColors.Surface)
                        .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.Line, shape)
                        .clickable {
                            category = value
                            categorySheet = false
                        }
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        value,
                        size = 13.5.sp,
                        lineHeight = 17.sp,
                        weight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = SiriusColors.Ink,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(21.dp)
                            .clip(SiriusShape)
                            .background(if (selected) SiriusColors.TealDark else SiriusColors.Surface)
                            .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.LineStrong, SiriusShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(WireIcons.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                }
            }
        }
    }

    if (interestSheet) {
        WireBottomSheet(onDismiss = { interestSheet = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    "Добавить интерес",
                    size = 19.sp,
                    lineHeight = 23.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                CloseButton(onClick = { interestSheet = false })
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SiriusTextField("", customInterest, { customInterest = it.take(60) }, placeholder = "Свой интерес", modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                PillButton(
                    text = "+",
                    onClick = {
                        val clean = customInterest.trim()
                        if (clean.isNotEmpty() && clean !in interests && interests.size < 20) interests = interests + clean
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
            InterestSuggestionChipsForEdit(
                selected = interests,
                onToggle = { value ->
                    interests = when {
                        value in interests -> interests - value
                        interests.size >= 20 -> interests
                        else -> interests + value
                    }
                },
            )
            Spacer(Modifier.height(16.dp))
            SiriusButton("Готово", { interestSheet = false }, height = 50.dp)
        }
    }
}

@Composable
private fun ProfileSection(title: String) {
    Spacer(Modifier.height(18.dp))
    WireText(title, size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ProfileSelectField(label: String, value: String, onClick: () -> Unit) {
    val shape = SiriusShape
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 10.dp),
    ) {
        Column {
            WireText(label, size = 11.sp, lineHeight = 14.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                WireText(
                    value,
                    size = 14.5.sp,
                    lineHeight = 19.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                WireText("›", size = 17.sp, lineHeight = 18.sp, color = SiriusColors.Muted, softWrap = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditInterestTags(
    interests: List<String>,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        interests.forEach { interest ->
            val shape = SiriusShape
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(SiriusColors.Surface)
                    .border(1.5.dp, SiriusColors.Line, shape)
                    .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WireText(interest, size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Ink, maxLines = 1)
                Spacer(Modifier.width(5.dp))
                Box(Modifier.size(20.dp).clip(SiriusShape).clickable { onRemove(interest) }, contentAlignment = Alignment.Center) {
                    WireText("×", size = 16.sp, lineHeight = 17.sp, color = SiriusColors.Muted, softWrap = false)
                }
            }
        }
        DashedAddButton(text = "+ Добавить", onClick = onAdd)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterestSuggestionChipsForEdit(selected: List<String>, onToggle: (String) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        BIOPHARMA_INTERESTS.forEach { item ->
            WireChip(item, selected = item in selected, onClick = { onToggle(item) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactVisibilityScreen(state: AppState) {
    val profile = state.profile
    var emailVisibility by rememberSaveable { mutableStateOf(profile?.emailVisibility ?: "after_meeting") }
    var phoneVisibility by rememberSaveable { mutableStateOf(profile?.phoneVisibility ?: "after_meeting") }
    val options = listOf("all" to "Всем", "after_meeting" to "После встречи", "nobody" to "Никому")

    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Видимость контактов", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            WireText("Выберите, кто увидит ваши контактные данные в профиле.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted)
            Spacer(Modifier.height(12.dp))
            AppCard(padding = PaddingValues(17.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WireText("Почта", size = 15.sp, lineHeight = 19.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                    WireText(
                        profile?.email.orEmpty().ifBlank { "Не указана" },
                        size = 12.sp,
                        lineHeight = 15.sp,
                        color = SiriusColors.Muted,
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    options.forEach { (value, label) ->
                        WireChip(label, selected = emailVisibility == value, onClick = { emailVisibility = value })
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            AppCard(padding = PaddingValues(17.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WireText("Телефон", size = 15.sp, lineHeight = 19.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                    WireText(
                        formatPhoneDisplay(profile?.phone.orEmpty()).ifBlank { "Не указан" },
                        size = 12.sp,
                        lineHeight = 15.sp,
                        color = SiriusColors.Muted,
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    options.forEach { (value, label) ->
                        WireChip(label, selected = phoneVisibility == value, onClick = { phoneVisibility = value })
                    }
                }
            }
            WireText(
                "«После встречи» — контакты видны только тем, с кем у вас есть подтверждённая встреча.",
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                modifier = Modifier.padding(top = 10.dp),
            )
            val error = state.profileError
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                WireText(error, size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
            }
            Spacer(Modifier.height(14.dp))
            SiriusButton(
                text = "Сохранить",
                onClick = {
                    state.saveOwnProfile(
                        OwnProfilePatch(emailVisibility = emailVisibility, phoneVisibility = phoneVisibility),
                        successMessage = "Видимость контактов сохранена",
                    ) { state.handleBack() }
                },
                enabled = !state.profileSaving,
                loading = state.profileSaving,
                height = 52.dp,
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}
