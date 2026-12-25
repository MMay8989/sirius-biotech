package ru.siriusbiotech.app.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.design.siriusBackground
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
import ru.siriusbiotech.app.design.MssFilterChip
import ru.siriusbiotech.app.design.MssMotion
import ru.siriusbiotech.app.design.MssShapes
import ru.siriusbiotech.app.design.MssTopBar
import ru.siriusbiotech.app.design.MssTopBarActionButton
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireText
import ru.siriusbiotech.app.design.mssMenuViewPress

// ---------------------------------------------------------------------------
// Self-contained UI Models for QR Badge, Table Check-in & Contacts
// ---------------------------------------------------------------------------

const val QR_BADGE_TTL_SECONDS = 300 // 5-minute rotating code

data class QrBadgeProfileUi(
    val userId: String,
    val fullName: String,
    val company: String,
    val position: String,
    val roleBadge: String = "Участник",
    val badgeCodePrefix: String = "SBS27",
    val avatarUrl: String? = null,
)

data class ExchangedContactUi(
    val id: String,
    val name: String,
    val company: String,
    val position: String,
    val exchangedAtLabel: String,
    val sourceLabel: String = "QR-бейдж",
)

data class ActiveTableCheckInUi(
    val meetingId: String,
    val tableNumber: Int,
    val partnerName: String,
    val slotLabel: String,
    val autoReleaseRemainingSec: Int = 300,
    val checkedIn: Boolean = false,
)

// ---------------------------------------------------------------------------
// Pure-Compose Deterministic QR Matrix Generator (Zero External Dependencies)
// ---------------------------------------------------------------------------

internal fun generateDeterministicQrMatrix(payload: String, size: Int = 29): Array<BooleanArray> {
    val matrix = Array(size) { BooleanArray(size) }
    val reserved = Array(size) { BooleanArray(size) }

    fun placeFinder(top: Int, left: Int) {
        for (r in -1..7) {
            for (c in -1..7) {
                val rr = top + r
                val cc = left + c
                if (rr !in 0 until size || cc !in 0 until size) continue
                reserved[rr][cc] = true
                val inOuter = r in 0..6 && c in 0..6
                val isBorder = r == 0 || r == 6 || c == 0 || c == 6
                val isCore = r in 2..4 && c in 2..4
                matrix[rr][cc] = inOuter && (isBorder || isCore)
            }
        }
    }

    fun placeAlignment(centerRow: Int, centerCol: Int) {
        for (r in -2..2) {
            for (c in -2..2) {
                val rr = centerRow + r
                val cc = centerCol + c
                if (rr !in 0 until size || cc !in 0 until size) continue
                if (reserved[rr][cc]) continue
                reserved[rr][cc] = true
                val isBorder = r == -2 || r == 2 || c == -2 || c == 2
                val isCenter = r == 0 && c == 0
                matrix[rr][cc] = isBorder || isCenter
            }
        }
    }

    placeFinder(0, 0)
    placeFinder(0, size - 7)
    placeFinder(size - 7, 0)
    if (size >= 25) {
        placeAlignment(size - 7, size - 7)
    }

    for (i in 8 until size - 8) {
        if (!reserved[6][i]) {
            reserved[6][i] = true
            matrix[6][i] = (i % 2 == 0)
        }
        if (!reserved[i][6]) {
            reserved[i][6] = true
            matrix[i][6] = (i % 2 == 0)
        }
    }

    if (size - 8 in 0 until size && 8 in 0 until size) {
        reserved[size - 8][8] = true
        matrix[size - 8][8] = true
    }

    var state = -3750763034362895579L // FNV-1a 64-bit
    val bytes = payload.encodeToByteArray()
    for (b in bytes) {
        state = state xor (b.toLong() and 0xFFL)
        state *= 1099511628211L
    }
    if (state == 0L) state = 0x517cc1b727220a95L

    fun nextBit(): Boolean {
        state = state xor (state ushr 12)
        state = state xor (state shl 25)
        state = state xor (state ushr 27)
        val mixed = state * 2685821657736338717L
        return ((mixed ushr 63) and 1L) == 1L
    }

    for (r in 0 until size) {
        for (c in 0 until size) {
            if (!reserved[r][c]) {
                val bit = nextBit()
                val mask = ((r + c) % 2 == 0)
                matrix[r][c] = bit xor mask
            }
        }
    }
    return matrix
}

internal fun deriveRotatingToken(userId: String, rotationStep: Int, prefix: String = "SBS27"): String {
    var hash = -3750763034362895579L
    val seed = "$prefix:$userId:win-$rotationStep"
    for (b in seed.encodeToByteArray()) {
        hash = (hash xor (b.toLong() and 0xFFL)) * 1099511628211L
    }
    val alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    val code = buildString {
        var v = hash
        repeat(8) { idx ->
            if (idx == 4) append('-')
            val pos = ((v ushr (idx * 7)) and 0x1FL).toInt()
            append(alphabet[pos])
        }
    }
    return "$prefix-$code"
}

// ---------------------------------------------------------------------------
// Authentic MSS Digital QR Badge Screen (`com/eventicious/qr/profile/a.java`
// & `auth/common/j.java` case 9: ContentCard + 88dp avatar + qr_frame.xml +
// 18dp quiet zone + rounded QR modules + #F6F7F8 scan hint + icon_scan_20 CTA)
// ---------------------------------------------------------------------------

@Composable
fun QrBadgeScreen(
    profile: QrBadgeProfileUi,
    initialContacts: List<ExchangedContactUi> = emptyList(),
    activeTableCheckIn: ActiveTableCheckInUi? = null,
    initialRotationStep: Int = 1,
    ttlSeconds: Int = QR_BADGE_TTL_SECONDS,
    onRotateToken: (newToken: String, rotationStep: Int) -> Unit = { _, _ -> },
    onExchangeContactByToken: (token: String) -> ExchangedContactUi? = { null },
    onTableQrCheckIn: (tableCode: String) -> Boolean = { true },
    onOpenContactChat: (contactId: String) -> Unit = {},
    onOpenContactProfile: (contactId: String) -> Unit = {},
    onBack: () -> Unit = {},
    onEditProfile: (() -> Unit)? = null,
) {
    var rotationStep by remember(profile.userId, initialRotationStep) { mutableIntStateOf(initialRotationStep) }
    var remainingSeconds by remember(ttlSeconds) { mutableIntStateOf(ttlSeconds.coerceAtLeast(30)) }
    var contacts by remember(initialContacts) { mutableStateOf(initialContacts) }
    var tableCheckInState by remember(activeTableCheckIn) { mutableStateOf(activeTableCheckIn) }
    var scanSheetOpen by remember { mutableStateOf(false) }
    var scanSheetInitialTab by remember { mutableIntStateOf(0) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    val scrollState = rememberScrollState()

    val currentToken = remember(profile.userId, profile.badgeCodePrefix, rotationStep) {
        deriveRotatingToken(profile.userId, rotationStep, profile.badgeCodePrefix)
    }
    val qrPayload = remember(profile, currentToken) {
        buildString {
            appendLine("BEGIN:VCARD")
            appendLine("VERSION:3.0")
            appendLine("FN:${profile.fullName}")
            if (profile.company.isNotBlank()) appendLine("ORG:${profile.company}")
            if (profile.position.isNotBlank()) appendLine("TITLE:${profile.position}")
            appendLine("X-SBS-TOKEN:$currentToken")
            append("END:VCARD")
        }
    }

    LaunchedEffect(rotationStep, ttlSeconds) {
        remainingSeconds = ttlSeconds.coerceAtLeast(30)
        while (remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds -= 1
        }
        val nextStep = rotationStep + 1
        rotationStep = nextStep
        onRotateToken(deriveRotatingToken(profile.userId, nextStep, profile.badgeCodePrefix), nextStep)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .siriusBackground(),
    ) {
        // Exact MSS TopAppBar (g1.e): ← back + optional icon_edit_24 action
        MssTopBar(
            title = "Мой QR-бейдж",
            onBack = onBack,
            scrolled = scrollState.value > 0,
            backgroundColor = SiriusColors.Background,
            actions = {
                if (onEditProfile != null) {
                    MssTopBarActionButton(
                        icon = WireIcons.Pencil,
                        contentDescription = "Редактировать профиль",
                        onClick = onEditProfile,
                    )
                }
            },
        )

        // Exact MSS ContentCard (`Widget.Eventicious.ContentCard` / Compose `q.i`):
        // 10dp horizontal margins, 1dp top margin, 6dp top corners, 1dp elevation, #FFFFFF surface
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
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
        ) {
            val showResponsiveAvatar = maxHeight >= 480.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Scrollable badge body with exact MSS 16dp bottom fade (`q.H(16.dp)`)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(horizontal = AppSpacing.contentCardPadding, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AnimatedVisibility(
                            visible = !feedbackBanner.isNullOrBlank(),
                            enter = fadeIn(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                            exit = fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MssShapes.Badge)
                                    .background(SiriusColors.TertiaryContainer)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = WireIcons.CheckFilledTertiary,
                                    contentDescription = null,
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                WireText(
                                    text = feedbackBanner.orEmpty(),
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.OnTertiaryContainer,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .mssMenuViewPress()
                                        .clickable { feedbackBanner = null },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = WireIcons.Close,
                                        contentDescription = "Закрыть",
                                        tint = SiriusColors.OnTertiaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))

                        // Responsive 88dp circular avatar (MSS: rendered when height >= 480dp)
                        if (showResponsiveAvatar) {
                            MssAvatar(
                                name = profile.fullName,
                                avatarUrl = profile.avatarUrl,
                                size = 88.dp,
                                borderColor = SiriusColors.OutlineVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                        }

                        // Badge Identity Block (`auth/common/j.java` case 9)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (profile.roleBadge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(MssShapes.Badge)
                                        .background(SiriusColors.PrimaryContainer)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    WireText(
                                        text = profile.roleBadge,
                                        size = 12.sp,
                                        lineHeight = 16.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Accent,
                                        letterSpacing = 0.sp,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            // Name: titleLargeEmphasized (20sp / 26sp Medium, centered, maxLines = 2)
                            WireText(
                                text = profile.fullName,
                                size = 20.sp,
                                lineHeight = 26.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )

                            // Position + Company sub-column (padding top=8dp, bottom=16dp, spacedBy=4dp)
                            if (profile.position.isNotBlank() || profile.company.isNotBlank()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp, bottom = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (profile.position.isNotBlank()) {
                                        WireText(
                                            text = profile.position,
                                            size = 14.sp,
                                            lineHeight = 20.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Ink,
                                            letterSpacing = 0.sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (profile.company.isNotBlank()) {
                                        WireText(
                                            text = profile.company,
                                            size = 14.sp,
                                            lineHeight = 20.sp,
                                            weight = FontWeight.Medium,
                                            color = SiriusColors.Muted,
                                            letterSpacing = 0.sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        // Exact MSS QR Frame & Code Box:
                        // padding(horizontal = 16dp), widthIn(max = 260dp), aspectRatio(1f),
                        // qr_frame.xml tinted colorOutline (#B1BAC6), 18dp inner padding
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .widthIn(max = 260.dp)
                                .fillMaxWidth()
                                .aspectRatio(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.QrFrame,
                                contentDescription = null,
                                tint = SiriusColors.Outline,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .padding(18.dp)
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White)
                                    .padding(6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                QrMatrixCanvas(
                                    payload = qrPayload,
                                    darkColor = Color(0xFF2A333D),
                                    lightColor = Color.White,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        // Rotating 5-minute code strip styled in MSS colorSurfaceContainer (#F6F7F8, 12dp radius)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MssShapes.Control)
                                .background(SiriusColors.SurfaceContainer)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TtlCountdownRing(
                                remainingSeconds = remainingSeconds,
                                totalSeconds = ttlSeconds,
                                size = 40.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                WireText(
                                    text = currentToken,
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                                WireText(
                                    text = "Обновится через ${formatMmSs(remainingSeconds)}",
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                )
                            }
                            WireText(
                                text = "Обновить",
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Accent,
                                letterSpacing = 0.sp,
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .mssMenuViewPress()
                                    .clickable {
                                        val nextStep = rotationStep + 1
                                        rotationStep = nextStep
                                        onRotateToken(
                                            deriveRotatingToken(profile.userId, nextStep, profile.badgeCodePrefix),
                                            nextStep,
                                        )
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }

                        // Exact MSS Scan Hint Box (`colorSurfaceContainer` #F6F7F8, 12dp radius, 12dp padding,
                        // bodyMedium 14sp/20sp Regular, colorOnSurface, centered)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MssShapes.Control)
                                .background(SiriusColors.SurfaceContainer)
                                .padding(12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WireText(
                                text = "Покажите этот QR-код другому участнику для быстрого обмена контактами",
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Normal,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                            )
                        }

                        // Active table check-in card styled per MSS attendee_meeting_item_* (8dp radius, #EDEFF2 surface)
                        tableCheckInState?.let { activeMeeting ->
                            Spacer(Modifier.height(4.dp))
                            ActiveTableCheckInCard(
                                activeMeeting = activeMeeting,
                                onOpenCheckIn = {
                                    scanSheetInitialTab = 1
                                    scanSheetOpen = true
                                },
                            )
                        }

                        // Exchanged Contacts section
                        Spacer(Modifier.height(8.dp))
                        MssDivider()
                        Spacer(Modifier.height(4.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WireText(
                                text = if (contacts.isEmpty()) "Обмен контактами" else "Обмен контактами (${contacts.size})",
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                            WireText(
                                text = "Отметиться за столом",
                                size = 13.sp,
                                lineHeight = 16.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Accent,
                                letterSpacing = 0.sp,
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .mssMenuViewPress()
                                    .clickable {
                                        scanSheetInitialTab = 1
                                        scanSheetOpen = true
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }

                        if (contacts.isEmpty()) {
                            MssEmptyState(
                                message = "Пока нет сохранённых контактов",
                                icon = null,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                contacts.forEachIndexed { index, contact ->
                                    if (index > 0) {
                                        MssDivider(startIndent = 68.dp)
                                    }
                                    ExchangedContactRow(
                                        contact = contact,
                                        onChat = { onOpenContactChat(contact.id) },
                                        onProfile = { onOpenContactProfile(contact.id) },
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                    }

                    // Exact MSS `fadeBottom(16.dp)` edge gradient (`gradient_to_surface.xml`)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(16.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, SiriusColors.Surface),
                                ),
                            ),
                    )
                }

                // Exact MSS pinned bottom Scan QR CTA (`a.f20125b` / `s.java` case 21):
                // fillMaxWidth, padding(horizontal = 12dp, bottom = 12dp), 12dp radius,
                // icon_scan_20 (20dp) + 8dp gap + single-line label
                MssDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MssShapes.Control)
                            .background(SiriusColors.Accent)
                            .mssMenuViewPress()
                            .clickable {
                                scanSheetInitialTab = 0
                                scanSheetOpen = true
                            }
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = WireIcons.Scan,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            WireText(
                                text = "Сканировать QR-код",
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = Color.White,
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (scanSheetOpen) {
        QrScanAndCheckInSheet(
            initialTab = scanSheetInitialTab,
            activeTableNumber = tableCheckInState?.tableNumber,
            onDismiss = { scanSheetOpen = false },
            onSubmitContactToken = { rawToken ->
                val clean = rawToken.trim().uppercase()
                val resolved = onExchangeContactByToken(clean) ?: ExchangedContactUi(
                    id = "qr-contact-${clean.hashCode()}",
                    name = "Участник ($clean)",
                    company = "Сириус.Биотех 2027",
                    position = "Участник саммита",
                    exchangedAtLabel = "Только что",
                    sourceLabel = "QR-бейдж",
                )
                if (contacts.none { it.id == resolved.id }) {
                    contacts = listOf(resolved) + contacts
                }
                feedbackBanner = "Контакт «${resolved.name}» сохранён"
                "Контакт «${resolved.name}» сохранён"
            },
            onSubmitTableCheckIn = { tableCode, tableNum ->
                val ok = onTableQrCheckIn(tableCode)
                if (ok) {
                    tableCheckInState = (tableCheckInState ?: ActiveTableCheckInUi(
                        meetingId = "table-$tableNum",
                        tableNumber = tableNum,
                        partnerName = "Встреча 1:1",
                        slotLabel = "Текущий слот",
                    )).copy(tableNumber = tableNum, checkedIn = true)
                    feedbackBanner = "Присутствие за столом №$tableNum подтверждено"
                    "Присутствие за столом №$tableNum подтверждено"
                } else {
                    null
                }
            },
        )
    }
}

@Composable
private fun ActiveTableCheckInCard(
    activeMeeting: ActiveTableCheckInUi,
    onOpenCheckIn: () -> Unit,
) {
    val headerBg = if (activeMeeting.checkedIn) SiriusColors.Green else SiriusColors.Accent
    val cardShape = MssShapes.Badge // 8dp corner radius per attendee_meeting_item_*.xml

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(SiriusColors.SurfaceDim)
            .then(
                if (!activeMeeting.checkedIn) {
                    Modifier
                        .mssMenuViewPress()
                        .clickable(onClick = onOpenCheckIn)
                } else {
                    Modifier
                },
            ),
    ) {
        // MSS colored header strip (confirmed = #0FC42E, action needed = #356AFF)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBg)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (activeMeeting.checkedIn) WireIcons.CheckOutlined else WireIcons.Meeting,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            WireText(
                text = if (activeMeeting.checkedIn) "Присутствие подтверждено" else "Подтвердите встречу",
                size = 15.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = Color.White,
                letterSpacing = 0.sp,
                modifier = Modifier.weight(1f),
            )
            if (!activeMeeting.checkedIn) {
                Icon(
                    imageVector = WireIcons.ChevronRightSmall,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(SiriusColors.Muted.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.PinSmall,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                WireText(
                    text = "Стол №${activeMeeting.tableNumber} · ${activeMeeting.partnerName}",
                    size = 14.sp,
                    lineHeight = 20.sp,
                    weight = FontWeight.Medium,
                    color = SiriusColors.Ink,
                    letterSpacing = 0.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(SiriusColors.Muted.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = WireIcons.ClockAlarm,
                        contentDescription = null,
                        tint = SiriusColors.Muted,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                WireText(
                    text = if (activeMeeting.checkedIn) {
                        activeMeeting.slotLabel
                    } else {
                        "${activeMeeting.slotLabel} · отметьтесь за столом в течение 5 минут"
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

/**
 * Pure-Compose deterministic QR code matrix painter styled after MSS `qrose`
 * (rounded finder frames, rounded finder balls, rounded dark pixel dots).
 */
@Composable
fun QrMatrixCanvas(
    payload: String,
    modifier: Modifier = Modifier,
    darkColor: Color = Color(0xFF2A333D),
    lightColor: Color = Color.White,
) {
    val matrix = remember(payload) { generateDeterministicQrMatrix(payload, size = 29) }
    Canvas(modifier = modifier) {
        val count = matrix.size
        if (count == 0) return@Canvas
        val side = minOf(size.width, size.height)
        val cell = side / count.toFloat()
        val offsetX = (size.width - side) / 2f
        val offsetY = (size.height - side) / 2f

        drawRect(color = lightColor, topLeft = Offset(offsetX, offsetY), size = Size(side, side))

        fun isInFinder(r: Int, c: Int): Boolean {
            val topLeft = r in 0..6 && c in 0..6
            val topRight = r in 0..6 && c in (count - 7) until count
            val bottomLeft = r in (count - 7) until count && c in 0..6
            return topLeft || topRight || bottomLeft
        }

        // Draw authentic rounded MSS finder patterns (frame + inner ball)
        fun drawRoundedFinder(topRow: Int, leftCol: Int) {
            val fx = offsetX + leftCol * cell
            val fy = offsetY + topRow * cell
            val frameSide = 7f * cell
            val outerStroke = cell
            drawRoundRect(
                color = darkColor,
                topLeft = Offset(fx + outerStroke / 2f, fy + outerStroke / 2f),
                size = Size(frameSide - outerStroke, frameSide - outerStroke),
                cornerRadius = CornerRadius(cell * 1.6f, cell * 1.6f),
                style = Stroke(width = outerStroke),
            )
            drawRoundRect(
                color = darkColor,
                topLeft = Offset(fx + 2f * cell, fy + 2f * cell),
                size = Size(3f * cell, 3f * cell),
                cornerRadius = CornerRadius(cell * 0.85f, cell * 0.85f),
            )
        }

        drawRoundedFinder(0, 0)
        drawRoundedFinder(0, count - 7)
        drawRoundedFinder(count - 7, 0)

        // Draw rounded dark pixel dots for data modules
        val dotRadius = CornerRadius(cell * 0.32f, cell * 0.32f)
        val dotInset = cell * 0.06f
        val dotSide = (cell - dotInset * 2f).coerceAtLeast(1f)
        for (r in 0 until count) {
            val row = matrix[r]
            val y = offsetY + r * cell + dotInset
            for (c in 0 until count) {
                if (row[c] && !isInFinder(r, c)) {
                    drawRoundRect(
                        color = darkColor,
                        topLeft = Offset(offsetX + c * cell + dotInset, y),
                        size = Size(dotSide, dotSide),
                        cornerRadius = dotRadius,
                    )
                }
            }
        }
    }
}

@Composable
private fun TtlCountdownRing(
    remainingSeconds: Int,
    totalSeconds: Int,
    size: Dp,
) {
    val fraction = if (totalSeconds > 0) {
        (remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedSweep by animateFloatAsState(
        targetValue = fraction * 360f,
        animationSpec = tween(durationMillis = 450, easing = LinearEasing),
        label = "qrTtlSweep",
    )
    val trackColor = SiriusColors.OutlineVariant
    val ringColor = when {
        remainingSeconds <= 20 -> SiriusColors.Danger
        remainingSeconds <= 60 -> SiriusColors.Warn
        else -> SiriusColors.Accent
    }

    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = animatedSweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        WireText(
            text = formatMmSs(remainingSeconds),
            size = 10.sp,
            lineHeight = 12.sp,
            weight = FontWeight.Medium,
            color = SiriusColors.Ink,
            letterSpacing = 0.sp,
            softWrap = false,
        )
    }
}

/**
 * Exact MSS `attendee_item.xml` geometry for exchanged contact rows:
 * 56dp avatar, 8dp horizontal gap, 16sp/20sp Medium name, 13sp/17sp Medium company/position.
 */
@Composable
private fun ExchangedContactRow(
    contact: ExchangedContactUi,
    onChat: () -> Unit,
    onProfile: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .mssMenuViewPress()
            .clickable(onClick = onProfile)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MssAvatar(
            name = contact.name,
            avatarUrl = null,
            size = 56.dp,
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            WireText(
                text = contact.name,
                size = 16.sp,
                lineHeight = 20.sp,
                weight = FontWeight.Medium,
                color = SiriusColors.Ink,
                letterSpacing = 0.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOf(contact.position, contact.company)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (subtitle.isNotBlank()) {
                WireText(
                    text = subtitle,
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
            WireText(
                text = "${contact.sourceLabel} · ${contact.exchangedAtLabel}",
                size = 12.sp,
                lineHeight = 16.sp,
                color = SiriusColors.Muted,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(SiriusColors.AvatarPlaceholderBg)
                .mssMenuViewPress()
                .clickable(onClick = onChat),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WireIcons.Chat,
                contentDescription = "Написать",
                tint = SiriusColors.Accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * MSS `ModalBottomSheet` (`QrRequestSheet` `qr/scanner/components/a.java#c` + `bottom_sheet_view.xml`)
 * supporting contact exchange by QR badge code, meeting table QR check-in, and `qr_complete.xml` confirmation state.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QrScanAndCheckInSheet(
    initialTab: Int,
    activeTableNumber: Int?,
    onDismiss: () -> Unit,
    onSubmitContactToken: (String) -> String,
    onSubmitTableCheckIn: (tableCode: String, tableNumber: Int) -> String?,
) {
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var contactToken by remember { mutableStateOf("") }
    var tableToken by remember(activeTableNumber) { mutableStateOf("") }
    var selectedTableNum by remember(activeTableNumber) { mutableIntStateOf(activeTableNumber ?: 5) }
    var completedMessage by remember { mutableStateOf<String?>(null) }

    MssBottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = if (completedMessage != null) null else if (tab == 0) "Обмен контактом" else "Отметка за столом",
        showCloseButton = completedMessage == null,
    ) {
        AnimatedContent(
            targetState = completedMessage,
            transitionSpec = {
                fadeIn(tween(MssMotion.CrossfadeMs, easing = MssMotion.Standard)) togetherWith
                    fadeOut(tween(MssMotion.ShortAnimMs, easing = MssMotion.Standard))
            },
            label = "QrSheetState",
        ) { successText ->
            if (successText != null) {
                // Exact MSS QrRequestSheet Success state (`qr_complete.xml` + centered message + OK CTA)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = WireIcons.QrComplete,
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(104.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    WireText(
                        text = successText,
                        size = 16.sp,
                        lineHeight = 22.sp,
                        weight = FontWeight.Medium,
                        color = SiriusColors.Ink,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    SiriusButton(
                        text = "ОК",
                        onClick = onDismiss,
                        kind = SiriusButtonKind.Primary,
                        height = 48.dp,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    // Exact MSS Compose SegmentedControl (`g1.c`)
                    SegmentedTabs(
                        options = listOf("Контакт", "Стол встречи"),
                        selectedIndex = tab,
                        onSelect = { tab = it },
                    )
                    Spacer(Modifier.height(16.dp))

                    if (tab == 0) {
                        WireText(
                            text = "Введите код с бейджа коллеги, чтобы сохранить его контакт.",
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        SiriusTextField(
                            label = "Код бейджа",
                            value = contactToken,
                            onValueChange = { contactToken = it.uppercase().take(24) },
                            placeholder = "SBS27-XXXX-XXXX",
                        )
                        Spacer(Modifier.height(16.dp))
                        SiriusButton(
                            text = "Сохранить контакт",
                            onClick = { completedMessage = onSubmitContactToken(contactToken) },
                            enabled = contactToken.trim().length >= 4,
                            height = 48.dp,
                        )
                    } else {
                        WireText(
                            text = "Выберите переговорный стол, чтобы подтвердить начало встречи.",
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            (1..12).forEach { num ->
                                MssFilterChip(
                                    text = "Стол $num",
                                    selected = selectedTableNum == num,
                                    onClick = { selectedTableNum = num },
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        SiriusTextField(
                            label = "Код с таблички стола",
                            value = tableToken,
                            onValueChange = { tableToken = it.uppercase().take(24) },
                            placeholder = "Необязательно",
                        )
                        Spacer(Modifier.height(16.dp))
                        SiriusButton(
                            text = "Подтвердить · Стол №$selectedTableNum",
                            onClick = {
                                val canonical = "TABLE-${selectedTableNum.toString().padStart(2, '0')}"
                                val code = tableToken.trim().ifBlank { canonical }
                                completedMessage = onSubmitTableCheckIn(code, selectedTableNum)
                            },
                            height = 48.dp,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

private fun formatMmSs(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}
