package ru.siriusbiotech.app.screens

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.BIOPHARMA_INTERESTS
import ru.siriusbiotech.app.data.ONBOARDING_CATEGORIES
import ru.siriusbiotech.app.data.OwnProfilePatch
import ru.siriusbiotech.app.data.normalizeInterestTag
import ru.siriusbiotech.app.data.normalizeInterestTags
import ru.siriusbiotech.app.data.normalizeProfileCategory
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssBottomSheetItem
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssFilterChip
import ru.siriusbiotech.app.design.MssFiltersHeader
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssZoomableImageOverlay
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress
import ru.siriusbiotech.app.rememberPhotoPicker

// ---------------------------------------------------------------------------
// EditProfileScreen — 100% Authentic MSS Profile Edit + Tags Selection
// ---------------------------------------------------------------------------

@Composable
fun EditProfileScreen(state: AppState) {
    val ru = state.lang != "en"
    val profile = state.profile
    if (profile == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ProfileMssColors.Canvas),
        ) {
            ProfileMssTopBar(
                title = if (ru) "Профиль" else "Profile",
                onBack = { state.handleBack() },
            )
            ProfileMssSheet(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    MssEmptyState(
                        message = if (ru) "Профиль недоступен" else "Profile unavailable",
                        icon = WireIcons.EmptyAttendees,
                        iconSize = 84.dp,
                    )
                }
            }
        }
        return
    }

    val scrollState = rememberScrollState()
    val scrolled = scrollState.value > 0

    val initialGiven = remember(profile.id, profile.givenName, profile.surname, profile.name) {
        if (profile.givenName.isNotBlank() || profile.surname.isNotBlank()) {
            profile.givenName
        } else {
            profile.name.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        }
    }
    val initialSurname = remember(profile.id, profile.givenName, profile.surname, profile.name) {
        if (profile.givenName.isNotBlank() || profile.surname.isNotBlank()) {
            profile.surname
        } else {
            profile.name.trim().split(Regex("\\s+")).drop(1).joinToString(" ")
        }
    }

    var surname by rememberSaveable(profile.id, initialSurname) { mutableStateOf(initialSurname) }
    var givenName by rememberSaveable(profile.id, initialGiven) { mutableStateOf(initialGiven) }
    var patronymic by rememberSaveable(profile.id, profile.patronymic) { mutableStateOf(profile.patronymic) }
    var category by rememberSaveable(profile.id, profile.category) { mutableStateOf(normalizeProfileCategory(profile.category)) }
    var company by rememberSaveable(profile.id, profile.company) { mutableStateOf(profile.company) }
    var position by rememberSaveable(profile.id, profile.position) { mutableStateOf(profile.position) }
    var phone by rememberSaveable(profile.id, profile.phone) { mutableStateOf(profile.phone.take(40)) }
    var bio by rememberSaveable(profile.id, profile.bio) { mutableStateOf(profile.bio) }
    var interests by rememberSaveable(profile.id, profile.interests, ru) {
        mutableStateOf(normalizeInterestTags(profile.interests, ru = ru))
    }

    var categorySheet by remember { mutableStateOf(false) }
    var tagsSelectionOpen by remember { mutableStateOf(false) }
    var zoomAvatarUrl by remember { mutableStateOf<String?>(null) }

    // P2-31: Ignore null picker result on cancel instead of showing false error toast
    val pickPhoto = rememberPhotoPicker { picked ->
        if (picked != null) state.uploadAvatar(picked)
    }

    val displayName = listOf(givenName, surname).filter { it.isNotBlank() }.joinToString(" ").ifBlank { profile.name }
    val effectiveInterests = remember(interests, state.interestProfile) {
        collectEffectiveUserInterests(interests, state.interestProfile)
    }
    // P1-41: Pass state.interestProfile + rawProfileInterests so EditProfileScreen % matches ProfileScreen 1:1
    val completionPercent = calculateProfileCompletionPercent(
        name = displayName,
        avatarUrl = profile.avatarUrl,
        company = company,
        position = position,
        bio = bio,
        phone = phone,
        email = profile.email,
        interests = effectiveInterests,
        interestProfile = state.interestProfile,
        rawProfileInterests = interests,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ProfileMssColors.Canvas)
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ProfileMssTopBar(
                title = if (ru) "Редактировать профиль" else "Edit profile",
                onBack = { state.handleBack() },
                scrolled = scrolled,
            )

            ProfileMssSheet(modifier = Modifier.weight(1f)) {
                ProfileMssCompletionBar(percent = completionPercent, ru = ru)
                ProfileMssInlineShadow(scrolled = scrolled)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(AppSpacing.contentCardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ProfileMssGroupHeader(
                        icon = WireIcons.Profile,
                        title = if (ru) "Основные данные" else "Personal info",
                    )

                    ProfileMssPhotoPicker(
                        name = displayName,
                        avatarUrl = profile.avatarUrl,
                        loading = state.avatarUploading,
                        ru = ru,
                        onPreviewAvatar = { url -> zoomAvatarUrl = url },
                        onPickPhoto = pickPhoto,
                    )

                    ProfileMssField(
                        label = if (ru) "Имя" else "First name",
                        value = givenName,
                        onValueChange = { givenName = it.take(60) },
                    )
                    ProfileMssField(
                        label = if (ru) "Фамилия" else "Last name",
                        value = surname,
                        onValueChange = { surname = it.take(60) },
                    )
                    ProfileMssField(
                        label = if (ru) "Отчество" else "Middle name",
                        value = patronymic,
                        onValueChange = { patronymic = it.take(60) },
                    )
                    EditSelectField(
                        label = if (ru) "Категория" else "Category",
                        value = category,
                        onClick = { categorySheet = true },
                    )

                    ProfileMssGroupHeader(
                        icon = WireIcons.Todo,
                        title = if (ru) "Организация и должность" else "Organization & role",
                    )
                    ProfileMssField(
                        label = if (ru) "Организация" else "Organization",
                        value = company,
                        onValueChange = { company = it.take(120) },
                    )
                    ProfileMssField(
                        label = if (ru) "Должность" else "Position",
                        value = position,
                        onValueChange = { position = it.take(120) },
                    )

                    ProfileMssGroupHeader(
                        icon = WireIcons.Info,
                        title = if (ru) "О себе" else "About",
                    )
                    ProfileMssField(
                        label = if (ru) "О себе" else "About",
                        value = bio,
                        onValueChange = { bio = it.take(600) },
                        placeholder = if (ru) "Расскажите об опыте и задачах" else "Experience and goals",
                        singleLine = false,
                        minHeight = 96.dp,
                    )

                    ProfileMssGroupHeader(
                        icon = WireIcons.Phone,
                        title = if (ru) "Контакты" else "Contacts",
                    )
                    ProfileMssField(
                        label = if (ru) "Почта" else "Email",
                        value = profile.email,
                        onValueChange = {},
                        enabled = false,
                    )
                    ProfileMssField(
                        label = if (ru) "Телефон" else "Phone",
                        value = phone,
                        onValueChange = { phone = it.take(40) },
                        placeholder = "+7 (999) 123-45-67",
                        keyboardType = KeyboardType.Phone,
                    )

                    ProfileMssGroupHeader(
                        icon = WireIcons.Tags,
                        title = if (ru) "Интересы" else "Interests",
                        iconTint = Color.Unspecified,
                    )
                    EditInterestTags(
                        interests = interests,
                        ru = ru,
                        onRemove = { value -> interests = interests - value },
                        onAdd = { tagsSelectionOpen = true },
                    )

                    Spacer(Modifier.height(8.dp))
                }

                MssDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ProfileMssColors.Sheet)
                        .navigationBarsPadding()
                        .padding(AppSpacing.contentCardPadding),
                ) {
                    val error = state.profileError
                    if (!error.isNullOrBlank()) {
                        WireText(
                            text = error,
                            size = 12.sp,
                            lineHeight = 16.sp,
                            color = ProfileMssColors.Danger,
                            letterSpacing = 0.sp,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    ProfileMssPrimaryButton(
                        text = if (ru) "Сохранить" else "Save",
                        onClick = {
                            state.saveOwnProfile(
                                OwnProfilePatch(
                                    surname = surname.trim(),
                                    givenName = givenName.trim(),
                                    patronymic = patronymic.trim(),
                                    category = category,
                                    company = company.trim(),
                                    position = position.trim(),
                                    phone = phone.trim(),
                                    bio = bio.trim(),
                                    interests = interests,
                                ),
                                successMessage = if (ru) "Профиль сохранён" else "Profile saved",
                            ) { state.handleBack() }
                        },
                        enabled = (givenName.isNotBlank() || surname.isNotBlank()) && !state.profileSaving,
                        loading = state.profileSaving,
                        height = 52.dp,
                    )
                }
            }
        }

        // Authentic MSS Category Bottom Sheet (bottom_sheet_view.xml + bottom_sheet_item_view.xml)
        MssBottomSheet(
            visible = categorySheet,
            onDismiss = { categorySheet = false },
            title = if (ru) "Категория участника" else "Participant category",
            showCloseButton = true,
        ) {
            ONBOARDING_CATEGORIES.forEachIndexed { index, value ->
                if (index > 0) {
                    MssDivider(startIndent = 16.dp)
                }
                MssBottomSheetItem(
                    text = value,
                    selected = category == value,
                    onClick = {
                        category = value
                        categorySheet = false
                    },
                )
            }
        }

        // Authentic MSS tags_selection_view.xml checklist modal
        if (tagsSelectionOpen) {
            MssTagsSelectionOverlay(
                selectedTags = interests,
                ru = ru,
                onDismiss = { tagsSelectionOpen = false },
                onConfirm = { chosen ->
                    interests = chosen
                    tagsSelectionOpen = false
                },
            )
        }

        // Fullscreen pinch-to-zoom MSS image viewer on avatar tap
        MssZoomableImageOverlay(
            imageUrl = zoomAvatarUrl,
            onDismiss = { zoomAvatarUrl = null },
        )
    }
}

// ---------------------------------------------------------------------------
// Authentic MSS tags_selection_view.xml + filters_header_item_view.xml +
// tag_selection_item_view.xml
// ---------------------------------------------------------------------------

@Composable
internal fun MssTagsSelectionOverlay(
    selectedTags: List<String>,
    ru: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    maxTags: Int = 20,
) {
    // P1-46: Normalize both catalog and selected tags to eliminate raw English RecSys slugs and duplicates
    val baseCatalog = remember(ru) { normalizeInterestTags(BIOPHARMA_INTERESTS, ru = ru) }
    val baseCatalogKeys = remember(baseCatalog) {
        baseCatalog.map { it.lowercase().replace('ё', 'е') }.toSet()
    }
    val normalizedInitial = remember(selectedTags, ru) {
        normalizeInterestTags(selectedTags, ru = ru)
    }
    var draft by remember(normalizedInitial) { mutableStateOf(normalizedInitial) }
    var customTopic by remember { mutableStateOf("") }
    var customAdded by remember(normalizedInitial, baseCatalogKeys) {
        mutableStateOf(
            normalizedInitial.filter { it.lowercase().replace('ё', 'е') !in baseCatalogKeys },
        )
    }
    val allTags = remember(customAdded, baseCatalog) {
        val seen = LinkedHashSet<String>()
        buildList {
            for (tag in customAdded + baseCatalog) {
                val key = tag.lowercase().replace('ё', 'е')
                if (seen.add(key)) add(tag)
            }
        }
    }
    val listScroll = rememberScrollState()
    val scrolled = listScroll.value > 0

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ProfileMssColors.Canvas)
                .imePadding(),
        ) {
            // Top bar matching tags_selection_view.xml (56dp + Back ← + right actionView)
            MssTopBar(
                title = if (ru) "Интересы" else "Topics",
                onBack = onDismiss,
                scrolled = scrolled,
                backgroundColor = ProfileMssColors.Canvas,
                contentColor = ProfileMssColors.Ink,
                actions = {
                    WireText(
                        text = if (draft.isNotEmpty()) {
                            if (ru) "Сбросить" else "Clear"
                        } else {
                            if (ru) "Не сейчас" else "Not now"
                        },
                        size = 14.sp,
                        lineHeight = 20.sp,
                        weight = FontWeight.Medium,
                        color = ProfileMssColors.Blue,
                        letterSpacing = 0.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .mssMenuViewPress()
                            .clickable {
                                if (draft.isNotEmpty()) {
                                    draft = emptyList()
                                } else {
                                    onDismiss()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                },
            )

            // Widget.Eventicious.ContentCard (10dp H margin, 6dp top corners, 1dp elevation)
            ProfileMssSheet(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(listScroll),
                ) {
                    // Exact filters_header_item_view.xml
                    MssFiltersHeader(
                        title = if (ru) "Выберите темы" else "Choose topics",
                        description = if (ru) {
                            "Отметьте интересные направления биотехнологий"
                        } else {
                            "Select biotech topics that match your work"
                        },
                        showTagsGlyph = true,
                    )

                    // Optional custom topic input in MSS 8dp filled input style
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProfileMssField(
                            label = "",
                            value = customTopic,
                            onValueChange = { customTopic = it.take(60) },
                            placeholder = if (ru) "Добавить свою тему" else "Add custom topic",
                            minHeight = 48.dp,
                            modifier = Modifier.weight(1f),
                        )
                        val canAdd = customTopic.isNotBlank() && draft.size < maxTags
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(ProfileMssFieldShape)
                                .background(if (canAdd) ProfileMssColors.Blue else ProfileMssColors.FieldBg)
                                .mssMenuViewPress(enabled = canAdd)
                                .clickable(enabled = canAdd) {
                                    val clean = normalizeInterestTag(customTopic.trim(), ru = ru)
                                    val cleanKey = clean.lowercase().replace('ё', 'е')
                                    if (clean.isNotEmpty()) {
                                        val inCustom = customAdded.any { it.lowercase().replace('ё', 'е') == cleanKey }
                                        if (!inCustom && cleanKey !in baseCatalogKeys) {
                                            customAdded = listOf(clean) + customAdded
                                        }
                                        val inDraft = draft.any { it.lowercase().replace('ё', 'е') == cleanKey }
                                        if (!inDraft && draft.size < maxTags) {
                                            draft = listOf(clean) + draft
                                        }
                                    }
                                    customTopic = ""
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.Plus,
                                contentDescription = if (ru) "Добавить" else "Add",
                                tint = if (canAdd) Color.White else ProfileMssColors.Muted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    MssDivider()

                    // Exact tag_selection_item_view.xml checklist rows
                    allTags.forEachIndexed { index, tag ->
                        val tagKey = tag.lowercase().replace('ё', 'е')
                        val isSelected = draft.any { it.lowercase().replace('ё', 'е') == tagKey }
                        MssTagSelectionRow(
                            title = normalizeInterestTag(tag, ru = ru),
                            dotColor = mssTagDotColor(tag),
                            selected = isSelected,
                            showDivider = index < allTags.lastIndex,
                            onClick = {
                                draft = when {
                                    isSelected -> draft.filterNot { it.lowercase().replace('ё', 'е') == tagKey }
                                    draft.size >= maxTags -> draft
                                    else -> draft + tag
                                }
                            },
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                }

                // Exact tags_selection_view.xml footer: MaterialDivider + full-width confirmButton
                MssDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ProfileMssColors.Sheet)
                        .navigationBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    val confirmLabel = when {
                        draft.isEmpty() -> if (ru) "Применить выбор" else "Apply selection"
                        else -> if (ru) "Применить выбор (${draft.size})" else "Apply selection (${draft.size})"
                    }
                    ProfileMssPrimaryButton(
                        text = confirmLabel,
                        onClick = { onConfirm(draft) },
                        height = 52.dp,
                    )
                }
            }
        }
    }
}

/**
 * Exact `res/layout/tag_selection_item_view.xml` (`ui/schedule/tags/h.java`):
 * - `12dp × 12dp` color dot (`marginStart = 14dp`).
 * - `16sp Regular` `#2A333D` title (`marginHorizontal = 16dp`, `marginVertical = 14dp`).
 * - Trailing `24dp` `icon_check_24` tinted `#356AFF` (`marginHorizontal = 16dp`, animated visibility).
 * - Inset `1dp` `MaterialDivider` starting at `42dp` (`14 + 12 + 16`) aligned with title text.
 */
@Composable
private fun MssTagSelectionRow(
    title: String,
    dotColor: Color,
    selected: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(start = 14.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(16.dp))
            WireText(
                text = title,
                size = 16.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Normal,
                color = ProfileMssColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = selected,
                    enter = fadeIn(tween(150, easing = MssMotion.Standard)) +
                        scaleIn(tween(150, easing = MssMotion.Standard), initialScale = 0.75f),
                    exit = fadeOut(tween(120, easing = MssMotion.Standard)) +
                        scaleOut(tween(120, easing = MssMotion.Standard), targetScale = 0.75f),
                ) {
                    Icon(
                        imageVector = WireIcons.Check,
                        contentDescription = null,
                        tint = ProfileMssColors.Blue,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        if (showDivider) {
            MssDivider(startIndent = 42.dp)
        }
    }
}

@Composable
private fun EditSelectField(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(ProfileMssFieldShape)
            .background(ProfileMssColors.FieldBg)
            .mssMenuViewPress()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = label,
                size = 12.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = ProfileMssColors.Muted,
                letterSpacing = 0.sp,
            )
            Spacer(Modifier.height(2.dp))
            WireText(
                text = value,
                size = 16.sp,
                lineHeight = 20.sp,
                color = ProfileMssColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = ProfileMssIcons.ChevronRight,
            contentDescription = null,
            tint = ProfileMssColors.Muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditInterestTags(
    interests: List<String>,
    ru: Boolean,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ProfileMssFieldShape)
            .background(ProfileMssColors.FieldBg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (interests.isEmpty()) {
            WireText(
                text = if (ru) "Интересы не выбраны" else "No topics selected",
                size = 14.sp,
                lineHeight = 20.sp,
                color = ProfileMssColors.Muted,
                letterSpacing = 0.sp,
            )
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                interests.forEach { interest ->
                    Row(
                        modifier = Modifier
                            .clip(ProfileMssChipShape)
                            .background(ProfileMssColors.Sheet)
                            .border(1.dp, ProfileMssColors.Hairline, ProfileMssChipShape)
                            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(mssTagDotColor(interest)),
                        )
                        Spacer(Modifier.width(6.dp))
                        WireText(
                            text = normalizeInterestTag(interest, ru = ru),
                            size = 13.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = ProfileMssColors.Ink,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .mssMenuViewPress()
                                .clickable { onRemove(interest) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = ProfileMssIcons.Close,
                                contentDescription = null,
                                tint = ProfileMssColors.Muted,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .clip(ProfileMssChipShape)
                .background(ProfileMssColors.BlueSoft)
                .mssMenuViewPress()
                .clickable(onClick = onAdd)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = if (ru) "+ Выбрать темы" else "+ Choose topics",
                size = 13.sp,
                lineHeight = 16.sp,
                weight = FontWeight.Medium,
                color = ProfileMssColors.Blue,
                letterSpacing = 0.sp,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// ContactVisibilityScreen — Authentic MSS Contact Privacy Controls
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactVisibilityScreen(state: AppState) {
    val ru = state.lang != "en"
    val profile = state.profile
    val scrollState = rememberScrollState()
    val scrolled = scrollState.value > 0

    var emailVisibility by rememberSaveable { mutableStateOf(profile?.emailVisibility ?: "after_meeting") }
    var phoneVisibility by rememberSaveable { mutableStateOf(profile?.phoneVisibility ?: "after_meeting") }
    val options = if (ru) {
        listOf("all" to "Всем", "after_meeting" to "После встречи", "nobody" to "Никому")
    } else {
        listOf("all" to "Everyone", "after_meeting" to "After meeting", "nobody" to "No one")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ProfileMssColors.Canvas)
            .imePadding(),
    ) {
        ProfileMssTopBar(
            title = if (ru) "Видимость контактов" else "Contact visibility",
            onBack = { state.handleBack() },
            scrolled = scrolled,
        )
        ProfileMssSheet(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(AppSpacing.contentCardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                WireText(
                    text = if (ru) {
                        "Выберите, кому будут видны ваши контактные данные."
                    } else {
                        "Choose who can see your contact details."
                    },
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = ProfileMssColors.Muted,
                    letterSpacing = 0.sp,
                )

                VisibilityGroupBlock(
                    title = if (ru) "Почта" else "Email",
                    value = profile?.email.orEmpty().ifBlank { if (ru) "Не указана" else "Not set" },
                    options = options,
                    selectedValue = emailVisibility,
                    onSelect = { emailVisibility = it },
                )

                VisibilityGroupBlock(
                    title = if (ru) "Телефон" else "Phone",
                    value = profile?.phone.orEmpty().ifBlank { if (ru) "Не указан" else "Not set" },
                    options = options,
                    selectedValue = phoneVisibility,
                    onSelect = { phoneVisibility = it },
                )

                WireText(
                    text = if (ru) {
                        "«После встречи» — контакты открываются участникам с подтверждённой встречей."
                    } else {
                        "\"After meeting\" shares contacts with participants who have a confirmed meeting."
                    },
                    size = 12.sp,
                    lineHeight = 16.sp,
                    color = ProfileMssColors.Muted,
                    letterSpacing = 0.sp,
                )
            }

            MssDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ProfileMssColors.Sheet)
                    .navigationBarsPadding()
                    .padding(AppSpacing.contentCardPadding),
            ) {
                val error = state.profileError
                if (!error.isNullOrBlank()) {
                    WireText(
                        text = error,
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = ProfileMssColors.Danger,
                        letterSpacing = 0.sp,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                ProfileMssPrimaryButton(
                    text = if (ru) "Сохранить" else "Save",
                    onClick = {
                        state.saveOwnProfile(
                            OwnProfilePatch(
                                emailVisibility = emailVisibility,
                                phoneVisibility = phoneVisibility,
                            ),
                            successMessage = if (ru) "Видимость контактов сохранена" else "Contact visibility saved",
                        ) { state.handleBack() }
                    },
                    enabled = !state.profileSaving,
                    loading = state.profileSaving,
                    height = 52.dp,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisibilityGroupBlock(
    title: String,
    value: String,
    options: List<Pair<String, String>>,
    selectedValue: String,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ProfileMssFieldShape)
            .background(ProfileMssColors.FieldBg)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WireText(
                text = title,
                size = 16.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = ProfileMssColors.Ink,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            WireText(
                text = value,
                size = 13.sp,
                lineHeight = 18.sp,
                color = ProfileMssColors.Muted,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (optionValue, label) ->
                MssFilterChip(
                    text = label,
                    selected = selectedValue == optionValue,
                    onClick = { onSelect(optionValue) },
                )
            }
        }
    }
}
