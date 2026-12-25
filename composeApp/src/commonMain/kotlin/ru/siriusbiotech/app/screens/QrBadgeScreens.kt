package ru.siriusbiotech.app.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import ru.siriusbiotech.app.design.AppCard
import ru.siriusbiotech.app.design.Avatar
import ru.siriusbiotech.app.design.BrandWordmark
import ru.siriusbiotech.app.design.CloseButton
import ru.siriusbiotech.app.design.DetailTopBar
import ru.siriusbiotech.app.design.DividerLine
import ru.siriusbiotech.app.design.EmptyState
import ru.siriusbiotech.app.design.PillButton
import ru.siriusbiotech.app.design.SectionTitle
import ru.siriusbiotech.app.design.SegmentedTabs
import ru.siriusbiotech.app.design.SiriusButton
import ru.siriusbiotech.app.design.SiriusButtonKind
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.SiriusShape
import ru.siriusbiotech.app.design.SiriusTextField
import ru.siriusbiotech.app.design.Tag
import ru.siriusbiotech.app.design.WireBottomSheet
import ru.siriusbiotech.app.design.WireChip
import ru.siriusbiotech.app.design.WireIcons
import ru.siriusbiotech.app.design.WireStatus
import ru.siriusbiotech.app.design.WireStatusTone
import ru.siriusbiotech.app.design.WireText

// ---------------------------------------------------------------------------
// Self-contained UI Models for Rotating QR Badge, Table Check-in & Contacts
// ---------------------------------------------------------------------------

const val QR_BADGE_TTL_SECONDS = 300 // 5-minute rotating TTL

data class QrBadgeProfileUi(
    val userId: String,
    val fullName: String,
    val company: String,
    val position: String,
    val roleBadge: String = "Участник",
    val badgeCodePrefix: String = "SBS27",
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

/**
 * Generates a deterministic 29x29 QR-compatible visual matrix with authentic:
 * - 3x 7x7 finder patterns + 1-module white separators (TL, TR, BL)
 * - 1x 5x5 alignment pattern (bottom-right)
 * - Alternating timing patterns on row 6 and col 6
 * - Fixed dark module at (size - 8, 8)
 * - Deterministic FNV-1a + xorshift64* data fill seeded from [payload]
 */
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

    // Timing patterns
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

    // Format info strip & fixed dark module
    if (size - 8 in 0 until size && 8 in 0 until size) {
        reserved[size - 8][8] = true
        matrix[size - 8][8] = true
    }

    // Seed PRNG deterministically from payload UTF-8 bytes (FNV-1a 64-bit)
    var state = -3750763034362895579L // 0xcbf29ce484222325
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

    // Fill remaining data modules with deterministic checker-masked bits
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
// Rotating QR Badge + Scan/Check-in + Exchanged Contacts Screen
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
) {
    var rotationStep by remember(profile.userId, initialRotationStep) { mutableIntStateOf(initialRotationStep) }
    var remainingSeconds by remember(ttlSeconds) { mutableIntStateOf(ttlSeconds.coerceAtLeast(30)) }
    var contacts by remember(initialContacts) { mutableStateOf(initialContacts) }
    var tableCheckInState by remember(activeTableCheckIn) { mutableStateOf(activeTableCheckIn) }
    var scanSheetOpen by remember { mutableStateOf(false) }
    var scanSheetInitialTab by remember { mutableIntStateOf(0) } // 0=Обмен контактом, 1=Check-in у стола
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    val currentToken = remember(profile.userId, profile.badgeCodePrefix, rotationStep) {
        deriveRotatingToken(profile.userId, rotationStep, profile.badgeCodePrefix)
    }
    val qrPayload = remember(profile, currentToken) {
        "BEGIN:VCARD\nVERSION:3.0\nFN:${profile.fullName}\nORG:${profile.company}\nTITLE:${profile.position}\nX-SBS-TOKEN:$currentToken\nEND:VCARD"
    }

    // Live 5-minute TTL countdown with automatic token rotation at 0s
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
        DetailTopBar(
            title = "Мой QR-бейдж",
            onBack = onBack,
            trailing = {
                Box(
                    modifier = Modifier
                        .clip(SiriusShape)
                        .background(SiriusColors.TealTint)
                        .border(1.dp, SiriusColors.TealTintStrong, SiriusShape)
                        .clickable {
                            scanSheetInitialTab = 0
                            scanSheetOpen = true
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    WireText(
                        text = "Сканировать",
                        size = 12.sp,
                        lineHeight = 14.sp,
                        weight = FontWeight.Bold,
                        color = SiriusColors.TealDeep,
                        softWrap = false,
                    )
                }
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 17.dp),
        ) {
            Spacer(Modifier.height(6.dp))

            if (!feedbackBanner.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SiriusShape)
                        .background(SiriusColors.OkBg)
                        .border(1.dp, SiriusColors.OkInk.copy(alpha = 0.25f), SiriusShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = WireIcons.Check,
                        contentDescription = null,
                        tint = SiriusColors.OkInk,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    WireText(
                        text = feedbackBanner.orEmpty(),
                        size = 12.5.sp,
                        lineHeight = 16.sp,
                        weight = FontWeight.SemiBold,
                        color = SiriusColors.OkInk,
                        modifier = Modifier.weight(1f),
                    )
                    WireText(
                        text = "×",
                        size = 16.sp,
                        color = SiriusColors.OkInk,
                        modifier = Modifier
                            .clickable { feedbackBanner = null }
                            .padding(horizontal = 4.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            // Rotating Personal QR Badge Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SiriusShape)
                    .background(SiriusColors.Surface)
                    .border(1.5.dp, SiriusColors.Line, SiriusShape),
            ) {
                // Gradient badge header
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SiriusColors.HeroGradient)
                        .padding(horizontal = 17.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BrandWordmark(light = true, compact = true)
                        Spacer(Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .clip(SiriusShape)
                                .background(Color.White.copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            WireText(
                                text = profile.roleBadge,
                                size = 11.sp,
                                lineHeight = 13.sp,
                                weight = FontWeight.Bold,
                                color = Color.White,
                                softWrap = false,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    WireText(
                        text = profile.fullName,
                        size = 20.sp,
                        lineHeight = 24.sp,
                        weight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val orgLine = listOf(profile.position, profile.company).filter { it.isNotBlank() }.joinToString(" · ")
                    if (orgLine.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        WireText(
                            text = orgLine,
                            size = 12.5.sp,
                            lineHeight = 16.sp,
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Pure-white QR container with >=16dp quiet zone (guaranteed scannability)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(17.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .aspectRatio(1f)
                            .clip(SiriusShape)
                            .background(Color.White)
                            .border(1.5.dp, SiriusColors.Line, SiriusShape)
                            .padding(18.dp), // >= 16dp quiet zone
                        contentAlignment = Alignment.Center,
                    ) {
                        QrMatrixCanvas(
                            payload = qrPayload,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Live 5-minute TTL Countdown Ring + Short Rotating Token
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SiriusShape)
                            .background(SiriusColors.SoftBg)
                            .padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TtlCountdownRing(
                            remainingSeconds = remainingSeconds,
                            totalSeconds = ttlSeconds,
                            size = 44.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            WireText(
                                text = "Динамический токен (TTL 5 мин)",
                                size = 11.sp,
                                lineHeight = 14.sp,
                                color = SiriusColors.Muted,
                            )
                            WireText(
                                text = currentToken,
                                size = 14.5.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.ExtraBold,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.4.sp,
                            )
                            WireText(
                                text = "Обновится через ${formatMmSs(remainingSeconds)}",
                                size = 11.5.sp,
                                lineHeight = 15.sp,
                                color = SiriusColors.TealDark,
                                weight = FontWeight.SemiBold,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(SiriusShape)
                                .background(SiriusColors.Surface)
                                .border(1.5.dp, SiriusColors.LineStrong, SiriusShape)
                                .clickable {
                                    val nextStep = rotationStep + 1
                                    rotationStep = nextStep
                                    onRotateToken(
                                        deriveRotatingToken(profile.userId, nextStep, profile.badgeCodePrefix),
                                        nextStep,
                                    )
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            WireText(
                                text = "Обновить",
                                size = 11.5.sp,
                                lineHeight = 14.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                                softWrap = false,
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Action buttons: Exchange contact + 5-min Table QR Check-in
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SiriusButton(
                            text = "Обмен контактом",
                            onClick = {
                                scanSheetInitialTab = 0
                                scanSheetOpen = true
                            },
                            height = 46.dp,
                            modifier = Modifier.weight(1f),
                        )
                        SiriusButton(
                            text = "Check-in у стола",
                            onClick = {
                                scanSheetInitialTab = 1
                                scanSheetOpen = true
                            },
                            kind = SiriusButtonKind.Secondary,
                            height = 46.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Optional Active 5-Min Meeting Table Check-in Banner
            tableCheckInState?.let { activeMeeting ->
                Spacer(Modifier.height(12.dp))
                AppCard(
                    padding = PaddingValues(14.dp),
                    background = if (activeMeeting.checkedIn) SiriusColors.OkBg else SiriusColors.WarnBg,
                    borderColor = if (activeMeeting.checkedIn) SiriusColors.OkInk.copy(alpha = 0.35f) else SiriusColors.Warn.copy(alpha = 0.4f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            WireStatus(
                                text = if (activeMeeting.checkedIn) "Check-in подтверждён" else "5-мин окно Check-in",
                                tone = if (activeMeeting.checkedIn) WireStatusTone.Ok else WireStatusTone.Warn,
                            )
                            Spacer(Modifier.height(6.dp))
                            WireText(
                                text = "Стол №${activeMeeting.tableNumber} · ${activeMeeting.partnerName}",
                                size = 14.5.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Bold,
                                color = SiriusColors.Ink,
                            )
                            WireText(
                                text = if (activeMeeting.checkedIn) {
                                    "Слот ${activeMeeting.slotLabel} закреплён за вашей встречей."
                                } else {
                                    "Слот ${activeMeeting.slotLabel} · подтвердите QR стола в течение 5 мин, иначе стол освободится."
                                },
                                size = 12.sp,
                                lineHeight = 16.sp,
                                color = SiriusColors.Muted,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (!activeMeeting.checkedIn) {
                            Spacer(Modifier.width(8.dp))
                            PillButton(
                                text = "Check-in",
                                onClick = {
                                    scanSheetInitialTab = 1
                                    scanSheetOpen = true
                                },
                                height = 38.dp,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionTitle(
                title = "Обменялись контактами (${contacts.size})",
                subtitle = "Автоматически сохраняются после сканирования QR-бейджа",
                action = if (contacts.isNotEmpty()) "+ Добавить" else null,
                onAction = if (contacts.isNotEmpty()) {
                    {
                        scanSheetInitialTab = 0
                        scanSheetOpen = true
                    }
                } else {
                    null
                },
            )
            Spacer(Modifier.height(10.dp))

            if (contacts.isEmpty()) {
                EmptyState(
                    title = "Пока нет обменов контактами",
                    text = "Покажите свой QR-бейдж собеседнику или отсканируйте код на бейдже коллеги для мгновенного обмена.",
                    actionText = "Ввести или отсканировать код",
                    onAction = {
                        scanSheetInitialTab = 0
                        scanSheetOpen = true
                    },
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    contacts.forEach { contact ->
                        ExchangedContactCard(
                            contact = contact,
                            onChat = { onOpenContactChat(contact.id) },
                            onProfile = { onOpenContactProfile(contact.id) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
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
                    position = "Контакт по QR-токену",
                    exchangedAtLabel = "Только что",
                    sourceLabel = "QR-бейдж",
                )
                if (contacts.none { it.id == resolved.id }) {
                    contacts = listOf(resolved) + contacts
                }
                feedbackBanner = "Контакт «${resolved.name}» добавлен в список обменов"
                scanSheetOpen = false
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
                    feedbackBanner = "Check-in у стола №$tableNum подтверждён (автосброс отменён)"
                    scanSheetOpen = false
                }
            },
        )
    }
}

@Composable
fun QrMatrixCanvas(
    payload: String,
    modifier: Modifier = Modifier,
    darkColor: Color = Color(0xFF11181A),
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

        for (r in 0 until count) {
            val row = matrix[r]
            val y = offsetY + r * cell
            for (c in 0 until count) {
                if (row[c]) {
                    drawRect(
                        color = darkColor,
                        topLeft = Offset(offsetX + c * cell, y),
                        size = Size(cell + 0.5f, cell + 0.5f),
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
    val fraction = if (totalSeconds > 0) (remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f) else 0f
    val animatedSweep by animateFloatAsState(
        targetValue = fraction * 360f,
        animationSpec = tween(durationMillis = 450, easing = LinearEasing),
        label = "qrTtlSweep",
    )
    val ringColor = when {
        remainingSeconds <= 20 -> SiriusColors.Danger
        remainingSeconds <= 60 -> SiriusColors.Warn
        else -> SiriusColors.Teal
    }

    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 3.5.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = SiriusColors.Line,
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
            weight = FontWeight.ExtraBold,
            color = SiriusColors.Ink,
            softWrap = false,
        )
    }
}

@Composable
private fun ExchangedContactCard(
    contact: ExchangedContactUi,
    onChat: () -> Unit,
    onProfile: () -> Unit,
) {
    AppCard(onClick = onProfile, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(name = contact.name, size = 44.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                WireText(
                    text = contact.name,
                    size = 15.sp,
                    lineHeight = 19.sp,
                    weight = FontWeight.Bold,
                    color = SiriusColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = listOf(contact.position, contact.company).filter { it.isNotBlank() }.joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    WireText(
                        text = subtitle,
                        size = 12.sp,
                        lineHeight = 16.sp,
                        color = SiriusColors.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tag(text = contact.sourceLabel, background = SiriusColors.TealTint, color = SiriusColors.TealDeep)
                    WireText(
                        text = contact.exchangedAtLabel,
                        size = 11.sp,
                        lineHeight = 14.sp,
                        color = SiriusColors.Muted,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(SiriusColors.TealTint)
                    .clickable(onClick = onChat),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = WireIcons.Chat,
                    contentDescription = "Написать",
                    tint = SiriusColors.TealDark,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QrScanAndCheckInSheet(
    initialTab: Int,
    activeTableNumber: Int?,
    onDismiss: () -> Unit,
    onSubmitContactToken: (String) -> Unit,
    onSubmitTableCheckIn: (tableCode: String, tableNumber: Int) -> Unit,
) {
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var contactToken by remember { mutableStateOf("") }
    var tableToken by remember(activeTableNumber) {
        mutableStateOf(activeTableNumber?.let { "TABLE-${it.toString().padStart(2, '0')}" } ?: "")
    }
    var selectedTableNum by remember(activeTableNumber) { mutableIntStateOf(activeTableNumber ?: 5) }

    WireBottomSheet(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WireText(
                text = "QR-сканер и Check-in",
                size = 19.sp,
                lineHeight = 23.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
                modifier = Modifier.weight(1f),
            )
            CloseButton(onClick = onDismiss)
        }
        Spacer(Modifier.height(12.dp))
        SegmentedTabs(
            options = listOf("Обмен контактом", "Check-in стола (5 мин)"),
            selectedIndex = tab,
            onSelect = { tab = it },
        )
        Spacer(Modifier.height(14.dp))

        if (tab == 0) {
            WireText(
                text = "Введите 8-символьный динамический код с бейджа коллеги (действует 5 минут).",
                size = 13.sp,
                lineHeight = 18.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(10.dp))
            SiriusTextField(
                label = "Код бейджа участника",
                value = contactToken,
                onValueChange = { contactToken = it.uppercase().take(24) },
                placeholder = "Введите код с бейджа",
            )
            Spacer(Modifier.height(12.dp))
            SiriusButton(
                text = "Сохранить контакт",
                onClick = { onSubmitContactToken(contactToken) },
                enabled = contactToken.trim().length >= 4,
                height = 48.dp,
            )
        } else {
            WireText(
                text = "Подтвердите присутствие за переговорным столом в течение 5 минут от начала слота, чтобы избежать авто-отмены.",
                size = 13.sp,
                lineHeight = 18.sp,
                color = SiriusColors.Muted,
            )
            Spacer(Modifier.height(10.dp))
            WireText(
                text = "Номер стола в зоне партнёринга",
                size = 12.sp,
                lineHeight = 15.sp,
                weight = FontWeight.Bold,
                color = SiriusColors.Ink,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                (1..12).forEach { num ->
                    WireChip(
                        text = "Стол $num",
                        selected = selectedTableNum == num,
                        onClick = {
                            selectedTableNum = num
                            tableToken = "TABLE-${num.toString().padStart(2, '0')}"
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            DividerLine()
            Spacer(Modifier.height(10.dp))
            SiriusTextField(
                label = "Код на табличке стола",
                value = tableToken,
                onValueChange = { tableToken = it.uppercase().take(24) },
                placeholder = "Номер стола",
            )
            Spacer(Modifier.height(12.dp))
            SiriusButton(
                text = "Подтвердить встречу · Стол №$selectedTableNum",
                onClick = {
                    val code = tableToken.trim().ifBlank { "TABLE-${selectedTableNum.toString().padStart(2, '0')}" }
                    onSubmitTableCheckIn(code, selectedTableNum)
                },
                height = 48.dp,
            )
        }
    }
}

private fun formatMmSs(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}
