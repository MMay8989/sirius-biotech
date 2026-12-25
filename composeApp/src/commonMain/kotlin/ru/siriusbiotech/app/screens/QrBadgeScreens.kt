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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.siriusbiotech.app.currentMoscowMillis
import ru.siriusbiotech.app.data.parseIsoToEpochMillis
import ru.siriusbiotech.app.design.AppSpacing
import ru.siriusbiotech.app.design.MssAvatar
import ru.siriusbiotech.app.design.MssBottomSheet
import ru.siriusbiotech.app.design.MssDivider
import ru.siriusbiotech.app.design.MssElevation
import ru.siriusbiotech.app.design.MssEmptyState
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
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Self-contained UI Models for QR Badge, Table Check-in & Contacts
// ---------------------------------------------------------------------------

const val QR_BADGE_TTL_SECONDS = 300 // 5-minute server rotating HMAC token
private const val QR_TOKEN_MAX_LENGTH = 2048

data class QrBadgeProfileUi(
    val userId: String,
    val fullName: String,
    val company: String,
    val position: String,
    val roleBadge: String = "",
    val badgeCodePrefix: String = "SBS27",
    val avatarUrl: String? = null,
)

data class ExchangedContactUi(
    val id: String,
    val name: String,
    val company: String,
    val position: String,
    val exchangedAtLabel: String,
    val sourceLabel: String = "",
)

data class ActiveTableCheckInUi(
    val meetingId: String,
    val tableNumber: Int = 0,
    val locationLabel: String = "",
    val partnerName: String,
    val slotLabel: String,
    val autoReleaseRemainingSec: Int = 300,
    val checkedIn: Boolean = false,
)

// ---------------------------------------------------------------------------
// Pure-Kotlin Standards-Compliant ISO/IEC 18004 QR Code Encoder (V1..V20)
// Byte Mode (0100), ECC Level M (fallback to Level L), GF(256) Reed-Solomon,
// Exact Alignment/Format/Version BCH, Optimal Mask 0..7 Selection
// ---------------------------------------------------------------------------

private data class QrVersionSpec(
    val version: Int,
    val eccFormatBits: Int, // M = 0b00, L = 0b01
    val ecPerBlock: Int,
    val g1Blocks: Int,
    val g1Data: Int,
    val g2Blocks: Int,
    val g2Data: Int,
) {
    val totalDataCodewords: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
}

private val QR_ALIGNMENT_CENTERS: Array<IntArray> = arrayOf(
    intArrayOf(), // V0 unused
    intArrayOf(), // V1
    intArrayOf(6, 18),
    intArrayOf(6, 22),
    intArrayOf(6, 26),
    intArrayOf(6, 30),
    intArrayOf(6, 34),
    intArrayOf(6, 22, 38),
    intArrayOf(6, 24, 42),
    intArrayOf(6, 26, 46),
    intArrayOf(6, 28, 50),
    intArrayOf(6, 30, 54),
    intArrayOf(6, 32, 58),
    intArrayOf(6, 34, 62),
    intArrayOf(6, 26, 46, 66),
    intArrayOf(6, 26, 48, 70),
    intArrayOf(6, 26, 50, 74),
    intArrayOf(6, 30, 54, 78),
    intArrayOf(6, 30, 56, 82),
    intArrayOf(6, 30, 58, 86),
    intArrayOf(6, 34, 62, 90),
)

// ISO/IEC 18004 Table 9 — ECC Level M (format bits = 0)
private val QR_SPECS_M: List<QrVersionSpec> = listOf(
    QrVersionSpec(1, 0, 10, 1, 16, 0, 0),
    QrVersionSpec(2, 0, 16, 1, 28, 0, 0),
    QrVersionSpec(3, 0, 26, 1, 44, 0, 0),
    QrVersionSpec(4, 0, 18, 2, 32, 0, 0),
    QrVersionSpec(5, 0, 24, 2, 43, 0, 0),
    QrVersionSpec(6, 0, 16, 4, 27, 0, 0),
    QrVersionSpec(7, 0, 18, 4, 31, 0, 0),
    QrVersionSpec(8, 0, 22, 2, 38, 2, 39),
    QrVersionSpec(9, 0, 22, 3, 36, 2, 37),
    QrVersionSpec(10, 0, 26, 4, 43, 1, 44),
    QrVersionSpec(11, 0, 30, 1, 50, 4, 51),
    QrVersionSpec(12, 0, 22, 6, 36, 2, 37),
    QrVersionSpec(13, 0, 22, 8, 37, 1, 38),
    QrVersionSpec(14, 0, 24, 4, 40, 5, 41),
    QrVersionSpec(15, 0, 24, 5, 41, 5, 42),
    QrVersionSpec(16, 0, 28, 7, 45, 3, 46),
    QrVersionSpec(17, 0, 28, 10, 46, 1, 47),
    QrVersionSpec(18, 0, 26, 9, 43, 4, 44),
    QrVersionSpec(19, 0, 26, 3, 44, 11, 45),
    QrVersionSpec(20, 0, 26, 3, 41, 13, 42),
)

// ISO/IEC 18004 Table 9 — ECC Level L (format bits = 1) fallback for very long payloads
private val QR_SPECS_L: List<QrVersionSpec> = listOf(
    QrVersionSpec(1, 1, 7, 1, 19, 0, 0),
    QrVersionSpec(2, 1, 10, 1, 34, 0, 0),
    QrVersionSpec(3, 1, 15, 1, 55, 0, 0),
    QrVersionSpec(4, 1, 20, 1, 80, 0, 0),
    QrVersionSpec(5, 1, 26, 1, 108, 0, 0),
    QrVersionSpec(6, 1, 18, 2, 68, 0, 0),
    QrVersionSpec(7, 1, 20, 2, 78, 0, 0),
    QrVersionSpec(8, 1, 24, 2, 97, 0, 0),
    QrVersionSpec(9, 1, 30, 2, 116, 0, 0),
    QrVersionSpec(10, 1, 18, 2, 68, 2, 69),
    QrVersionSpec(11, 1, 20, 4, 81, 0, 0),
    QrVersionSpec(12, 1, 24, 2, 92, 2, 93),
    QrVersionSpec(13, 1, 26, 4, 107, 0, 0),
    QrVersionSpec(14, 1, 30, 3, 115, 1, 116),
    QrVersionSpec(15, 1, 22, 5, 87, 1, 88),
    QrVersionSpec(16, 1, 24, 5, 98, 1, 99),
    QrVersionSpec(17, 1, 28, 1, 107, 5, 108),
    QrVersionSpec(18, 1, 30, 5, 120, 1, 121),
    QrVersionSpec(19, 1, 28, 3, 113, 4, 114),
    QrVersionSpec(20, 1, 28, 3, 107, 5, 108),
)

private fun qrGfMultiply(x: Int, y: Int): Int {
    var result = 0
    for (i in 7 downTo 0) {
        result = (result shl 1) xor ((result ushr 7) * 0x11D)
        if (((y ushr i) and 1) != 0) {
            result = result xor x
        }
    }
    return result
}

private fun qrRsDivisor(degree: Int): IntArray {
    val result = IntArray(degree)
    result[degree - 1] = 1
    var root = 1
    repeat(degree) {
        for (j in 0 until degree) {
            result[j] = qrGfMultiply(result[j], root)
            if (j + 1 < degree) {
                result[j] = result[j] xor result[j + 1]
            }
        }
        root = qrGfMultiply(root, 0x02)
    }
    return result
}

private fun qrRsRemainder(block: IntArray, divisor: IntArray): IntArray {
    val rem = IntArray(divisor.size)
    for (b in block) {
        val factor = b xor rem[0]
        for (j in 0 until rem.size - 1) {
            rem[j] = rem[j + 1]
        }
        rem[rem.size - 1] = 0
        for (j in divisor.indices) {
            rem[j] = rem[j] xor qrGfMultiply(divisor[j], factor)
        }
    }
    return rem
}

/**
 * Encodes [payload] into a real, camera-scannable ISO/IEC 18004 QR code matrix (Byte mode, ECC M/L).
 */
internal fun encodeQrCodeMatrix(payload: String): Array<BooleanArray> {
    val rawBytes = payload.encodeToByteArray()
    val spec = QR_SPECS_M.firstOrNull { candidate ->
        val ccBits = if (candidate.version <= 9) 8 else 16
        4 + ccBits + rawBytes.size * 8 <= candidate.totalDataCodewords * 8
    } ?: QR_SPECS_L.firstOrNull { candidate ->
        val ccBits = if (candidate.version <= 9) 8 else 16
        4 + ccBits + rawBytes.size * 8 <= candidate.totalDataCodewords * 8
    } ?: return emptyArray()

    val ver = spec.version
    val totalDataCw = spec.totalDataCodewords
    val ccBits = if (ver <= 9) 8 else 16
    val capBits = totalDataCw * 8

    val bits = BooleanArray(capBits)
    var bitPos = 0
    fun appendBits(value: Int, count: Int) {
        for (i in count - 1 downTo 0) {
            if (bitPos < capBits) {
                bits[bitPos++] = ((value ushr i) and 1) != 0
            }
        }
    }

    // Mode indicator: Byte mode = 0100
    appendBits(0b0100, 4)
    appendBits(rawBytes.size, ccBits)
    for (b in rawBytes) {
        appendBits(b.toInt() and 0xFF, 8)
    }
    // Terminator (up to 4 zero bits) + byte boundary padding
    val terminator = minOf(4, capBits - bitPos)
    appendBits(0, terminator)
    while (bitPos % 8 != 0 && bitPos < capBits) {
        bits[bitPos++] = false
    }
    // Pad codewords 0xEC, 0x11 alternating
    var padToggle = false
    while (bitPos < capBits) {
        appendBits(if (!padToggle) 0xEC else 0x11, 8)
        padToggle = !padToggle
    }

    val dataCw = IntArray(totalDataCw)
    for (i in 0 until totalDataCw) {
        var byteVal = 0
        val base = i * 8
        for (b in 0 until 8) {
            byteVal = (byteVal shl 1) or if (bits[base + b]) 1 else 0
        }
        dataCw[i] = byteVal
    }

    // Reed-Solomon blocks & interleaving
    val divisor = qrRsDivisor(spec.ecPerBlock)
    val totalBlocks = spec.g1Blocks + spec.g2Blocks
    val dataBlocks = ArrayList<IntArray>(totalBlocks)
    val ecBlocks = ArrayList<IntArray>(totalBlocks)
    var offset = 0
    repeat(spec.g1Blocks) {
        val blk = dataCw.copyOfRange(offset, offset + spec.g1Data)
        offset += spec.g1Data
        dataBlocks.add(blk)
        ecBlocks.add(qrRsRemainder(blk, divisor))
    }
    repeat(spec.g2Blocks) {
        val blk = dataCw.copyOfRange(offset, offset + spec.g2Data)
        offset += spec.g2Data
        dataBlocks.add(blk)
        ecBlocks.add(qrRsRemainder(blk, divisor))
    }

    val totalCw = totalDataCw + totalBlocks * spec.ecPerBlock
    val interleaved = IntArray(totalCw)
    var outIdx = 0
    val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
    for (i in 0 until maxDataLen) {
        for (blk in dataBlocks) {
            if (i < blk.size) interleaved[outIdx++] = blk[i]
        }
    }
    for (i in 0 until spec.ecPerBlock) {
        for (blk in ecBlocks) {
            interleaved[outIdx++] = blk[i]
        }
    }

    val size = 17 + 4 * ver
    val modules = Array(size) { BooleanArray(size) }
    val isFunc = Array(size) { BooleanArray(size) }

    fun setFunc(r: Int, c: Int, dark: Boolean) {
        modules[r][c] = dark
        isFunc[r][c] = true
    }

    // Timing patterns
    for (i in 0 until size) {
        setFunc(6, i, i % 2 == 0)
        setFunc(i, 6, i % 2 == 0)
    }

    // Finder patterns + 1-module white separators
    val finderCenters = arrayOf(3 to 3, 3 to (size - 4), (size - 4) to 3)
    for ((fr, fc) in finderCenters) {
        for (dr in -4..4) {
            for (dc in -4..4) {
                val rr = fr + dr
                val cc = fc + dc
                if (rr in 0 until size && cc in 0 until size) {
                    val dist = maxOf(abs(dr), abs(dc))
                    setFunc(rr, cc, dist != 2 && dist != 4)
                }
            }
        }
    }

    // Alignment patterns
    val alignCoords = QR_ALIGNMENT_CENTERS[ver]
    for (r in alignCoords) {
        for (c in alignCoords) {
            val overlapsFinder =
                (r == 6 && c == 6) ||
                    (r == 6 && c == size - 7) ||
                    (r == size - 7 && c == 6)
            if (overlapsFinder) continue
            for (dr in -2..2) {
                for (dc in -2..2) {
                    setFunc(r + dr, c + dc, maxOf(abs(dr), abs(dc)) != 1)
                }
            }
        }
    }

    fun drawFormatBits(mask: Int) {
        val fmtData = (spec.eccFormatBits shl 3) or mask
        var rem = fmtData
        repeat(10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        val bits15 = ((fmtData shl 10) or rem) xor 0x5412
        // Copy 1 (top-left)
        for (i in 0 until 6) {
            setFunc(i, 8, ((bits15 ushr i) and 1) != 0)
        }
        setFunc(7, 8, ((bits15 ushr 6) and 1) != 0)
        setFunc(8, 8, ((bits15 ushr 7) and 1) != 0)
        setFunc(8, 7, ((bits15 ushr 8) and 1) != 0)
        for (i in 9 until 15) {
            setFunc(8, 14 - i, ((bits15 ushr i) and 1) != 0)
        }
        // Copy 2 (top-right & bottom-left)
        for (i in 0 until 8) {
            setFunc(8, size - 1 - i, ((bits15 ushr i) and 1) != 0)
        }
        for (i in 8 until 15) {
            setFunc(size - 15 + i, 8, ((bits15 ushr i) and 1) != 0)
        }
        // Always-dark module
        setFunc(size - 8, 8, true)
    }

    fun drawVersionBits() {
        if (ver < 7) return
        var rem = ver
        repeat(12) {
            rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
        }
        val bits18 = (ver shl 12) or rem
        for (i in 0 until 18) {
            val dark = ((bits18 ushr i) and 1) != 0
            val a = size - 11 + (i % 3)
            val b = i / 3
            setFunc(a, b, dark)
            setFunc(b, a, dark)
        }
    }

    drawFormatBits(0)
    drawVersionBits()

    // Zigzag placement of interleaved codewords
    var bitIdx = 0
    val totalBits = interleaved.size * 8
    var right = size - 1
    while (right >= 1) {
        if (right == 6) right = 5
        val upward = ((right + 1) and 2) == 0
        for (vert in 0 until size) {
            val r = if (upward) size - 1 - vert else vert
            for (j in 0 until 2) {
                val c = right - j
                if (!isFunc[r][c]) {
                    var dark = false
                    if (bitIdx < totalBits) {
                        dark = ((interleaved[bitIdx ushr 3] ushr (7 - (bitIdx and 7))) and 1) != 0
                        bitIdx++
                    }
                    modules[r][c] = dark
                }
            }
        }
        right -= 2
    }

    fun maskCondition(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2) + ((r * c) % 3) == 0
        6 -> (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
        else -> (((r + c) % 2) + ((r * c) % 3)) % 2 == 0
    }

    fun applyMask(mask: Int) {
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (!isFunc[r][c] && maskCondition(mask, r, c)) {
                    modules[r][c] = !modules[r][c]
                }
            }
        }
    }

    fun evaluatePenalty(): Int {
        var score = 0
        // Rule 1: runs of 5+ same-colored modules in rows & columns
        for (r in 0 until size) {
            var runColor = modules[r][0]
            var runLen = 1
            for (c in 1 until size) {
                if (modules[r][c] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = modules[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (c in 0 until size) {
            var runColor = modules[0][c]
            var runLen = 1
            for (r in 1 until size) {
                if (modules[r][c] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = modules[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        // Rule 2: 2x2 blocks of same color
        for (r in 0 until size - 1) {
            for (c in 0 until size - 1) {
                val v = modules[r][c]
                if (v == modules[r][c + 1] && v == modules[r + 1][c] && v == modules[r + 1][c + 1]) {
                    score += 3
                }
            }
        }
        // Rule 4: dark/light balance
        var darkCount = 0
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (modules[r][c]) darkCount++
            }
        }
        val total = size * size
        val k = abs(darkCount * 20 - total * 10) / total
        score += k * 10
        return score
    }

    var bestMask = 0
    var bestPenalty = Int.MAX_VALUE
    for (mask in 0..7) {
        applyMask(mask)
        drawFormatBits(mask)
        val pen = evaluatePenalty()
        if (pen < bestPenalty) {
            bestPenalty = pen
            bestMask = mask
        }
        applyMask(mask)
    }
    applyMask(bestMask)
    drawFormatBits(bestMask)
    return modules
}

@Suppress("UNUSED_PARAMETER")
internal fun generateDeterministicQrMatrix(payload: String, size: Int = 29): Array<BooleanArray> =
    encodeQrCodeMatrix(payload)

private fun computeRemainingSeconds(expiresAtIso: String, fallbackTtl: Int): Int {
    val expMs = parseIsoToEpochMillis(expiresAtIso)
    if (expMs != null) {
        val remSec = ((expMs - currentMoscowMillis() + 999L) / 1000L).toInt()
        return remSec.coerceIn(0, maxOf(fallbackTtl, 600))
    }
    return fallbackTtl.coerceAtLeast(30)
}

private fun formatTokenPreview(token: String): String {
    val clean = token.trim()
    if (clean.length <= 24) return clean
    return "${clean.take(14)}…${clean.takeLast(8)}"
}

// ---------------------------------------------------------------------------
// Authentic MSS Digital QR Badge Screen (`com/eventicious/qr/profile/a.java`
// & `auth/common/j.java` case 9: ContentCard + 88dp avatar + qr_frame.xml +
// ISO/IEC 18004 QR matrix of real HMAC `sbsqr1.*` token + scan/check-in sheet)
// ---------------------------------------------------------------------------

@Composable
fun QrBadgeScreen(
    profile: QrBadgeProfileUi,
    serverToken: String = "",
    expiresAtIso: String = "",
    badgeLoading: Boolean = false,
    badgeError: String? = null,
    ru: Boolean = true,
    initialContacts: List<ExchangedContactUi> = emptyList(),
    activeTableCheckIn: ActiveTableCheckInUi? = null,
    ttlSeconds: Int = QR_BADGE_TTL_SECONDS,
    onRefreshBadge: () -> Unit = {},
    onExchangeContactByToken: (
        token: String,
        onResult: (ok: Boolean, message: String, contact: ExchangedContactUi?) -> Unit,
    ) -> Unit = { _, onResult ->
        onResult(false, if (ru) "Не удалось проверить QR-код" else "Failed to verify QR code", null)
    },
    onTableQrCheckIn: (
        partnerToken: String,
        meetingId: String,
        onResult: (ok: Boolean, message: String) -> Unit,
    ) -> Unit = { _, _, onResult ->
        onResult(false, if (ru) "Не удалось подтвердить встречу" else "Failed to verify meeting check-in")
    },
    onOpenContactChat: (contactId: String) -> Unit = {},
    onOpenContactProfile: (contactId: String) -> Unit = {},
    onBack: () -> Unit = {},
    onEditProfile: (() -> Unit)? = null,
) {
    val clipboardManager = LocalClipboardManager.current
    val cleanServerToken = serverToken.trim()
    val hasValidToken = cleanServerToken.isNotBlank()

    var remainingSeconds by remember(cleanServerToken, expiresAtIso, ttlSeconds) {
        mutableIntStateOf(
            if (hasValidToken) computeRemainingSeconds(expiresAtIso, ttlSeconds) else 0,
        )
    }
    var contacts by remember(initialContacts) { mutableStateOf(initialContacts) }
    var tableCheckInState by remember(activeTableCheckIn) { mutableStateOf(activeTableCheckIn) }
    var scanSheetOpen by remember { mutableStateOf(false) }
    var scanSheetInitialTab by remember { mutableIntStateOf(0) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    val scrollState = rememberScrollState()

    // Drive countdown from real server expiresAtIso; auto-refresh fresh HMAC token on expiry
    LaunchedEffect(cleanServerToken, expiresAtIso, ttlSeconds) {
        if (cleanServerToken.isBlank()) {
            remainingSeconds = 0
            return@LaunchedEffect
        }
        val expMs = parseIsoToEpochMillis(expiresAtIso)
        if (expMs != null) {
            while (true) {
                val rem = ((expMs - currentMoscowMillis() + 999L) / 1000L).toInt().coerceAtLeast(0)
                remainingSeconds = rem
                if (rem <= 0) {
                    onRefreshBadge()
                    break
                }
                delay(1000L)
            }
        } else {
            remainingSeconds = ttlSeconds.coerceAtLeast(30)
            while (remainingSeconds > 0) {
                delay(1000L)
                remainingSeconds -= 1
            }
            onRefreshBadge()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SiriusColors.Background),
    ) {
        MssTopBar(
            title = if (ru) "Мой QR-бейдж" else "My QR badge",
            onBack = onBack,
            scrolled = scrollState.value > 0,
            backContentDescription = if (ru) "Назад" else "Back",
            backgroundColor = SiriusColors.Background,
            actions = {
                if (onEditProfile != null) {
                    MssTopBarActionButton(
                        icon = WireIcons.Pencil,
                        contentDescription = if (ru) "Редактировать профиль" else "Edit profile",
                        onClick = onEditProfile,
                    )
                }
            },
        )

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
                                        contentDescription = if (ru) "Закрыть" else "Close",
                                        tint = SiriusColors.OnTertiaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))

                        if (showResponsiveAvatar) {
                            MssAvatar(
                                name = profile.fullName,
                                avatarUrl = profile.avatarUrl,
                                size = 88.dp,
                                borderColor = SiriusColors.OutlineVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val resolvedRoleBadge = profile.roleBadge.ifBlank {
                                if (ru) "Участник" else "Participant"
                            }
                            if (resolvedRoleBadge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(MssShapes.Badge)
                                        .background(SiriusColors.PrimaryContainer)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    WireText(
                                        text = resolvedRoleBadge,
                                        size = 12.sp,
                                        lineHeight = 16.sp,
                                        weight = FontWeight.Medium,
                                        color = SiriusColors.Accent,
                                        letterSpacing = 0.sp,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            }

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

                        // Authentic MSS QR Frame encoding ONLY the real server HMAC `sbsqr1.*` token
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
                                    .background(if (hasValidToken) Color.White else SiriusColors.SurfaceContainer)
                                    .padding(4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    hasValidToken -> {
                                        QrMatrixCanvas(
                                            payload = cleanServerToken,
                                            darkColor = Color(0xFF111827),
                                            lightColor = Color.White,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    badgeLoading -> {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                color = SiriusColors.Accent,
                                                strokeWidth = 3.dp,
                                                modifier = Modifier.size(32.dp),
                                            )
                                            WireText(
                                                text = if (ru) "Получение QR-бейджа…" else "Loading QR badge…",
                                                size = 12.sp,
                                                lineHeight = 16.sp,
                                                color = SiriusColors.Muted,
                                                letterSpacing = 0.sp,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                    else -> {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = WireIcons.NoConnection,
                                                contentDescription = null,
                                                tint = SiriusColors.Muted,
                                                modifier = Modifier.size(32.dp),
                                            )
                                            WireText(
                                                text = badgeError?.takeIf { it.isNotBlank() } ?: if (ru) {
                                                    "Подключитесь к сети для получения QR-бейджа"
                                                } else {
                                                    "Connect to the network to load your QR badge"
                                                },
                                                size = 12.sp,
                                                lineHeight = 16.sp,
                                                color = SiriusColors.Muted,
                                                letterSpacing = 0.sp,
                                                textAlign = TextAlign.Center,
                                            )
                                            WireText(
                                                text = if (ru) "Повторить" else "Retry",
                                                size = 13.sp,
                                                lineHeight = 18.sp,
                                                weight = FontWeight.Medium,
                                                color = SiriusColors.Accent,
                                                letterSpacing = 0.sp,
                                                modifier = Modifier
                                                    .clip(MssShapes.Badge)
                                                    .mssMenuViewPress()
                                                    .clickable(onClick = onRefreshBadge)
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        // Rotating 5-minute server HMAC token strip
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
                                    text = if (hasValidToken) {
                                        formatTokenPreview(cleanServerToken)
                                    } else if (badgeLoading) {
                                        if (ru) "Обновление токена…" else "Refreshing token…"
                                    } else {
                                        if (ru) "Токен недоступен" else "Token unavailable"
                                    },
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                WireText(
                                    text = if (hasValidToken) {
                                        if (ru) {
                                            "Обновится через ${formatMmSs(remainingSeconds)}"
                                        } else {
                                            "Refreshes in ${formatMmSs(remainingSeconds)}"
                                        }
                                    } else {
                                        if (ru) "Требуется подключение к серверу" else "Server connection required"
                                    },
                                    size = 12.sp,
                                    lineHeight = 16.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                )
                            }
                            if (hasValidToken) {
                                WireText(
                                    text = if (ru) "Копия" else "Copy",
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Accent,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier
                                        .clip(MssShapes.Badge)
                                        .mssMenuViewPress()
                                        .clickable {
                                            clipboardManager.setText(AnnotatedString(cleanServerToken))
                                            feedbackBanner = if (ru) {
                                                "QR-токен скопирован"
                                            } else {
                                                "QR token copied"
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                            WireText(
                                text = if (ru) "Обновить" else "Refresh",
                                size = 13.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Medium,
                                color = if (badgeLoading) SiriusColors.Muted else SiriusColors.Accent,
                                letterSpacing = 0.sp,
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .mssMenuViewPress(enabled = !badgeLoading)
                                    .clickable(enabled = !badgeLoading, onClick = onRefreshBadge)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }

                        // Scan hint box
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MssShapes.Control)
                                .background(SiriusColors.SurfaceContainer)
                                .padding(12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WireText(
                                text = if (ru) {
                                    "Покажите этот QR-код другому участнику для обмена контактами или подтверждения встречи 1:1"
                                } else {
                                    "Show this QR code to another participant to exchange contacts or verify a 1:1 meeting"
                                },
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Normal,
                                color = SiriusColors.Ink,
                                letterSpacing = 0.sp,
                                textAlign = TextAlign.Center,
                            )
                        }

                        // Active table check-in card
                        tableCheckInState?.let { activeMeeting ->
                            Spacer(Modifier.height(4.dp))
                            ActiveTableCheckInCard(
                                activeMeeting = activeMeeting,
                                ru = ru,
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
                                text = if (contacts.isEmpty()) {
                                    if (ru) "Обмен контактами" else "Exchanged contacts"
                                } else {
                                    if (ru) "Обмен контактами (${contacts.size})" else "Exchanged contacts (${contacts.size})"
                                },
                                size = 14.sp,
                                lineHeight = 20.sp,
                                weight = FontWeight.Medium,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                                modifier = Modifier.weight(1f),
                            )
                            WireText(
                                text = if (ru) "Отметка встречи" else "Meeting check-in",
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
                                message = if (ru) {
                                    "Пока нет сохранённых контактов"
                                } else {
                                    "No saved contacts yet"
                                },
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
                                        ru = ru,
                                        onChat = { onOpenContactChat(contact.id) },
                                        onProfile = { onOpenContactProfile(contact.id) },
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                    }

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
                                text = if (ru) "Ввести QR-код участника" else "Enter participant QR code",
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
            activeMeeting = tableCheckInState,
            ru = ru,
            onDismiss = { scanSheetOpen = false },
            onSubmitContactToken = { rawToken, onResult ->
                val clean = rawToken.trim()
                onExchangeContactByToken(clean) { ok, message, resolvedContact ->
                    if (ok) {
                        if (resolvedContact != null && contacts.none { it.id == resolvedContact.id }) {
                            contacts = listOf(resolvedContact) + contacts
                        }
                        val banner = message.ifBlank {
                            if (resolvedContact != null) {
                                if (ru) "Контакт «${resolvedContact.name}» сохранён"
                                else "Contact \"${resolvedContact.name}\" saved"
                            } else {
                                if (ru) "Контакт сохранён" else "Contact saved"
                            }
                        }
                        feedbackBanner = banner
                        onResult(true, banner)
                    } else {
                        onResult(
                            false,
                            message.ifBlank {
                                if (ru) "Не удалось проверить QR-токен" else "Failed to verify QR token"
                            },
                        )
                    }
                }
            },
            onSubmitTableCheckIn = { partnerToken, meetingId, onResult ->
                onTableQrCheckIn(partnerToken.trim(), meetingId) { ok, message ->
                    if (ok) {
                        tableCheckInState = tableCheckInState?.copy(checkedIn = true)
                        val banner = message.ifBlank {
                            if (ru) "Присутствие на встрече подтверждено"
                            else "Meeting check-in confirmed"
                        }
                        feedbackBanner = banner
                        onResult(true, banner)
                    } else {
                        onResult(
                            false,
                            message.ifBlank {
                                if (ru) "Не удалось подтвердить присутствие"
                                else "Failed to confirm meeting check-in"
                            },
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun ActiveTableCheckInCard(
    activeMeeting: ActiveTableCheckInUi,
    ru: Boolean,
    onOpenCheckIn: () -> Unit,
) {
    val headerBg = if (activeMeeting.checkedIn) SiriusColors.Green else SiriusColors.Accent
    val cardShape = MssShapes.Badge
    val placeLabel = when {
        activeMeeting.tableNumber > 0 ->
            if (ru) "Стол №${activeMeeting.tableNumber}" else "Table #${activeMeeting.tableNumber}"
        activeMeeting.locationLabel.isNotBlank() -> activeMeeting.locationLabel
        else -> if (ru) "Зона партнёринга" else "Partnering zone"
    }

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
                text = if (activeMeeting.checkedIn) {
                    if (ru) "Присутствие подтверждено" else "Check-in confirmed"
                } else {
                    if (ru) "Подтвердите встречу" else "Confirm your meeting"
                },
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
                    text = "$placeLabel · ${activeMeeting.partnerName}",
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
                        if (ru) {
                            "${activeMeeting.slotLabel} · подтвердите QR-код собеседника в течение 5 минут"
                        } else {
                            "${activeMeeting.slotLabel} · verify your partner's QR badge within 5 minutes"
                        }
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
 * Crisp ISO/IEC 18004 QR code painter with a mandatory 4-module white quiet zone
 * and solid contiguous dark modules for reliable camera scanning on iOS & Android.
 */
@Composable
fun QrMatrixCanvas(
    payload: String,
    modifier: Modifier = Modifier,
    darkColor: Color = Color(0xFF111827),
    lightColor: Color = Color.White,
) {
    val matrix = remember(payload) { encodeQrCodeMatrix(payload) }
    Canvas(modifier = modifier) {
        val count = matrix.size
        if (count == 0) return@Canvas
        val quietZone = 4
        val totalModules = count + quietZone * 2
        val side = minOf(size.width, size.height)
        val cell = side / totalModules.toFloat()
        val offsetX = (size.width - side) / 2f
        val offsetY = (size.height - side) / 2f

        // Full light backdrop including 4-module quiet zone
        drawRect(
            color = lightColor,
            topLeft = Offset(offsetX, offsetY),
            size = Size(side, side),
        )

        // Slight +0.4f overlap avoids sub-pixel white hairlines between adjacent dark modules
        val drawSize = Size(cell + 0.4f, cell + 0.4f)
        for (r in 0 until count) {
            val row = matrix[r]
            val y = offsetY + (r + quietZone) * cell
            for (c in 0 until count) {
                if (row[c]) {
                    drawRect(
                        color = darkColor,
                        topLeft = Offset(offsetX + (c + quietZone) * cell, y),
                        size = drawSize,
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

@Composable
private fun ExchangedContactRow(
    contact: ExchangedContactUi,
    ru: Boolean,
    onChat: () -> Unit,
    onProfile: () -> Unit,
) {
    val source = contact.sourceLabel.ifBlank { if (ru) "QR-бейдж" else "QR badge" }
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
                text = "$source · ${contact.exchangedAtLabel}",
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
                contentDescription = if (ru) "Написать" else "Message",
                tint = SiriusColors.Accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * MSS `ModalBottomSheet` supporting case-preserving HMAC `sbsqr1.*` token entry
 * for mutual contact exchange and accepted-meeting check-in (`POST /api/v1/qr/scan`).
 */
@Composable
private fun QrScanAndCheckInSheet(
    initialTab: Int,
    activeMeeting: ActiveTableCheckInUi?,
    ru: Boolean,
    onDismiss: () -> Unit,
    onSubmitContactToken: (rawToken: String, onResult: (ok: Boolean, message: String) -> Unit) -> Unit,
    onSubmitTableCheckIn: (partnerToken: String, meetingId: String, onResult: (ok: Boolean, message: String) -> Unit) -> Unit,
) {
    val clipboardManager = LocalClipboardManager.current
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var contactToken by remember { mutableStateOf("") }
    var partnerCheckInToken by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var completedMessage by remember { mutableStateOf<String?>(null) }

    MssBottomSheet(
        visible = true,
        onDismiss = { if (!submitting) onDismiss() },
        title = if (completedMessage != null) {
            null
        } else if (tab == 0) {
            if (ru) "Обмен контактом" else "Contact exchange"
        } else {
            if (ru) "Отметка встречи" else "Meeting check-in"
        },
        showCloseButton = completedMessage == null && !submitting,
        useDialog = true,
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
                        text = if (ru) "ОК" else "OK",
                        onClick = onDismiss,
                        kind = SiriusButtonKind.Primary,
                        height = 48.dp,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    SegmentedTabs(
                        options = if (ru) listOf("Контакт", "Встреча") else listOf("Contact", "Meeting"),
                        selectedIndex = tab,
                        onSelect = {
                            if (!submitting) {
                                tab = it
                                errorMessage = null
                            }
                        },
                    )
                    Spacer(Modifier.height(16.dp))

                    if (tab == 0) {
                        WireText(
                            text = if (ru) {
                                "Отсканируйте QR-бейдж коллеги системной камерой и вставьте полученный токен (sbsqr1…), чтобы обменяться контактами."
                            } else {
                                "Scan a colleague's QR badge with your device camera and paste the decoded token (sbsqr1…) to exchange contacts."
                            },
                            size = 14.sp,
                            lineHeight = 20.sp,
                            color = SiriusColors.Muted,
                            letterSpacing = 0.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        // Case-sensitive Base64URL `sbsqr1.*` token input (max 2048 chars)
                        SiriusTextField(
                            label = if (ru) "QR-токен участника" else "Participant QR token",
                            value = contactToken,
                            onValueChange = {
                                contactToken = it.replace("\n", "").replace("\r", "").take(QR_TOKEN_MAX_LENGTH)
                                errorMessage = null
                            },
                            placeholder = "sbsqr1.…",
                            enabled = !submitting,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            WireText(
                                text = if (ru) "Вставить из буфера" else "Paste from clipboard",
                                size = 13.sp,
                                lineHeight = 18.sp,
                                weight = FontWeight.Medium,
                                color = if (submitting) SiriusColors.Muted else SiriusColors.Accent,
                                letterSpacing = 0.sp,
                                modifier = Modifier
                                    .clip(MssShapes.Badge)
                                    .mssMenuViewPress(enabled = !submitting)
                                    .clickable(enabled = !submitting) {
                                        val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                                        if (clip.isNotBlank()) {
                                            contactToken = clip.replace("\n", "").replace("\r", "").take(QR_TOKEN_MAX_LENGTH)
                                            errorMessage = null
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        if (!errorMessage.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            WireText(
                                text = errorMessage.orEmpty(),
                                size = 13.sp,
                                lineHeight = 18.sp,
                                color = SiriusColors.Danger,
                                letterSpacing = 0.sp,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        SiriusButton(
                            text = if (ru) "Сохранить контакт" else "Save contact",
                            onClick = {
                                val clean = contactToken.trim()
                                if (clean.length < 10) {
                                    errorMessage = if (ru) {
                                        "Введите полный QR-токен участника (sbsqr1…)"
                                    } else {
                                        "Enter the full participant QR token (sbsqr1…)"
                                    }
                                    return@SiriusButton
                                }
                                submitting = true
                                errorMessage = null
                                onSubmitContactToken(clean) { ok, message ->
                                    submitting = false
                                    if (ok) {
                                        completedMessage = message
                                    } else {
                                        errorMessage = message
                                    }
                                }
                            },
                            enabled = contactToken.trim().length >= 10 && !submitting,
                            loading = submitting,
                            height = 48.dp,
                        )
                    } else {
                        if (activeMeeting == null) {
                            WireText(
                                text = if (ru) {
                                    "Сейчас нет подтверждённых встреч для отметки. Сначала примите приглашение во вкладке «Встречи»."
                                } else {
                                    "You have no accepted meetings to check in. Accept a meeting first under Meetings."
                                },
                                size = 14.sp,
                                lineHeight = 20.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                            )
                            Spacer(Modifier.height(16.dp))
                            SiriusButton(
                                text = if (ru) "Понятно" else "Got it",
                                onClick = onDismiss,
                                kind = SiriusButtonKind.Secondary,
                                height = 48.dp,
                            )
                        } else if (activeMeeting.checkedIn) {
                            WireText(
                                text = if (ru) {
                                    "Присутствие на встрече с ${activeMeeting.partnerName} (${activeMeeting.slotLabel}) уже подтверждено."
                                } else {
                                    "Check-in for your meeting with ${activeMeeting.partnerName} (${activeMeeting.slotLabel}) is already confirmed."
                                },
                                size = 14.sp,
                                lineHeight = 20.sp,
                                color = SiriusColors.OnTertiaryContainer,
                                letterSpacing = 0.sp,
                            )
                            Spacer(Modifier.height(16.dp))
                            SiriusButton(
                                text = if (ru) "Закрыть" else "Close",
                                onClick = onDismiss,
                                kind = SiriusButtonKind.Primary,
                                height = 48.dp,
                            )
                        } else {
                            val placeLabel = when {
                                activeMeeting.tableNumber > 0 ->
                                    if (ru) "Стол №${activeMeeting.tableNumber}" else "Table #${activeMeeting.tableNumber}"
                                activeMeeting.locationLabel.isNotBlank() -> activeMeeting.locationLabel
                                else -> if (ru) "Партнёринг" else "Partnering"
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MssShapes.Badge)
                                    .background(SiriusColors.SurfaceContainer)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                WireText(
                                    text = "$placeLabel · ${activeMeeting.partnerName}",
                                    size = 14.sp,
                                    lineHeight = 20.sp,
                                    weight = FontWeight.Medium,
                                    color = SiriusColors.Ink,
                                    letterSpacing = 0.sp,
                                )
                                WireText(
                                    text = activeMeeting.slotLabel,
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    color = SiriusColors.Muted,
                                    letterSpacing = 0.sp,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            WireText(
                                text = if (ru) {
                                    "Отсканируйте QR-бейдж собеседника системной камерой и вставьте его токен (sbsqr1…), чтобы подтвердить начало встречи."
                                } else {
                                    "Scan your meeting partner's QR badge with your camera and paste their token (sbsqr1…) to confirm check-in."
                                },
                                size = 14.sp,
                                lineHeight = 20.sp,
                                color = SiriusColors.Muted,
                                letterSpacing = 0.sp,
                            )
                            Spacer(Modifier.height(12.dp))
                            SiriusTextField(
                                label = if (ru) "QR-токен собеседника" else "Partner's QR token",
                                value = partnerCheckInToken,
                                onValueChange = {
                                    partnerCheckInToken = it.replace("\n", "").replace("\r", "").take(QR_TOKEN_MAX_LENGTH)
                                    errorMessage = null
                                },
                                placeholder = "sbsqr1.…",
                                enabled = !submitting,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                WireText(
                                    text = if (ru) "Вставить из буфера" else "Paste from clipboard",
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    weight = FontWeight.Medium,
                                    color = if (submitting) SiriusColors.Muted else SiriusColors.Accent,
                                    letterSpacing = 0.sp,
                                    modifier = Modifier
                                        .clip(MssShapes.Badge)
                                        .mssMenuViewPress(enabled = !submitting)
                                        .clickable(enabled = !submitting) {
                                            val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                                            if (clip.isNotBlank()) {
                                                partnerCheckInToken = clip.replace("\n", "").replace("\r", "").take(QR_TOKEN_MAX_LENGTH)
                                                errorMessage = null
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            if (!errorMessage.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                WireText(
                                    text = errorMessage.orEmpty(),
                                    size = 13.sp,
                                    lineHeight = 18.sp,
                                    color = SiriusColors.Danger,
                                    letterSpacing = 0.sp,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            SiriusButton(
                                text = if (ru) "Подтвердить встречу" else "Confirm check-in",
                                onClick = {
                                    val clean = partnerCheckInToken.trim()
                                    if (clean.length < 10) {
                                        errorMessage = if (ru) {
                                            "Введите полный QR-токен собеседника (sbsqr1…)"
                                        } else {
                                            "Enter your partner's full QR token (sbsqr1…)"
                                        }
                                        return@SiriusButton
                                    }
                                    submitting = true
                                    errorMessage = null
                                    onSubmitTableCheckIn(clean, activeMeeting.meetingId) { ok, message ->
                                        submitting = false
                                        if (ok) {
                                            completedMessage = message
                                        } else {
                                            errorMessage = message
                                        }
                                    }
                                },
                                enabled = partnerCheckInToken.trim().length >= 10 && !submitting,
                                loading = submitting,
                                height = 48.dp,
                            )
                        }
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
