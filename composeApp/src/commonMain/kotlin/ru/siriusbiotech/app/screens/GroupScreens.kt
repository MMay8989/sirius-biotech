package ru.siriusbiotech.app.screens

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.PickedPhoto
import ru.siriusbiotech.app.currentMoscowDate
import ru.siriusbiotech.app.data.AppState
import ru.siriusbiotech.app.data.ChatMessage
import ru.siriusbiotech.app.data.GroupInfo
import ru.siriusbiotech.app.data.GroupMember
import ru.siriusbiotech.app.data.GroupPermissions
import ru.siriusbiotech.app.data.PendingAttachment
import ru.siriusbiotech.app.data.formatDayMonthYear
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.DialogActionButton
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.GroupAvatar
import ru.siriusbiotech.app.design.LoadingBlock
import ru.siriusbiotech.app.design.OfflineBanner
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.RemotePhoto
import ru.siriusbiotech.app.design.SearchField
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.ScaleInFromOrigin
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.rememberCameraPicker
import ru.siriusbiotech.app.rememberFilePicker
import ru.siriusbiotech.app.rememberImageBitmap
import ru.siriusbiotech.app.rememberPhotoPicker

private fun groupMembersLabel(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "участников"
        mod10 == 1 -> "участник"
        mod10 in 2..4 -> "участника"
        else -> "участников"
    }
    return "$count $word"
}

private fun roleBadgeText(role: String): String = when (role) {
    "owner" -> "Владелец"
    "admin" -> "Админ"
    else -> "Участник"
}

@Composable
private fun AnchoredGroupMenu(
    open: Boolean,
    onDismiss: () -> Unit,
    items: List<Triple<String, Boolean, () -> Unit>>,
) {
    if (!open) return
    val density = LocalDensity.current
    val provider = remember(density) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val inset = with(density) { 16.dp.roundToPx() }
                val margin = with(density) { 12.dp.roundToPx() }
                val gap = with(density) { 6.dp.roundToPx() }
                val cardW = (popupContentSize.width - inset * 2).coerceAtLeast(0)
                val cardH = (popupContentSize.height - inset * 2).coerceAtLeast(0)
                val maxX = (windowSize.width - cardW - margin - inset).coerceAtLeast(margin + inset)
                val x = (anchorBounds.right - cardW).coerceIn(margin + inset, maxX)
                val maxY = (windowSize.height - cardH - margin - inset).coerceAtLeast(margin + inset)
                val y = (anchorBounds.bottom + gap).coerceAtMost(maxY)
                return IntOffset(x - inset, y - inset)
            }
        }
    }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val shape = SiriusShape
        Box(Modifier.padding(16.dp)) {
            ScaleInFromOrigin(origin = TransformOrigin(1f, 0f)) {
            Column(
                modifier = Modifier
                    .width(210.dp)
                    .shadow(14.dp, shape)
                    .clip(shape)
                    .background(SiriusColors.Surface)
                    .border(1.5.dp, SiriusColors.Line, shape)
                    .padding(5.dp),
            ) {
                items.forEach { (label, danger, action) ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .clickable(onClick = action)
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                    ) {
                        WireText(
                            text = label,
                            size = 13.sp,
                            lineHeight = 16.sp,
                            weight = FontWeight.Medium,
                            color = if (danger) SiriusColors.Danger else SiriusColors.Ink,
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
fun GroupEditorScreen(state: AppState, groupId: String?) {
    val existing = groupId?.let { state.groupInfo[it] }
    val editing = groupId != null
    LaunchedEffect(groupId) {
        if (groupId != null && state.groupInfo[groupId] == null) state.loadGroup(groupId)
    }
    var title by rememberSaveable(groupId) { mutableStateOf("") }
    var description by rememberSaveable(groupId) { mutableStateOf("") }
    var initialized by remember(groupId) { mutableStateOf(false) }
    var selectedIds by remember(groupId) { mutableStateOf<Set<String>>(emptySet()) }
    var query by rememberSaveable(groupId) { mutableStateOf("") }
    var pickedPhoto by remember(groupId) { mutableStateOf<PickedPhoto?>(null) }
    val picker = rememberPhotoPicker { picked ->
        if (picked != null) pickedPhoto = picked else state.showPhotoPickFailed()
    }
    LaunchedEffect(existing) {
        if (editing && existing != null && !initialized) {
            title = existing.title
            description = existing.description
            initialized = true
        }
    }
    val me = state.profile?.id.orEmpty()
    val candidates = remember(state.people, query, me) {
        val q = query.trim()
        state.people.filter { it.id != me && it.role != "speaker_archive2026" && (q.isBlank() || it.name.contains(q, ignoreCase = true) || it.company.contains(q, ignoreCase = true) || it.position.contains(q, ignoreCase = true)) }
    }
    val canSubmit = title.trim().isNotBlank() && (editing || selectedIds.size >= 2) && !state.groupActionBusy

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground()
            .imePadding(),
    ) {
        DetailTopBar(
            title = if (editing) "Редактировать группу" else "Новая группа",
            onBack = { state.handleBack() },
        )
        if (editing && existing == null) {
            if (state.groupLoading[groupId] == true) LoadingBlock("Загружаем группу…", modifier = Modifier.fillMaxSize())
            else EmptyState("Группа недоступна", "Не удалось загрузить данные группы.")
            return@Column
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 17.dp)
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(10.dp))
            AppCard(padding = PaddingValues(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val previewBitmap = pickedPhoto?.bytes?.let { rememberImageBitmap(it) }
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Фото группы",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp).clip(SiriusShape).background(SiriusColors.SoftBg),
                        )
                    } else {
                        GroupAvatar(url = existing?.avatarUrl, title = title.ifBlank { "Группа" }, size = 64.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        WireText("Фото группы", size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                        WireText("JPG или PNG, до 10 МБ", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, modifier = Modifier.padding(top = 3.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    PillButton(
                        text = if (pickedPhoto == null && existing?.avatarUrl.isNullOrBlank()) "Добавить" else "Заменить",
                        onClick = picker,
                        primary = false,
                        height = 36.dp,
                        horizontalPadding = 11.dp,
                        fontSize = 12.sp,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            SiriusTextField(
                label = "Название группы",
                value = title,
                onValueChange = { title = it.take(100) },
                placeholder = "Например, Биотех-партнёры",
            )
            Spacer(Modifier.height(8.dp))
            SiriusTextField(
                label = "Описание",
                value = description,
                onValueChange = { description = it.take(1000) },
                placeholder = "О чём группа (необязательно)",
                singleLine = false,
            )
            if (!editing) {
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WireText("Участники", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                    WireText("${selectedIds.size} выбрано", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted)
                }
                Spacer(Modifier.height(8.dp))
                SearchField(value = query, onValueChange = { query = it }, placeholder = "Поиск по участникам")
                Spacer(Modifier.height(9.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (candidates.isEmpty()) {
                        WireText("Участники не найдены", size = 13.sp, lineHeight = 17.sp, color = SiriusColors.Muted, modifier = Modifier.padding(vertical = 10.dp))
                    }
                    candidates.forEach { person ->
                        GroupPersonPickCard(
                            person = person,
                            selected = person.id in selectedIds,
                            onClick = {
                                selectedIds = if (person.id in selectedIds) selectedIds - person.id else selectedIds + person.id
                            },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                WireText(
                    "Нужно название и минимум 2 участника",
                    size = 12.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!state.groupError.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                WireText(state.groupError.orEmpty(), size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger)
            }
            Spacer(Modifier.height(14.dp))
            SiriusButton(
                text = if (editing) "Сохранить" else "Создать группу",
                onClick = {
                    if (editing) {
                        groupId?.let { id ->
                            state.updateGroup(id, title, description, pickedPhoto) { state.handleBack() }
                        }
                    } else {
                        state.createGroup(title, description, selectedIds.toList(), pickedPhoto) { }
                    }
                },
                enabled = canSubmit,
                loading = state.groupActionBusy,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun GroupInfoScreen(state: AppState, groupId: String) {
    val group = state.groupInfo[groupId]
    val loading = state.groupLoading[groupId] == true
    var menuOpen by remember { mutableStateOf(false) }
    var leaveConfirm by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var reportSent by remember { mutableStateOf(false) }
    LaunchedEffect(groupId) { state.loadGroup(groupId) }

    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(
            title = "",
            onBack = { state.handleBack() },
            trailing = {
                Box {
                    ChatCircleButton("⋯", "Меню группы") { menuOpen = true }
                    AnchoredGroupMenu(
                        open = menuOpen,
                        onDismiss = { menuOpen = false },
                        items = buildList {
                            val info = group
                            if (info?.canEdit == true) add(Triple("Редактировать", false) { menuOpen = false; state.openGroupEditor(groupId) })
                            add(Triple("Настроить", false) { menuOpen = false; state.openGroupSettings(groupId) })
                            if (info?.canDelete == true) add(Triple("Удалить группу", true) { menuOpen = false; deleteConfirm = true })
                        },
                    )
                }
            },
        )
        if (group == null) {
            if (loading) LoadingBlock("Загружаем группу…", modifier = Modifier.fillMaxSize())
            else EmptyState("Группа недоступна", "Возможно, вы больше не участник этой группы.")
            return@Column
        }
        val me = state.profile?.id.orEmpty()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 17.dp)
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(8.dp))
            GroupAvatar(
                url = group.avatarUrl,
                title = group.title,
                size = 96.dp,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(10.dp))
            WireText(
                text = group.title,
                size = 24.sp,
                lineHeight = 28.sp,
                weight = FontWeight.ExtraBold,
                color = SiriusColors.Ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            WireText(
                text = "Группа",
                size = 13.sp,
                lineHeight = 17.sp,
                color = SiriusColors.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (group.can.addMembers) {
                    GroupActionTile("Добавить\nучастника", WireIcons.People, Modifier.weight(1f)) { state.openGroupAddMembers(groupId) }
                }
                GroupActionTile("Написать", WireIcons.Chat, Modifier.weight(1f)) { state.openGroupChat(groupId) }
                if (group.canReport) {
                    GroupActionTile("Пожаловаться", WireIcons.Flag, Modifier.weight(1f), danger = true) {
                        reportSent = false
                        state.clearReportError()
                        reportOpen = true
                    }
                }
                GroupActionTile("Покинуть", WireIcons.ArrowForward, Modifier.weight(1f)) { leaveConfirm = true }
            }
            if (group.description.isNotBlank()) {
                Spacer(Modifier.height(18.dp))
                WireText("Описание", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                Spacer(Modifier.height(7.dp))
                WireText(group.description, size = 14.sp, lineHeight = 19.sp, color = SiriusColors.Muted)
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText("Участники", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                WireText(groupMembersLabel(group.memberCount), size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted)
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                group.members.forEach { member ->
                    GroupMemberCard(
                        member = member,
                        isMe = member.id == me,
                        myRole = group.myRole,
                        onClick = {
                            if (member.id == me) state.openProfile() else state.openPerson(member.id)
                        },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (leaveConfirm) {
        AlertDialog(
            onDismissRequest = { leaveConfirm = false },
            title = { WireText("Покинуть группу?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("Вы потеряете доступ к новым сообщениям этой группы.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Покинуть", SiriusColors.Danger, onClick = {
                    leaveConfirm = false
                    state.leaveGroup(groupId)
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { leaveConfirm = false }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }
    if (deleteConfirm) {
        AlertDialog(
            onDismissRequest = { deleteConfirm = false },
            title = { WireText("Удалить группу?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("Группа и её история будут удалены для всех участников.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Удалить группу", SiriusColors.Danger, onClick = {
                    deleteConfirm = false
                    state.deleteGroup(groupId)
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { deleteConfirm = false }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }
    if (reportOpen && group != null) {
        ReportSheet(
            subjectName = group.title,
            subjectSubtitle = group.description.take(90),
            avatarUrl = group.avatarUrl,
            busy = state.reportBusy,
            error = state.reportError,
            sent = reportSent,
            onDismiss = {
                reportOpen = false
                state.clearReportError()
            },
            onSend = { reason, comment ->
                state.submitReport("group", groupId, reason, comment) { reportSent = true }
            },
        )
    }
}

@Composable
private fun GroupActionTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = SiriusShape
    Column(
        modifier = modifier
            .height(68.dp)
            .clip(shape)
            .background(SiriusColors.Surface)
            .border(1.5.dp, SiriusColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (danger) SiriusColors.Danger else SiriusColors.TealDark,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(4.dp))
        WireText(
            text = label,
            size = 10.5.sp,
            lineHeight = 12.5.sp,
            weight = FontWeight.SemiBold,
            color = if (danger) SiriusColors.Danger else SiriusColors.Ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GroupPersonPickCard(
    person: ru.siriusbiotech.app.data.Person,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = SiriusShape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) SiriusColors.TealTint else SiriusColors.Surface)
            .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemotePhoto(url = person.avatarUrl, size = 42.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            WireText(person.name, size = 14.sp, lineHeight = 17.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            WireText(
                text = person.subtitle.ifBlank { person.categoryLabel },
                size = 12.sp,
                lineHeight = 15.sp,
                color = SiriusColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(SiriusShape)
                .background(if (selected) SiriusColors.TealDark else SiriusColors.Surface)
                .border(1.5.dp, if (selected) SiriusColors.TealDark else SiriusColors.LineStrong, SiriusShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(WireIcons.Check, contentDescription = "Выбран", tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun GroupMemberCard(
    member: GroupMember,
    isMe: Boolean,
    myRole: String,
    onClick: () -> Unit,
) {
    AppCard(onClick = onClick, padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemotePhoto(url = member.avatarUrl, size = 44.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                WireText(member.name, size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                WireText(
                    text = if (isMe) "Вы, ${member.roleLabel.lowercase()}" else member.subtitle.ifBlank { member.roleLabel },
                    size = 12.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(SiriusShape)
                    .background(if (member.role == "member") SiriusColors.SoftBg else SiriusColors.TealTint)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                WireText(
                    text = member.roleLabel,
                    size = 10.5.sp,
                    lineHeight = 13.sp,
                    weight = FontWeight.Bold,
                    color = if (member.role == "member") SiriusColors.Muted else SiriusColors.TealDark,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun GroupAddMembersScreen(state: AppState, groupId: String) {
    val group = state.groupInfo[groupId]
    var query by rememberSaveable(groupId) { mutableStateOf("") }
    var selectedIds by remember(groupId) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(groupId) {
        if (state.groupInfo[groupId] == null) state.loadGroup(groupId)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground()
            .imePadding(),
    ) {
        DetailTopBar(title = "Добавить участников", onBack = { state.handleBack() })
        if (group == null) {
            if (state.groupLoading[groupId] == true) LoadingBlock("Загружаем группу…", modifier = Modifier.fillMaxSize())
            else EmptyState("Группа недоступна", "Не удалось загрузить данные группы.")
            return@Column
        }
        val me = state.profile?.id.orEmpty()
        val existingIds = remember(group.members) { group.members.map { it.id }.toSet() }
        val candidates = remember(state.people, query, existingIds, me) {
            val q = query.trim()
            state.people.filter { person ->
                person.id != me && person.id !in existingIds && person.role != "speaker_archive2026" &&
                    (q.isBlank() || person.name.contains(q, ignoreCase = true) || person.company.contains(q, ignoreCase = true) || person.position.contains(q, ignoreCase = true))
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText("Участники", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                WireText("${selectedIds.size} выбрано", size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted)
            }
            Spacer(Modifier.height(8.dp))
            SearchField(value = query, onValueChange = { query = it }, placeholder = "Поиск по участникам")
            Spacer(Modifier.height(10.dp))
            if (candidates.isEmpty()) {
                WireText(
                    "Нет доступных участников",
                    size = 13.5.sp,
                    lineHeight = 18.sp,
                    color = SiriusColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    candidates.forEach { person ->
                        GroupPersonPickCard(
                            person = person,
                            selected = person.id in selectedIds,
                            onClick = {
                                selectedIds = if (person.id in selectedIds) selectedIds - person.id else selectedIds + person.id
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SiriusColors.Background)
                .navigationBarsPadding()
                .padding(horizontal = 17.dp, vertical = 12.dp),
        ) {
            if (!state.groupError.isNullOrBlank()) {
                WireText(state.groupError.orEmpty(), size = 12.5.sp, lineHeight = 17.sp, color = SiriusColors.Danger, modifier = Modifier.padding(bottom = 8.dp))
            }
            SiriusButton(
                text = "Добавить (${selectedIds.size})",
                onClick = {
                    state.addGroupMembers(groupId, selectedIds.toList()) { state.handleBack() }
                },
                enabled = selectedIds.isNotEmpty() && !state.groupActionBusy,
                loading = state.groupActionBusy,
            )
        }
    }
}

private fun accessTitle(key: String): String = when (key) {
    "edit_info" -> "Название, описание и фото"
    "add_members" -> "Добавление участников"
    "remove_members" -> "Исключение участников"
    else -> "Назначение ролей"
}

private fun accessLevelLabel(level: String): String = when (level) {
    "owner" -> "Только владелец"
    "admins" -> "Владелец и админы"
    else -> "Все участники"
}

private fun accessOptions(key: String): List<String> =
    if (key == "edit_info" || key == "add_members") listOf("owner", "admins", "all") else listOf("owner", "admins")

private fun accessCurrent(perms: GroupPermissions, key: String): String = when (key) {
    "edit_info" -> perms.editInfo
    "add_members" -> perms.addMembers
    "remove_members" -> perms.removeMembers
    else -> perms.changeRoles
}

private fun withAccess(perms: GroupPermissions, key: String, level: String): GroupPermissions = when (key) {
    "edit_info" -> perms.copy(editInfo = level)
    "add_members" -> perms.copy(addMembers = level)
    "remove_members" -> perms.copy(removeMembers = level)
    else -> perms.copy(changeRoles = level)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupAccessCard(
    title: String,
    levels: List<String>,
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    AppCard(padding = PaddingValues(horizontal = 17.dp, vertical = 15.dp)) {
        WireText(title, size = 15.sp, lineHeight = 19.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.62f),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            levels.forEach { level ->
                WireChip(
                    text = accessLevelLabel(level),
                    selected = selected == level,
                    onClick = { if (enabled) onSelect(level) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupSettingsScreen(state: AppState, groupId: String) {
    val group = state.groupInfo[groupId]
    var removeTarget by remember { mutableStateOf<GroupMember?>(null) }
    var savedPermissions by remember(groupId) { mutableStateOf(group?.permissions) }
    var draftEditInfo by remember(groupId) { mutableStateOf(group?.permissions?.editInfo ?: "admins") }
    var draftAddMembers by remember(groupId) { mutableStateOf(group?.permissions?.addMembers ?: "all") }
    var draftRemoveMembers by remember(groupId) { mutableStateOf(group?.permissions?.removeMembers ?: "admins") }
    var draftChangeRoles by remember(groupId) { mutableStateOf(group?.permissions?.changeRoles ?: "owner") }
    LaunchedEffect(group?.permissions) {
        val p = group?.permissions
        if (p != null && p != savedPermissions) {
            savedPermissions = p
            draftEditInfo = p.editInfo
            draftAddMembers = p.addMembers
            draftRemoveMembers = p.removeMembers
            draftChangeRoles = p.changeRoles
        }
    }
    LaunchedEffect(groupId) {
        if (state.groupInfo[groupId] == null) state.loadGroup(groupId)
    }
    Column(Modifier.fillMaxSize().siriusBackground()) {
        DetailTopBar(title = "Настроить", onBack = { state.handleBack() })
        if (group == null) {
            if (state.groupLoading[groupId] == true) LoadingBlock("Загружаем группу…", modifier = Modifier.fillMaxSize())
            else EmptyState("Группа недоступна", "Не удалось загрузить данные группы.")
            return@Column
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 17.dp)
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    WireText("Настройки группы", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                    WireText("Доступ и участники", size = 12.5.sp, lineHeight = 16.sp, color = SiriusColors.Muted, modifier = Modifier.padding(top = 3.dp))
                }
                if (group.can.addMembers) {
                    PillButton(text = "Добавить", onClick = { state.openGroupAddMembers(groupId) }, primary = false, height = 38.dp, horizontalPadding = 13.dp, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            WireText("Доступ", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
            Spacer(Modifier.height(7.dp))
            val canEditAccess = group.can.editAccess
            val levels3 = listOf("all", "admins", "owner")
            val levels2 = listOf("admins", "owner")
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                GroupAccessCard("Название, описание и фото", levels3, draftEditInfo, canEditAccess) { draftEditInfo = it }
                GroupAccessCard("Добавление участников", levels3, draftAddMembers, canEditAccess) { draftAddMembers = it }
                GroupAccessCard("Исключение участников", levels2, draftRemoveMembers, canEditAccess) { draftRemoveMembers = it }
                GroupAccessCard("Назначение ролей", levels2, draftChangeRoles, canEditAccess) { draftChangeRoles = it }
            }
            Spacer(Modifier.height(10.dp))
            if (canEditAccess) {
                val dirty = draftEditInfo != savedPermissions?.editInfo ||
                    draftAddMembers != savedPermissions?.addMembers ||
                    draftRemoveMembers != savedPermissions?.removeMembers ||
                    draftChangeRoles != savedPermissions?.changeRoles
                SiriusButton(
                    text = "Сохранить",
                    onClick = {
                        state.updateGroupPermissions(
                            groupId,
                            GroupPermissions(
                                editInfo = draftEditInfo,
                                addMembers = draftAddMembers,
                                removeMembers = draftRemoveMembers,
                                changeRoles = draftChangeRoles,
                            ),
                        )
                    },
                    enabled = dirty && !state.groupActionBusy,
                    loading = state.groupActionBusy,
                    height = 50.dp,
                )
                Spacer(Modifier.height(6.dp))
                WireText(
                    "Изменения применяются после нажатия «Сохранить».",
                    size = 12.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                )
            } else {
                WireText(
                    "Менять настройки доступа может только владелец группы.",
                    size = 12.sp,
                    lineHeight = 15.sp,
                    color = SiriusColors.Muted,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText("Участники", size = 18.sp, lineHeight = 22.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                WireText(groupMembersLabel(group.memberCount), size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted)
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                group.members.forEach { member ->
                    AppCard(padding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RemotePhoto(url = member.avatarUrl, size = 42.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                WireText(member.name, size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                WireText(roleBadgeText(member.role), size = 12.sp, lineHeight = 15.sp, color = SiriusColors.Muted, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                        val me = state.profile?.id.orEmpty()
                        val canChangeRole = group.can.changeRoles && member.role != "owner" && member.id != group.ownerId && member.id != me
                        val canRemove = group.can.removeMembers && member.role != "owner" && member.id != group.ownerId && member.id != me &&
                            !(group.myRole == "admin" && member.role == "admin")
                        if (canChangeRole || canRemove) {
                            Spacer(Modifier.height(9.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canChangeRole) {
                                    PillButton(
                                        text = if (member.role == "admin") "Снять админа" else "Сделать админом",
                                        onClick = {
                                            state.updateGroupMemberRole(groupId, member.id, if (member.role == "admin") "member" else "admin")
                                        },
                                        primary = false,
                                        enabled = !state.groupActionBusy,
                                        height = 34.dp,
                                        horizontalPadding = 11.dp,
                                        fontSize = 11.5.sp,
                                    )
                                }
                                if (canRemove) {
                                    PillButton(
                                        text = "Исключить",
                                        onClick = { removeTarget = member },
                                        primary = false,
                                        enabled = !state.groupActionBusy,
                                        height = 34.dp,
                                        horizontalPadding = 11.dp,
                                        fontSize = 11.5.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { WireText("Исключить участника?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("${target.name} потеряет доступ к группе и её сообщениям.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Исключить", SiriusColors.Danger, onClick = {
                    removeTarget = null
                    state.removeGroupMember(groupId, target.id)
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { removeTarget = null }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }
}

@Composable
fun GroupChatScreen(state: AppState, groupId: String) {
    val chat = state.chats.firstOrNull { it.id == groupId }
    val details = state.groupInfo[groupId]
    val messages = state.threads[groupId].orEmpty()
    val loading = state.threadLoading[groupId] == true
    val sending = state.threadSending[groupId] == true
    val myId = state.profile?.id.orEmpty()
    val title = details?.title ?: chat?.title ?: "Группа"
    var draft by rememberSaveable(groupId) { mutableStateOf("") }
    var reportTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var reportGroupOpen by remember(groupId) { mutableStateOf(false) }
    var reportSent by remember(groupId) { mutableStateOf(false) }
    var attachSheetOpen by remember(groupId) { mutableStateOf(false) }
    var clearConfirm by remember(groupId) { mutableStateOf(false) }
    var leaveConfirm by remember(groupId) { mutableStateOf(false) }
    var menuOpen by remember(groupId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var pendingAttachments by remember(groupId) { mutableStateOf<List<PendingAttachment>>(emptyList()) }
    val forwardDraft = state.pendingForwards[groupId]
    LaunchedEffect(forwardDraft != null) {
        if (forwardDraft != null) pendingAttachments = emptyList()
    }
    var fullscreenPhoto by remember(groupId) { mutableStateOf<ByteArray?>(null) }
    var replyTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var forwardTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }
    var deleteTarget by remember(groupId) { mutableStateOf<ChatMessage?>(null) }

    fun addPending(attachment: PendingAttachment?) {
        if (attachment == null) return
        if (pendingAttachments.size >= 10) {
            state.showAttachmentLimit()
            return
        }
        pendingAttachments = pendingAttachments + attachment
    }
    val galleryPicker = rememberPhotoPicker { photo ->
        if (photo != null) addPending(PendingAttachment(photo.bytes, "Фото", "image/jpeg")) else state.showPhotoPickFailed()
    }
    val cameraPicker = rememberCameraPicker { photo ->
        if (photo != null) addPending(PendingAttachment(photo.bytes, "Фото", "image/jpeg"))
    }
    val filePicker = rememberFilePicker { file ->
        if (file != null) addPending(PendingAttachment(file.bytes, file.name, file.mimeType))
    }

    val groupedMessages = remember(messages) { messages.groupBy { it.createdAt.take(10) }.toSortedMap() }
    val todayMoscow = currentMoscowDate()
    val totalLazyItems = groupedMessages.size + messages.size
    val activity = state.chatActivities[groupId]
    val typingLabel = activity?.typingUsers.orEmpty().takeIf { it.isNotEmpty() }?.let { users ->
        when {
            users.size == 1 -> "${users[0].name} печатает..."
            users.size <= 3 -> users.joinToString(", ") { it.name } + " печатают..."
            else -> "Несколько человек печатают..."
        }
    }

    LaunchedEffect(groupId) {
        state.loadGroup(groupId)
        state.loadThread(groupId)
        state.refreshChatActivity(groupId)
    }
    DisposableEffect(groupId) {
        onDispose { state.stopTyping(groupId) }
    }
    LaunchedEffect(messages.size, groupId) {
        if (messages.isNotEmpty() && totalLazyItems > 0) {
            delay(80)
            listState.animateScrollToItem((totalLazyItems - 1).coerceAtLeast(0))
        }
    }
    fun senderLabel(message: ChatMessage): String = message.senderName.ifBlank {
        state.people.firstOrNull { it.id == message.senderId }?.name.orEmpty()
    }.ifBlank { "Участник" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground()
            .imePadding(),
    ) {
        Column(Modifier.fillMaxWidth().background(SiriusColors.Background)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 17.dp, end = 17.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChatCircleButton("←", "Назад") { state.handleBack() }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier.clip(SiriusShape).clickable { state.openGroupInfo(groupId) },
                ) {
                    GroupAvatar(url = details?.avatarUrl ?: chat?.avatarUrl, title = title, size = 42.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f).clickable { state.openGroupInfo(groupId) },
                ) {
                    WireText(
                        text = title,
                        size = 15.sp,
                        lineHeight = 18.5.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    WireText(
                        text = typingLabel ?: groupMembersLabel(details?.memberCount ?: chat?.memberCount ?: 0),
                        size = 11.5.sp,
                        lineHeight = 14.sp,
                        color = if (typingLabel != null) SiriusColors.TealDark else SiriusColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box {
                    ChatCircleButton("⋯", "Меню группы") { menuOpen = true }
                    AnchoredGroupMenu(
                        open = menuOpen,
                        onDismiss = { menuOpen = false },
                        items = listOf(
                            Triple("Очистить чат", false) { menuOpen = false; clearConfirm = true },
                            Triple("Пожаловаться", false) {
                                menuOpen = false
                                reportSent = false
                                state.clearReportError()
                                reportGroupOpen = true
                            },
                            Triple("Покинуть группу", true) { menuOpen = false; leaveConfirm = true },
                        ),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(SiriusColors.Line))
        }
        if (state.isOffline) OfflineBanner(lastSyncAt = state.lastSyncAt, onRetry = { state.refreshAll() })
        if (messages.isEmpty() && loading) {
            LoadingBlock("Загружаем сообщения…", modifier = Modifier.weight(1f))
        } else if (messages.isEmpty()) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                EmptyState(
                    title = "Пока нет сообщений",
                    text = "Напишите первое сообщение — его увидят все участники группы.",
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                groupedMessages.forEach { (date, dateMessages) ->
                    item(key = "date-$date") {
                        WireText(
                            text = if (date == todayMoscow) "Сегодня" else formatDayMonthYear(date),
                            size = 11.5.sp,
                            lineHeight = 15.sp,
                            color = SiriusColors.Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        )
                    }
                    items(dateMessages, key = { "msg-${it.id}" }) { message ->
                        if (message.kind == "system") {
                            GroupSystemNotice(message.text)
                        } else {
                            val own = message.senderId == myId
                            ChatMessageBubble(
                                state = state,
                                chatId = groupId,
                                message = message,
                                own = own,
                                isGroup = true,
                                onOpenSender = if (!own) {
                                    { if (state.people.any { it.id == message.senderId }) state.openPerson(message.senderId) }
                                } else null,
                                onOpenPhoto = { bytes -> fullscreenPhoto = bytes },
                                onReply = { replyTarget = message },
                                onForward = { forwardTarget = message },
                                onDelete = { deleteTarget = message },
                                onReport = {
                                    reportSent = false
                                    state.clearReportError()
                                    reportTarget = message
                                },
                            )
                        }
                    }
                }
            }
        }
        replyTarget?.let { target ->
            ChatReplyBar(
                senderName = if (target.senderId == myId) "Вы" else senderLabel(target),
                text = target.text.ifBlank { target.attachments.firstOrNull()?.name ?: target.attachmentName.ifBlank { "Вложение" } },
                onCancel = { replyTarget = null },
            )
        }
        val attachmentBusy = state.chatAttachmentSending[groupId] == true
        ChatComposer(
            draft = draft,
            onDraftChange = {
                draft = it
                state.notifyTyping(groupId, it.isNotBlank())
            },
            pendingAttachments = pendingAttachments,
            onRemoveAttachment = { index -> pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != index } },
            pendingForward = forwardDraft,
            onRemoveForward = { state.clearPendingForward(groupId) },
            sending = sending || attachmentBusy,
            onAttach = { attachSheetOpen = true },
            onSend = {
                state.stopTyping(groupId)
                if (forwardDraft != null) {
                    state.sendForwardAndText(groupId, forwardDraft, draft) {
                        draft = ""
                        replyTarget = null
                    }
                } else if (pendingAttachments.isNotEmpty()) {
                    state.sendChatAttachments(groupId, pendingAttachments, draft, replyTarget?.id) {
                        draft = ""
                        pendingAttachments = emptyList()
                        replyTarget = null
                    }
                } else if (draft.isNotBlank()) {
                    state.sendMessage(groupId, draft, replyTarget?.id) {
                        draft = ""
                        replyTarget = null
                    }
                }
            },
        )
    }

    if (attachSheetOpen) {
        WireBottomSheet(onDismiss = { attachSheetOpen = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText("Прикрепить", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                CloseButton(onClick = { attachSheetOpen = false })
            }
            Spacer(Modifier.height(12.dp))
            listOf(
                Triple("Сделать фото", WireIcons.Camera) {
                    attachSheetOpen = false
                    if (pendingAttachments.size >= 10) state.showAttachmentLimit() else cameraPicker()
                },
                Triple("Фото/видео", WireIcons.Gallery) {
                    attachSheetOpen = false
                    if (pendingAttachments.size >= 10) state.showAttachmentLimit() else galleryPicker()
                },
                Triple("Файл", WireIcons.FileText) {
                    attachSheetOpen = false
                    if (pendingAttachments.size >= 10) state.showAttachmentLimit() else filePicker()
                },
            ).forEach { (label, icon, action) ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(SiriusShape).clickable { action() }.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(42.dp).clip(SiriusShape).background(SiriusColors.SoftBg), contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = SiriusColors.TealDark, modifier = Modifier.size(21.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    WireText(label, size = 15.sp, lineHeight = 19.sp, weight = FontWeight.Bold, color = SiriusColors.Ink)
                }
            }
            Spacer(Modifier.height(10.dp))
            WireText(
                "Максимальный размер вложения — 10 МБ",
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
        }
    }

    if (clearConfirm) {
        AlertDialog(
            onDismissRequest = { clearConfirm = false },
            title = { WireText("Очистить чат?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("История чата будет скрыта только у вас. Остальные участники её по-прежнему увидят.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Очистить", SiriusColors.Danger, onClick = {
                    clearConfirm = false
                    state.clearChat(groupId) { }
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { clearConfirm = false }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }
    if (leaveConfirm) {
        AlertDialog(
            onDismissRequest = { leaveConfirm = false },
            title = { WireText("Покинуть группу?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("Вы потеряете доступ к новым сообщениям этой группы.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Покинуть", SiriusColors.Danger, onClick = {
                    leaveConfirm = false
                    state.leaveGroup(groupId)
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { leaveConfirm = false }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }

    fullscreenPhoto?.let { bytes ->
        PhotoFullscreenDialog(bytes = bytes, onDismiss = { fullscreenPhoto = null })
    }

    forwardTarget?.let { target ->
        WireBottomSheet(onDismiss = { forwardTarget = null }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WireText("Переслать", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                CloseButton(onClick = { forwardTarget = null })
            }
            Spacer(Modifier.height(12.dp))
            val targets = state.chats.filter { it.id != groupId }
            if (targets.isEmpty()) {
                WireText("Нет других чатов для пересылки", size = 13.5.sp, lineHeight = 18.sp, color = SiriusColors.Muted, modifier = Modifier.padding(vertical = 10.dp))
            } else {
                targets.forEach { targetChat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .clickable {
                                forwardTarget = null
                                val senderName = if (target.senderId == myId) {
                                    state.profile?.name.orEmpty().ifBlank { "участник" }
                                } else {
                                    senderLabel(target)
                                }
                                state.beginForward(groupId, senderName, target, targetChat.id)
                            }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (targetChat.isGroup) GroupAvatar(url = targetChat.avatarUrl, title = targetChat.title, size = 42.dp)
                        else RemotePhoto(url = targetChat.avatarUrl, size = 42.dp)
                        Spacer(Modifier.width(10.dp))
                        WireText(targetChat.title, size = 14.5.sp, lineHeight = 18.sp, weight = FontWeight.SemiBold, color = SiriusColors.Ink, modifier = Modifier.weight(1f))
                        WireText("→", size = 14.sp, lineHeight = 17.sp, color = SiriusColors.Muted)
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { WireText("Удалить сообщение?", size = 19.sp, lineHeight = 23.sp, weight = FontWeight.Bold, color = SiriusColors.Ink) },
            text = { WireText("Сообщение будет удалено у всех участников группы.", size = 14.sp, lineHeight = 20.sp, color = SiriusColors.Muted) },
            confirmButton = {
                DialogActionButton("Удалить", SiriusColors.Danger, onClick = {
                    deleteTarget = null
                    state.deleteMessage(groupId, target.id)
                })
            },
            dismissButton = { DialogActionButton("Отмена", SiriusColors.Muted, onClick = { deleteTarget = null }) },
            containerColor = SiriusColors.Surface,
            shape = SiriusShape,
        )
    }

    reportTarget?.let { message ->
        ReportSheet(
            subjectName = title,
            subjectSubtitle = message.text.ifBlank { "Сообщение" }.take(90),
            avatarUrl = details?.avatarUrl ?: chat?.avatarUrl.orEmpty(),
            busy = state.reportBusy,
            error = state.reportError,
            sent = reportSent,
            onDismiss = {
                reportTarget = null
                state.clearReportError()
            },
            onSend = { reason, comment ->
                state.submitReport("message", message.id.toString(), reason, comment) { reportSent = true }
            },
        )
    }
    if (reportGroupOpen) {
        ReportSheet(
            subjectName = title,
            subjectSubtitle = details?.description.orEmpty().take(90),
            avatarUrl = details?.avatarUrl ?: chat?.avatarUrl.orEmpty(),
            busy = state.reportBusy,
            error = state.reportError,
            sent = reportSent,
            onDismiss = {
                reportGroupOpen = false
                state.clearReportError()
            },
            onSend = { reason, comment ->
                state.submitReport("group", groupId, reason, comment) { reportSent = true }
            },
        )
    }
}

@Composable
private fun GroupSystemNotice(text: String) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        WireText(
            text = text,
            size = 11.5.sp,
            lineHeight = 15.sp,
            color = SiriusColors.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(SiriusShape)
                .background(SiriusColors.SoftBg)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}
