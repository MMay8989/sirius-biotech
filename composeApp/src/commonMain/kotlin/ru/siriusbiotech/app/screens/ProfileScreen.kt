package ru.siriusbiotech.app.screens

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.formatPhoneDisplay
import ru.siriusbiotech.app.data.formatPortfolioFileSize
import ru.siriusbiotech.app.data.UserProfile
import ru.siriusbiotech.app.data.personCategory
import ru.siriusbiotech.app.data.personInterests
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.PhotoHero
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SharedHeader
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.rememberFileOpener
import ru.siriusbiotech.app.design.rememberPhotoPullConnection
import ru.siriusbiotech.app.design.rememberPhotoPullState
import ru.siriusbiotech.app.design.PhotoPullHeader

@Composable
fun ProfileScreen(state: AppState) {
    if (state.isGuest) {
        GuestProfileScreen(state)
        return
    }
    val profile = state.profile
    var confirmLogout by remember { mutableStateOf(false) }
    val fileOpener = rememberFileOpener()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        if (profile == null) {
            EmptyState(title = "Профиль недоступен", text = "Войдите в аккаунт ещё раз.")
            return@Column
        }
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 340.dp
            val scrollState = rememberScrollState()
            val photoPull = rememberPhotoPullState()
            val scrollConnection = rememberPhotoPullConnection(scrollState, photoPull, compact)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollConnection)
                    .verticalScroll(scrollState)
                    .navigationBarsPadding(),
            ) {
                PhotoPullHeader(
                    progress = photoPull.progress,
                    compact = compact,
                    imageUrl = profile.avatarUrl,
                    avatarSize = if (compact) 100.dp else 112.dp,
                    modifier = Modifier.semantics {
                        customActions = listOf(
                            CustomAccessibilityAction(
                                if (photoPull.expanded) "Свернуть фото" else "Развернуть фото",
                            ) {
                                photoPull.toggle()
                                true
                            },
                        )
                    },
                    collapsedTop = {
                        OwnHeaderButton("←", "Назад", { state.handleBack() })
                        OwnHeaderButton("", "Редактировать профиль", { state.openEditProfile() }, icon = WireIcons.Pencil)
                    },
                    expandedTop = {
                        OwnHeroButton("←", "Назад", { state.handleBack() })
                        OwnHeroButton("", "Редактировать профиль", { state.openEditProfile() }, icon = WireIcons.Pencil)
                    },
                    collapsedText = {
                        OwnNameLines(profile, light = false, expanded = false)
                        Spacer(Modifier.height(6.dp))
                        WireText(
                            text = listOf(profile.position, profile.company).filter { it.isNotBlank() }.joinToString(", "),
                            size = 13.sp,
                            lineHeight = 17.sp,
                            color = SiriusColors.Muted,
                            textAlign = TextAlign.Center,
                        )
                    },
                    expandedText = {
                        OwnNameLines(profile, light = true, expanded = true)
                        Spacer(Modifier.height(5.dp))
                        WireText(
                            text = listOf(profile.position, profile.company).filter { it.isNotBlank() }.joinToString(", "),
                            size = 13.sp,
                            lineHeight = 17.sp,
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 2,
                        )
                    },
                )
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 17.dp)) {
                Spacer(Modifier.height(20.dp))
                if (profile.bio.isNotBlank()) {
                    WireText("О себе", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                    Spacer(Modifier.height(7.dp))
                    WireText(
                        text = profile.bio,
                        size = 14.5.sp,
                        lineHeight = 21.sp,
                        color = SiriusColors.Muted,
                    )
                    Spacer(Modifier.height(20.dp))
                }
                WireText("Сведения", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                Spacer(Modifier.height(9.dp))
                AppCard(padding = PaddingValues(17.dp)) {
                    OwnInfoPair("Организация", profile.company.ifBlank { "Не указана" })
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                    Spacer(Modifier.height(10.dp))
                    OwnInfoPair("Должность", profile.position.ifBlank { "Не указана" })
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                    Spacer(Modifier.height(10.dp))
                    OwnInfoPair("Категория", profile.category.ifBlank { personCategory(profile.id) })
                }
                Spacer(Modifier.height(20.dp))
                WireText("Интересы", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                Spacer(Modifier.height(9.dp))
                if (profile.interests.isEmpty()) {
                    WireText("Интересы не указаны", size = 13.5.sp, lineHeight = 18.sp, color = SiriusColors.Muted)
                } else {
                    profile.interests.chunked(2).forEach { rowTags ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            rowTags.forEach { Tag(it) }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                WireText("Портфолио", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                Spacer(Modifier.height(9.dp))
                if (profile.portfolio.isEmpty()) {
                    AppCard(padding = PaddingValues(17.dp)) {
                        WireText(
                            text = "Портфолио пока не заполнено",
                            size = 13.sp,
                            lineHeight = 18.sp,
                            color = SiriusColors.Muted,
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        profile.portfolio.forEach { item ->
                            AppCard(padding = PaddingValues(16.dp)) {
                                WireText(
                                    text = item.title,
                                    size = 15.sp,
                                    lineHeight = 19.sp,
                                    weight = FontWeight.Bold,
                                    color = SiriusColors.Ink,
                                )
                                if (item.description.isNotBlank()) {
                                    WireText(
                                        text = item.description,
                                        size = 13.sp,
                                        lineHeight = 18.sp,
                                        color = SiriusColors.Muted,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                                if (item.url.isNotBlank()) {
                                    WireText(
                                        text = item.url,
                                        size = 12.5.sp,
                                        lineHeight = 16.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.TealDark,
                                        modifier = Modifier.padding(top = 5.dp),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (item.fileId.isNotBlank()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp)
                                            .clip(SiriusShape)
                                            .background(SiriusColors.SoftBg)
                                            .border(1.dp, SiriusColors.Line, SiriusShape)
                                            .clickable { state.openPortfolioFile(item) { fileOpener(it) } }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = WireIcons.FileText,
                                            contentDescription = null,
                                            tint = SiriusColors.TealDark,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            WireText(
                                                text = item.fileName.ifBlank { "Файл" },
                                                size = 12.5.sp,
                                                lineHeight = 16.sp,
                                                weight = FontWeight.SemiBold,
                                                color = SiriusColors.Ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (item.fileSize > 0) {
                                                WireText(
                                                    text = formatPortfolioFileSize(item.fileSize),
                                                    size = 11.sp,
                                                    lineHeight = 14.sp,
                                                    color = SiriusColors.Muted,
                                                )
                                            }
                                        }
                                        WireText("→", size = 14.sp, lineHeight = 17.sp, color = SiriusColors.Muted)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WireText(
                        text = "Контакты",
                        size = 18.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        modifier = Modifier.weight(1f),
                    )
                    WireText(
                        text = "Настроить",
                        size = 12.5.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.Accent,
                        modifier = Modifier
                            .clip(SiriusShape)
                            .clickable { state.openContactVisibility() }
                            .padding(horizontal = 5.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.height(9.dp))
                AppCard(padding = PaddingValues(17.dp)) {
                    OwnInfoPair("Почта", profile.email.ifBlank { "you@example.com" })
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
                    Spacer(Modifier.height(10.dp))
                    OwnInfoPair("Телефон", formatPhoneDisplay(profile.phone).ifBlank { "+7 123-456-78-90" })
                }
                Spacer(Modifier.height(16.dp))
                AppCard(
                    onClick = { state.openSettings() },
                    padding = PaddingValues(horizontal = 17.dp, vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WireText(
                            text = "Настройки",
                            size = 15.sp,
                            lineHeight = 19.sp,
                            weight = FontWeight.Medium,
                            color = SiriusColors.Ink,
                            modifier = Modifier.weight(1f),
                        )
                        WireText("›", size = 18.sp, lineHeight = 20.sp, color = SiriusColors.Muted, softWrap = false)
                    }
                }
                Spacer(Modifier.height(12.dp))
                SiriusButton(
                    text = "Выйти из аккаунта",
                    onClick = { confirmLogout = true },
                    kind = SiriusButtonKind.Secondary,
                    height = 50.dp,
                )
                Spacer(Modifier.height(28.dp))
                }
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { WireText("Выйти из аккаунта?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = {
                WireText(
                    "Сохранённый токен будет удалён с устройства. Для входа снова понадобится код из письма или пароль.",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    color = SiriusColors.Muted,
                )
            },
            confirmButton = {
                DialogActionButton("Выйти", SiriusColors.Danger, onClick = {
                    confirmLogout = false
                    state.logout()
                })
            },
            dismissButton = {
                DialogActionButton("Отмена", SiriusColors.Muted, onClick = { confirmLogout = false })
            },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }
}

@Composable
private fun OwnCollapsedHeader(
    profile: UserProfile,
    compact: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 17.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OwnHeaderButton("←", "Назад", onBack)
            Spacer(Modifier.weight(1f))
            OwnHeaderButton("", "Редактировать профиль", onEdit, icon = WireIcons.Pencil)
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RemotePhoto(url = profile.avatarUrl, size = if (compact) 100.dp else 112.dp)
            Spacer(Modifier.height(14.dp))
            OwnNameLines(profile, light = false, expanded = false)
            Spacer(Modifier.height(6.dp))
            WireText(
                text = listOf(profile.position, profile.company).filter { it.isNotBlank() }.joinToString(", "),
                size = 13.sp,
                lineHeight = 17.sp,
                color = SiriusColors.Muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun OwnExpandedHeader(
    profile: UserProfile,
    compact: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    PhotoHero(
        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
        darkenBottom = true,
        imageUrl = profile.avatarUrl,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(start = 17.dp, end = 17.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OwnHeroButton("←", "Назад", onBack)
            Spacer(Modifier.weight(1f))
            OwnHeroButton("", "Редактировать профиль", onEdit, icon = WireIcons.Pencil)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(
                    start = 18.dp,
                    end = 18.dp,
                    bottom = if (compact) 16.dp else 20.dp,
                ),
        ) {
            OwnNameLines(profile, light = true, expanded = true)
            Spacer(Modifier.height(5.dp))
            WireText(
                text = listOf(profile.position, profile.company).filter { it.isNotBlank() }.joinToString(", "),
                size = 13.sp,
                lineHeight = 17.sp,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun OwnNameLines(profile: UserProfile, light: Boolean, expanded: Boolean) {
    val parts = profile.name.trim().split(Regex("\\s+"))
    val lastName = parts.lastOrNull().orEmpty()
    val firstName = if (parts.size > 1) parts.first() else ""
    WireText(
        text = lastName,
        size = if (expanded) 28.sp else 27.sp,
        lineHeight = if (expanded) 30.sp else 29.sp,
        weight = FontWeight.Bold,
        color = if (light) Color.White else SiriusColors.Ink,
        letterSpacing = 0.sp,
        textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
    )
    if (firstName.isNotBlank()) {
        WireText(
            text = firstName,
            size = if (expanded) 25.sp else 25.sp,
            lineHeight = if (expanded) 27.sp else 27.sp,
            weight = FontWeight.Bold,
            color = if (light) Color.White else SiriusColors.Ink,
            letterSpacing = 0.sp,
            textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
        )
    }
}

@Composable
private fun OwnInfoPair(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WireText(
            text = label,
            size = 12.sp,
            lineHeight = 15.sp,
            color = SiriusColors.Muted,
        )
        Spacer(Modifier.width(10.dp))
        WireText(
            text = value,
            size = 13.sp,
            lineHeight = 16.sp,
            weight = FontWeight.Bold,
            color = SiriusColors.Ink,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OwnHeaderButton(
    symbol: String,
    contentDescription: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(SiriusShape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, SiriusShape)
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            androidx.compose.material3.Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SiriusColors.Ink,
                modifier = Modifier.size(18.dp),
            )
        } else {
            WireText(
                text = symbol,
                size = 20.sp,
                lineHeight = 22.sp,
                color = SiriusColors.Ink,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun OwnHeroButton(
    symbol: String,
    contentDescription: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(SiriusShape)
            .background(Color.Black.copy(alpha = 0.30f))
            .border(1.5.dp, Color.White.copy(alpha = 0.38f), SiriusShape)
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            androidx.compose.material3.Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(19.dp),
            )
        } else {
            WireText(
                text = symbol,
                size = 20.sp,
                lineHeight = 22.sp,
                color = Color.White,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun GuestProfileScreen(state: AppState) {
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "", onBack = { state.handleBack() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier.size(96.dp).clip(SiriusShape).background(SiriusColors.SoftBg).border(1.5.dp, SiriusColors.Line, SiriusShape),
                contentAlignment = Alignment.Center,
            ) {
                WireText("Г", size = 34.sp, lineHeight = 36.sp, weight = FontWeight.ExtraBold, color = SiriusColors.Muted)
            }
            Spacer(Modifier.height(12.dp))
            WireText("Гость", size = 24.sp, lineHeight = 28.sp, weight = FontWeight.ExtraBold, color = SiriusColors.Ink)
            Spacer(Modifier.height(6.dp))
            WireText(
                "Войдите в аккаунт, чтобы открыть свой профиль, расписание, встречи и чаты.",
                size = 13.5.sp,
                lineHeight = 19.sp,
                color = SiriusColors.Muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            SiriusButton("Войти в аккаунт", onClick = { state.openGuestLogin() }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            SiriusButton(
                "Настройки",
                onClick = { state.openSettings() },
                kind = SiriusButtonKind.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}
