@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package ru.siriusbiotech.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Accessible
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.DoorFront
import androidx.compose.material.icons.rounded.Elevator
import androidx.compose.material.icons.rounded.Escalator
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.BlendMode as SkiaBlendMode
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.PaintMode as SkiaPaintMode
import org.jetbrains.skia.PaintStrokeCap as SkiaStrokeCap
import org.jetbrains.skia.VertexMode as SkiaVertexMode
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSLocale
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataWithBytes
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToURL
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.darwin.NSObject
import platform.posix.memcpy
import ru.siriusbiotech.app.data.Floor2PoiMeta
import ru.siriusbiotech.app.data.MapVenueData
import ru.siriusbiotech.app.data.UpcomingRouteSuggestion
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// =========================================================================
// Palette & Constants (1:1 Yandex mv/navigator visual language)
// =========================================================================

private object IosYa {
    val MAP_BG = Color(0xFFECEFEA)
    val BLUE = Color(0xFF196EFF)
    val ALT_BLUE = Color(0xFF8CAFEB)
    val PASSED_GREY = Color(0xFFAAB2BE)
    val PLATE = Color(0xFF1666FD)
    val PLATE_DARK = Color(0xFF0F4FCC)
    val GREEN = Color(0xFF4DD219)
    val RED = Color(0xFFFF4433)
    val RED_TINT = Color(0xFFFFEBEE)
    val CLOSURE_FILL = Color(0x3AE53935)
    val CLOSURE_STROKE = Color(0xB8E53935)
    val CLOSURE_BADGE = Color(0xFFE53935)
    val MASKED_ZONE_FILL = Color(0xFFDAEEEC)
    val MASKED_ZONE_STROKE = Color(0xFFC3DFDC)
    val WARN_ORANGE = Color(0xFFE65100)
    val TEXT = Color(0xFF212121)
    val TEXT2 = Color(0xFF8C8C8C)
    val CARD = Color(0xFFF6F6F6)
    val WHERE_BG = Color(0xFFEFF1F0)
    val ICON = Color(0xFF4D4D4D)
    val DIVIDER = Color(0xFFE8E8E8)
    val CHIP_BG = Color(0xFFF2F2F2)
    val ACC_ACTIVE_BG = Color(0xFFE3EDFF)
    val LIFT_BADGE = Color(0xFF196EFF)
    val ESC_BADGE = Color(0xFF8C5AC8)
    val STAIR_BADGE = Color(0xFF28A05A)
}

private const val FLOOR_2 = 2
private const val NAV_PREF_VOICE = "sbs_ios_nav_voice"
private const val NAV_PREF_ACCESSIBLE = "sbs_ios_nav_accessible"
private const val NAV_PREF_HISTORY = "sbs_ios_nav_history_f2"
private const val NAV_PREF_MAP_CONFIG_URL = "sbs_server_map_config_url"
private const val NAV_PREF_MAP_CONFIG_ETAG = "sbs_server_map_config_etag"
private const val MAP_CONFIG_SYNC_TIMEOUT_SEC = 6.0
private const val MAP_CONFIG_MAX_BYTES = 2 * 1024 * 1024
private const val RESUME_SYNC_MIN_INTERVAL_MS = 15_000L

private enum class IosNavMode { BROWSE, PLAN, GUIDE }
private enum class IosVoiceMode { OFF, IMPORTANT, ALL }

// =========================================================================
// Lightweight Pure-Kotlin JSON Parser for floor2.bin / meta.json / places.json
// =========================================================================

private object NavJson {
    fun parse(src: String): Any? = Parser(src).parseRoot()

    private class Parser(private val s: String) {
        private var i = 0
        private val n = s.length

        fun parseRoot(): Any? {
            ws()
            if (i >= n) return null
            return value(0)
        }

        private fun ws() {
            while (i < n && s[i] <= ' ') i++
        }

        private fun value(depth: Int): Any? {
            if (depth > 64) error("JSON too deep")
            ws()
            if (i >= n) error("Unexpected EOF")
            return when (val c = s[i]) {
                '{' -> obj(depth + 1)
                '[' -> arr(depth + 1)
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                '-', in '0'..'9' -> num()
                else -> error("Bad JSON char '$c' at $i")
            }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++ // '{'
            ws()
            if (i < n && s[i] == '}') {
                i++
                return out
            }
            while (i < n) {
                ws()
                val k = str()
                ws()
                if (i < n && s[i] == ':') i++
                out[k] = value(depth)
                ws()
                if (i < n && s[i] == ',') {
                    i++
                    continue
                }
                if (i < n && s[i] == '}') {
                    i++
                    return out
                }
                error("Expected ',' or '}' at $i")
            }
            error("Unterminated object")
        }

        private fun arr(depth: Int): List<Any?> {
            val out = ArrayList<Any?>()
            i++ // '['
            ws()
            if (i < n && s[i] == ']') {
                i++
                return out
            }
            while (i < n) {
                out.add(value(depth))
                ws()
                if (i < n && s[i] == ',') {
                    i++
                    continue
                }
                if (i < n && s[i] == ']') {
                    i++
                    return out
                }
                error("Expected ',' or ']' at $i")
            }
            error("Unterminated array")
        }

        private fun str(): String {
            i++ // '"'
            val sb = StringBuilder()
            while (i < n) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= n) error("Unterminated escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val code = s.substring(i, i + 4).toInt(16)
                                i += 4
                                sb.append(code.toChar())
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            error("Unterminated string")
        }

        private fun num(): Double {
            val start = i
            while (i < n && (s[i] in '0'..'9' || s[i] == '-' || s[i] == '+' || s[i] == '.' || s[i] == 'e' || s[i] == 'E')) {
                i++
            }
            return s.substring(start, i).toDouble()
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun Any?.asObj(): Map<String, Any?> = this as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun Any?.asObjOrNull(): Map<String, Any?>? = this as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun Any?.asArr(): List<Any?> = this as List<Any?>

@Suppress("UNCHECKED_CAST")
private fun Any?.asArrOrNull(): List<Any?>? = this as? List<Any?>

private fun Any?.asDbl(default: Double = 0.0): Double = (this as? Number)?.toDouble() ?: default
private fun Any?.asInt(default: Int = 0): Int = (this as? Number)?.toInt() ?: default
private fun Any?.asStr(default: String = ""): String = this as? String ?: default
private fun Any?.asBool(default: Boolean = false): Boolean = this as? Boolean ?: default
private fun Any?.asStrList(): List<String> = (this as? List<*>)?.map { it?.toString() ?: "" } ?: emptyList()

// =========================================================================
// Binary floor2.bin + meta.json + places.json + nav2.u16 Data Models
// =========================================================================

private data class IosMapLabel(
    val x: Float,
    val y: Float,
    val text: String,
    val name: String,
    val prio: Int,
)

private class IosVertexChunk(
    val positions: FloatArray,
    val colors: IntArray?,
    val indices: ShortArray,
)

private class IosFloor2Geom(
    val bbox: FloatArray,
    val roomChunk: IosVertexChunk,
    val wallChunks: List<IosVertexChunk>,
    val stairLines: FloatArray,
    val doorLines: FloatArray,
    val furnLines: FloatArray,
    val extraLines: Map<String, FloatArray>,
    val pristineLabels: List<IosMapLabel>,
)

private class IosRoom(
    val id: Int,
    val floor: Int,
    val nums: List<String>,
    val names: List<String>,
    val func: List<String>,
    val zone: String?,
    val area: Double,
    val poleX: Double,
    val poleY: Double,
    val labels: List<DoubleArray>,
    val reach: Boolean,
    val anchorR: Int,
    val anchorC: Int,
    val isVoid: Boolean,
)

private class IosDoor(
    val id: Int,
    val floor: Int,
    val x: Double,
    val y: Double,
    val rooms: IntArray,
    val ext: Boolean,
    val size: Double,
)

private class IosConnector(
    val id: Int,
    val kind: String,
    val name: String,
    val floors: List<Int>,
    val pos: Map<Int, DoubleArray>,
    val near: String?,
) {
    val shortName: String get() = name.replace(Regex("\\s*\\(.*\\)"), "")
    val kindRu: String
        get() = when (kind) {
            "lift" -> "лифт"
            "escalator" -> "эскалатор"
            else -> "лестница"
        }
}

private data class IosPlace(
    val kind: String,
    val title: String,
    val sub: String,
    val floor: Int,
    val x: Double,
    val y: Double,
    val goals: List<Int>,
    val roomId: Int = 0,
    val connId: Int = 0,
)

private data class IosSearchItem(
    val title: String,
    val sub: String,
    val key: String,
    val rank: Int,
    val floor: Int,
    val x: Double,
    val y: Double,
    val cat: String,
    val service: Boolean = false,
    val roomId: Int = 0,
    val poiId: String? = null,
    val mk: () -> IosPlace,
)

private enum class IosMType {
    START, TAKE_LEFT, TAKE_RIGHT, TURN_LEFT, TURN_RIGHT, HARD_LEFT, HARD_RIGHT, UTURN, FINISH
}

private data class IosManeuver(
    val type: IosMType,
    val s: Double,
    val x: Double,
    val y: Double,
    val angle: Double = 0.0,
    val hint: String = "",
) {
    val text: String
        get() = when (type) {
            IosMType.START -> "Идите прямо"
            IosMType.TAKE_LEFT -> "Держитесь левее"
            IosMType.TAKE_RIGHT -> "Держитесь правее"
            IosMType.TURN_LEFT -> "Поверните налево"
            IosMType.TURN_RIGHT -> "Поверните направо"
            IosMType.HARD_LEFT -> "Крутой поворот налево"
            IosMType.HARD_RIGHT -> "Крутой поворот направо"
            IosMType.UTURN -> "Развернитесь"
            IosMType.FINISH -> "Вы пришли"
        }

    val isTurn: Boolean
        get() = type != IosMType.START && type != IosMType.FINISH
}

private class IosRoute(
    var label: String,
    val cost: Double,
    val walk: Double,
    val xs: DoubleArray,
    val ys: DoubleArray,
    val ss: DoubleArray,
    val states: IntArray,
    val startTitle: String,
    val goalTitle: String,
    val maneuvers: List<IosManeuver>,
    val unreachable: Boolean = false,
) {
    val length: Double get() = if (ss.isNotEmpty()) ss.last() else 0.0
    val time: Double get() = cost

    fun pointAt(s: Double): Pair<Double, Double> {
        if (xs.isEmpty()) return 0.0 to 0.0
        if (s <= ss[0]) return xs[0] to ys[0]
        for (k in 1 until ss.size) {
            if (s <= ss[k]) {
                val span = ss[k] - ss[k - 1]
                val t = if (span > 1e-9) (s - ss[k - 1]) / span else 0.0
                return (xs[k - 1] + (xs[k] - xs[k - 1]) * t) to (ys[k - 1] + (ys[k] - ys[k - 1]) * t)
            }
        }
        return xs.last() to ys.last()
    }

    fun headingAt(s: Double): Double {
        if (xs.size < 2) return 0.0
        val idx = ss.indexOfFirst { it > s }.let { if (it <= 0) ss.size - 1 else it }
        val dx = xs[idx] - xs[idx - 1]
        val dy = ys[idx] - ys[idx - 1]
        return atan2(dx, dy)
    }

    fun minDistToPoint(px: Double, py: Double): Double {
        var best = Double.MAX_VALUE
        for (k in 1 until xs.size) {
            val vx = xs[k] - xs[k - 1]
            val vy = ys[k] - ys[k - 1]
            val l2 = vx * vx + vy * vy
            val t = if (l2 > 1e-12) (((px - xs[k - 1]) * vx + (py - ys[k - 1]) * vy) / l2).coerceIn(0.0, 1.0) else 0.0
            val d = hypot(px - (xs[k - 1] + vx * t), py - (ys[k - 1] + vy * t))
            if (d < best) best = d
        }
        return best
    }
}

private data class IosAdminClosureVisual(
    val serverId: String,
    val title: String,
    val reason: String,
    val floor: Int,
    val kind: String,
    val circleCenterAbs: Pair<Double, Double>? = null,
    val radiusM: Double = 0.0,
    val absPolygon: List<Pair<Double, Double>> = emptyList(),
    val badgePointsAbs: List<Triple<Double, Double, Double>> = emptyList(),
)

private data class IosMaskedZoneVisual(
    val id: String,
    val label: String,
    val absPolygon: List<Pair<Double, Double>>,
)

private class IosFloor2Site(
    val title: String,
    val cx: Double,
    val cy: Double,
    val x0: Double,
    val y1: Double,
    val res: Double,
    val cols: Int,
    val rows: Int,
    val northHeading: Double,
    val geom: IosFloor2Geom,
    val grid: ShortArray,
    val walkedBits: LongArray?,
    val rooms: Map<Int, IosRoom>,
    val doors: List<IosDoor>,
    val conns: List<IosConnector>,
    val footprint: DoubleArray,
    val router: IosFloor2Router,
    val pristineSearchItems: List<IosSearchItem>,
) {
    val nCells: Int get() = rows * cols
    val northRot: Float get() = (-northHeading).toFloat()

    fun row(y: Double): Int = floor((y1 - y) / res).toInt()
    fun col(x: Double): Int = floor((x - x0) / res).toInt()
    fun xOf(c: Int): Double = x0 + (c + 0.5) * res
    fun yOf(r: Int): Double = y1 - (r + 0.5) * res
    fun inGrid(r: Int, c: Int): Boolean = r in 0 until rows && c in 0 until cols
    fun roomIdCell(r: Int, c: Int): Int = if (inGrid(r, c)) grid[r * cols + c].toInt() and 0xFFFF else 0
    fun roomIdAt(x: Double, y: Double): Int = roomIdCell(row(y), col(x))
    fun passable(r: Int, c: Int): Boolean = roomIdCell(r, c) != 0

    fun isWalked(cell: Int): Boolean {
        val wb = walkedBits ?: return false
        val w = cell ushr 6
        if (w < 0 || w >= wb.size) return false
        return (wb[w] and (1L shl (cell and 63))) != 0L
    }

    fun snap(r0: Int, c0: Int, maxCells: Int, room: Int = 0, ok: ((Int) -> Boolean)? = null): Int {
        for (d in 0..maxCells) {
            var best = -1
            var bd = Int.MAX_VALUE
            for (dr in -d..d) {
                for (dc in -d..d) {
                    if (max(abs(dr), abs(dc)) != d) continue
                    val r = r0 + dr
                    val c = c0 + dc
                    if (!inGrid(r, c)) continue
                    val cell = r * cols + c
                    val v = grid[cell].toInt() and 0xFFFF
                    if (v != 0 && (room == 0 || v == room) && (ok == null || ok(cell))) {
                        val dd = dr * dr + dc * dc
                        if (dd < bd) {
                            bd = dd
                            best = cell
                        }
                    }
                }
            }
            if (best >= 0) return best
        }
        return -1
    }

    fun roomName(q: IosRoom): String = q.names.firstOrNull { it.isNotEmpty() } ?: q.func.firstOrNull() ?: ""

    fun labelTitle(num: String, name: String): String =
        num + if (name.isNotEmpty()) " · $name" else ""

    fun roomTitle(q: IosRoom): String {
        val num = q.nums.firstOrNull()
        val name = roomName(q)
        if (num != null) {
            return labelTitle(num, q.names.firstOrNull().orEmpty()).let { t ->
                if (q.names.firstOrNull().isNullOrEmpty() && name.isNotEmpty()) "$num · $name" else t
            }
        }
        if (name.isNotEmpty()) return name.replaceFirstChar { it.uppercase() }
        return if (q.area > 300) "Открытое пространство" else if (q.area > 40) "Помещение" else "Проход"
    }

    private val lowPri = Regex("сан\\.?\\s*узел|санузел|уборн|душ|туалет", RegexOption.IGNORE_CASE)

    fun roomTitleAt(q: IosRoom?, x: Double, y: Double): String {
        if (q == null) return ""
        if (q.nums.size < 2 || q.labels.size < q.nums.size) return roomTitle(q)
        var bi = 0
        var bd = Double.MAX_VALUE
        for (i in q.nums.indices) {
            val p = q.labels[i]
            val d = hypot(p[0] - x, p[1] - y) + if (lowPri.containsMatchIn(q.names.getOrElse(i) { "" })) 15.0 else 0.0
            if (d < bd) {
                bd = d
                bi = i
            }
        }
        return labelTitle(q.nums[bi], q.names.getOrElse(bi) { "" })
    }

    fun areaNameAt(x: Double, y: Double): String {
        val q = rooms[roomIdAt(x, y)] ?: return ""
        if (q.nums.size >= 2 && q.labels.size >= q.nums.size) {
            var bi = 0
            var bd = Double.MAX_VALUE
            for (i in q.nums.indices) {
                val p = q.labels[i]
                val d = hypot(p[0] - x, p[1] - y) + if (lowPri.containsMatchIn(q.names.getOrElse(i) { "" })) 15.0 else 0.0
                if (d < bd) {
                    bd = d
                    bi = i
                }
            }
            val nm = q.names.getOrElse(bi) { "" }
            return if (nm.isNotEmpty()) nm.replaceFirstChar { it.uppercase() } else q.nums[bi]
        }
        val nm = roomName(q)
        return if (nm.isNotEmpty()) nm.replaceFirstChar { it.uppercase() } else q.nums.firstOrNull() ?: ""
    }

    fun connNear(x: Double, y: Double, maxD: Double): IosConnector? {
        var best: IosConnector? = null
        var bd = maxD
        for (c in conns) {
            val p = c.pos[FLOOR_2] ?: continue
            val d = hypot(p[0] - x, p[1] - y)
            if (d <= bd) {
                bd = d
                best = c
            }
        }
        return best
    }

    fun placeFromRoom(q: IosRoom, cellOverride: Int = -1): IosPlace {
        var cell = cellOverride
        if (cell < 0 && q.anchorR >= 0) cell = q.anchorR * cols + q.anchorC
        if (cell < 0 || !passable(cell / cols, cell % cols)) cell = snap(row(q.poleY), col(q.poleX), 40)
        if (cell < 0) cell = snap(row(q.poleY), col(q.poleX), 120)
        val x = if (cell >= 0) xOf(cell % cols) else q.poleX
        val y = if (cell >= 0) yOf(cell / cols) else q.poleY
        val sub = "2 этаж" + (if (q.area > 0) " · ${q.area.toInt()} м²" else "") + (q.zone?.let { " · зона $it" } ?: "")
        return IosPlace("room", roomTitle(q), sub, FLOOR_2, x, y, if (cell >= 0) listOf(cell) else emptyList(), roomId = q.id)
    }

    fun placeFromRoomNum(q: IosRoom, i: Int): IosPlace {
        val p = q.labels[i]
        val cell = snap(row(p[1]), col(p[0]), 40, q.id)
            .let { if (it < 0) snap(row(p[1]), col(p[0]), 45) else it }
            .let { if (it < 0) snap(row(p[1]), col(p[0]), 120) else it }
        val name = q.names.getOrElse(i) { "" }
        val x = if (cell >= 0) xOf(cell % cols) else p[0]
        val y = if (cell >= 0) yOf(cell / cols) else p[1]
        return IosPlace(
            "room",
            labelTitle(q.nums[i], name),
            "2 этаж" + (q.zone?.let { " · зона $it" } ?: ""),
            FLOOR_2,
            x,
            y,
            if (cell >= 0) listOf(cell) else emptyList(),
            roomId = q.id,
        )
    }

    fun placeFromConn(c: IosConnector): IosPlace {
        val p = c.pos[FLOOR_2] ?: c.pos.values.first()
        val cell = if (p.size >= 4) snap(p[2].toInt(), p[3].toInt(), 12) else snap(row(p[1]), col(p[0]), 16)
        val goals = if (cell >= 0) listOf(cell) else emptyList()
        return IosPlace(
            "conn",
            c.shortName,
            "2 этаж" + (c.near?.let { " · у $it" } ?: ""),
            FLOOR_2,
            p[0],
            p[1],
            goals,
            connId = c.id,
        )
    }

    fun placeFromPoint(x: Double, y: Double, title: String? = null): IosPlace? {
        val cell = snap(row(y), col(x), 30)
        if (cell < 0) return null
        val q = rooms[roomIdCell(cell / cols, cell % cols)]
        val px = xOf(cell % cols)
        val py = yOf(cell / cols)
        val t = title ?: q?.let { roomTitleAt(it, px, py) }?.takeIf { it.isNotEmpty() } ?: "Точка на карте"
        return IosPlace("point", t, "2 этаж · точка на карте", FLOOR_2, px, py, listOf(cell), roomId = q?.id ?: 0)
    }
}

// =========================================================================
// Binary floor2.bin Reader & Process-Scoped Site Cache
// =========================================================================

private fun readIntLE(b: ByteArray, off: Int): Int =
    (b[off].toInt() and 0xFF) or
        ((b[off + 1].toInt() and 0xFF) shl 8) or
        ((b[off + 2].toInt() and 0xFF) shl 16) or
        ((b[off + 3].toInt() and 0xFF) shl 24)

private fun readFloatArrayLE(b: ByteArray, off: Int, lenBytes: Int): FloatArray {
    val count = lenBytes / 4
    val out = FloatArray(count)
    var p = off
    for (i in 0 until count) {
        out[i] = Float.fromBits(readIntLE(b, p))
        p += 4
    }
    return out
}

private fun readIntArrayLE(b: ByteArray, off: Int, lenBytes: Int): IntArray {
    val count = lenBytes / 4
    val out = IntArray(count)
    var p = off
    for (i in 0 until count) {
        out[i] = readIntLE(b, p)
        p += 4
    }
    return out
}

private fun buildVertexChunks(
    xy: FloatArray,
    idx: IntArray,
    rgbBytes: ByteArray?,
    rgbOff: Int,
): List<IosVertexChunk> {
    if (idx.isEmpty() || xy.isEmpty()) return emptyList()
    val maxVerts = xy.size / 2
    val maxIdxInData = idx.maxOrNull() ?: 0
    if (maxIdxInData < 30_000 && maxVerts < 30_000) {
        val shorts = ShortArray(idx.size) { idx[it].toShort() }
        val colors = if (rgbBytes != null) {
            IntArray(maxVerts) { v ->
                val o = rgbOff + v * 3
                val r = rgbBytes[o].toInt() and 0xFF
                val g = rgbBytes[o + 1].toInt() and 0xFF
                val bl = rgbBytes[o + 2].toInt() and 0xFF
                (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        } else {
            null
        }
        return listOf(IosVertexChunk(xy, colors, shorts))
    }

    // Partition triangle indices so every Skia ShortArray index strictly stays in 0..27999 (never signed-overflows).
    val chunks = ArrayList<IosVertexChunk>(2)
    val remap = IntArray(maxVerts) { -1 }
    val usedVerts = IntArray(28_000)
    var usedCount = 0
    val triStartList = ArrayList<Int>(idx.size / 2)

    fun flushChunk() {
        if (triStartList.isEmpty()) return
        val pos = FloatArray(usedCount * 2)
        val cols = if (rgbBytes != null) IntArray(usedCount) else null
        for (local in 0 until usedCount) {
            val orig = usedVerts[local]
            pos[local * 2] = xy[orig * 2]
            pos[local * 2 + 1] = xy[orig * 2 + 1]
            if (cols != null && rgbBytes != null) {
                val o = rgbOff + orig * 3
                val r = rgbBytes[o].toInt() and 0xFF
                val g = rgbBytes[o + 1].toInt() and 0xFF
                val bl = rgbBytes[o + 2].toInt() and 0xFF
                cols[local] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
            remap[orig] = -1
        }
        val shorts = ShortArray(triStartList.size) { triStartList[it].toShort() }
        chunks.add(IosVertexChunk(pos, cols, shorts))
        usedCount = 0
        triStartList.clear()
    }

    var t = 0
    while (t + 2 < idx.size) {
        val a = idx[t]
        val b = idx[t + 1]
        val c = idx[t + 2]
        if (usedCount + 3 >= 28_000) flushChunk()
        val la = if (remap[a] >= 0) remap[a] else {
            val id = usedCount++
            remap[a] = id
            usedVerts[id] = a
            id
        }
        val lb = if (remap[b] >= 0) remap[b] else {
            val id = usedCount++
            remap[b] = id
            usedVerts[id] = b
            id
        }
        val lc = if (remap[c] >= 0) remap[c] else {
            val id = usedCount++
            remap[c] = id
            usedVerts[id] = c
            id
        }
        triStartList.add(la)
        triStartList.add(lb)
        triStartList.add(lc)
        t += 3
    }
    flushChunk()
    return chunks
}

private object IosCategories {
    val CHIPS = listOf(
        "hall" to "Залы",
        "meet" to "Партнеринг",
        "entrance" to "Входы",
        "food" to "Кофе",
        "wc" to "Туалеты",
        "escalator" to "Эскалаторы",
        "lift" to "Лифты",
        "stair" to "Лестницы",
        "home" to "Сервисы",
    )

    private fun n(s: String) = s.lowercase().replace('ё', 'е').trim()
    private const val B = "(^|[^а-яa-z0-9])"
    private const val E = "([^а-яa-z0-9]|$)"

    private val TECHNICAL = Regex(
        listOf(
            "электрощит", "элекрощит", "щитов", "слаботоч", "насосн", "венткамер", "вентилятор", "вентиляц", "тепловой пункт", "${B}итп$E",
            "трансформатор", "дизельн", "генератор", "распредел", "распедел", "узел связи", "${B}кросс", "демаркац", "${B}атс$E", "${B}ввод",
            "серверн", "аппаратн", "пультов", "операторск", "диспетчерск", "${B}цпу$E", "машинный зал", "холодильн", "морозильн",
            "шахт", "${B}ниша", "техническ", "техзон", "помещение для оборудования", "люминесцент", "пожаротуш",
            "уборочн", "уборки", "${B}куи$E", "${B}пуи$E", "инвентар", "мусор", "отход", "дезинф",
            "кладов", "склад", "подсобн", "бельев", "сервизн", "хранени", "моечн", "${B}мойк", "${B}цех",
            "раздаточн", "доготовочн", "заготовочн", "кейтеринг", "экспедиц", "загрузк", "загрузочн",
        ).joinToString("|"),
    )
    private val CIRCULATION = Regex(
        listOf(
            "коридор", "тамбур", "циркуляц", "лифтов[а-я]* холл", "лестничн[а-я]* клетк",
            "^лестница$", "^чердак", "помещение без номера", "^проход$", "шкафчик",
        ).joinToString("|"),
    )
    private val WC = Regex("сан\\.?\\s*уз(ел|лы)|санузел|уборн|туалет|${B}с/у")
    private val PRIVATE_WC = Regex("^(сан\\.?\\s*узел|санузел)\\s*\\d{3}[а-я]?$")
    private val STAND = Regex("${B}(стенд|stand|booth)$E")
    private val ESCALATOR = Regex("${B}эскалатор")
    private val FOOD = Regex("обеденн|ресторан|кафе|буфет|${B}столовая$E|кофейн|кофе-брейк|фудкорт|${B}бар$E|${B}питани")
    private val HALL = Regex("${B}зал(а|ы)?$E|конференц|коференц|аудитори|амфитеатр|лекционн|пленарн|учебный класс|библиотек|комната спикер")
    private val NOT_HALL = Regex("^(зона|холл|коридор|рекреац|помещение|склад|офис|фойе|входное фойе|западное фойе|проход)")
    private val MEET = Regex("переговорн|партнеринг|партнерств|консультац|постерн")
    private val ENTRANCE = Regex("^вход\\b|кпп|регистрац")
    private val SERVICE_AREA = Regex("гардероб|${B}инфо|фотозон|укрыт")
    private val KITCHEN = Regex("${B}кухн")

    fun isTechnical(name: String): Boolean {
        val s = n(name)
        return TECHNICAL.containsMatchIn(s) || KITCHEN.containsMatchIn(s)
    }

    fun isService(name: String): Boolean = isTechnical(name) || CIRCULATION.containsMatchIn(n(name))

    fun of(name: String): String {
        val s = n(name)
        if (s.isEmpty() || isService(s)) return ""
        return when {
            WC.containsMatchIn(s) -> if (PRIVATE_WC.matches(s)) "" else "wc"
            STAND.containsMatchIn(s) -> "stand"
            ENTRANCE.containsMatchIn(s) -> "entrance"
            ESCALATOR.containsMatchIn(s) -> "escalator"
            FOOD.containsMatchIn(s) -> "food"
            SERVICE_AREA.containsMatchIn(s) -> "home"
            MEET.containsMatchIn(s) -> "meet"
            HALL.containsMatchIn(s) && !NOT_HALL.containsMatchIn(s) -> "hall"
            else -> ""
        }
    }
}

private object IosFloor2SiteCache {
    private val lock = NSRecursiveLock()
    private var cached: IosFloor2Site? = null

    fun getOrNull(): IosFloor2Site? {
        lock.lock()
        return try {
            cached
        } finally {
            lock.unlock()
        }
    }

    fun load(): IosFloor2Site {
        getOrNull()?.let { return it }
        val built = loadInternal()
        lock.lock()
        try {
            if (cached == null) cached = built
            return cached!!
        } finally {
            lock.unlock()
        }
    }

    private fun loadInternal(): IosFloor2Site {
        val metaRaw = IosMapAssets.loadMetaJson() ?: error("meta.json не найден в пакете приложения")
        val floorBin = IosMapAssets.loadFloor2Bin() ?: error("floor2.bin не найден в пакете приложения")
        val navBytes = IosMapAssets.loadNav2U16() ?: error("nav2.u16 не найден в пакете приложения")
        val placesRaw = IosMapAssets.loadPlacesJson() ?: error("places.json не найден в пакете приложения")

        val meta = NavJson.parse(metaRaw).asObj()
        val title = meta["title"].asStr("Сириус БИОТЕХ · 2 этаж")
        val center = meta["center"].asArr()
        val cx = center[0].asDbl(MapVenueData.CENTER_X)
        val cy = center[1].asDbl(MapVenueData.CENTER_Y)
        val g = meta["grid"].asObj()
        val x0 = g["x0"].asDbl()
        val y1 = g["y1"].asDbl()
        val res = g["res"].asDbl(0.3)
        val cols = g["cols"].asInt()
        val rows = g["rows"].asInt()

        val northHeading = meta["geo"].asObjOrNull()?.get("plan_to_lonlat").asArrOrNull()?.let { m ->
            val r0 = m[0].asArr()
            val r1 = m[1].asArr()
            val a = r0[0].asDbl()
            val b0 = r0[1].asDbl()
            val c0 = r1[0].asDbl()
            val d0 = r1[1].asDbl()
            val det = a * d0 - c0 * b0
            if (abs(det) > 1e-18) atan2(-c0 / det, a / det) else 0.0
        } ?: 0.0

        val floorsArr = meta["floors"].asArr()
        val floorObj = floorsArr.firstOrNull { it.asObj()["n"].asInt() == FLOOR_2 }?.asObj()
            ?: floorsArr.first().asObj()
        val bbArr = floorObj["bbox"].asArr()
        val bbox = FloatArray(4) { bbArr[it].asDbl().toFloat() }
        val labels = ArrayList<IosMapLabel>()
        for (lRaw in floorObj["labels"].asArr()) {
            val l = lRaw.asArr()
            labels.add(
                IosMapLabel(
                    x = l[0].asDbl().toFloat(),
                    y = l[1].asDbl().toFloat(),
                    text = l[2].asStr(),
                    name = l[3].asStr(),
                    prio = l[4].asInt(),
                ),
            )
        }
        labels.sortByDescending { it.prio }

        // Parse binary floor2.bin
        val hl = readIntLE(floorBin, 0)
        val hdrJson = floorBin.decodeToString(startIndex = 4, endIndex = 4 + hl)
        val hdr = NavJson.parse(hdrJson).asArr()
        var base = 4 + hl
        base += (4 - base % 4) % 4
        val chunkMeta = HashMap<String, Pair<Int, Int>>() // key -> (offset, length)
        for (entry in hdr) {
            val h = entry.asObj()
            val k = h["k"].asStr()
            val off = base + h["off"].asInt()
            val len = h["len"].asInt()
            chunkMeta[k] = off to len
        }
        fun floatsOf(key: String): FloatArray {
            val (o, l) = chunkMeta[key] ?: return FloatArray(0)
            if (l <= 0) return FloatArray(0)
            return readFloatArrayLE(floorBin, o, l)
        }
        fun intsOf(key: String): IntArray {
            val (o, l) = chunkMeta[key] ?: return IntArray(0)
            if (l <= 0) return IntArray(0)
            return readIntArrayLE(floorBin, o, l)
        }

        val roomXy = floatsOf("room_xy")
        val roomIdx = intsOf("room_idx")
        val roomRgbInfo = chunkMeta["room_rgb"]
        val roomChunk = buildVertexChunks(
            xy = roomXy,
            idx = roomIdx,
            rgbBytes = if (roomRgbInfo != null && roomRgbInfo.second > 0) floorBin else null,
            rgbOff = roomRgbInfo?.first ?: 0,
        ).firstOrNull() ?: IosVertexChunk(FloatArray(0), null, ShortArray(0))

        val wallXy = floatsOf("wall_xy")
        val wallIdx = intsOf("wall_idx")
        val wallChunks = buildVertexChunks(wallXy, wallIdx, null, 0)

        val stairLines = floatsOf("stair_xy")
        val doorLines = floatsOf("door_xy")
        val furnLines = floatsOf("furn_xy").let { if (it.isNotEmpty()) it else floatsOf("furn_lines") }
        val extraLines = buildMap {
            for (k in listOf("roof_xy", "fence_xy", "path_xy", "edit_xy")) {
                val arr = floatsOf(k)
                if (arr.isNotEmpty()) put(k, arr)
            }
        }
        val geom = IosFloor2Geom(
            bbox = bbox,
            roomChunk = roomChunk,
            wallChunks = wallChunks,
            stairLines = stairLines,
            doorLines = doorLines,
            furnLines = furnLines,
            extraLines = extraLines,
            pristineLabels = labels,
        )

        // Parse nav2.u16 little-endian uint16 array
        val totalCells = cols * rows
        val grid = ShortArray(totalCells)
        val availableCells = min(totalCells, navBytes.size / 2)
        var np = 0
        for (ci in 0 until availableCells) {
            val lo = navBytes[np].toInt() and 0xFF
            val hi = navBytes[np + 1].toInt() and 0xFF
            grid[ci] = ((hi shl 8) or lo).toShort()
            np += 2
        }

        // Parse places.json
        val placesObj = NavJson.parse(placesRaw).asObj()
        val rooms = HashMap<Int, IosRoom>()
        for (rRaw in placesObj["rooms"].asArrOrNull().orEmpty()) {
            val q = rRaw.asObj()
            val fl = q["floor"].asInt(FLOOR_2)
            if (fl != FLOOR_2) continue
            val pole = q["pole"].asArr()
            val anchor = q["anchor"].asArrOrNull()
            val rLabels = q["labels"].asArrOrNull().orEmpty().map { pt ->
                val arr = pt.asArr()
                doubleArrayOf(arr[0].asDbl(), arr[1].asDbl())
            }
            val room = IosRoom(
                id = q["id"].asInt(),
                floor = fl,
                nums = q["nums"].asStrList(),
                names = q["names"].asStrList(),
                func = q["func"].asStrList(),
                zone = q["zone"] as? String,
                area = q["area"].asDbl(),
                poleX = pole[0].asDbl(),
                poleY = pole[1].asDbl(),
                labels = rLabels,
                reach = q["reach"].asBool(true),
                anchorR = anchor?.getOrNull(0)?.asInt(-1) ?: -1,
                anchorC = anchor?.getOrNull(1)?.asInt(-1) ?: -1,
                isVoid = q["void"].asBool(false),
            )
            rooms[room.id] = room
        }

        val doors = ArrayList<IosDoor>()
        for (dRaw in placesObj["doors"].asArrOrNull().orEmpty()) {
            val d = dRaw.asObj()
            val fl = d["floor"].asInt(FLOOR_2)
            if (fl != FLOOR_2) continue
            doors.add(
                IosDoor(
                    id = d["id"].asInt(),
                    floor = fl,
                    x = d["x"].asDbl(),
                    y = d["y"].asDbl(),
                    rooms = d["rooms"].asArrOrNull().orEmpty().map { it.asInt() }.toIntArray(),
                    ext = d["ext"].asBool(false),
                    size = d["size"].asDbl(1.0),
                ),
            )
        }

        val conns = ArrayList<IosConnector>()
        for (cRaw in placesObj["conn"].asArrOrNull().orEmpty()) {
            val cn = cRaw.asObj()
            val posMap = HashMap<Int, DoubleArray>()
            for ((k, v) in cn["pos"].asObjOrNull().orEmpty()) {
                val flKey = k.toIntOrNull() ?: continue
                posMap[flKey] = v.asArr().map { it.asDbl() }.toDoubleArray()
            }
            val fls = cn["floors"].asArrOrNull().orEmpty().map { it.asInt() }
            if (FLOOR_2 !in fls && FLOOR_2 !in posMap) continue
            conns.add(
                IosConnector(
                    id = cn["id"].asInt(),
                    kind = cn["kind"].asStr("escalator"),
                    name = cn["name"].asStr(),
                    floors = fls,
                    pos = posMap,
                    near = cn["near"] as? String,
                ),
            )
        }

        // Parse optional walked.json
        val walkedBits: LongArray? = runCatching {
            val raw = IosMapAssets.loadWalkedJson() ?: return@runCatching null
            val o = NavJson.parse(raw).asObjOrNull() ?: return@runCatching null
            val flObj = o["floors"].asObjOrNull() ?: return@runCatching null
            val runs = flObj[FLOOR_2.toString()].asArrOrNull() ?: return@runCatching null
            if (runs.isEmpty()) return@runCatching null
            val bits = LongArray((totalCells + 63) / 64)
            var k = 0
            while (k + 1 < runs.size) {
                val st = runs[k].asInt()
                val ln = runs[k + 1].asInt()
                val end = min(totalCells, st + ln)
                for (c in max(0, st) until end) {
                    bits[c ushr 6] = bits[c ushr 6] or (1L shl (c and 63))
                }
                k += 2
            }
            bits
        }.getOrNull()

        // Compute building indoor footprint (matching Building.footprint)
        val outdoorRooms = rooms.values.filter { q ->
            q.area > 100_000 || (q.nums + q.names).any { it.contains("Территория", ignoreCase = true) }
        }.map { it.id }.toSet()

        val footprint = computeFootprint(grid, cols, rows, x0, y1, res, outdoorRooms, bbox, cx, cy)

        val router = IosFloor2Router(
            cols = cols,
            rows = rows,
            x0 = x0,
            y1 = y1,
            res = res,
            grid = grid,
            walkedBits = walkedBits,
        )

        // Assemble temporary site to build pristine search items cleanly
        val tempSite = IosFloor2Site(
            title = title,
            cx = cx,
            cy = cy,
            x0 = x0,
            y1 = y1,
            res = res,
            cols = cols,
            rows = rows,
            northHeading = northHeading,
            geom = geom,
            grid = grid,
            walkedBits = walkedBits,
            rooms = rooms,
            doors = doors,
            conns = conns,
            footprint = footprint,
            router = router,
            pristineSearchItems = emptyList(),
        )
        val searchItems = buildPristineSearchItems(tempSite, outdoorRooms)
        return IosFloor2Site(
            title = title,
            cx = cx,
            cy = cy,
            x0 = x0,
            y1 = y1,
            res = res,
            cols = cols,
            rows = rows,
            northHeading = northHeading,
            geom = geom,
            grid = grid,
            walkedBits = walkedBits,
            rooms = rooms,
            doors = doors,
            conns = conns,
            footprint = footprint,
            router = router,
            pristineSearchItems = searchItems,
        )
    }

    private fun computeFootprint(
        grid: ShortArray,
        cols: Int,
        rows: Int,
        x0: Double,
        y1: Double,
        res: Double,
        outdoorRooms: Set<Int>,
        bbox: FloatArray,
        cx: Double,
        cy: Double,
    ): DoubleArray {
        val total = cols * rows
        val seen = LongArray((total + 63) / 64)
        val queue = IntArray(320_000)
        var bestCount = 0
        var br0 = rows
        var bc0 = cols
        var br1 = -1
        var bc1 = -1

        fun isSeen(idx: Int): Boolean = (seen[idx ushr 6] and (1L shl (idx and 63))) != 0L
        fun markSeen(idx: Int) {
            seen[idx ushr 6] = seen[idx ushr 6] or (1L shl (idx and 63))
        }

        for (start in 0 until total) {
            if (isSeen(start)) continue
            val v0 = grid[start].toInt() and 0xFFFF
            if (v0 == 0 || v0 in outdoorRooms) continue
            var qh = 0
            var qt = 0
            queue[qt++] = start
            markSeen(start)
            var r0 = rows
            var r1 = -1
            var c0 = cols
            var c1 = -1
            while (qh < qt) {
                val cell = queue[qh++]
                val r = cell / cols
                val c = cell - r * cols
                if (r < r0) r0 = r
                if (r > r1) r1 = r
                if (c < c0) c0 = c
                if (c > c1) c1 = c
                if (r > 0) {
                    val nx = cell - cols
                    if (!isSeen(nx)) {
                        val v = grid[nx].toInt() and 0xFFFF
                        if (v != 0 && v !in outdoorRooms) {
                            markSeen(nx)
                            if (qt < queue.size) queue[qt++] = nx
                        }
                    }
                }
                if (r + 1 < rows) {
                    val nx = cell + cols
                    if (!isSeen(nx)) {
                        val v = grid[nx].toInt() and 0xFFFF
                        if (v != 0 && v !in outdoorRooms) {
                            markSeen(nx)
                            if (qt < queue.size) queue[qt++] = nx
                        }
                    }
                }
                if (c > 0) {
                    val nx = cell - 1
                    if (!isSeen(nx)) {
                        val v = grid[nx].toInt() and 0xFFFF
                        if (v != 0 && v !in outdoorRooms) {
                            markSeen(nx)
                            if (qt < queue.size) queue[qt++] = nx
                        }
                    }
                }
                if (c + 1 < cols) {
                    val nx = cell + 1
                    if (!isSeen(nx)) {
                        val v = grid[nx].toInt() and 0xFFFF
                        if (v != 0 && v !in outdoorRooms) {
                            markSeen(nx)
                            if (qt < queue.size) queue[qt++] = nx
                        }
                    }
                }
            }
            if (qt > bestCount) {
                bestCount = qt
                br0 = r0
                bc0 = c0
                br1 = r1
                bc1 = c1
            }
        }
        return if (bestCount > 0) {
            doubleArrayOf(
                x0 + (bc0 + 0.5) * res,
                y1 - (br1 + 0.5) * res,
                x0 + (bc1 + 0.5) * res,
                y1 - (br0 + 0.5) * res,
            )
        } else {
            doubleArrayOf(bbox[0] + cx, bbox[1] + cy, bbox[2] + cx, bbox[3] + cy)
        }
    }

    private fun buildPristineSearchItems(site: IosFloor2Site, outdoorRooms: Set<Int>): List<IosSearchItem> {
        val items = ArrayList<IosSearchItem>(128)
        fun labelTxt(num: String, name: String): String =
            (if (num.any { it.isLetter() } && !num.startsWith("пом")) "$num " else "") + name

        for (q in site.rooms.values) {
            if (q.isVoid || q.floor != FLOOR_2) continue
            if (q.nums.size >= 2) {
                for (i in q.nums.indices) {
                    if (i >= q.labels.size) continue
                    val name = q.names.getOrElse(i) { "" }
                    val key = normSearch(
                        "${q.nums[i]} $name ${if (q.id in outdoorRooms) "улица территория" else q.func.joinToString(" ")} ${q.zone?.let { "зона $it" } ?: ""}",
                    )
                    val p = q.labels[i]
                    val lbl = labelTxt(q.nums[i], name)
                    items.add(
                        IosSearchItem(
                            title = site.labelTitle(q.nums[i], name),
                            sub = "2 этаж" + (q.zone?.let { " · зона $it" } ?: "") + " · ${q.area.toInt()} м²",
                            key = key,
                            rank = 1,
                            floor = FLOOR_2,
                            x = p[0],
                            y = p[1],
                            cat = IosCategories.of(lbl),
                            service = IosCategories.isService(lbl),
                            roomId = q.id,
                        ) { site.placeFromRoomNum(q, i) },
                    )
                }
            } else {
                if (q.nums.isEmpty() && q.func.isEmpty() && q.area < 300) continue
                val key = normSearch("${q.nums.joinToString(" ")} ${q.names.joinToString(" ")} ${q.func.joinToString(" ")} ${q.zone?.let { "зона $it" } ?: ""}")
                val what = if (q.names.any { it.isNotBlank() }) {
                    labelTxt(q.nums.joinToString(" "), q.names.joinToString(" · "))
                } else {
                    labelTxt(q.nums.joinToString(" "), q.func.joinToString(" · "))
                }
                items.add(
                    IosSearchItem(
                        title = site.roomTitle(q),
                        sub = "2 этаж · ${q.area.toInt()} м²" + (q.func.firstOrNull()?.let { " · $it" } ?: ""),
                        key = key,
                        rank = if (q.nums.isNotEmpty()) 1 else 2,
                        floor = FLOOR_2,
                        x = q.poleX,
                        y = q.poleY,
                        cat = IosCategories.of(what),
                        service = IosCategories.isService(what),
                        roomId = q.id,
                    ) { site.placeFromRoom(q) },
                )
            }
        }
        for (c in site.conns) {
            val p = c.pos[FLOOR_2] ?: continue
            val alreadyInSameCategory = items.any {
                !it.service && it.cat == c.kind && hypot(it.x - p[0], it.y - p[1]) < 1.0
            }
            if (alreadyInSameCategory) continue
            items.add(
                IosSearchItem(
                    title = c.shortName,
                    sub = "2 этаж" + (c.near?.let { " · у $it" } ?: ""),
                    key = normSearch("${c.name} ${c.kindRu} ${c.kind}"),
                    rank = 3,
                    floor = FLOOR_2,
                    x = p[0],
                    y = p[1],
                    cat = c.kind,
                    service = false,
                ) { site.placeFromConn(c) },
            )
        }

        // Seed canonical Biotech Floor-2 POIs while deduplicating against places.json rooms by roomId / <1.0 m coords
        // so halls (e.g. "4. Зал «Геном» · конференц-зал" vs "Зал «Геном»") and services never appear twice.
        for (meta in MapVenueData.allPoiMeta) {
            val z = MapVenueData.zoneById(meta.id) ?: continue
            val title = if (z.category == "stand" && z.number != null) {
                "Стенд ${z.number} · ${meta.shortName}"
            } else {
                meta.shortName
            }
            val normTitle = normSearch(title)
            val metaTokens = buildList {
                add(normTitle)
                add(normSearch(meta.shortName))
                add(normSearch(z.name))
                z.aliases.forEach { add(normSearch(it)) }
            }.filter { it.isNotEmpty() }.distinct()
            val extraKey = normSearch(
                buildList {
                    add(title)
                    add(z.name)
                    addAll(z.aliases)
                    add(meta.subtitle)
                    z.number?.let { add(it.toString()) }
                }.joinToString(" "),
            )

            // 1. Dedicated single-POI room match (excluding merged open hall 1108 and shared room 1579)
            var matchIdx = if (meta.roomId != 0 && meta.roomId != 1108 && meta.roomId != 1579) {
                items.indexOfFirst { !it.service && it.rank in 1..2 && it.roomId == meta.roomId && (it.poiId == null || it.poiId == meta.id) }
            } else {
                -1
            }

            // 2. Coordinate proximity match (< 1.0 m), disambiguating colocated POIs (e.g. entrance-1 vs registration) by title/alias
            if (matchIdx < 0) {
                val nearbyIndices = items.indices.filter { idx ->
                    val it = items[idx]
                    !it.service && it.rank in 1..2 && (it.poiId == null || it.poiId == meta.id) &&
                        hypot(it.x - meta.absX, it.y - meta.absY) < 1.0
                }
                matchIdx = when {
                    nearbyIndices.isEmpty() -> -1
                    nearbyIndices.size == 1 -> nearbyIndices.first()
                    else -> nearbyIndices.firstOrNull { idx ->
                        val itemNorm = normSearch(items[idx].title)
                        metaTokens.any { tok -> itemNorm == tok || itemNorm.startsWith("$tok ") || itemNorm.contains(tok) }
                    } ?: -1
                }
            }

            // 3. Exact normalized title match fallback
            if (matchIdx < 0) {
                matchIdx = items.indexOfFirst {
                    !it.service && it.rank in 1..2 && (it.poiId == null || it.poiId == meta.id) &&
                        normSearch(it.title) == normTitle
                }
            }

            if (matchIdx >= 0) {
                val existing = items[matchIdx]
                items[matchIdx] = existing.copy(
                    key = (existing.key + " " + extraKey).trim(),
                    poiId = meta.id,
                )
                continue
            }

            val sub = "2 этаж" + if (meta.subtitle.isNotBlank()) " · ${meta.subtitle}" else ""
            val cat = when {
                z.category == "hall" -> "hall"
                z.category == "partner" -> "meet"
                z.category == "entrance" -> "entrance"
                z.id == "cafe" -> "food"
                z.id.startsWith("toilet") -> "wc"
                z.id == "escalator-poster" -> "escalator"
                z.category == "stand" -> "stand"
                else -> IosCategories.of(z.name).ifEmpty { "home" }
            }
            items.add(
                IosSearchItem(
                    title = title,
                    sub = sub,
                    key = extraKey,
                    rank = 1,
                    floor = FLOOR_2,
                    x = meta.absX,
                    y = meta.absY,
                    cat = cat,
                    service = false,
                    roomId = meta.roomId,
                    poiId = meta.id,
                ) {
                    val targetRow = site.row(meta.absY)
                    val targetCol = site.col(meta.absX)
                    var cell = if (meta.roomId != 0 && meta.roomId != 1108) {
                        site.snap(targetRow, targetCol, 35, meta.roomId)
                    } else {
                        -1
                    }
                    if (cell < 0) cell = site.snap(targetRow, targetCol, 45)
                    if (cell < 0) cell = site.snap(targetRow, targetCol, 120)
                    val sx = if (cell >= 0) site.xOf(cell % site.cols) else meta.absX
                    val sy = if (cell >= 0) site.yOf(cell / site.cols) else meta.absY
                    IosPlace(
                        kind = "room",
                        title = title,
                        sub = sub,
                        floor = FLOOR_2,
                        x = sx,
                        y = sy,
                        goals = if (cell >= 0) listOf(cell) else emptyList(),
                        roomId = meta.roomId,
                    )
                },
            )
        }

        return items
    }
}

// =========================================================================
// 8-Connected A* Pathfinder on nav2.u16 (Rank-Bitset Compact Storage)
// =========================================================================

private class IosRawPath(
    val states: IntArray,
    val cost: Double,
)

private class IosFloor2Router(
    val cols: Int,
    val rows: Int,
    val x0: Double,
    val y1: Double,
    val res: Double,
    private val grid: ShortArray,
    private val walkedBits: LongArray?,
) {
    private val nCells = cols * rows
    private val words = (nCells + 63) / 64
    private val bits = LongArray(words)
    private val cum = IntArray(words)
    val total: Int

    private val lock = NSRecursiveLock()
    private val g: FloatArray
    private val came: IntArray
    private val visit: IntArray
    private val pen: ByteArray
    private val blocked: ByteArray
    private val goalTag: IntArray

    @Volatile
    var gen: Int = 0
    private var gid: Int = 0
    private var stateVer: Int = 0
    private var compVer: Int = -1
    private var compLabels: IntArray? = null

    private class MinHeap {
        var keys = DoubleArray(1 shl 15)
        var vals = IntArray(1 shl 15)
        var size = 0

        fun clear() {
            size = 0
        }

        fun push(key: Double, value: Int) {
            if (size >= keys.size) {
                keys = keys.copyOf(keys.size * 2)
                vals = vals.copyOf(vals.size * 2)
            }
            var i = size++
            while (i > 0) {
                val p = (i - 1) ushr 1
                if (keys[p] <= key) break
                keys[i] = keys[p]
                vals[i] = vals[p]
                i = p
            }
            keys[i] = key
            vals[i] = value
        }

        fun pop(): Int {
            val top = vals[0]
            val m = --size
            if (m > 0) {
                val k = keys[m]
                val v = vals[m]
                var i = 0
                while (true) {
                    var l = (i shl 1) + 1
                    if (l >= m) break
                    if (l + 1 < m && keys[l + 1] < keys[l]) l++
                    if (keys[l] >= k) break
                    keys[i] = keys[l]
                    vals[i] = vals[l]
                    i = l
                }
                keys[i] = k
                vals[i] = v
            }
            return top
        }
    }

    private val heap = MinHeap()

    init {
        var cnt = 0
        for (w in 0 until words) {
            cum[w] = cnt
            var word = 0L
            val c0 = w shl 6
            val c1 = min(nCells, c0 + 64)
            for (c in c0 until c1) {
                if (grid[c].toInt() != 0) word = word or (1L shl (c - c0))
            }
            bits[w] = word
            cnt += word.countOneBits()
        }
        total = cnt
        g = FloatArray(total)
        came = IntArray(total)
        visit = IntArray(total)
        pen = ByteArray(total)
        blocked = ByteArray(total)
        goalTag = IntArray(total)
    }

    private fun row(y: Double): Int = floor((y1 - y) / res).toInt()
    private fun col(x: Double): Int = floor((x - x0) / res).toInt()
    private fun xOf(c: Int): Double = x0 + (c + 0.5) * res
    private fun yOf(r: Int): Double = y1 - (r + 0.5) * res
    private fun inGrid(r: Int, c: Int): Boolean = r in 0 until rows && c in 0 until cols

    private fun isWalked(cell: Int): Boolean {
        val wb = walkedBits ?: return false
        val w = cell ushr 6
        return w in wb.indices && (wb[w] and (1L shl (cell and 63))) != 0L
    }

    fun sid(cell: Int): Int {
        if (cell < 0 || cell >= nCells) return -1
        val w = cell ushr 6
        val word = bits[w]
        val bit = 1L shl (cell and 63)
        if ((word and bit) == 0L) return -1
        return cum[w] + (word and (bit - 1L)).countOneBits()
    }

    fun walkable(cell: Int): Boolean {
        val s = sid(cell)
        return s >= 0 && blocked[s].toInt() == 0
    }

    fun routeTouchesBlocked(states: IntArray): Boolean {
        lock.lock()
        return try {
            for (cell in states) {
                if (!walkable(cell)) return true
            }
            false
        } finally {
            lock.unlock()
        }
    }

    fun clearBlocked() {
        lock.lock()
        try {
            blocked.fill(0)
            stateVer++
            compVer = -1
        } finally {
            lock.unlock()
        }
    }

    fun blockDisc(x: Double, y: Double, radius: Double) {
        lock.lock()
        try {
            blockDiscLocked(x, y, radius)
            stateVer++
            compVer = -1
        } finally {
            lock.unlock()
        }
    }

    private fun blockDiscLocked(x: Double, y: Double, radius: Double) {
        val r0 = row(y)
        val c0 = col(x)
        val rc = ceil(radius / res).toInt()
        for (dr in -rc..rc) {
            for (dc in -rc..rc) {
                if (dr * dr + dc * dc > rc * rc) continue
                val r = r0 + dr
                val c = c0 + dc
                if (!inGrid(r, c)) continue
                val s = sid(r * cols + c)
                if (s >= 0) blocked[s] = 1
            }
        }
    }

    fun blockPolygon(poly: List<Pair<Double, Double>>) {
        if (poly.size < 3) return
        lock.lock()
        try {
            val gridMaxX = x0 + cols * res
            val gridMinY = y1 - rows * res
            val minX = max(x0, poly.minOf { it.first })
            val maxX = min(gridMaxX, poly.maxOf { it.first })
            val minY = max(gridMinY, poly.minOf { it.second })
            val maxY = min(y1, poly.maxOf { it.second })
            if (minX <= maxX && minY <= maxY) {
                val span = max(maxX - minX, maxY - minY)
                val step = max(0.6, span / 60.0).coerceIn(0.6, 2.0)
                val cellRad = step * 0.78
                var y = minY + step * 0.5
                while (y <= maxY) {
                    var x = minX + step * 0.5
                    while (x <= maxX) {
                        if (pointInPolygon(x, y, poly)) {
                            blockDiscLocked(x, y, cellRad)
                        }
                        x += step
                    }
                    y += step
                }
            }
            for (i in poly.indices) {
                val (px0, py0) = poly[i]
                val (px1, py1) = poly[(i + 1) % poly.size]
                val len = hypot(px1 - px0, py1 - py0)
                val steps = max(1, ceil(len / 0.5).toInt()).coerceAtMost(400)
                for (k in 0..steps) {
                    val t = k.toDouble() / steps
                    blockDiscLocked(px0 + (px1 - px0) * t, py0 + (py1 - py0) * t, 0.45)
                }
            }
            stateVer++
            compVer = -1
        } finally {
            lock.unlock()
        }
    }

    private fun ensureComponentsLocked(): IntArray {
        if (compVer == stateVer && compLabels != null) return compLabels!!
        val labels = IntArray(total)
        val queue = IntArray(total)
        var comp = 0
        for (cell in 0 until nCells) {
            val s0 = sid(cell)
            if (s0 < 0 || labels[s0] != 0 || blocked[s0].toInt() != 0) continue
            comp++
            labels[s0] = comp
            var qh = 0
            var qt = 0
            queue[qt++] = cell
            while (qh < qt) {
                val c = queue[qh++]
                val r = c / cols
                val cc = c - r * cols
                for (k in 0 until 4) {
                    val nr = r + DR[k]
                    val nc = cc + DC[k]
                    if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
                    val nx = nr * cols + nc
                    val ns = sid(nx)
                    if (ns < 0 || labels[ns] != 0 || blocked[ns].toInt() != 0) continue
                    labels[ns] = comp
                    queue[qt++] = nx
                }
            }
        }
        compLabels = labels
        compVer = stateVer
        return labels
    }

    fun surelyUnreachable(starts: List<Int>, goals: List<Int>): Boolean {
        lock.lock()
        return try {
            val labels = ensureComponentsLocked()
            val sl = HashSet<Int>()
            for (st in starts) {
                val x = sid(st)
                if (x >= 0 && labels[x] != 0) sl.add(labels[x])
            }
            if (sl.isEmpty()) return true
            for (gp in goals) {
                val x = sid(gp)
                if (x >= 0 && labels[x] in sl) return false
            }
            true
        } finally {
            lock.unlock()
        }
    }

    fun nearestInArea(starts: List<Int>, goals: List<Int>): Int {
        lock.lock()
        return try {
            if (goals.isEmpty()) return -1
            val labels = ensureComponentsLocked()
            val sl = HashSet<Int>()
            for (st in starts) {
                val x = sid(st)
                if (x >= 0 && labels[x] != 0) sl.add(labels[x])
            }
            if (sl.isEmpty()) return -1
            val gpts = goals.map { doubleArrayOf(xOf(it % cols), yOf(it / cols)) }
            var best = -1
            var bestD = Double.MAX_VALUE
            for (cell in 0 until nCells) {
                val x = sid(cell)
                if (x < 0 || labels[x] !in sl) continue
                val px = xOf(cell % cols)
                val py = yOf(cell / cols)
                var d = Double.MAX_VALUE
                for (p in gpts) {
                    val v = hypot(p[0] - px, p[1] - py)
                    if (v < d) d = v
                }
                if (d < bestD) {
                    bestD = d
                    best = cell
                }
            }
            best
        } finally {
            lock.unlock()
        }
    }

    fun route(
        starts: List<Int>,
        goals: List<Int>,
        myGen: Int,
        penalCells: IntArray? = null,
        penalFactor: Double = 3.0,
    ): IosRawPath? {
        lock.lock()
        return try {
            routeLocked(starts, goals, myGen, penalCells, penalFactor)
        } finally {
            lock.unlock()
        }
    }

    private fun routeLocked(
        starts: List<Int>,
        goals: List<Int>,
        myGen: Int,
        penalCells: IntArray?,
        penalFactor: Double,
    ): IosRawPath? {
        gid++
        val openTag = gid * 2
        val closedTag = gid * 2 + 1
        var rMin = Int.MAX_VALUE
        var cMin = Int.MAX_VALUE
        var rMax = Int.MIN_VALUE
        var cMax = Int.MIN_VALUE
        var nGoals = 0
        for (gc in goals) {
            val gx = sid(gc)
            if (gx < 0 || blocked[gx].toInt() != 0) continue
            goalTag[gx] = gid
            nGoals++
            val r = gc / cols
            val c = gc - r * cols
            if (r < rMin) rMin = r
            if (r > rMax) rMax = r
            if (c < cMin) cMin = c
            if (c > cMax) cMax = c
        }
        if (nGoals == 0) return null

        val useWalked = walkedBits != null
        val hk = if (useWalked) WALKED_FACTOR else 1.0
        val step = res / WALK

        fun heuristic(r: Int, c: Int): Double {
            val dr = if (r < rMin) rMin - r else if (r > rMax) r - rMax else 0
            val dc = if (c < cMin) cMin - c else if (c > cMax) c - cMax else 0
            return sqrt((dr * dr + dc * dc).toDouble()) * step * hk
        }

        if (penalCells != null) {
            for (cell in penalCells) {
                val s = sid(cell)
                if (s >= 0) pen[s] = 1
            }
        }

        heap.clear()
        for (st in starts) {
            val s = sid(st)
            if (s < 0 || blocked[s].toInt() != 0) continue
            g[s] = 0f
            visit[s] = openTag
            came[s] = -1
            heap.push(heuristic(st / cols, st % cols), st)
        }

        var found = -1
        var expanded = 0
        while (heap.size > 0) {
            val cell = heap.pop()
            val cs = sid(cell)
            if (visit[cs] == closedTag) continue
            visit[cs] = closedTag
            expanded++
            if ((expanded and 4095) == 0 && myGen != gen) break
            if (goalTag[cs] == gid) {
                found = cell
                break
            }
            val r = cell / cols
            val c = cell - r * cols
            val gs = g[cs]
            for (k in 0 until 8) {
                val nr = r + DR[k]
                val nc = c + DC[k]
                if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue
                val ncell = nr * cols + nc
                val ns = sid(ncell)
                if (ns < 0 || blocked[ns].toInt() != 0) continue
                if (k >= 4) {
                    val s1 = sid(r * cols + nc)
                    val s2 = sid(nr * cols + c)
                    if (s1 < 0 || blocked[s1].toInt() != 0 || s2 < 0 || blocked[s2].toInt() != 0) continue
                }
                if (visit[ns] == closedTag) continue
                val w = step * DW[k] *
                    (if (pen[ns].toInt() != 0) penalFactor else 1.0) *
                    (if (useWalked && isWalked(ncell)) WALKED_FACTOR else 1.0)
                val ng = gs + w
                if (visit[ns] != openTag || ng < g[ns]) {
                    g[ns] = ng.toFloat()
                    visit[ns] = openTag
                    came[ns] = cell
                    heap.push(ng + heuristic(nr, nc), ncell)
                }
            }
        }

        if (penalCells != null) {
            for (cell in penalCells) {
                val s = sid(cell)
                if (s >= 0) pen[s] = 0
            }
        }
        if (found < 0) return null

        val out = ArrayList<Int>(256)
        var cur = found
        while (cur != -1) {
            out.add(cur)
            cur = came[sid(cur)]
        }
        out.reverse()
        return IosRawPath(out.toIntArray(), g[sid(found)].toDouble())
    }

    private fun losLocked(r0: Int, c0: Int, r1: Int, c1: Int): Boolean {
        val dr = (r1 - r0).toDouble()
        val dc = (c1 - c0).toDouble()
        val n = ceil(max(abs(dr), abs(dc)) * 2).toInt()
        for (i in 1 until n) {
            val t = i.toDouble() / n
            val r = r0 + dr * t
            val c = c0 + dc * t
            val ri = round(r).toInt()
            val ci = round(c).toInt()
            if (!inGrid(ri, ci) || !walkable(ri * cols + ci)) return false
            val rf = floor(r).toInt()
            val cf = floor(c).toInt()
            val p00 = inGrid(rf, cf) && walkable(rf * cols + cf)
            val p11 = inGrid(rf + 1, cf + 1) && walkable((rf + 1) * cols + cf + 1)
            if (!p00 && !p11) return false
            val p01 = inGrid(rf, cf + 1) && walkable(rf * cols + cf + 1)
            val p10 = inGrid(rf + 1, cf) && walkable((rf + 1) * cols + cf)
            if (!p01 && !p10) return false
        }
        return true
    }

    fun smoothLeg(cells: IntArray): IntArray {
        if (cells.size <= 2) return cells
        lock.lock()
        return try {
            val out = ArrayList<Int>(cells.size / 4 + 4)
            out.add(cells[0])
            var i = 0
            while (i < cells.size - 1) {
                var j = i + 1
                val lim = min(cells.size - 1, i + 700)
                val ri = cells[i] / cols
                val ci = cells[i] - ri * cols
                var k = i + 2
                while (k <= lim) {
                    val rk = cells[k] / cols
                    val ck = cells[k] - rk * cols
                    if (losLocked(ri, ci, rk, ck)) {
                        j = k
                    } else if (k - j > 25) {
                        break
                    }
                    k++
                }
                out.add(cells[j])
                i = j
            }
            out.toIntArray()
        } finally {
            lock.unlock()
        }
    }

    companion object {
        const val WALK = 1.2
        const val WALKED_FACTOR = 0.85
        private val DR = intArrayOf(-1, 1, 0, 0, -1, -1, 1, 1)
        private val DC = intArrayOf(0, 0, -1, 1, -1, 1, -1, 1)
        private val DW = doubleArrayOf(1.0, 1.0, 1.0, 1.0, sqrt(2.0), sqrt(2.0), sqrt(2.0), sqrt(2.0))
    }
}

// =========================================================================
// Planner & Turn-by-Turn Maneuver Builder (1:1 Android Planner + Maneuvers)
// =========================================================================

private object IosManeuverBuilder {
    private const val LOOK = 4.0
    private const val GROUP = 5.0
    private const val MIN_TURN = 40.0

    fun build(site: IosFloor2Site, xs: DoubleArray, ys: DoubleArray, ss: DoubleArray, goalTitle: String): List<IosManeuver> {
        if (xs.isEmpty()) return emptyList()
        val length = ss.last()
        val raw = ArrayList<IosManeuver>()
        raw.add(IosManeuver(IosMType.START, 0.0, xs[0], ys[0]))

        val cand = ArrayList<Pair<Int, Double>>()
        for (k in 1 until xs.size - 1) {
            val a = turnAt(xs, ys, ss, ss[k], ss[k])
            if (abs(a) >= 12.0) cand.add(k to a)
        }
        var i = 0
        while (i < cand.size) {
            var j = i
            while (j + 1 < cand.size &&
                ss[cand[j + 1].first] - ss[cand[j].first] < GROUP &&
                ss[cand[j + 1].first] - ss[cand[i].first] < 2 * GROUP
            ) {
                j++
            }
            val total = turnAt(xs, ys, ss, ss[cand[i].first], ss[cand[j].first])
            if (abs(total) >= MIN_TURN) {
                var apex = cand[i]
                for (q in i..j) {
                    if (abs(cand[q].second) > abs(apex.second)) apex = cand[q]
                }
                val k = apex.first
                raw.add(IosManeuver(classify(total), ss[k], xs[k], ys[k], total))
            }
            i = j + 1
        }
        raw.add(IosManeuver(IosMType.FINISH, length, xs.last(), ys.last(), hint = goalTitle))

        val filtered = ArrayList<IosManeuver>(raw.size)
        for (m in raw) {
            if (m.isTurn) {
                if (m.s < 4.0) continue
                if (length - m.s < 3.0) continue
            }
            val hint = if (m.isTurn || m.type == IosMType.START) {
                val pt = pointOn(xs, ys, ss, min(length, m.s + 4.0))
                site.areaNameAt(pt.first, pt.second)
            } else {
                m.hint
            }
            filtered.add(m.copy(hint = hint))
        }
        return filtered
    }

    private fun classify(a: Double): IosMType {
        val left = a > 0
        val x = abs(a)
        return when {
            x >= 125.0 -> if (left) IosMType.HARD_LEFT else IosMType.HARD_RIGHT
            x >= 60.0 -> if (left) IosMType.TURN_LEFT else IosMType.TURN_RIGHT
            else -> if (left) IosMType.TAKE_LEFT else IosMType.TAKE_RIGHT
        }
    }

    private fun turnAt(xs: DoubleArray, ys: DoubleArray, ss: DoubleArray, sA: Double, sB: Double): Double {
        val sBefore = max(0.0, sA - LOOK)
        val sAfter = min(ss.last(), sB + LOOK)
        val pA0 = pointOn(xs, ys, ss, sBefore)
        val pA1 = pointOn(xs, ys, ss, sA)
        val pB0 = pointOn(xs, ys, ss, sB)
        val pB1 = pointOn(xs, ys, ss, sAfter)
        val d1x = pA1.first - pA0.first
        val d1y = pA1.second - pA0.second
        val d2x = pB1.first - pB0.first
        val d2y = pB1.second - pB0.second
        if (hypot(d1x, d1y) < 0.3 || hypot(d2x, d2y) < 0.3) return 0.0
        var a = (atan2(d2y, d2x) - atan2(d1y, d1x)) * (180.0 / PI)
        while (a > 180.0) a -= 360.0
        while (a <= -180.0) a += 360.0
        return a
    }

    private fun pointOn(xs: DoubleArray, ys: DoubleArray, ss: DoubleArray, s: Double): Pair<Double, Double> {
        if (s <= ss[0]) return xs[0] to ys[0]
        for (k in 1 until ss.size) {
            if (s <= ss[k]) {
                val span = ss[k] - ss[k - 1]
                val t = if (span > 1e-9) (s - ss[k - 1]) / span else 0.0
                return (xs[k - 1] + (xs[k] - xs[k - 1]) * t) to (ys[k - 1] + (ys[k] - ys[k - 1]) * t)
            }
        }
        return xs.last() to ys.last()
    }
}

private object IosFloor2Planner {
    fun plan(site: IosFloor2Site, a: IosPlace, z: IosPlace): List<IosRoute> {
        val router = site.router
        val myGen = ++router.gen
        val starts = snapWalkableGoals(site, a)
        val goals = snapWalkableGoals(site, z)
        if (starts.isEmpty() || goals.isEmpty()) return emptyList()

        val bestRaw = if (router.surelyUnreachable(starts, goals)) {
            null
        } else {
            router.route(starts, goals, myGen)
        }

        if (bestRaw == null) {
            if (myGen != router.gen) return emptyList()
            val nearCell = router.nearestInArea(starts, goals)
            if (nearCell < 0) return emptyList()
            val nearRaw = router.route(starts, listOf(nearCell), myGen) ?: return emptyList()
            return listOf(
                buildRoute(
                    site = site,
                    raw = nearRaw,
                    label = "Ближе не подойти",
                    startTitle = a.title,
                    goalTitle = "${z.title} — ближе не подойти: прохода нет",
                    unreachable = true,
                ),
            )
        }

        val best = buildRoute(site, bestRaw, "Быстрый", a.title, z.title, false)
        val out = ArrayList<IosRoute>(3)
        out.add(best)

        val alt1Raw = router.route(starts, goals, myGen, penalCells = dilate(site, best.states), penalFactor = 3.0)
        if (alt1Raw != null && myGen == router.gen) {
            val alt1 = buildRoute(site, alt1Raw, "Другой путь", a.title, z.title, false)
            if (!isDup(site, out, alt1) && alt1.cost <= best.cost * 2.2 + 60.0) {
                out.add(alt1)
            }
        }

        if (out.size == 2 && myGen == router.gen) {
            val combined = IntArray(best.states.size + out[1].states.size)
            best.states.copyInto(combined, 0)
            out[1].states.copyInto(combined, best.states.size)
            val alt2Raw = router.route(starts, goals, myGen, penalCells = dilate(site, combined), penalFactor = 3.0)
            if (alt2Raw != null && myGen == router.gen) {
                val alt2 = buildRoute(site, alt2Raw, "Ещё вариант", a.title, z.title, false)
                if (!isDup(site, out, alt2) && alt2.cost <= best.cost * 2.2 + 60.0) {
                    out.add(alt2)
                }
            }
        }
        return out
    }

    private fun snapWalkableGoals(site: IosFloor2Site, p: IosPlace): List<Int> {
        val router = site.router
        val direct = p.goals.filter { router.walkable(it) }
        if (direct.isNotEmpty()) return direct
        var snapped = site.snap(site.row(p.y), site.col(p.x), 55) { router.walkable(it) }
        if (snapped < 0) snapped = site.snap(site.row(p.y), site.col(p.x), 120) { router.walkable(it) }
        return if (snapped >= 0) listOf(snapped) else emptyList()
    }

    private fun buildRoute(
        site: IosFloor2Site,
        raw: IosRawPath,
        label: String,
        startTitle: String,
        goalTitle: String,
        unreachable: Boolean,
    ): IosRoute {
        val sm = site.router.smoothLeg(raw.states)
        val xs = DoubleArray(sm.size) { site.xOf(sm[it] % site.cols) }
        val ys = DoubleArray(sm.size) { site.yOf(sm[it] / site.cols) }
        val ss = DoubleArray(sm.size)
        for (k in 1 until sm.size) {
            ss[k] = ss[k - 1] + hypot(xs[k] - xs[k - 1], ys[k] - ys[k - 1])
        }
        val length = if (ss.isNotEmpty()) ss.last() else 0.0
        val cost = length / IosFloor2Router.WALK
        val maneuvers = IosManeuverBuilder.build(site, xs, ys, ss, goalTitle)
        return IosRoute(
            label = label,
            cost = cost,
            walk = length,
            xs = xs,
            ys = ys,
            ss = ss,
            states = raw.states,
            startTitle = startTitle,
            goalTitle = goalTitle,
            maneuvers = maneuvers,
            unreachable = unreachable,
        )
    }

    private fun isDup(site: IosFloor2Site, existing: List<IosRoute>, candidate: IosRoute): Boolean =
        existing.any { o ->
            (abs(o.walk - candidate.walk) < 0.08 * o.walk + 5.0 && overlap(site, o, candidate) > 0.6) ||
                overlap(site, o, candidate) > 0.85
        }

    private fun overlap(site: IosFloor2Site, r1: IosRoute, r2: IosRoute): Double {
        fun blocks(r: IosRoute): HashSet<Long> {
            val s = HashSet<Long>(r.states.size / 3 + 16)
            val cols = site.cols
            for (c in r.states) {
                s.add(((c / cols) / 5).toLong() * 100_000L + ((c % cols) / 5).toLong())
            }
            return s
        }
        val a = blocks(r1)
        val b = blocks(r2)
        val common = b.count { it in a }
        return common.toDouble() / max(1, min(a.size, b.size))
    }

    private fun dilate(site: IosFloor2Site, states: IntArray, rad: Int = 5): IntArray {
        val out = HashSet<Int>(states.size * 4)
        val cols = site.cols
        for (i in states.indices step 2) {
            val c = states[i]
            val r0 = c / cols
            val c0 = c - r0 * cols
            for (dr in -rad..rad) {
                for (dc in -rad..rad) {
                    if (dr * dr + dc * dc > rad * rad) continue
                    val r = r0 + dr
                    val cc = c0 + dc
                    if (site.inGrid(r, cc)) out.add(r * cols + cc)
                }
            }
        }
        return out.toIntArray()
    }
}

// =========================================================================
// Live Admin Map Config Fetcher via NSURLSession (`GET /api/v1/map/config`)
// =========================================================================

private class NavNoRedirectDelegate : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) {
        completionHandler(null)
    }
}

internal data class IosMapConfigFetchResult(
    val config: IosMapConfig? = null,
    val notModified: Boolean = false,
    val statusCode: Int = 0,
    val errorMessage: String = "",
)

internal object IosMapConfigFetcher {
    private val delegate = NavNoRedirectDelegate()

    private val session: NSURLSession by lazy {
        val cfg = NSURLSessionConfiguration.ephemeralSessionConfiguration().apply {
            timeoutIntervalForRequest = MAP_CONFIG_SYNC_TIMEOUT_SEC
            timeoutIntervalForResource = MAP_CONFIG_SYNC_TIMEOUT_SEC + 2.0
            URLCache = null
            HTTPCookieStorage = null
            HTTPShouldSetCookies = false
        }
        NSURLSession.sessionWithConfiguration(cfg, delegate = delegate, delegateQueue = null)
    }

    private fun cacheFilePath(): String {
        val base = (NSSearchPathForDirectoriesInDomains(
            NSCachesDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String)?.trimEnd('/') ?: "/tmp"
        val dir = "$base/sirius_cache"
        NSFileManager.defaultManager.createDirectoryAtPath(
            dir,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        return "$dir/map_config.json"
    }

    fun clearCachedMetadata() {
        val defaults = NSUserDefaults.standardUserDefaults
        defaults.removeObjectForKey(NAV_PREF_MAP_CONFIG_URL)
        defaults.removeObjectForKey(NAV_PREF_MAP_CONFIG_ETAG)
    }

    fun loadCached(baseUrl: String): IosMapConfig? {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val defaults = NSUserDefaults.standardUserDefaults
        val cachedUrl = defaults.stringForKey(NAV_PREF_MAP_CONFIG_URL)
        if (cachedUrl != cleanBase) return null
        val path = cacheFilePath()
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) {
            clearCachedMetadata()
            return null
        }
        val data = NSData.dataWithContentsOfFile(path) ?: run {
            clearCachedMetadata()
            return null
        }
        val raw = data.toNavByteArray().decodeToString()
        val parsed = IosAppRepository.parseMapConfig(raw)
        if (parsed == null) {
            clearCachedMetadata()
        }
        return parsed
    }

    private fun formatIfNoneMatchHeader(rawTagOrRevision: String?): String? {
        val clean = rawTagOrRevision?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (clean == "*" || clean.startsWith("W/\"") || (clean.startsWith("\"") && clean.endsWith("\"") && clean.length >= 2)) {
            return clean
        }
        val unquoted = clean.trim('"')
        return if (unquoted.isNotEmpty()) "\"$unquoted\"" else null
    }

    private fun resolveIfNoneMatch(cleanBase: String, cachedRevision: String?, diskCached: IosMapConfig?): String? {
        // Never send If-None-Match unless we actually have a usable local cache file on disk;
        // otherwise a 304 Not Modified after logout/clearLocalCache or iOS cache eviction leaves
        // no config to apply and breaks closures/POI overrides.
        if (diskCached == null) {
            val defaults = NSUserDefaults.standardUserDefaults
            if (defaults.stringForKey(NAV_PREF_MAP_CONFIG_URL) == cleanBase) {
                clearCachedMetadata()
            }
            return null
        }
        val defaults = NSUserDefaults.standardUserDefaults
        if (defaults.stringForKey(NAV_PREF_MAP_CONFIG_URL) == cleanBase) {
            formatIfNoneMatchHeader(defaults.stringForKey(NAV_PREF_MAP_CONFIG_ETAG))?.let { return it }
            formatIfNoneMatchHeader(cachedRevision)?.let { return it }
            formatIfNoneMatchHeader(diskCached.revision)?.let { return it }
        }
        return null
    }

    private fun saveCache(baseUrl: String, rawJson: String, etag: String?) {
        runCatching {
            val path = cacheFilePath()
            val url = NSURL.fileURLWithPath(path)
            val data = rawJson.encodeToByteArray().toNavNSData()
            if (data.writeToURL(url, atomically = true)) {
                url.setResourceValue(NSNumber(bool = true), forKey = NSURLIsExcludedFromBackupKey, error = null)
                val defaults = NSUserDefaults.standardUserDefaults
                defaults.setObject(baseUrl, forKey = NAV_PREF_MAP_CONFIG_URL)
                if (!etag.isNullOrBlank()) {
                    defaults.setObject(etag, forKey = NAV_PREF_MAP_CONFIG_ETAG)
                } else {
                    defaults.removeObjectForKey(NAV_PREF_MAP_CONFIG_ETAG)
                }
            }
        }
    }

    private data class RawFetchOutcome(
        val statusCode: Int,
        val body: String?,
        val etag: String?,
        val errorMessage: String = "",
    )

    private suspend fun executeRequest(url: NSURL, ifNoneMatch: String?): RawFetchOutcome {
        val req = NSMutableURLRequest(
            uRL = url,
            cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
            timeoutInterval = MAP_CONFIG_SYNC_TIMEOUT_SEC,
        ).apply {
            setHTTPMethod("GET")
            setValue("application/json", forHTTPHeaderField = "Accept")
            setValue("no-cache", forHTTPHeaderField = "Cache-Control")
            if (!ifNoneMatch.isNullOrBlank()) {
                setValue(ifNoneMatch, forHTTPHeaderField = "If-None-Match")
            }
        }

        return suspendCancellableCoroutine { cont ->
            val task = session.dataTaskWithRequest(req) { data: NSData?, response: NSURLResponse?, error: NSError? ->
                if (!cont.isActive) return@dataTaskWithRequest
                if (error != null) {
                    cont.resume(RawFetchOutcome(statusCode = 0, body = null, etag = null, errorMessage = error.localizedDescription))
                    return@dataTaskWithRequest
                }
                val http = response as? NSHTTPURLResponse
                val code = http?.statusCode?.toInt() ?: 0
                val responseEtag = http?.allHeaderFields?.entries
                    ?.firstOrNull { (k, _) -> k?.toString()?.equals("ETag", ignoreCase = true) == true }
                    ?.value?.toString()
                if (code == 304) {
                    cont.resume(RawFetchOutcome(statusCode = 304, body = null, etag = responseEtag))
                    return@dataTaskWithRequest
                }
                if (code !in 200..299 || data == null) {
                    val errText = data?.toNavByteArray()?.decodeToString().orEmpty()
                    cont.resume(RawFetchOutcome(statusCode = code, body = null, etag = responseEtag, errorMessage = errText))
                    return@dataTaskWithRequest
                }
                val len = data.length.toInt()
                if (len <= 0 || len > MAP_CONFIG_MAX_BYTES) {
                    cont.resume(RawFetchOutcome(statusCode = 0, body = null, etag = responseEtag, errorMessage = "Invalid config payload size"))
                    return@dataTaskWithRequest
                }
                cont.resume(
                    RawFetchOutcome(
                        statusCode = code,
                        body = data.toNavByteArray().decodeToString(),
                        etag = responseEtag,
                    ),
                )
            }
            cont.invokeOnCancellation { task.cancel() }
            task.resume()
        }
    }

    suspend fun fetchMapConfig(
        baseUrl: String,
        floor: Int = FLOOR_2,
        cachedRevision: String? = null,
    ): IosMapConfigFetchResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val targetFloor = floor.coerceIn(1, 10)
        val path = if (targetFloor == FLOOR_2) "/api/v1/map/config?floor=2" else "/api/v1/map/config?floor=$targetFloor"
        val url = NSURL.URLWithString("$cleanBase$path")
            ?: return@withContext IosMapConfigFetchResult(errorMessage = "Некорректный адрес сервера")
        val diskCached = loadCached(cleanBase)
        val ifNoneMatch = resolveIfNoneMatch(cleanBase, cachedRevision, diskCached)
        var outcome = executeRequest(url, ifNoneMatch)

        // Guard against a race where clearLocalCache() wiped map_config.json while the conditional request was in flight.
        if (outcome.statusCode == 304 && !NSFileManager.defaultManager.fileExistsAtPath(cacheFilePath())) {
            clearCachedMetadata()
            outcome = executeRequest(url, ifNoneMatch = null)
        }

        if (outcome.statusCode == 304) {
            formatIfNoneMatchHeader(outcome.etag)?.let { freshTag ->
                NSUserDefaults.standardUserDefaults.setObject(cleanBase, forKey = NAV_PREF_MAP_CONFIG_URL)
                NSUserDefaults.standardUserDefaults.setObject(freshTag, forKey = NAV_PREF_MAP_CONFIG_ETAG)
            }
            return@withContext IosMapConfigFetchResult(notModified = true, statusCode = 304)
        }
        val raw = outcome.body
            ?: return@withContext IosMapConfigFetchResult(statusCode = outcome.statusCode, errorMessage = outcome.errorMessage)
        val parsed = IosAppRepository.parseMapConfig(raw)
            ?: return@withContext IosMapConfigFetchResult(statusCode = 0, errorMessage = "Некорректный формат конфигурации карты")
        val effectiveEtag = formatIfNoneMatchHeader(outcome.etag) ?: formatIfNoneMatchHeader(parsed.revision)
        saveCache(cleanBase, raw, effectiveEtag)
        IosMapConfigFetchResult(config = parsed, statusCode = outcome.statusCode)
    }
}

private fun NSData.toNavByteArray(): ByteArray {
    val len = length.toInt()
    if (len <= 0) return ByteArray(0)
    val ptr = bytes ?: return ByteArray(0)
    val out = ByteArray(len)
    out.usePinned { pinned ->
        memcpy(pinned.addressOf(0), ptr, length)
    }
    return out
}

private fun ByteArray.toNavNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData.dataWithBytes(pinned.addressOf(0), size.convert())
    }
}

// =========================================================================
// Geometry, Search, & Formatting Helpers
// =========================================================================

private fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

private fun wrapAngle(a: Double): Double {
    var x = a
    while (x > PI) x -= 2.0 * PI
    while (x <= -PI) x += 2.0 * PI
    return x
}

private fun pointInPolygon(px: Double, py: Double, poly: List<Pair<Double, Double>>): Boolean {
    var inside = false
    var j = poly.size - 1
    for (i in poly.indices) {
        val xi = poly[i].first
        val yi = poly[i].second
        val xj = poly[j].first
        val yj = poly[j].second
        val denom = if (yj != yi) (yj - yi) else 1e-12
        if (((yi > py) != (yj > py)) && (px < (xj - xi) * (py - yi) / denom + xi)) {
            inside = !inside
        }
        j = i
    }
    return inside
}

private fun polygonCentroid(poly: List<Pair<Double, Double>>): Pair<Double, Double> {
    var area2 = 0.0
    var cx = 0.0
    var cy = 0.0
    for (i in poly.indices) {
        val (x0, y0) = poly[i]
        val (x1, y1) = poly[(i + 1) % poly.size]
        val cross = x0 * y1 - x1 * y0
        area2 += cross
        cx += (x0 + x1) * cross
        cy += (y0 + y1) * cross
    }
    return if (abs(area2) > 1e-6) {
        (cx / (3.0 * area2)) to (cy / (3.0 * area2))
    } else {
        (poly.sumOf { it.first } / poly.size) to (poly.sumOf { it.second } / poly.size)
    }
}

private fun polygonClosureMarkers(poly: List<Pair<Double, Double>>): List<Triple<Double, Double, Double>> {
    val minX = poly.minOf { it.first }
    val maxX = poly.maxOf { it.first }
    val minY = poly.minOf { it.second }
    val maxY = poly.maxOf { it.second }
    val w = max(0.5, maxX - minX)
    val h = max(0.5, maxY - minY)
    val minor = min(w, h)
    val major = max(w, h)
    val markerRadius = (minor * 0.45).coerceIn(1.2, 8.0)
    val slices = ceil(major / max(4.0, minor)).toInt().coerceIn(1, 5)
    val horiz = w >= h
    val markers = ArrayList<Triple<Double, Double, Double>>(slices)

    for (s in 0 until slices) {
        val s0 = (if (horiz) minX else minY) + major * (s.toDouble() / slices)
        val s1 = (if (horiz) minX else minY) + major * ((s + 1).toDouble() / slices)
        var sumX = 0.0
        var sumY = 0.0
        var cnt = 0
        val gridN = 7
        for (a in 0 until gridN) {
            val u = s0 + (s1 - s0) * ((a + 0.5) / gridN)
            for (b in 0 until gridN) {
                val v = (if (horiz) minY else minX) + minor * ((b + 0.5) / gridN)
                val px = if (horiz) u else v
                val py = if (horiz) v else u
                if (pointInPolygon(px, py, poly)) {
                    sumX += px
                    sumY += py
                    cnt++
                }
            }
        }
        if (cnt > 0) {
            markers.add(Triple(sumX / cnt, sumY / cnt, markerRadius))
        }
    }
    if (markers.isEmpty()) {
        val (centX, centY) = polygonCentroid(poly)
        markers.add(Triple(centX, centY, markerRadius))
    }
    return markers
}

private fun normSearch(s: String): String = s
    .lowercase()
    .replace('ё', 'е')
    .replace(Regex("[«»\"()·,]"), " ")
    .replace(Regex("\\s+"), " ")
    .trim()

private val SEARCH_SYNONYMS = listOf(
    listOf("туалет", "санузел", "сан.узел", "сан узел", "уборн", "wc", "с/у"),
    listOf("кафе", "питани", "буфет", "столов", "ресторан", "обеден", "еда", "кофе"),
    listOf("вход", "выход", "ворота"),
    listOf("кпп", "проходн", "регистрац"),
    listOf("лифт", "lift"),
    listOf("лестниц", "stair"),
    listOf("эскалатор", "escalator"),
    listOf("аудитор", "зал", "лекц"),
    listOf("стенд", "stand", "booth", "выставк"),
    listOf("партнеринг", "партнерств", "переговорн", "встреч"),
)

private fun searchWordMatches(key: String, w: String): Boolean {
    if (key.contains(w)) return true
    for (grp in SEARCH_SYNONYMS) {
        if (grp.any { w.startsWith(it) || (it.startsWith(w) && w.length >= 3) }) {
            if (grp.any { key.contains(it) }) return true
        }
    }
    return false
}

private fun querySearchItems(items: List<IosSearchItem>, qs: String, limit: Int = 40): List<IosSearchItem> {
    var q = normSearch(qs)
    if (q.isEmpty()) return emptyList()
    q = q.replace(Regex("(\\d)\\s*(этаж\\w*|эт\\.?)(?=\\s|$)|(этаж\\w*|эт\\.?)\\s*(\\d)(?=\\s|$)"), "").trim()
    if (q.isEmpty()) return emptyList()
    val words = q.split(Regex("\\s+"))
    val res = ArrayList<Pair<Double, IosSearchItem>>()
    for (it in items) {
        val tl = normSearch(it.title)
        val k = it.key + " " + tl
        if (!words.all { w -> searchWordMatches(k, w) }) continue
        var score = it.rank.toDouble()
        val toks = tl.split(Regex("\\s+")).filter { s -> s.isNotEmpty() }
        val num = toks.firstOrNull() ?: ""
        if (it.service && !(q.any(Char::isDigit) && (num == q || tl == q || tl.startsWith("$q ")))) continue
        if (num == q) score -= 10.0 else if (num.startsWith(q)) score -= 5.0
        if (tl == q) score -= 8.0
        if (tl.startsWith(q)) score -= 2.0
        for (w in words) {
            if (toks.contains(w)) score -= 1.5
            if (toks.any { t -> t.startsWith(w) }) score -= 1.0
        }
        res.add(score to it)
    }
    res.sortWith(compareBy<Pair<Double, IosSearchItem>> { it.first }.thenBy { it.second.title })
    return res.take(limit).map { it.second }
}

private fun categorySearchItems(items: List<IosSearchItem>, cat: String, limit: Int = 40): List<IosSearchItem> {
    val l0 = items.filter { it.cat == cat && it.rank > 0 }
    val l = if (cat in setOf("lift", "stair", "escalator", "entrance")) l0 else l0.distinctBy { it.title }
    return l.sortedBy { it.title }.take(limit)
}

private fun fmtDistRu(m: Double): String = when {
    m < 10.0 -> "${m.toInt().coerceAtLeast(1)} м"
    m < 1000.0 -> "${(round(m / 5.0) * 5.0).toInt()} м"
    else -> {
        val tenths = ((m / 100.0).roundToInt()) / 10.0
        "$tenths км"
    }
}

private fun fmtMinRu(s: Double): String = "${round(s / 60.0).toInt().coerceAtLeast(1)} мин"

private fun pluralRu(n: Int, one: String, few: String, many: String): String {
    val m = n % 10
    val h = n % 100
    return when {
        m == 1 && h != 11 -> one
        m in 2..4 && (h < 10 || h >= 20) -> few
        else -> many
    }
}

private fun formatEtaClock(secondsFromNow: Double): String {
    val fmt = NSDateFormatter().apply {
        dateFormat = "HH:mm"
        locale = NSLocale("ru_RU")
    }
    return fmt.stringFromDate(NSDate.dateWithTimeIntervalSinceNow(secondsFromNow.coerceAtLeast(0.0)))
}

private fun compactTimeLabel(time: String): String {
    val clean = time.trim()
    if (clean.isEmpty()) return ""
    val afterComma = clean.substringAfter(", ", clean).trim()
    return afterComma.substringBefore("–").substringBefore("-").trim().ifBlank { afterComma }
}

private fun readHistory(): List<String> =
    NSUserDefaults.standardUserDefaults.stringForKey(NAV_PREF_HISTORY)
        ?.split('\n')
        ?.filter { it.isNotBlank() }
        ?: emptyList()

private fun saveHistory(p: IosPlace?) {
    if (p == null || p.kind == "point") return
    val updated = (listOf(p.title) + readHistory().filter { it != p.title }).take(10)
    NSUserDefaults.standardUserDefaults.setObject(updated.joinToString("\n"), forKey = NAV_PREF_HISTORY)
}

private fun readVoiceMode(): IosVoiceMode =
    runCatching {
        IosVoiceMode.valueOf(NSUserDefaults.standardUserDefaults.stringForKey(NAV_PREF_VOICE) ?: "ALL")
    }.getOrDefault(IosVoiceMode.ALL)

private fun saveVoiceMode(m: IosVoiceMode) {
    NSUserDefaults.standardUserDefaults.setObject(m.name, forKey = NAV_PREF_VOICE)
}

private fun readAccessible(): Boolean =
    NSUserDefaults.standardUserDefaults.boolForKey(NAV_PREF_ACCESSIBLE)

private fun saveAccessible(v: Boolean) {
    NSUserDefaults.standardUserDefaults.setBool(v, forKey = NAV_PREF_ACCESSIBLE)
}

// =========================================================================
// Interactive Viewport State (1:1 Viewport in Android MapData.kt)
// =========================================================================

private data class IosCam(val cx: Float, val cy: Float, val scale: Float, val rot: Float)

private class IosMapViewport {
    var cx: Float = 0f
    var cy: Float = 0f
    var scale: Float = 2f
    var rot: Float = 0f
    var w: Float = 1f
    var h: Float = 1f

    fun toScreen(x: Float, y: Float, out: FloatArray) {
        val c = cos(rot)
        val s = sin(rot)
        val dx = (x - cx) * scale
        val dy = -(y - cy) * scale
        out[0] = w / 2f + dx * c - dy * s
        out[1] = h / 2f + dx * s + dy * c
    }

    fun toWorld(sx: Float, sy: Float, out: FloatArray) {
        val c = cos(rot)
        val s = sin(rot)
        val ux = sx - w / 2f
        val uy = sy - h / 2f
        val dx = ux * c + uy * s
        val dy = -ux * s + uy * c
        out[0] = cx + dx / scale
        out[1] = cy - dy / scale
    }

    fun pan(dxs: Float, dys: Float) {
        val c = cos(rot)
        val s = sin(rot)
        val dx = dxs * c + dys * s
        val dy = -dxs * s + dys * c
        cx -= dx / scale
        cy += dy / scale
    }

    fun twoFinger(px: Float, py: Float, nx: Float, ny: Float, k: Float, da: Float) {
        val wp = FloatArray(2)
        toWorld(px, py, wp)
        scale = (scale * k).coerceIn(0.6f, 120f)
        rot += da
        val c = cos(rot)
        val s = sin(rot)
        val ux = nx - w / 2f
        val uy = ny - h / 2f
        val dx = ux * c + uy * s
        val dy = -ux * s + uy * c
        cx = wp[0] - dx / scale
        cy = wp[1] + dy / scale
    }

    fun camAt(wx: Float, wy: Float, targetScale: Float, targetRot: Float, sx: Float, sy: Float): IosCam {
        val t = IosMapViewport().apply {
            w = this@IosMapViewport.w
            h = this@IosMapViewport.h
            scale = targetScale
            rot = targetRot
            cx = wx
            cy = wy
        }
        t.pan(sx - w / 2f, sy - h / 2f)
        return IosCam(t.cx, t.cy, targetScale, targetRot)
    }

    fun fitCam(
        bb: DoubleArray,
        siteCx: Double,
        siteCy: Double,
        targetRot: Float,
        freeRect: Rect,
    ): IosCam {
        val c = abs(cos(targetRot))
        val sn = abs(sin(targetRot))
        val bw = (bb[2] - bb[0]).toFloat().coerceAtLeast(1f)
        val bh = (bb[3] - bb[1]).toFloat().coerceAtLeast(1f)
        val rw = c * bw + sn * bh
        val rh = sn * bw + c * bh
        val sc = (min(freeRect.width / rw, freeRect.height / rh) * 0.92f).coerceIn(0.4f, 40f)
        return camAt(
            wx = ((bb[0] + bb[2]) / 2.0 - siteCx).toFloat(),
            wy = ((bb[1] + bb[3]) / 2.0 - siteCy).toFloat(),
            targetScale = sc,
            targetRot = targetRot,
            sx = freeRect.center.x,
            sy = freeRect.center.y,
        )
    }
}

// =========================================================================
// Main Native iOS Floor-2 Navigator Composable
// =========================================================================

@Composable
internal fun IosFloor2NavigatorScreen(
    payload: IosNavigatorLaunchPayload,
    onExit: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val statusPad = WindowInsets.statusBars.asPaddingValues()
    val navPad = WindowInsets.navigationBars.asPaddingValues()

    // Core loaded site model (process-cached after first open)
    var site by remember { mutableStateOf(IosFloor2SiteCache.getOrNull()) }
    var loadError by remember { mutableStateOf<String?>(null) }

    // Navigation state
    var mode by remember { mutableStateOf(IosNavMode.BROWSE) }
    var fromPlace by remember { mutableStateOf<IosPlace?>(null) }
    var toPlace by remember { mutableStateOf<IosPlace?>(null) }
    var routes by remember { mutableStateOf<List<IosRoute>>(emptyList()) }
    var activeRouteIdx by remember { mutableIntStateOf(0) }
    var planMessage by remember { mutableStateOf("") }
    var planningBusy by remember { mutableStateOf(false) }
    var planSheetExpanded by remember { mutableStateOf(false) }
    var guideSheetExpanded by remember { mutableStateOf(false) }
    var guideStepIdx by remember { mutableIntStateOf(1) }

    // Overlays & sheets
    var searchOpen by remember { mutableStateOf(false) }
    var searchEditFrom by remember { mutableStateOf(false) }
    var searchAutoFocus by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    var askFinishOpen by remember { mutableStateOf(false) }
    var selectedPlaceCard by remember { mutableStateOf<IosPlace?>(null) }
    var selectedClosureCard by remember { mutableStateOf<IosAdminClosureVisual?>(null) }
    var toastText by remember { mutableStateOf<String?>(null) }

    // Preferences
    var voiceMode by remember { mutableStateOf(readVoiceMode()) }
    var accessible by remember { mutableStateOf(readAccessible()) }

    // Live server map config (read-only admin closures, POI overrides, masked zones)
    var activeClosures by remember { mutableStateOf<List<IosAdminClosureVisual>>(emptyList()) }
    var activeMaskedZones by remember { mutableStateOf<List<IosMaskedZoneVisual>>(emptyList()) }
    var activeLabels by remember { mutableStateOf(site?.geom?.pristineLabels.orEmpty()) }
    var activeSearchItems by remember { mutableStateOf(site?.pristineSearchItems.orEmpty()) }
    var serverPoiOverrides by remember { mutableStateOf<List<IosMapPoiOverride>>(emptyList()) }
    var poiOverridesByCanonicalId by remember { mutableStateOf<Map<String, IosMapPoiOverride>>(emptyMap()) }
    var serverCenterX by remember { mutableStateOf(MapVenueData.CENTER_X) }
    var serverCenterY by remember { mutableStateOf(MapVenueData.CENTER_Y) }
    var appliedClosureSignature by remember { mutableStateOf<String?>(null) }
    var appliedMapRevision by remember { mutableStateOf<String?>(null) }
    var lastSyncAtMs by remember { mutableStateOf(0L) }
    var resumeSyncSeq by remember { mutableIntStateOf(0) }
    var syncGeneration by remember { mutableIntStateOf(0) }
    var handledPayloadSeq by remember { mutableIntStateOf(-1) }

    // Viewport & animation jobs
    val vp = remember { IosMapViewport() }
    var renderTick by remember { mutableIntStateOf(0) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var initialFitted by remember { mutableStateOf(false) }
    var camAnimJob by remember { mutableStateOf<Job?>(null) }
    var flingJob by remember { mutableStateOf<Job?>(null) }
    var planJob by remember { mutableStateOf<Job?>(null) }
    var toastJob by remember { mutableStateOf<Job?>(null) }
    var camGoal by remember { mutableStateOf<IosCam?>(null) }

    val suggestions: List<UpcomingRouteSuggestion> = payload.request.suggestions

    fun showToast(msg: String) {
        toastJob?.cancel()
        toastText = msg
        toastJob = scope.launch {
            delay(2800L)
            toastText = null
        }
    }

    fun stopMotion() {
        camAnimJob?.cancel()
        camAnimJob = null
        camGoal = null
        flingJob?.cancel()
        flingJob = null
    }

    fun freeRect(): Rect {
        val w = vp.w.coerceAtLeast(1f)
        val h = vp.h.coerceAtLeast(1f)
        val dpPx = density.density
        val topInset = (statusPad.calculateTopPadding().value + 56f) * dpPx
        val bottomInset = navPad.calculateBottomPadding().value * dpPx
        val left = 16f * dpPx
        val right = (w - 76f * dpPx).coerceAtLeast(left + 80f * dpPx)
        val top = topInset + 52f * dpPx
        val bottomPanelH = when (mode) {
            IosNavMode.BROWSE -> 152f * dpPx
            IosNavMode.PLAN -> 270f * dpPx
            IosNavMode.GUIDE -> 118f * dpPx
        }
        val bottom = (h - bottomInset - bottomPanelH).coerceAtLeast(top + 120f * dpPx)
        return Rect(left, top, right, bottom)
    }

    fun animateCamTo(goal: IosCam, durationMs: Long = 420L) {
        stopMotion()
        val f0 = IosCam(vp.cx, vp.cy, vp.scale, vp.rot)
        val dRot = wrapAngle((goal.rot - f0.rot).toDouble()).toFloat()
        val lk = ln((goal.scale / f0.scale).coerceIn(0.01f, 100f))
        camGoal = goal
        camAnimJob = scope.launch {
            val startNanos = withFrameNanos { it }
            val durNanos = durationMs * 1_000_000.0
            while (true) {
                val now = withFrameNanos { it }
                val rawT = ((now - startNanos) / durNanos).coerceIn(0.0, 1.0)
                // Standard decelerate cubic ease-out
                val inv = 1.0 - rawT
                val t = (1.0 - inv * inv * inv).toFloat()
                vp.cx = f0.cx + (goal.cx - f0.cx) * t
                vp.cy = f0.cy + (goal.cy - f0.cy) * t
                vp.scale = (f0.scale * exp(lk * t)).coerceIn(0.4f, 160f)
                vp.rot = f0.rot + dRot * t
                renderTick++
                if (rawT >= 1.0) break
            }
            camGoal = null
        }
    }

    fun startFling(vx0: Float, vy0: Float) {
        flingJob?.cancel()
        flingJob = scope.launch {
            var vx = vx0
            var vy = vy0
            var lastNanos = withFrameNanos { it }
            while (hypot(vx, vy) >= 25f) {
                val now = withFrameNanos { it }
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = now
                val k = exp(-4.5f * dt)
                val f = (1f - k) / 4.5f
                vp.pan(vx * f, vy * f)
                vx *= k
                vy *= k
                renderTick++
            }
        }
    }

    fun focusOn(x: Double, y: Double, targetScale: Float? = null) {
        val s = site ?: return
        val fr = freeRect()
        animateCamTo(
            vp.camAt(
                wx = (x - s.cx).toFloat(),
                wy = (y - s.cy).toFloat(),
                targetScale = targetScale ?: max(vp.scale, 6f),
                targetRot = vp.rot,
                sx = fr.center.x,
                sy = fr.center.y,
            ),
        )
    }

    fun fitRoute(r: IosRoute) {
        val s = site ?: return
        if (r.xs.isEmpty()) return
        val bb = doubleArrayOf(
            r.xs.min() - 10.0,
            r.ys.min() - 10.0,
            r.xs.max() + 10.0,
            r.ys.max() + 10.0,
        )
        animateCamTo(vp.fitCam(bb, s.cx, s.cy, s.northRot, freeRect()), 520L)
    }

    fun zoomBy(factor: Float) {
        val base = camGoal ?: IosCam(vp.cx, vp.cy, vp.scale, vp.rot)
        animateCamTo(
            IosCam(
                cx = base.cx,
                cy = base.cy,
                scale = (base.scale * factor).coerceIn(0.4f, 160f),
                rot = base.rot,
            ),
            260L,
        )
    }

    fun overrideDisplayTitle(ov: IosMapPoiOverride): String {
        val canonical = MapVenueData.canonicalId(ov.poiId)
        val zone = MapVenueData.zoneById(canonical)
        val preferred = ov.name.ifBlank { ov.shortName.ifBlank { ov.poiId } }
        if (zone?.category == "stand" && zone.number != null && !preferred.contains("стенд", ignoreCase = true)) {
            return "Стенд ${zone.number} · $preferred"
        }
        return preferred
    }

    fun overrideSubtitle(ov: IosMapPoiOverride): String =
        if (ov.description.isNotBlank()) "2 этаж · ${ov.description}" else "2 этаж"

    fun searchCatForOverride(ov: IosMapPoiOverride): String = when (ov.category) {
        "hall" -> "hall"
        "partner", "meet", "partnering" -> "meet"
        "entrance" -> "entrance"
        "food", "coffee", "cafe" -> "food"
        "wc", "toilet" -> "wc"
        "escalator" -> "escalator"
        "lift" -> "lift"
        "stair" -> "stair"
        else -> IosCategories.of(ov.name).ifEmpty { "home" }
    }

    fun placeFromOverride(s: IosFloor2Site, ov: IosMapPoiOverride, cx: Double = serverCenterX, cy: Double = serverCenterY): IosPlace? {
        if (ov.hidden) return null
        val absX = ov.x + cx
        val absY = ov.y + cy
        val targetRow = s.row(absY)
        val targetCol = s.col(absX)
        val baseMeta = MapVenueData.poiMetaById(MapVenueData.canonicalId(ov.poiId))
        var cell = if (baseMeta != null && baseMeta.roomId != 0 && baseMeta.roomId != 1108 &&
            hypot(absX - baseMeta.absX, absY - baseMeta.absY) < 2.0
        ) {
            s.snap(targetRow, targetCol, 35, baseMeta.roomId)
        } else {
            -1
        }
        if (cell < 0) cell = s.snap(targetRow, targetCol, 45)
        if (cell < 0) cell = s.snap(targetRow, targetCol, 120)
        if (cell < 0) return null
        val sx = s.xOf(cell % s.cols)
        val sy = s.yOf(cell / s.cols)
        return IosPlace(
            kind = "room",
            title = overrideDisplayTitle(ov),
            sub = overrideSubtitle(ov),
            floor = FLOOR_2,
            x = sx,
            y = sy,
            goals = listOf(cell),
            roomId = s.roomIdAt(sx, sy),
        )
    }

    fun snapMetaFallback(s: IosFloor2Site, canonicalId: String): IosPlace? {
        val meta = MapVenueData.poiMetaById(canonicalId) ?: return null
        val zone = MapVenueData.zoneById(canonicalId)
        val targetRow = s.row(meta.absY)
        val targetCol = s.col(meta.absX)
        var cell = if (meta.roomId != 0 && meta.roomId != 1108) {
            s.snap(targetRow, targetCol, 35, meta.roomId)
        } else {
            -1
        }
        if (cell < 0) cell = s.snap(targetRow, targetCol, 45)
        if (cell < 0) cell = s.snap(targetRow, targetCol, 120)
        if (cell < 0) return null
        val sx = s.xOf(cell % s.cols)
        val sy = s.yOf(cell / s.cols)
        val title = when {
            zone?.category == "stand" && zone.number != null -> "Стенд ${zone.number} · ${meta.shortName}"
            meta.shortName.isNotBlank() -> meta.shortName
            else -> zone?.name ?: canonicalId
        }
        val sub = "2 этаж" + if (meta.subtitle.isNotBlank()) " · ${meta.subtitle}" else ""
        return IosPlace(
            kind = "room",
            title = title,
            sub = sub,
            floor = FLOOR_2,
            x = sx,
            y = sy,
            goals = listOf(cell),
            roomId = meta.roomId,
        )
    }

    fun placeFromMeta(s: IosFloor2Site, canonicalId: String): IosPlace? {
        poiOverridesByCanonicalId[canonicalId]?.let { ov ->
            return if (ov.hidden) null else placeFromOverride(s, ov)
        }
        return snapMetaFallback(s, canonicalId)
    }

    fun ensurePlaceGoals(s: IosFloor2Site, p: IosPlace): IosPlace {
        if (p.goals.isNotEmpty()) return p
        val targetRow = s.row(p.y)
        val targetCol = s.col(p.x)
        var cell = if (p.roomId != 0 && p.roomId != 1108) {
            s.snap(targetRow, targetCol, 35, p.roomId)
        } else {
            -1
        }
        if (cell < 0) cell = s.snap(targetRow, targetCol, 45)
        if (cell < 0) cell = s.snap(targetRow, targetCol, 120)
        if (cell < 0) return p
        val sx = s.xOf(cell % s.cols)
        val sy = s.yOf(cell / s.cols)
        return p.copy(
            x = sx,
            y = sy,
            goals = listOf(cell),
            roomId = if (p.roomId != 0) p.roomId else s.roomIdAt(sx, sy),
        )
    }

    fun placeForPoiId(s: IosFloor2Site, raw: String): IosPlace? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        val canonical = MapVenueData.canonicalId(clean)
        val directOv = poiOverridesByCanonicalId[clean] ?: poiOverridesByCanonicalId[canonical]
        if (directOv != null) {
            return if (directOv.hidden) null else placeFromOverride(s, directOv)
        }
        val directMeta = MapVenueData.poiMetaById(canonical)
            ?: MapVenueData.zoneById(clean)?.let { MapVenueData.poiMetaById(it.id) }
        if (directMeta != null) return placeFromMeta(s, directMeta.id)
        querySearchItems(activeSearchItems, clean, limit = 1).firstOrNull()?.let { return ensurePlaceGoals(s, it.mk()) }
        val resolvedId = MapVenueData.resolvePoiForVenue(clean)
        return placeFromMeta(s, resolvedId)
    }

    fun defaultEntranceFor(s: IosFloor2Site, dest: IosPlace): IosPlace? {
        val e1 = placeForPoiId(s, MapVenueData.ENTRANCE_1_ID)?.let { ensurePlaceGoals(s, it) }
            ?: snapMetaFallback(s, MapVenueData.ENTRANCE_1_ID)
        val e2 = placeForPoiId(s, MapVenueData.ENTRANCE_2_ID)?.let { ensurePlaceGoals(s, it) }
            ?: snapMetaFallback(s, MapVenueData.ENTRANCE_2_ID)
        val normDest = normSearch(dest.title)
        val isEntrance1 = normDest == "вход № 1" ||
            normDest == "вход №1" ||
            normDest == "вход 1" ||
            normDest.startsWith("вход № 1 ") ||
            normDest.startsWith("вход №1 ") ||
            normDest.startsWith("вход 1 ")
        val tooCloseToE1 = e1 != null && hypot(dest.x - e1.x, dest.y - e1.y) < 3.5
        return if (isEntrance1 || tooCloseToE1) (e2 ?: e1) else (e1 ?: e2)
    }

    fun triggerPlan(fromP: IosPlace?, toP: IosPlace?, fitAfter: Boolean = true) {
        val s = site ?: return
        planJob?.cancel()
        val resolvedTo = toP?.let { ensurePlaceGoals(s, it) }
        val resolvedFrom = (fromP ?: resolvedTo?.let { defaultEntranceFor(s, it) })?.let { ensurePlaceGoals(s, it) }
        fromPlace = resolvedFrom
        toPlace = resolvedTo
        routes = emptyList()
        activeRouteIdx = 0
        planSheetExpanded = false
        mode = IosNavMode.PLAN

        when {
            resolvedTo == null -> {
                planningBusy = false
                planMessage = "Выберите, куда идти: поиск или точка на карте → «Сюда»"
                return
            }
            resolvedFrom == null -> {
                planningBusy = false
                planMessage = "Укажите, откуда идти: поиск или точка на карте → «Отсюда»"
                focusOn(resolvedTo.x, resolvedTo.y)
                return
            }
        }

        planningBusy = true
        planMessage = "Строим маршрут…"
        planJob = scope.launch {
            val computed = withContext(Dispatchers.Default) {
                runCatching { IosFloor2Planner.plan(s, resolvedFrom, resolvedTo) }.getOrDefault(emptyList())
            }
            planningBusy = false
            if (mode != IosNavMode.PLAN) return@launch
            if (computed.isEmpty()) {
                planMessage = "Маршрут не найден (проход перекрыт)"
                routes = emptyList()
                return@launch
            }
            planMessage = ""
            routes = computed
            activeRouteIdx = 0
            renderTick++
            if (fitAfter && vp.w > 1f) {
                fitRoute(computed[0])
            }
        }
    }

    fun setDestination(dest: IosPlace) {
        val s = site ?: return
        selectedPlaceCard = null
        selectedClosureCard = null
        saveHistory(dest)
        val start = fromPlace ?: defaultEntranceFor(s, dest)
        triggerPlan(start, dest)
    }

    fun setOrigin(origin: IosPlace) {
        selectedPlaceCard = null
        selectedClosureCard = null
        triggerPlan(origin, toPlace)
    }

    fun routeToPoi(rawPoiId: String) {
        val s = site ?: return
        val dest = placeForPoiId(s, rawPoiId) ?: run {
            showToast("Точка «$rawPoiId» не найдена на 2 этаже")
            return
        }
        searchOpen = false
        selectedPlaceCard = null
        selectedClosureCard = null
        val start = fromPlace ?: defaultEntranceFor(s, dest)
        triggerPlan(start, dest)
    }

    fun startGuidance() {
        val r = routes.getOrNull(activeRouteIdx) ?: return
        mode = IosNavMode.GUIDE
        guideSheetExpanded = false
        val firstNonStart = r.maneuvers.indexOfFirst { it.type != IosMType.START }
        guideStepIdx = if (firstNonStart >= 0) firstNonStart else 0
        saveHistory(toPlace)
        fitRoute(r)
        renderTick++
    }

    fun stopGuidance() {
        val s = site
        mode = IosNavMode.BROWSE
        askFinishOpen = false
        guideSheetExpanded = false
        planSheetExpanded = false
        planJob?.cancel()
        routes = emptyList()
        activeRouteIdx = 0
        fromPlace = null
        toPlace = null
        if (s != null) {
            animateCamTo(IosCam(vp.cx, vp.cy, vp.scale, s.northRot), 380L)
        }
        renderTick++
    }

    fun closePlan() {
        planJob?.cancel()
        mode = IosNavMode.BROWSE
        planSheetExpanded = false
        routes = emptyList()
        activeRouteIdx = 0
        fromPlace = null
        toPlace = null
        planMessage = ""
        planningBusy = false
        renderTick++
    }

    fun rebuildSearchAndLabelsForOverrides(
        s: IosFloor2Site,
        overrides: List<IosMapPoiOverride>,
        cx: Double,
        cy: Double,
    ) {
        val floor2Overrides = overrides.filter { it.floor == FLOOR_2 }
        serverPoiOverrides = floor2Overrides
        val byCanonical = HashMap<String, IosMapPoiOverride>(floor2Overrides.size * 2)
        for (ov in floor2Overrides) {
            byCanonical[ov.poiId] = ov
            byCanonical[MapVenueData.canonicalId(ov.poiId)] = ov
        }
        poiOverridesByCanonicalId = byCanonical

        // 1. Rebuild search index cleanly from pristine baseline + live overrides
        val overriddenCanonicalIds = HashSet<String>(floor2Overrides.size * 2)
        for (ov in floor2Overrides) {
            overriddenCanonicalIds.add(ov.poiId)
            overriddenCanonicalIds.add(MapVenueData.canonicalId(ov.poiId))
        }
        val suppressedMetas = floor2Overrides.mapNotNull { ov ->
            MapVenueData.poiMetaById(MapVenueData.canonicalId(ov.poiId))
        }
        val suppressedNorms = HashSet<String>()
        for (meta in suppressedMetas) {
            suppressedNorms.add(normSearch(meta.shortName))
            MapVenueData.zoneById(meta.id)?.let { z ->
                suppressedNorms.add(normSearch(z.name))
                if (z.category == "stand" && z.number != null) {
                    suppressedNorms.add(normSearch("Стенд ${z.number} · ${meta.shortName}"))
                }
            }
            if (meta.roomId != 0 && meta.roomId != 1108) {
                s.rooms[meta.roomId]?.let { r -> suppressedNorms.add(normSearch(s.roomTitle(r))) }
            }
        }

        val rebuiltSearch = ArrayList<IosSearchItem>(s.pristineSearchItems.size + floor2Overrides.size)
        for (item in s.pristineSearchItems) {
            val itemNorm = normSearch(item.title)
            val replaced = item.rank > 0 && when {
                item.poiId != null -> item.poiId in overriddenCanonicalIds
                else -> itemNorm in suppressedNorms ||
                    suppressedMetas.any { m -> hypot(item.x - m.absX, item.y - m.absY) < 2.2 }
            }
            if (!replaced) rebuiltSearch.add(item)
        }
        for (ov in floor2Overrides) {
            if (ov.hidden) continue
            val ax = ov.x + cx
            val ay = ov.y + cy
            val title = overrideDisplayTitle(ov)
            val sub = overrideSubtitle(ov)
            val canonicalOvId = MapVenueData.canonicalId(ov.poiId)
            val zone = MapVenueData.zoneById(canonicalOvId)
            val catHint = when (ov.category) {
                "hall" -> "зал конференц"
                "booth", "stand" -> "стенд выставка"
                "partner", "meet" -> "партнеринг встречи"
                "food", "cafe", "coffee" -> "кофе кафе питание"
                "wc", "toilet" -> "туалет санузел"
                "entrance" -> "вход выход"
                else -> "сервис"
            }
            val key = normSearch(
                buildList {
                    add(ov.name)
                    if (ov.shortName.isNotBlank()) add(ov.shortName)
                    if (ov.description.isNotBlank()) add(ov.description)
                    add(ov.poiId)
                    ov.hallNum?.let { add("зал $it $it") }
                    zone?.number?.let { add("стенд $it $it") }
                    add(catHint)
                }.joinToString(" "),
            )
            val ovCopy = ov
            rebuiltSearch.add(
                IosSearchItem(
                    title = title,
                    sub = sub,
                    key = key,
                    rank = 1,
                    floor = FLOOR_2,
                    x = ax,
                    y = ay,
                    cat = searchCatForOverride(ovCopy),
                    service = false,
                    poiId = canonicalOvId,
                ) {
                    placeFromOverride(s, ovCopy, cx, cy)
                        ?: IosPlace("room", title, sub, FLOOR_2, ax, ay, emptyList())
                },
            )
        }
        activeSearchItems = rebuiltSearch

        // 2. Rebuild Floor-2 map labels from pristine snapshot
        val overriddenByBase = HashMap<String, Pair<Floor2PoiMeta, IosMapPoiOverride>>()
        val customOverrides = ArrayList<IosMapPoiOverride>()
        for (ov in floor2Overrides) {
            val meta = MapVenueData.poiMetaById(MapVenueData.canonicalId(ov.poiId))
            if (meta != null) overriddenByBase[meta.id] = meta to ov
            else if (!ov.hidden) customOverrides.add(ov)
        }

        val updatedLabels = ArrayList<IosMapLabel>(s.geom.pristineLabels.size + customOverrides.size)
        val matchedBaseIds = HashSet<String>()
        for (orig in s.geom.pristineLabels) {
            // Identify the exact canonical POI that owns this pristine label (disambiguating
            // colocated POIs like entrance-1 vs registration by label text and priority) before
            // applying any override so overriding registration never corrupts "Вход № 1".
            val nearbyMetas = MapVenueData.allPoiMeta.filter { meta ->
                hypot((orig.x - meta.localX).toDouble(), (orig.y - meta.localY).toDouble()) < 0.6
            }
            val ownerMeta = when {
                nearbyMetas.isEmpty() -> null
                nearbyMetas.size == 1 -> nearbyMetas.first()
                else -> {
                    val origNorm = normSearch(orig.text)
                    nearbyMetas.firstOrNull { meta ->
                        val z = MapVenueData.zoneById(meta.id)
                        val candidates = buildList {
                            add(normSearch(meta.shortName))
                            if (z != null) {
                                add(normSearch(z.name))
                                z.aliases.forEach { add(normSearch(it)) }
                            }
                        }.filter { it.isNotEmpty() }
                        candidates.any { c -> origNorm == c || origNorm.contains(c) || c.contains(origNorm) }
                    } ?: nearbyMetas.maxByOrNull { it.priority }
                }
            }
            val match = ownerMeta?.let { overriddenByBase[it.id] }
            if (match == null) {
                updatedLabels.add(orig)
                continue
            }
            val (meta, ov) = match
            matchedBaseIds.add(meta.id)
            if (ov.hidden) continue
            val labelText = ov.shortName.ifBlank { ov.name }
            val labelName = if (ov.shortName.isNotBlank() && ov.name != ov.shortName) ov.name else ""
            updatedLabels.add(IosMapLabel(ov.x.toFloat(), ov.y.toFloat(), labelText, labelName, orig.prio))
        }
        for ((metaId, pair) in overriddenByBase) {
            val (_, ov) = pair
            if (metaId in matchedBaseIds || ov.hidden) continue
            val prio = if (ov.category == "hall" || ov.category == "entrance") 2 else 1
            updatedLabels.add(IosMapLabel(ov.x.toFloat(), ov.y.toFloat(), ov.shortName.ifBlank { ov.name }, "", prio))
        }
        for (ov in customOverrides) {
            val prio = if (ov.category == "hall" || ov.category == "entrance") 2 else 1
            updatedLabels.add(IosMapLabel(ov.x.toFloat(), ov.y.toFloat(), ov.shortName.ifBlank { ov.name }, "", prio))
        }
        updatedLabels.sortByDescending { it.prio }
        activeLabels = updatedLabels
    }

    fun applyServerMapConfig(s: IosFloor2Site, cfg: IosMapConfig) {
        val cx = cfg.centerX ?: s.cx
        val cy = cfg.centerY ?: s.cy
        serverCenterX = cx
        serverCenterY = cy

        val floorClosures = cfg.closures.filter { it.active && it.floor == FLOOR_2 }
        val floorMasked = cfg.maskedZones.filter { it.active && it.floor == FLOOR_2 && it.polygon.size >= 3 }

        val newSig = buildString {
            for (c in floorClosures) {
                append(c.id).append('|').append(c.kind).append('|')
                    .append(c.x).append(',').append(c.y).append(',').append(c.radiusM)
                    .append('|').append(c.polygon).append(';')
            }
            append("#M:")
            for (m in floorMasked) {
                append(m.id).append('|').append(m.polygon).append(';')
            }
        }
        val prevSig = appliedClosureSignature
        val closuresChanged = (prevSig != null && prevSig != newSig) ||
            (prevSig == null && (floorClosures.isNotEmpty() || floorMasked.isNotEmpty()))

        // Cancel in-flight A* search & rebuild blocked cells cleanly
        s.router.gen++
        s.router.clearBlocked()

        val visuals = ArrayList<IosAdminClosureVisual>(floorClosures.size)
        for (sc in floorClosures) {
            val title = sc.title.ifBlank { "Перекрытие организатора" }
            if (sc.kind == "polygon" && sc.polygon.size >= 3) {
                val absPoly = sc.polygon.map { (lx, ly) -> (lx + cx) to (ly + cy) }
                s.router.blockPolygon(absPoly)
                val markers = polygonClosureMarkers(absPoly)
                visuals.add(
                    IosAdminClosureVisual(
                        serverId = sc.id,
                        title = title,
                        reason = sc.reason,
                        floor = sc.floor,
                        kind = sc.kind,
                        absPolygon = absPoly,
                        badgePointsAbs = markers,
                    ),
                )
            } else if (sc.x != null && sc.y != null && sc.x.isFinite() && sc.y.isFinite()) {
                val ax = sc.x + cx
                val ay = sc.y + cy
                val rad = sc.radiusM.coerceIn(0.5, 60.0)
                s.router.blockDisc(ax, ay, rad)
                visuals.add(
                    IosAdminClosureVisual(
                        serverId = sc.id,
                        title = title,
                        reason = sc.reason,
                        floor = sc.floor,
                        kind = sc.kind,
                        circleCenterAbs = ax to ay,
                        radiusM = rad,
                        badgePointsAbs = listOf(Triple(ax, ay, rad)),
                    ),
                )
            }
        }

        val maskedVisuals = ArrayList<IosMaskedZoneVisual>(floorMasked.size)
        for (mz in floorMasked) {
            val absPoly = mz.polygon.map { (lx, ly) -> (lx + cx) to (ly + cy) }
            s.router.blockPolygon(absPoly)
            maskedVisuals.add(IosMaskedZoneVisual(mz.id, mz.label, absPoly))
        }

        activeClosures = visuals
        activeMaskedZones = maskedVisuals
        appliedClosureSignature = newSig
        if (cfg.revision.isNotBlank()) appliedMapRevision = cfg.revision
        rebuildSearchAndLabelsForOverrides(s, cfg.poisOverride, cx, cy)
        renderTick++

        if (closuresChanged) {
            when (mode) {
                IosNavMode.PLAN -> if (toPlace != null) triggerPlan(fromPlace, toPlace, fitAfter = false)
                IosNavMode.GUIDE -> {
                    val curRoute = routes.getOrNull(activeRouteIdx)
                    val a = fromPlace
                    val z = toPlace
                    if (curRoute != null && a != null && z != null && s.router.routeTouchesBlocked(curRoute.states)) {
                        scope.launch {
                            val replanned = withContext(Dispatchers.Default) {
                                runCatching { IosFloor2Planner.plan(s, a, z) }.getOrDefault(emptyList())
                            }
                            val nr = replanned.firstOrNull() ?: return@launch
                            if (mode == IosNavMode.GUIDE) {
                                routes = listOf(nr)
                                activeRouteIdx = 0
                                val firstNonStart = nr.maneuvers.indexOfFirst { it.type != IosMType.START }
                                guideStepIdx = if (firstNonStart >= 0) firstNonStart else 0
                                renderTick++
                                showToast("Маршрут перестроен в обход перекрытия")
                            }
                        }
                    }
                }
                IosNavMode.BROWSE -> {}
            }
        }
    }

    fun onMapTap(absX: Double, absY: Double, isLong: Boolean) {
        val s = site ?: return
        if (mode == IosNavMode.GUIDE && !isLong) return
        if (activeMaskedZones.any { mz -> mz.absPolygon.size >= 3 && pointInPolygon(absX, absY, mz.absPolygon) }) {
            selectedPlaceCard = null
            selectedClosureCard = null
            return
        }

        val roomId = s.roomIdAt(absX, absY)
        val roomObj = s.rooms[roomId]

        var nearestDist = 7.5
        var nearestPriority = Int.MIN_VALUE
        var nearestPlace: IosPlace? = null
        for (ov in serverPoiOverrides) {
            if (ov.hidden) continue
            val d = hypot(ov.x + serverCenterX - absX, ov.y + serverCenterY - absY)
            if (d < nearestDist - 1e-6) {
                nearestDist = d
                nearestPriority = Int.MAX_VALUE
                nearestPlace = placeFromOverride(s, ov)
            }
        }
        for (meta in MapVenueData.allPoiMeta) {
            if (poiOverridesByCanonicalId[meta.id] != null) continue
            val d = hypot(meta.visualAbsX - absX, meta.visualAbsY - absY)
            if (d < nearestDist - 1e-6 || (abs(d - nearestDist) <= 1e-6 && meta.priority > nearestPriority)) {
                nearestDist = d
                nearestPriority = meta.priority
                nearestPlace = placeFromMeta(s, meta.id)
            }
        }

        val roomZone = if (roomId != 0 && roomId != 1108) MapVenueData.poiByRoomId(roomId) else null
        val roomOverride = roomZone?.let { poiOverridesByCanonicalId[it.id] }
        val roomPlace = when {
            roomZone == null -> null
            roomOverride?.hidden == true -> null
            roomOverride != null -> placeFromOverride(s, roomOverride)
            else -> placeFromMeta(s, roomZone.id)
        }

        if (!isLong && roomObj == null && nearestPlace == null && roomPlace == null) {
            selectedPlaceCard = null
            selectedClosureCard = null
            return
        }
        val conn = s.connNear(absX, absY, 3.0)
        val place = when {
            nearestPlace != null && nearestDist <= 4.5 -> nearestPlace
            roomPlace != null -> roomPlace
            nearestPlace != null -> nearestPlace
            conn != null -> s.placeFromConn(conn)
            else -> s.placeFromPoint(absX, absY)
        } ?: return
        selectedClosureCard = null
        selectedPlaceCard = place
    }

    // 1. Load Floor-2 binary & JSON assets off main thread
    LaunchedEffect(Unit) {
        if (site == null) {
            val loaded = withContext(Dispatchers.Default) {
                runCatching { IosFloor2SiteCache.load() }
            }
            loaded.onSuccess { s ->
                site = s
                serverCenterX = s.cx
                serverCenterY = s.cy
                activeLabels = s.geom.pristineLabels
                activeSearchItems = s.pristineSearchItems
                // Apply cached server map config immediately if available
                IosMapConfigFetcher.loadCached(payload.resolvedApiBaseUrl)?.let { cached ->
                    applyServerMapConfig(s, cached)
                }
            }.onFailure { err ->
                loadError = err.message ?: err.toString()
            }
        } else {
            val s = site!!
            serverCenterX = s.cx
            serverCenterY = s.cy
            if (activeLabels.isEmpty()) activeLabels = s.geom.pristineLabels
            if (activeSearchItems.isEmpty()) activeSearchItems = s.pristineSearchItems
            val cached = IosMapConfigFetcher.loadCached(payload.resolvedApiBaseUrl)
            if (cached != null) {
                applyServerMapConfig(s, cached)
            } else {
                s.router.clearBlocked()
            }
        }
    }

    // Trigger throttled re-sync when app returns to foreground while map is open
    DisposableEffect(Unit) {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = null,
        ) { _ ->
            resumeSyncSeq++
        }
        onDispose {
            NSNotificationCenter.defaultCenter.removeObserver(observer)
        }
    }

    // 2. Fetch live Admin map config via NSURLSession (`GET /api/v1/map/config?floor=2`) with `If-None-Match`
    LaunchedEffect(site, payload.resolvedApiBaseUrl, payload.sequence, resumeSyncSeq) {
        val s = site ?: return@LaunchedEffect
        val now = nowMs()
        if (lastSyncAtMs > 0L && now - lastSyncAtMs < RESUME_SYNC_MIN_INTERVAL_MS && appliedClosureSignature != null) {
            return@LaunchedEffect
        }
        lastSyncAtMs = now
        val gen = ++syncGeneration
        val result = IosMapConfigFetcher.fetchMapConfig(
            baseUrl = payload.resolvedApiBaseUrl,
            floor = FLOOR_2,
            cachedRevision = appliedMapRevision,
        )
        val live = result.config
        if (live != null && gen == syncGeneration) {
            applyServerMapConfig(s, live)
        } else if (result.notModified && appliedClosureSignature == null && gen == syncGeneration) {
            IosMapConfigFetcher.loadCached(payload.resolvedApiBaseUrl)?.let { cached ->
                applyServerMapConfig(s, cached)
            }
        }
    }

    // 3. Initial camera fit once both site and canvas dimensions are ready
    LaunchedEffect(site, canvasSize) {
        val s = site ?: return@LaunchedEffect
        if (canvasSize.width <= 0 || canvasSize.height <= 0) return@LaunchedEffect
        vp.w = canvasSize.width.toFloat()
        vp.h = canvasSize.height.toFloat()
        if (!initialFitted) {
            initialFitted = true
            val initial = vp.fitCam(s.footprint, s.cx, s.cy, s.northRot, freeRect())
            vp.cx = initial.cx
            vp.cy = initial.cy
            vp.scale = initial.scale
            vp.rot = initial.rot
            renderTick++
        }
    }

    // 4. Handle incoming launch request (`destPoiId` / `focusPoiId`) once site & viewport are ready
    LaunchedEffect(site, initialFitted, payload.sequence) {
        val s = site ?: return@LaunchedEffect
        if (!initialFitted || handledPayloadSeq == payload.sequence) return@LaunchedEffect
        handledPayloadSeq = payload.sequence
        val dest = payload.request.destPoiId?.trim()?.takeIf { it.isNotEmpty() }
        val focus = payload.request.focusPoiId?.trim()?.takeIf { it.isNotEmpty() }
        when {
            dest != null -> routeToPoi(dest)
            focus != null -> {
                val p = placeForPoiId(s, focus)
                if (p != null) {
                    focusOn(p.x, p.y, 7.5f)
                    selectedClosureCard = null
                    selectedPlaceCard = p
                }
            }
        }
    }

    // Back handler support for iOS interactive gesture / dispatcher
    PlatformBackHandler(enabled = true) {
        when {
            askFinishOpen -> askFinishOpen = false
            settingsOpen -> settingsOpen = false
            selectedPlaceCard != null -> selectedPlaceCard = null
            selectedClosureCard != null -> selectedClosureCard = null
            searchOpen -> searchOpen = false
            mode == IosNavMode.GUIDE -> if (guideSheetExpanded) guideSheetExpanded = false else askFinishOpen = true
            mode == IosNavMode.PLAN -> if (planSheetExpanded) planSheetExpanded = false else closePlan()
            else -> onExit()
        }
    }

    val topSafeDp = statusPad.calculateTopPadding()
    val bottomSafeDp = navPad.calculateBottomPadding()

    // =========================================================================
    // Root Full-Screen Layout
    // =========================================================================
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(IosYa.MAP_BG),
    ) {
        val loadedSite = site
        if (loadedSite != null) {
            // 1. Native Skia Vector Floor-2 Map + Interactive Overlay Canvas
            IosFloor2MapCanvas(
                site = loadedSite,
                vp = vp,
                renderTick = renderTick,
                labels = activeLabels,
                closures = activeClosures,
                maskedZones = activeMaskedZones,
                routes = routes,
                activeRouteIdx = activeRouteIdx,
                guiding = mode == IosNavMode.GUIDE,
                guideProgressM = if (mode == IosNavMode.GUIDE) {
                    val r = routes.getOrNull(activeRouteIdx)
                    val m = r?.maneuvers?.getOrNull(guideStepIdx)
                    if (m != null && guideStepIdx > 1) {
                        r.maneuvers.getOrNull(guideStepIdx - 1)?.s ?: 0.0
                    } else {
                        0.0
                    }
                } else {
                    -1.0
                },
                startPlace = fromPlace,
                goalPlace = toPlace,
                onCanvasSized = { sz ->
                    canvasSize = sz
                    if (sz.width > 0 && sz.height > 0) {
                        vp.w = sz.width.toFloat()
                        vp.h = sz.height.toFloat()
                        renderTick++
                    }
                },
                onTouchDown = { stopMotion() },
                onViewChanged = { renderTick++ },
                onFling = { vx, vy -> startFling(vx, vy) },
                onTapClosure = { c ->
                    selectedPlaceCard = null
                    selectedClosureCard = c
                },
                onTapAltRoute = { idx ->
                    if (mode == IosNavMode.PLAN && idx in routes.indices) {
                        activeRouteIdx = idx
                        renderTick++
                    }
                },
                onTapWorld = { ax, ay -> onMapTap(ax, ay, isLong = false) },
                onLongPressWorld = { ax, ay -> onMapTap(ax, ay, isLong = true) },
            )

            // 2. Top-center slim contextual enrolled-event route pill (BROWSE mode)
            if (mode == IosNavMode.BROWSE) {
                val topSuggestion = suggestions.firstOrNull()
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topSafeDp + 62.dp, start = 76.dp, end = 76.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xF0FFFFFF),
                        shadowElevation = 2.dp,
                        modifier = Modifier.clickable {
                            if (topSuggestion != null) {
                                routeToPoi(topSuggestion.poiId)
                            } else {
                                settingsOpen = true
                            }
                        },
                    ) {
                        if (topSuggestion != null) {
                            val timePart = compactTimeLabel(topSuggestion.timeLabel)
                            val titleClean = if (topSuggestion.title.length > 30) {
                                topSuggestion.title.take(29).trimEnd() + "…"
                            } else {
                                topSuggestion.title
                            }
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = IosYa.TEXT2)) {
                                        append("Вы записаны: ")
                                    }
                                    withStyle(SpanStyle(color = IosYa.TEXT, fontWeight = FontWeight.Bold)) {
                                        if (timePart.isNotEmpty()) append("$timePart ")
                                        append(titleClean)
                                    }
                                    withStyle(SpanStyle(color = IosYa.BLUE, fontWeight = FontWeight.Bold)) {
                                        append(" · Маршрут ›")
                                    }
                                },
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        } else {
                            Text(
                                text = "Позиционирование недоступно. Выберите начало вручную: поиск или карта → «Отсюда»",
                                color = IosYa.TEXT2,
                                fontSize = 12.sp,
                                lineHeight = 15.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            // 3. Top-left Maneuver Plate (GUIDE mode)
            val activeGuideRoute = if (mode == IosNavMode.GUIDE) routes.getOrNull(activeRouteIdx) else null
            if (activeGuideRoute != null) {
                val curM = activeGuideRoute.maneuvers.getOrNull(guideStepIdx)
                    ?: activeGuideRoute.maneuvers.lastOrNull()
                val nextM = activeGuideRoute.maneuvers.getOrNull(guideStepIdx + 1)
                val prevS = if (guideStepIdx > 0) activeGuideRoute.maneuvers.getOrNull(guideStepIdx - 1)?.s ?: 0.0 else 0.0
                val distM = if (curM != null) max(1.0, curM.s - prevS) else 0.0
                if (curM != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = topSafeDp + 64.dp, start = 12.dp, end = 84.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = IosYa.PLATE,
                            shadowElevation = 4.dp,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 14.dp, top = 12.dp, end = 20.dp, bottom = 12.dp),
                            ) {
                                Icon(
                                    imageVector = maneuverIcon(curM),
                                    contentDescription = curM.text,
                                    tint = Color.White,
                                    modifier = Modifier.size(44.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                val distTxt = if (curM.type == IosMType.FINISH && distM < 6.0) "Вы пришли" else fmtDistRu(distM)
                                Text(
                                    text = distTxt,
                                    color = Color.White,
                                    fontSize = if (distTxt.endsWith(" м")) 34.sp else 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (nextM != null && nextM.type != IosMType.FINISH && nextM.s - curM.s < 40.0) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = IosYa.PLATE_DARK,
                                    shadowElevation = 3.dp,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text("затем", color = Color.White, fontSize = 13.sp)
                                        Spacer(Modifier.width(6.dp))
                                        Icon(
                                            imageVector = maneuverIcon(nextM),
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                            val hintText = when (curM.type) {
                                IosMType.FINISH -> toPlace?.title ?: curM.hint
                                else -> curM.hint.ifBlank { curM.text }
                            }
                            if (hintText.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xF2FFFFFF),
                                    shadowElevation = 3.dp,
                                ) {
                                    Text(
                                        text = hintText,
                                        color = IosYa.TEXT,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Right-Side Floating HUD (Floor 2 badge, + / - zoom stack, Compass north reset, Blue arrow button)
            // Strictly ZERO user "Перекрытия" editing controls!
            val bottomHudPadding = when {
                selectedPlaceCard != null || selectedClosureCard != null -> bottomSafeDp + 178.dp
                mode == IosNavMode.BROWSE -> bottomSafeDp + 158.dp
                mode == IosNavMode.PLAN -> bottomSafeDp + if (planSheetExpanded) 340.dp else 284.dp
                mode == IosNavMode.GUIDE -> bottomSafeDp + if (guideSheetExpanded) 248.dp else 124.dp
                else -> bottomSafeDp + 158.dp
            }
            val compassOffRad = remember(renderTick, loadedSite) {
                wrapAngle((vp.rot - loadedSite.northRot).toDouble())
            }
            val showCompass = abs(compassOffRad) > 0.05

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topSafeDp + 60.dp, end = 12.dp, bottom = bottomHudPadding),
            ) {
                // Top-right: Floor 2 badge (+ Voice button in GUIDE mode)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    if (mode == IosNavMode.GUIDE) {
                        IosMapFabButton(
                            onClick = {
                                val next = when (voiceMode) {
                                    IosVoiceMode.ALL -> IosVoiceMode.IMPORTANT
                                    IosVoiceMode.IMPORTANT -> IosVoiceMode.OFF
                                    IosVoiceMode.OFF -> IosVoiceMode.ALL
                                }
                                voiceMode = next
                                saveVoiceMode(next)
                                showToast(
                                    when (next) {
                                        IosVoiceMode.ALL -> "Все подсказки"
                                        IosVoiceMode.IMPORTANT -> "Только важные подсказки"
                                        IosVoiceMode.OFF -> "Звук выключен"
                                    },
                                )
                            },
                            rounded = false,
                        ) {
                            Icon(
                                imageVector = voiceModeIcon(voiceMode),
                                contentDescription = "Голосовые подсказки",
                                tint = IosYa.ICON,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    // Floor 2 badge
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        shadowElevation = 4.dp,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .padding(4.dp)
                                .size(width = 48.dp, height = 44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(IosYa.BLUE)
                                .clickable {
                                    animateCamTo(
                                        vp.fitCam(loadedSite.footprint, loadedSite.cx, loadedSite.cy, loadedSite.northRot, freeRect()),
                                        420L,
                                    )
                                },
                        ) {
                            Text(
                                text = "2",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // Center-right: + / - zoom stack
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    IosMapFabButton(onClick = { zoomBy(1.6f) }, rounded = false) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Приблизить",
                            tint = IosYa.ICON,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    IosMapFabButton(onClick = { zoomBy(1f / 1.6f) }, rounded = false) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Отдалить",
                            tint = IosYa.ICON,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                // Bottom-right: Compass north reset (when rotated) + Blue navigation arrow button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.BottomEnd),
                ) {
                    AnimatedVisibility(
                        visible = showCompass,
                        enter = fadeIn() + scaleIn(initialScale = 0.6f),
                        exit = fadeOut() + scaleOut(targetScale = 0.6f),
                    ) {
                        Column {
                            IosMapFabButton(
                                onClick = {
                                    animateCamTo(IosCam(vp.cx, vp.cy, vp.scale, loadedSite.northRot), 380L)
                                },
                                rounded = true,
                            ) {
                                IosCompassNeedleIcon(
                                    rotationDeg = (compassOffRad * (180.0 / PI)).toFloat(),
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }

                    // Circular white button with blue navigation arrow
                    IosMapFabButton(
                        onClick = {
                            val r = routes.getOrNull(activeRouteIdx)
                            if (r != null && (mode == IosNavMode.PLAN || mode == IosNavMode.GUIDE)) {
                                fitRoute(r)
                            } else {
                                animateCamTo(
                                    vp.fitCam(loadedSite.footprint, loadedSite.cx, loadedSite.cy, loadedSite.northRot, freeRect()),
                                    420L,
                                )
                            }
                        },
                        rounded = true,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NearMe,
                            contentDescription = "Центрировать карту",
                            tint = IosYa.BLUE,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }

            // 5. Bottom Browse Bar: "Куда?" pill + white strip "Поиск | История | Настройки"
            AnimatedVisibility(
                visible = mode == IosNavMode.BROWSE && selectedPlaceCard == null && selectedClosureCard == null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 12.dp, end = 12.dp, bottom = bottomSafeDp + 14.dp),
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val panelW = if (maxWidth >= 600.dp) 440.dp else maxWidth
                    Column(modifier = Modifier.width(panelW).align(Alignment.BottomCenter)) {
                        // "Куда?" pill
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = IosYa.WHERE_BG,
                            shadowElevation = 3.dp,
                            modifier = Modifier
                                .clickable {
                                    searchEditFrom = false
                                    searchAutoFocus = true
                                    searchOpen = true
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 18.dp, top = 13.dp, end = 24.dp, bottom = 13.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Route,
                                    contentDescription = null,
                                    tint = IosYa.ICON,
                                    modifier = Modifier.size(26.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "Куда?",
                                    color = IosYa.TEXT,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1,
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Bottom strip: Поиск | История | Настройки (ZERO user Перекрытия controls!)
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = Color.White,
                            shadowElevation = 6.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                            ) {
                                IosBrowseStripItem(
                                    icon = Icons.Rounded.Search,
                                    label = "Поиск",
                                    modifier = Modifier.weight(1f),
                                ) {
                                    searchEditFrom = false
                                    searchAutoFocus = true
                                    searchOpen = true
                                }
                                IosBrowseStripItem(
                                    icon = Icons.Rounded.BookmarkBorder,
                                    label = "История",
                                    modifier = Modifier.weight(1f),
                                ) {
                                    searchEditFrom = false
                                    searchAutoFocus = false
                                    searchOpen = true
                                }
                                IosBrowseStripItem(
                                    icon = Icons.Rounded.Settings,
                                    label = "Настройки",
                                    modifier = Modifier.weight(1f),
                                ) {
                                    settingsOpen = true
                                }
                            }
                        }
                    }
                }
            }

            // 6. PLAN Mode Route Choice Bottom Sheet
            AnimatedVisibility(
                visible = mode == IosNavMode.PLAN && selectedPlaceCard == null && selectedClosureCard == null,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                IosPlanBottomSheet(
                    fromPlace = fromPlace,
                    toPlace = toPlace,
                    routes = routes,
                    activeIdx = activeRouteIdx,
                    busy = planningBusy,
                    message = planMessage,
                    accessible = accessible,
                    activeAdminClosureCount = activeClosures.size,
                    expanded = planSheetExpanded,
                    bottomSafeDp = bottomSafeDp,
                    onToggleExpand = { planSheetExpanded = !planSheetExpanded },
                    onClose = { closePlan() },
                    onEditFrom = {
                        searchEditFrom = true
                        searchAutoFocus = true
                        searchOpen = true
                    },
                    onEditTo = {
                        searchEditFrom = false
                        searchAutoFocus = true
                        searchOpen = true
                    },
                    onSelectRoute = { idx ->
                        activeRouteIdx = idx
                        renderTick++
                    },
                    onToggleAccessible = {
                        accessible = !accessible
                        saveAccessible(accessible)
                        if (toPlace != null) triggerPlan(fromPlace, toPlace, fitAfter = false)
                    },
                    onStartGuidance = { startGuidance() },
                    onOpenSettings = { settingsOpen = true },
                    onTapManeuver = { m ->
                        planSheetExpanded = false
                        focusOn(m.x, m.y, max(vp.scale, 10f))
                    },
                )
            }

            // 7. GUIDE Mode ETA Bottom Sheet
            AnimatedVisibility(
                visible = mode == IosNavMode.GUIDE && selectedPlaceCard == null && selectedClosureCard == null,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                val r = routes.getOrNull(activeRouteIdx)
                if (r != null) {
                    val prevS = if (guideStepIdx > 1) r.maneuvers.getOrNull(guideStepIdx - 1)?.s ?: 0.0 else 0.0
                    val remDist = (r.walk - prevS).coerceAtLeast(0.0)
                    val remTime = (r.time * (remDist / r.walk.coerceAtLeast(1.0))).coerceAtLeast(0.0)
                    val progressFrac = (prevS / r.length.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
                    IosGuideEtaSheet(
                        route = r,
                        remDist = remDist,
                        remTime = remTime,
                        progress = progressFrac,
                        stepIdx = guideStepIdx,
                        voiceMode = voiceMode,
                        expanded = guideSheetExpanded,
                        bottomSafeDp = bottomSafeDp,
                        onToggleExpand = { guideSheetExpanded = !guideSheetExpanded },
                        onOverview = {
                            guideSheetExpanded = false
                            fitRoute(r)
                        },
                        onPrevStep = {
                            if (guideStepIdx > 1) {
                                guideStepIdx--
                                r.maneuvers.getOrNull(guideStepIdx)?.let { focusOn(it.x, it.y, max(vp.scale, 9f)) }
                                renderTick++
                            }
                        },
                        onNextStep = {
                            if (guideStepIdx + 1 < r.maneuvers.size) {
                                guideStepIdx++
                                r.maneuvers.getOrNull(guideStepIdx)?.let { focusOn(it.x, it.y, max(vp.scale, 9f)) }
                                renderTick++
                            }
                        },
                        onCycleVoice = {
                            val next = when (voiceMode) {
                                IosVoiceMode.ALL -> IosVoiceMode.IMPORTANT
                                IosVoiceMode.IMPORTANT -> IosVoiceMode.OFF
                                IosVoiceMode.OFF -> IosVoiceMode.ALL
                            }
                            voiceMode = next
                            saveVoiceMode(next)
                        },
                        onAskFinish = { askFinishOpen = true },
                    )
                }
            }

            // 8. Non-Modal Place Card Sheet ("Отсюда" / "Сюда")
            val placeCard = selectedPlaceCard
            AnimatedVisibility(
                visible = placeCard != null,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                if (placeCard != null) {
                    IosPlaceCardSheet(
                        place = placeCard,
                        canRoute = mode != IosNavMode.GUIDE,
                        bottomSafeDp = bottomSafeDp,
                        onDismiss = { selectedPlaceCard = null },
                        onFrom = { setOrigin(placeCard) },
                        onTo = { setDestination(placeCard) },
                    )
                }
            }

            // 9. Non-Modal Read-Only Admin Closure Info Sheet (ZERO edit/delete controls!)
            val closureCard = selectedClosureCard
            AnimatedVisibility(
                visible = closureCard != null,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                if (closureCard != null) {
                    IosAdminClosureInfoSheet(
                        closure = closureCard,
                        bottomSafeDp = bottomSafeDp,
                        onDismiss = { selectedClosureCard = null },
                    )
                }
            }
        }

        // 10. Top-Left "В меню SBS" Back Pill (always visible above map & loading screen)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = topSafeDp + 8.dp, start = 10.dp)
                .height(48.dp)
                .widthIn(min = 116.dp)
                .clickable { onExit() },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 14.dp),
            ) {
                Text(
                    text = "В меню SBS",
                    color = IosYa.TEXT,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        // 11. Loading / Error Cover (only until floor2.bin + nav2.u16 finish initial load)
        if (site == null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(IosYa.MAP_BG)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 28.dp),
                ) {
                    Text(
                        text = "Сириус БИОТЕХ",
                        color = IosYa.TEXT,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(14.dp))
                    if (loadError == null) {
                        LinearProgressIndicator(
                            color = IosYa.BLUE,
                            trackColor = Color(0xFFD5DCE4),
                            modifier = Modifier.width(140.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Загружаем план 2 этажа…",
                            color = IosYa.TEXT2,
                            fontSize = 13.sp,
                        )
                    } else {
                        Text(
                            text = "Ошибка загрузки карты: $loadError",
                            color = IosYa.RED,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        // 12. Full-Screen Search / Directions Overlay ("Маршрут")
        if (searchOpen && loadedSite != null) {
            IosSearchOverlay(
                site = loadedSite,
                searchItems = activeSearchItems,
                editFrom = searchEditFrom,
                autoFocus = searchAutoFocus,
                fromTitle = fromPlace?.title,
                toTitle = toPlace?.title,
                suggestions = suggestions,
                topSafeDp = topSafeDp,
                bottomSafeDp = bottomSafeDp,
                onSwitchField = { isFrom -> searchEditFrom = isFrom },
                onClose = { searchOpen = false },
                onPickItem = { item ->
                    val place = item.mk()
                    searchOpen = false
                    if (searchEditFrom) setOrigin(place) else setDestination(place)
                },
                onPickSuggestion = { s ->
                    searchOpen = false
                    routeToPoi(s.poiId)
                },
            )
        }

        // 13. Modal Settings Sheet (Clean: Voice + Accessible only — zero closure/debug controls)
        if (settingsOpen) {
            IosModalSheetContainer(
                bottomSafeDp = bottomSafeDp,
                onDismiss = { settingsOpen = false },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "Настройки",
                        color = IosYa.TEXT,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Голосовые подсказки",
                        color = IosYa.TEXT,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(IosYa.CHIP_BG)
                            .padding(4.dp),
                    ) {
                        val opts = listOf(
                            IosVoiceMode.OFF to "Выкл",
                            IosVoiceMode.IMPORTANT to "Важные",
                            IosVoiceMode.ALL to "Все",
                        )
                        for ((m, label) in opts) {
                            val selected = voiceMode == m
                            Surface(
                                shape = RoundedCornerShape(13.dp),
                                color = if (selected) Color.White else Color.Transparent,
                                shadowElevation = if (selected) 2.dp else 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        voiceMode = m
                                        saveVoiceMode(m)
                                    },
                            ) {
                                Text(
                                    text = label,
                                    color = IosYa.TEXT,
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                accessible = !accessible
                                saveAccessible(accessible)
                                if (mode == IosNavMode.PLAN && toPlace != null) {
                                    triggerPlan(fromPlace, toPlace, fitAfter = false)
                                }
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        Text(
                            text = "Без лестниц и эскалаторов (маломобильным)",
                            color = IosYa.TEXT,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                        )
                        Switch(
                            checked = accessible,
                            onCheckedChange = { v ->
                                accessible = v
                                saveAccessible(v)
                                if (mode == IosNavMode.PLAN && toPlace != null) {
                                    triggerPlan(fromPlace, toPlace, fitAfter = false)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = IosYa.BLUE,
                            ),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // 14. Confirm Finish Guidance Sheet
        if (askFinishOpen) {
            IosModalSheetContainer(
                bottomSafeDp = bottomSafeDp,
                onDismiss = { askFinishOpen = false },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "Завершить маршрут?",
                        color = IosYa.TEXT2,
                        fontSize = 18.sp,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = IosYa.RED_TINT,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                askFinishOpen = false
                                stopGuidance()
                            },
                    ) {
                        Text(
                            text = "Да, завершить",
                            color = IosYa.RED,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 14.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = IosYa.CARD,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { askFinishOpen = false },
                    ) {
                        Text(
                            text = "Продолжить",
                            color = IosYa.TEXT,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 14.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }

        // 15. Toast Feedback Pill
        AnimatedVisibility(
            visible = toastText != null,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topSafeDp + 114.dp, start = 24.dp, end = 24.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xE6212121),
                shadowElevation = 4.dp,
            ) {
                Text(
                    text = toastText.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

// =========================================================================
// High-Performance Skia Vector Map Canvas + Multi-Touch Gesture Engine
// =========================================================================

private class SkiaMapPaints {
    val roomFill = SkiaPaint().apply {
        color = 0xFFFFFFFF.toInt()
        mode = SkiaPaintMode.FILL
        isAntiAlias = true
    }
    val wallFill = SkiaPaint().apply {
        color = 0xFF9EA6B3.toInt()
        mode = SkiaPaintMode.FILL
        isAntiAlias = true
    }
    val stairStroke = SkiaPaint().apply {
        color = 0xFF8C9EB3.toInt()
        mode = SkiaPaintMode.STROKE
        strokeCap = SkiaStrokeCap.ROUND
        isAntiAlias = true
    }
    val doorStroke = SkiaPaint().apply {
        color = 0xFFCCD1D9.toInt()
        mode = SkiaPaintMode.STROKE
        strokeCap = SkiaStrokeCap.ROUND
        isAntiAlias = true
    }
    val furnStroke = SkiaPaint().apply {
        color = 0xFFC7A885.toInt()
        mode = SkiaPaintMode.STROKE
        strokeCap = SkiaStrokeCap.ROUND
        isAntiAlias = true
    }
    val extraStroke = SkiaPaint().apply {
        mode = SkiaPaintMode.STROKE
        strokeCap = SkiaStrokeCap.ROUND
        isAntiAlias = true
    }

    fun close() {
        runCatching { roomFill.close() }
        runCatching { wallFill.close() }
        runCatching { stairStroke.close() }
        runCatching { doorStroke.close() }
        runCatching { furnStroke.close() }
        runCatching { extraStroke.close() }
    }
}

private data class CachedLabelLayout(
    val halo: TextLayoutResult,
    val fill: TextLayoutResult,
)

@Composable
private fun IosFloor2MapCanvas(
    site: IosFloor2Site,
    vp: IosMapViewport,
    renderTick: Int,
    labels: List<IosMapLabel>,
    closures: List<IosAdminClosureVisual>,
    maskedZones: List<IosMaskedZoneVisual>,
    routes: List<IosRoute>,
    activeRouteIdx: Int,
    guiding: Boolean,
    guideProgressM: Double,
    startPlace: IosPlace?,
    goalPlace: IosPlace?,
    onCanvasSized: (IntSize) -> Unit,
    onTouchDown: () -> Unit,
    onViewChanged: () -> Unit,
    onFling: (Float, Float) -> Unit,
    onTapClosure: (IosAdminClosureVisual) -> Unit,
    onTapAltRoute: (Int) -> Unit,
    onTapWorld: (Double, Double) -> Unit,
    onLongPressWorld: (Double, Double) -> Unit,
) {
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer(cacheSize = 320)
    val paints = remember { SkiaMapPaints() }
    DisposableEffect(Unit) {
        onDispose { paints.close() }
    }

    val labelCache = remember(density) { HashMap<String, CachedLabelLayout>(256) }
    val balloonCache = remember(density) { HashMap<String, TextLayoutResult>(16) }

    val labelStyleNormal = remember(density) {
        TextStyle(color = Color(70, 78, 88), fontSize = 11.sp, fontWeight = FontWeight.Normal)
    }
    val labelStyleZone = remember(density) {
        TextStyle(color = Color(100, 108, 120), fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
    val labelStyleHalo = remember(density) {
        TextStyle(
            color = Color(0xE6FFFFFF),
            fontSize = 11.sp,
            fontWeight = FontWeight.Normal,
            drawStyle = Stroke(width = 3f * density, join = StrokeJoin.Round),
        )
    }
    val labelStyleHaloZone = remember(density) {
        TextStyle(
            color = Color(0xE6FFFFFF),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            drawStyle = Stroke(width = 3f * density, join = StrokeJoin.Round),
        )
    }
    val balloonTextStyle = remember(density) {
        TextStyle(color = Color(230, 60, 50), fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }

    // Hold latest references for pointerInput closure without restarting gesture stream
    val stateHolder = remember {
        object {
            var closures: List<IosAdminClosureVisual> = emptyList()
            var routes: List<IosRoute> = emptyList()
            var activeIdx: Int = 0
            var guiding: Boolean = false
        }
    }
    stateHolder.closures = closures
    stateHolder.routes = routes
    stateHolder.activeIdx = activeRouteIdx
    stateHolder.guiding = guiding

    fun hitTestClosure(sx: Float, sy: Float): IosAdminClosureVisual? {
        val tmp = FloatArray(2)
        val hitR = 26f * density
        var best: IosAdminClosureVisual? = null
        var bestD = hitR
        for (c in stateHolder.closures) {
            for ((bx, by, _) in c.badgePointsAbs) {
                vp.toScreen((bx - site.cx).toFloat(), (by - site.cy).toFloat(), tmp)
                val d = hypot(tmp[0] - sx, tmp[1] - sy)
                if (d < bestD) {
                    bestD = d
                    best = c
                }
            }
        }
        if (best != null) return best
        // Also support tapping anywhere inside an Admin polygon or circle closure
        vp.toWorld(sx, sy, tmp)
        val ax = tmp[0] + site.cx
        val ay = tmp[1] + site.cy
        for (c in stateHolder.closures) {
            if (c.absPolygon.size >= 3 && pointInPolygon(ax, ay, c.absPolygon)) return c
            val cc = c.circleCenterAbs
            if (cc != null && hypot(ax - cc.first, ay - cc.second) <= c.radiusM) return c
        }
        return null
    }

    fun hitTestAltRoute(sx: Float, sy: Float): Int? {
        if (stateHolder.guiding || stateHolder.routes.size < 2) return null
        val tmp = FloatArray(2)
        var best = -1
        var bd = 18f * density
        for ((i, r) in stateHolder.routes.withIndex()) {
            if (i == stateHolder.activeIdx) continue
            var px = 0f
            var py = 0f
            for (k in r.xs.indices) {
                vp.toScreen((r.xs[k] - site.cx).toFloat(), (r.ys[k] - site.cy).toFloat(), tmp)
                if (k > 0) {
                    val vx = tmp[0] - px
                    val vy = tmp[1] - py
                    val l2 = vx * vx + vy * vy
                    val t = if (l2 > 0f) (((sx - px) * vx + (sy - py) * vy) / l2).coerceIn(0f, 1f) else 0f
                    val d = hypot(sx - px - vx * t, sy - py - vy * t)
                    if (d < bd) {
                        bd = d
                        best = i
                    }
                }
                px = tmp[0]
                py = tmp[1]
            }
        }
        return best.takeIf { it >= 0 }
    }

    val touchSlopPx = 10f * density

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { onCanvasSized(it) }
            .pointerInput(site) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val downTime = nowMs()
                    var lastSingle = downPos
                    var moved = false
                    var multi = false
                    var prevTwoActive = false
                    var longFired = false
                    var pMidX = 0f
                    var pMidY = 0f
                    var pDist = 0f
                    var pAng = 0f
                    var rotAcc = 0f
                    var rotOn = false

                    // Recent 1-finger move samples for smooth fling velocity calculation
                    val trailPos = ArrayList<Offset>(12)
                    val trailT = ArrayList<Long>(12)
                    trailPos.add(downPos)
                    trailT.add(downTime)

                    onTouchDown()

                    val lpJob = scope.launch {
                        delay(520L)
                        if (!moved && !multi) {
                            longFired = true
                            val wpt = FloatArray(2)
                            vp.toWorld(downPos.x, downPos.y, wpt)
                            onLongPressWorld(wpt[0] + site.cx, wpt[1] + site.cy)
                        }
                    }

                    try {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                lpJob.cancel()
                                val upPos = ev.changes.firstOrNull()?.position ?: lastSingle
                                if (!moved && !multi && !longFired && nowMs() - downTime < 400L) {
                                    val closureHit = hitTestClosure(upPos.x, upPos.y)
                                    if (closureHit != null) {
                                        onTapClosure(closureHit)
                                    } else {
                                        val altIdx = hitTestAltRoute(upPos.x, upPos.y)
                                        if (altIdx != null) {
                                            onTapAltRoute(altIdx)
                                        } else {
                                            val wpt = FloatArray(2)
                                            vp.toWorld(upPos.x, upPos.y, wpt)
                                            onTapWorld(wpt[0] + site.cx, wpt[1] + site.cy)
                                        }
                                    }
                                } else if (moved && !multi && trailPos.size >= 2) {
                                    val nowT = nowMs()
                                    val idx = trailT.indexOfFirst { nowT - it <= 110L }.let { if (it < 0) trailT.size - 2 else it }
                                    val dtSec = ((trailT.last() - trailT[idx]) / 1000f).coerceAtLeast(0.012f)
                                    val vx = (trailPos.last().x - trailPos[idx].x) / dtSec
                                    val vy = (trailPos.last().y - trailPos[idx].y) / dtSec
                                    if (hypot(vx, vy) > 220f * density) {
                                        onFling(vx, vy)
                                    }
                                }
                                break
                            }

                            if (pressed.size >= 2) {
                                lpJob.cancel()
                                multi = true
                                val p0 = pressed[0].position
                                val p1 = pressed[1].position
                                val mx = (p0.x + p1.x) / 2f
                                val my = (p0.y + p1.y) / 2f
                                val dist = hypot(p1.x - p0.x, p1.y - p0.y)
                                val ang = atan2(p1.y - p0.y, p1.x - p0.x)
                                if (!prevTwoActive) {
                                    prevTwoActive = true
                                    pMidX = mx
                                    pMidY = my
                                    pDist = dist
                                    pAng = ang
                                    rotAcc = 0f
                                    rotOn = false
                                } else {
                                    val da = wrapAngle((ang - pAng).toDouble()).toFloat()
                                    rotAcc += da
                                    if (!rotOn && abs(rotAcc) > 0.2f) rotOn = true
                                    val k = if (pDist > 1f) dist / pDist else 1f
                                    vp.twoFinger(pMidX, pMidY, mx, my, k, if (rotOn) da else 0f)
                                    pMidX = mx
                                    pMidY = my
                                    pDist = dist
                                    pAng = ang
                                    onViewChanged()
                                }
                                pressed.forEach { it.consume() }
                            } else {
                                prevTwoActive = false
                                val cur = pressed[0].position
                                if (!multi) {
                                    if (!moved && hypot(cur.x - downPos.x, cur.y - downPos.y) > touchSlopPx) {
                                        moved = true
                                        lpJob.cancel()
                                    }
                                    if (moved) {
                                        vp.pan(cur.x - lastSingle.x, cur.y - lastSingle.y)
                                        onViewChanged()
                                        pressed[0].consume()
                                        val nowT = nowMs()
                                        trailPos.add(cur)
                                        trailT.add(nowT)
                                        if (trailPos.size > 10) {
                                            trailPos.removeAt(0)
                                            trailT.removeAt(0)
                                        }
                                    }
                                }
                                lastSingle = cur
                            }
                        }
                    } finally {
                        lpJob.cancel()
                    }
                }
            },
    ) {
        // Read renderTick so Compose invalidates draw pass on viewport & route mutations
        @Suppress("UNUSED_VARIABLE")
        val tick = renderTick

        drawRect(IosYa.MAP_BG)

        val geom = site.geom
        val sc = vp.scale.coerceAtLeast(0.1f)
        val rotDeg = (vp.rot * (180.0 / PI)).toFloat()

        // ---------------------------------------------------------------
        // 1. Hardware-Accelerated Skia Vector Floor-2 Geometry (60-120fps)
        // ---------------------------------------------------------------
        drawIntoCanvas { composeCanvas ->
            val skia = composeCanvas.nativeCanvas
            skia.save()
            skia.translate(size.width / 2f, size.height / 2f)
            skia.rotate(rotDeg)
            skia.scale(sc, -sc)
            skia.translate(-vp.cx, -vp.cy)

            // Room floor fills (per-vertex RGB)
            val rc = geom.roomChunk
            if (rc.indices.isNotEmpty()) {
                skia.drawVertices(
                    SkiaVertexMode.TRIANGLES,
                    rc.positions,
                    rc.colors,
                    null,
                    rc.indices,
                    SkiaBlendMode.MODULATE,
                    paints.roomFill,
                )
            }

            // Optional outdoor paths under everything else
            geom.extraLines["path_xy"]?.let { pts ->
                paints.extraStroke.color = 0xFFFFFFFA.toInt()
                paints.extraStroke.strokeWidth = (if (sc > 6f) 4f else 2.5f) / sc
                skia.drawLines(pts, paints.extraStroke)
            }

            // Stairs & Doors
            val dpiScale = (density * 0.65f).coerceIn(1f, 2f)
            val linePx = (if (sc > 15f) 2.5f else 1.5f) * dpiScale
            if (geom.stairLines.isNotEmpty()) {
                paints.stairStroke.strokeWidth = linePx / sc
                skia.drawLines(geom.stairLines, paints.stairStroke)
            }
            if (geom.doorLines.isNotEmpty()) {
                paints.doorStroke.strokeWidth = linePx / sc
                skia.drawLines(geom.doorLines, paints.doorStroke)
            }

            // Furniture / tribunes / seat rows
            if (geom.furnLines.isNotEmpty()) {
                paints.furnStroke.strokeWidth = ((if (sc > 15f) 1.5f else 1.0f) * dpiScale) / sc
                skia.drawLines(geom.furnLines, paints.furnStroke)
            }

            // Walls on top
            for (wc in geom.wallChunks) {
                if (wc.indices.isNotEmpty()) {
                    skia.drawVertices(
                        SkiaVertexMode.TRIANGLES,
                        wc.positions,
                        null,
                        null,
                        wc.indices,
                        SkiaBlendMode.SRC_OVER,
                        paints.wallFill,
                    )
                }
            }

            // Optional extra architectural line layers
            geom.extraLines["fence_xy"]?.let { pts ->
                paints.extraStroke.color = 0xFF4D5259.toInt()
                paints.extraStroke.strokeWidth = 2.5f / sc
                skia.drawLines(pts, paints.extraStroke)
            }
            geom.extraLines["edit_xy"]?.let { pts ->
                paints.extraStroke.color = 0xFF5C6673.toInt()
                paints.extraStroke.strokeWidth = 3f / sc
                skia.drawLines(pts, paints.extraStroke)
            }
            geom.extraLines["roof_xy"]?.let { pts ->
                paints.extraStroke.color = 0xFF9499A1.toInt()
                paints.extraStroke.strokeWidth = 1.5f / sc
                skia.drawLines(pts, paints.extraStroke)
            }

            skia.restore()
        }

        val tmp = FloatArray(2)
        val tmp2 = FloatArray(2)
        fun scr(absX: Double, absY: Double, out: FloatArray = tmp) {
            vp.toScreen((absX - site.cx).toFloat(), (absY - site.cy).toFloat(), out)
        }

        // ---------------------------------------------------------------
        // 2. Masked Zones (server-managed restricted area cover in #DAEEEC)
        // ---------------------------------------------------------------
        val hasMasks = maskedZones.isNotEmpty()
        fun isPointMasked(absX: Double, absY: Double): Boolean =
            maskedZones.any { mz -> mz.absPolygon.size >= 3 && pointInPolygon(absX, absY, mz.absPolygon) }

        if (hasMasks) {
            for (mz in maskedZones) {
                if (mz.absPolygon.size < 3) continue
                val polyPath = Path()
                mz.absPolygon.forEachIndexed { idx, (ax, ay) ->
                    scr(ax, ay)
                    if (idx == 0) polyPath.moveTo(tmp[0], tmp[1]) else polyPath.lineTo(tmp[0], tmp[1])
                }
                polyPath.close()
                drawPath(
                    polyPath,
                    color = IosYa.MASKED_ZONE_STROKE,
                    style = Stroke(width = 1.6f * density, join = StrokeJoin.Round),
                )
            }
            for (mz in maskedZones) {
                if (mz.absPolygon.size < 3) continue
                val polyPath = Path()
                mz.absPolygon.forEachIndexed { idx, (ax, ay) ->
                    scr(ax, ay)
                    if (idx == 0) polyPath.moveTo(tmp[0], tmp[1]) else polyPath.lineTo(tmp[0], tmp[1])
                }
                polyPath.close()
                drawPath(polyPath, color = IosYa.MASKED_ZONE_FILL, style = Fill)
            }
        }

        // ---------------------------------------------------------------
        // 3. Non-Overlapping Cyrillic Floor-2 Labels with Crisp White Halo
        // ---------------------------------------------------------------
        val placed = ArrayList<Rect>(120)
        var drawnLabels = 0
        for (lbl in labels) {
            if (drawnLabels >= 220) break
            val isZone = lbl.prio >= 2
            if (!isZone && sc < 5.0f) continue
            if (isZone && sc < 1.8f) continue
            if (hasMasks && isPointMasked(lbl.x.toDouble() + site.cx, lbl.y.toDouble() + site.cy)) continue
            vp.toScreen(lbl.x, lbl.y, tmp)
            if (tmp[0] < -60f || tmp[1] < -24f || tmp[0] > size.width + 60f || tmp[1] > size.height + 24f) continue
            val cleanLabel = lbl.text.replace(Regex("^стенд\\s*(?:№\\s*)?", RegexOption.IGNORE_CASE), "").trim().ifEmpty { lbl.text }
            val display = if (!isZone && sc >= 12f && lbl.name.isNotEmpty()) "$cleanLabel · ${lbl.name}" else cleanLabel
            val cacheKey = (if (isZone) "Z:" else "N:") + display
            val cached = labelCache.getOrPut(cacheKey) {
                CachedLabelLayout(
                    halo = textMeasurer.measure(display, if (isZone) labelStyleHaloZone else labelStyleHalo),
                    fill = textMeasurer.measure(display, if (isZone) labelStyleZone else labelStyleNormal),
                )
            }
            val tw = cached.fill.size.width.toFloat()
            val th = cached.fill.size.height.toFloat()
            val left = tmp[0] - tw / 2f
            val top = tmp[1] - th * 0.85f
            val rect = Rect(left, top, left + tw, top + th)
            if (placed.any { it.overlaps(rect) }) continue
            placed.add(rect)
            drawText(cached.halo, topLeft = Offset(left, top))
            drawText(cached.fill, topLeft = Offset(left, top))
            drawnLabels++
        }

        // ---------------------------------------------------------------
        // 4. Floor Connectors (Escalator / Lift / Stair badges)
        // ---------------------------------------------------------------
        if (sc >= 2.5f) {
            val sHalf = 9f * density
            for (c in site.conns) {
                val p = c.pos[FLOOR_2] ?: continue
                if (hasMasks && isPointMasked(p[0], p[1])) continue
                scr(p[0], p[1])
                if (tmp[0] < -24f || tmp[1] < -24f || tmp[0] > size.width + 24f || tmp[1] > size.height + 24f) continue
                val bg = when (c.kind) {
                    "lift" -> IosYa.LIFT_BADGE
                    "escalator" -> IosYa.ESC_BADGE
                    else -> IosYa.STAIR_BADGE
                }
                drawRoundRect(
                    color = bg,
                    topLeft = Offset(tmp[0] - sHalf, tmp[1] - sHalf),
                    size = Size(sHalf * 2f, sHalf * 2f),
                    cornerRadius = CornerRadius(4f * density, 4f * density),
                )
                drawConnectorGlyph(tmp[0], tmp[1], sHalf * 0.62f, c.kind, density)
            }
        }

        // ---------------------------------------------------------------
        // 5. Live Admin Closures (Translucent Red + Read-Only No-Entry Sign)
        // ---------------------------------------------------------------
        for (c in closures) {
            if (c.absPolygon.size >= 3) {
                val polyPath = Path()
                c.absPolygon.forEachIndexed { idx, (ax, ay) ->
                    scr(ax, ay)
                    if (idx == 0) polyPath.moveTo(tmp[0], tmp[1]) else polyPath.lineTo(tmp[0], tmp[1])
                }
                polyPath.close()
                drawPath(polyPath, color = IosYa.CLOSURE_FILL, style = Fill)
                drawPath(polyPath, color = IosYa.CLOSURE_STROKE, style = Stroke(width = 1.6f * density))
            } else {
                val cc = c.circleCenterAbs
                if (cc != null) {
                    scr(cc.first, cc.second)
                    val radiusPx = (c.radiusM.toFloat() * sc).coerceAtLeast(12f * density)
                    drawCircle(color = IosYa.CLOSURE_FILL, radius = radiusPx, center = Offset(tmp[0], tmp[1]))
                    drawCircle(
                        color = IosYa.CLOSURE_STROKE,
                        radius = radiusPx,
                        center = Offset(tmp[0], tmp[1]),
                        style = Stroke(width = 1.4f * density),
                    )
                }
            }
            for ((bx, by, _) in c.badgePointsAbs) {
                scr(bx, by)
                if (tmp[0] < -30f || tmp[1] < -30f || tmp[0] > size.width + 30f || tmp[1] > size.height + 30f) continue
                drawNoEntryBadge(tmp[0], tmp[1], density)
            }
        }

        // ---------------------------------------------------------------
        // 6. Routes: Alternatives First, Active Route + Chevrons on Top
        // ---------------------------------------------------------------
        if (routes.isNotEmpty()) {
            val activeRoute = routes.getOrNull(activeRouteIdx) ?: routes.first()
            if (!guiding) {
                for ((i, r) in routes.withIndex()) {
                    if (i != activeRouteIdx) {
                        drawRoutePolyline(r, site, vp, active = false, progressM = 0.0, density = density)
                    }
                }
            }
            drawRoutePolyline(
                r = activeRoute,
                site = site,
                vp = vp,
                active = true,
                progressM = if (guiding && guideProgressM > 0.0) guideProgressM else 0.0,
                density = density,
            )
            // Alternative "+N мин" balloons
            if (!guiding) {
                for ((i, r) in routes.withIndex()) {
                    if (i == activeRouteIdx) continue
                    drawAltRouteBalloon(
                        r = r,
                        best = activeRoute,
                        site = site,
                        vp = vp,
                        density = density,
                        textMeasurer = textMeasurer,
                        style = balloonTextStyle,
                        cache = balloonCache,
                    )
                }
            }
        }

        // ---------------------------------------------------------------
        // 7. Start & Finish Pins
        // ---------------------------------------------------------------
        startPlace?.let { st ->
            scr(st.x, st.y)
            drawCircle(color = Color.White, radius = 9f * density, center = Offset(tmp[0], tmp[1]))
            drawCircle(color = Color(0xFFF44336), radius = 6.5f * density, center = Offset(tmp[0], tmp[1]))
        }
        goalPlace?.let { gl ->
            scr(gl.x, gl.y)
            drawFinishPin(tmp[0], tmp[1], density)
        }
    }
}

private fun DrawScope.drawConnectorGlyph(cx: Float, cy: Float, r: Float, kind: String, density: Float) {
    val sw = 1.6f * density
    when (kind) {
        "lift" -> {
            drawRect(
                color = Color.White,
                topLeft = Offset(cx - r * 0.65f, cy - r * 0.7f),
                size = Size(r * 1.3f, r * 1.4f),
                style = Stroke(width = sw),
            )
            drawLine(Color.White, Offset(cx, cy - r * 0.4f), Offset(cx, cy + r * 0.4f), strokeWidth = sw)
        }
        else -> {
            val p = Path().apply {
                moveTo(cx - r * 0.8f, cy + r * 0.65f)
                lineTo(cx - r * 0.25f, cy + r * 0.65f)
                lineTo(cx - r * 0.25f, cy + r * 0.1f)
                lineTo(cx + r * 0.25f, cy + r * 0.1f)
                lineTo(cx + r * 0.25f, cy - r * 0.45f)
                lineTo(cx + r * 0.8f, cy - r * 0.45f)
            }
            drawPath(p, Color.White, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private fun DrawScope.drawNoEntryBadge(cx: Float, cy: Float, density: Float) {
    val r = 13f * density
    // Subtle drop shadow
    drawCircle(color = Color(0x46000000), radius = r, center = Offset(cx, cy + 1.5f * density))
    // White rim
    drawCircle(color = Color.White, radius = r, center = Offset(cx, cy))
    // Red prohibition circle
    drawCircle(color = IosYa.CLOSURE_BADGE, radius = r - 1.5f * density, center = Offset(cx, cy))
    // White horizontal bar
    val bw = r * 1.15f
    val bh = r * 0.34f
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(cx - bw / 2f, cy - bh / 2f),
        size = Size(bw, bh),
        cornerRadius = CornerRadius(bh / 2f, bh / 2f),
    )
}

private fun DrawScope.drawFinishPin(x: Float, y: Float, density: Float) {
    val r = 17f * density
    val cy = y - 26f * density
    // Ground dot
    drawCircle(color = Color(0xFF212121), radius = 3f * density, center = Offset(x, y))
    // Shadow
    drawCircle(color = Color(0x38000000), radius = r, center = Offset(x, cy + 2f * density))
    // Teardrop pointer
    val tip = Path().apply {
        moveTo(x - 7f * density, cy + r - 3f * density)
        lineTo(x, y - 4f * density)
        lineTo(x + 7f * density, cy + r - 3f * density)
        close()
    }
    drawPath(tip, color = Color(0xFF212121), style = Fill)
    drawCircle(color = Color(0xFF212121), radius = r, center = Offset(x, cy))
    // Crisp checkered flag glyph inside pin
    val cell = 3.4f * density
    val cols = 4
    val rows = 3
    val x0 = x - (cols * cell) / 2f
    val y0 = cy - (rows * cell) / 2f
    for (rr in 0 until rows) {
        for (cc in 0 until cols) {
            if ((rr + cc) % 2 == 0) {
                drawRect(
                    color = Color.White,
                    topLeft = Offset(x0 + cc * cell, y0 + rr * cell),
                    size = Size(cell, cell),
                )
            }
        }
    }
}

private fun buildRoutePathSegment(
    r: IosRoute,
    site: IosFloor2Site,
    vp: IosMapViewport,
    fromM: Double,
    toM: Double,
): Path? {
    if (r.xs.size < 2 || toM <= fromM) return null
    val p = Path()
    val tmp = FloatArray(2)
    var started = false
    for (k in r.xs.indices) {
        val sk = r.ss[k]
        if (sk < fromM && k + 1 < r.xs.size && r.ss[k + 1] < fromM) continue
        if (sk > toM && started) {
            val pt = r.pointAt(toM)
            vp.toScreen((pt.first - site.cx).toFloat(), (pt.second - site.cy).toFloat(), tmp)
            p.lineTo(tmp[0], tmp[1])
            break
        }
        if (!started) {
            val pt = if (sk < fromM) r.pointAt(fromM) else (r.xs[k] to r.ys[k])
            vp.toScreen((pt.first - site.cx).toFloat(), (pt.second - site.cy).toFloat(), tmp)
            p.moveTo(tmp[0], tmp[1])
            started = true
            if (sk < fromM) continue
        } else {
            vp.toScreen((r.xs[k] - site.cx).toFloat(), (r.ys[k] - site.cy).toFloat(), tmp)
            p.lineTo(tmp[0], tmp[1])
        }
    }
    return if (started) p else null
}

private fun DrawScope.drawRoutePolyline(
    r: IosRoute,
    site: IosFloor2Site,
    vp: IosMapViewport,
    active: Boolean,
    progressM: Double,
    density: Float,
) {
    val w = (if (active) 7f else 5.5f) * density
    val prog = if (active && progressM > 0.0) progressM else 0.0

    if (prog > 0.0) {
        buildRoutePathSegment(r, site, vp, 0.0, prog)?.let { passed ->
            drawPath(passed, Color.White, style = Stroke(width = w + 3f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(passed, IosYa.PASSED_GREY, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    val rem = buildRoutePathSegment(r, site, vp, prog, r.length) ?: return
    drawPath(rem, Color.White, style = Stroke(width = w + 3.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(
        rem,
        if (active) IosYa.BLUE else IosYa.ALT_BLUE,
        style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // Directional white chevrons along active route
    if (active && vp.scale > 4f) {
        val tmp = FloatArray(2)
        val tmp2 = FloatArray(2)
        val chevLen = 3.2f * density
        val chevW = 1.6f * density
        val stepM = max(5.0, (60.0 * density / vp.scale))
        var s = prog + 6.0
        while (s < r.length) {
            val (x, y) = r.pointAt(s)
            val h = r.headingAt(s)
            vp.toScreen((x - site.cx).toFloat(), (y - site.cy).toFloat(), tmp)
            vp.toScreen((x + sin(h) - site.cx).toFloat(), (y + cos(h) - site.cy).toFloat(), tmp2)
            val a = atan2((tmp2[1] - tmp[1]).toDouble(), (tmp2[0] - tmp[0]).toDouble())
            val ax = tmp[0]
            val ay = tmp[1]
            drawLine(
                color = Color(0xCCFFFFFF),
                start = Offset(ax - (chevLen * cos(a - 0.6)).toFloat(), ay - (chevLen * sin(a - 0.6)).toFloat()),
                end = Offset(ax, ay),
                strokeWidth = chevW,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color(0xCCFFFFFF),
                start = Offset(ax - (chevLen * cos(a + 0.6)).toFloat(), ay - (chevLen * sin(a + 0.6)).toFloat()),
                end = Offset(ax, ay),
                strokeWidth = chevW,
                cap = StrokeCap.Round,
            )
            s += stepM
        }
    }
}

private fun DrawScope.drawAltRouteBalloon(
    r: IosRoute,
    best: IosRoute,
    site: IosFloor2Site,
    vp: IosMapViewport,
    density: Float,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    cache: MutableMap<String, TextLayoutResult>,
) {
    val dt = (r.time - best.time) / 60.0
    if (abs(dt) < 0.5) return
    val mins = round(abs(dt)).toInt().coerceAtLeast(1)
    val txt = if (dt > 0) "+$mins мин" else "−$mins мин"

    var bestS = -1.0
    var bestD = -1.0
    var s = 0.0
    while (s < r.length) {
        val (x, y) = r.pointAt(s)
        val d = best.minDistToPoint(x, y)
        if (d > bestD) {
            bestD = d
            bestS = s
        }
        s += 4.0
    }
    if (bestS < 0.0) return
    val (bx, by) = r.pointAt(bestS)
    val tmp = FloatArray(2)
    vp.toScreen((bx - site.cx).toFloat(), (by - site.cy).toFloat(), tmp)

    val layout = cache.getOrPut(txt) { textMeasurer.measure(txt, style) }
    val pillW = layout.size.width + 20f * density
    val pillH = 30f * density
    val left = tmp[0] + 6f * density
    val top = tmp[1] - 34f * density

    drawRoundRect(
        color = Color(0x28000000),
        topLeft = Offset(left, top + 1.5f * density),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(15f * density, 15f * density),
    )
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(left, top),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(15f * density, 15f * density),
    )
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(left + 10f * density, top + (pillH - layout.size.height) / 2f),
    )
}

// =========================================================================
// Reusable Floating Controls & Bottom Sheets (1:1 mv/navigator Chrome)
// =========================================================================

@Composable
private fun IosMapFabButton(
    onClick: () -> Unit,
    rounded: Boolean,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = if (rounded) CircleShape else RoundedCornerShape(16.dp),
        color = Color.White,
        shadowElevation = 4.dp,
        modifier = Modifier
            .size(56.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun IosCompassNeedleIcon(
    rotationDeg: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val len = size.minDimension * 0.36f
        val halfW = size.minDimension * 0.12f
        val rad = rotationDeg * (PI / 180.0)
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()

        fun rot(dx: Float, dy: Float): Offset = Offset(cx + dx * c - dy * s, cy + dx * s + dy * c)

        // North half (red)
        val north = Path().apply {
            moveTo(rot(0f, -len).x, rot(0f, -len).y)
            lineTo(rot(halfW, 0f).x, rot(halfW, 0f).y)
            lineTo(rot(-halfW, 0f).x, rot(-halfW, 0f).y)
            close()
        }
        drawPath(north, color = IosYa.RED, style = Fill)

        // South half (slate grey)
        val south = Path().apply {
            moveTo(rot(0f, len).x, rot(0f, len).y)
            lineTo(rot(halfW, 0f).x, rot(halfW, 0f).y)
            lineTo(rot(-halfW, 0f).x, rot(-halfW, 0f).y)
            close()
        }
        drawPath(south, color = Color(0xFFB0B7C3), style = Fill)
        drawCircle(color = Color.White, radius = size.minDimension * 0.055f, center = Offset(cx, cy))
    }
}

@Composable
private fun IosBrowseStripItem(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = IosYa.ICON,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = IosYa.TEXT2,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IosSheetHandle(onClick: () -> Unit = {}) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFFDDDDDD)),
        )
    }
}

@Composable
private fun IosModalSheetContainer(
    bottomSafeDp: androidx.compose.ui.unit.Dp,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x55000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            color = Color.White,
            shadowElevation = 12.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        ) {
            Column(modifier = Modifier.padding(top = 6.dp, bottom = bottomSafeDp + 16.dp)) {
                IosSheetHandle(onDismiss)
                content()
            }
        }
    }
}

@Composable
private fun IosPlaceCardSheet(
    place: IosPlace,
    canRoute: Boolean,
    bottomSafeDp: androidx.compose.ui.unit.Dp,
    onDismiss: () -> Unit,
    onFrom: () -> Unit,
    onTo: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = Color.White,
        shadowElevation = 12.dp,
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = bottomSafeDp + 16.dp),
        ) {
            IosSheetHandle(onDismiss)
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = place.title,
                        color = IosYa.TEXT,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = place.sub.ifBlank { "2 этаж" },
                        color = IosYa.TEXT2,
                        fontSize = 14.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(IosYa.CARD)
                        .clickable(onClick = onDismiss),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        tint = IosYa.ICON,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (canRoute) {
                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = IosYa.CARD,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onFrom),
                    ) {
                        Text(
                            text = "Отсюда",
                            color = IosYa.TEXT,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = IosYa.BLUE,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onTo),
                    ) {
                        Text(
                            text = "Сюда",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IosAdminClosureInfoSheet(
    closure: IosAdminClosureVisual,
    bottomSafeDp: androidx.compose.ui.unit.Dp,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = Color.White,
        shadowElevation = 12.dp,
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = bottomSafeDp + 18.dp),
        ) {
            IosSheetHandle(onDismiss)
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Перекрытие организатора",
                        color = IosYa.RED,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = closure.title.ifBlank { "Перекрытие прохода" },
                        color = IosYa.TEXT,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(IosYa.CARD)
                        .clickable(onClick = onDismiss),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        tint = IosYa.ICON,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (closure.reason.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = closure.reason,
                    color = IosYa.TEXT,
                    fontSize = 15.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "2 этаж · маршруты автоматически строятся в обход",
                color = IosYa.TEXT2,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun IosPlanBottomSheet(
    fromPlace: IosPlace?,
    toPlace: IosPlace?,
    routes: List<IosRoute>,
    activeIdx: Int,
    busy: Boolean,
    message: String,
    accessible: Boolean,
    activeAdminClosureCount: Int,
    expanded: Boolean,
    bottomSafeDp: androidx.compose.ui.unit.Dp,
    onToggleExpand: () -> Unit,
    onClose: () -> Unit,
    onEditFrom: () -> Unit,
    onEditTo: () -> Unit,
    onSelectRoute: (Int) -> Unit,
    onToggleAccessible: () -> Unit,
    onStartGuidance: () -> Unit,
    onOpenSettings: () -> Unit,
    onTapManeuver: (IosManeuver) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = Color.White,
        shadowElevation = 10.dp,
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomSafeDp + 14.dp),
        ) {
            IosSheetHandle(onToggleExpand)

            // Header row: close button + From / To titles
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(IosYa.CARD)
                        .clickable(onClick = onClose),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Отменить маршрут",
                        tint = IosYa.ICON,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                ) {
                    Text(
                        text = "Откуда: " + (fromPlace?.title ?: "не выбрано") + " ▾",
                        color = IosYa.TEXT2,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onEditFrom)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Text(
                        text = "Куда: " + (toPlace?.title ?: "не выбрано") + " ▾",
                        color = IosYa.TEXT,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onEditTo)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.width(44.dp))
            }

            Spacer(Modifier.height(12.dp))

            // Route cards or status box
            val activeRoute = routes.getOrNull(activeIdx)
            if (routes.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = IosYa.CARD,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (busy) {
                                CircularProgressIndicator(
                                    color = IosYa.BLUE,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                text = message.ifEmpty { "Строим маршрут…" },
                                color = IosYa.TEXT,
                                fontSize = 15.sp,
                            )
                        }
                        if (!busy && (toPlace == null || fromPlace == null)) {
                            Spacer(Modifier.height(10.dp))
                            val pickFrom = toPlace != null
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = IosYa.BLUE,
                                modifier = Modifier.clickable {
                                    if (pickFrom) onEditFrom() else onEditTo()
                                },
                            ) {
                                Text(
                                    text = if (pickFrom) "Выбрать, откуда" else "Выбрать, куда",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    routes.forEachIndexed { idx, r ->
                        val on = idx == activeIdx
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (on) IosYa.BLUE else IosYa.CARD,
                            modifier = Modifier
                                .widthIn(min = 132.dp, max = 210.dp)
                                .clickable { onSelectRoute(idx) },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(
                                    text = r.label,
                                    color = if (on) Color(0xCCFFFFFF) else IosYa.TEXT2,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = fmtMinRu(r.time),
                                    color = if (on) Color.White else IosYa.TEXT,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = fmtDistRu(r.walk),
                                    color = if (on) Color(0xCCFFFFFF) else IosYa.TEXT2,
                                    fontSize = 17.sp,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "2 этаж · без лестниц",
                                    color = if (on) Color(0xCCFFFFFF) else IosYa.TEXT2,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (activeRoute != null) {
                    Spacer(Modifier.height(8.dp))
                    val infoText = if (activeRoute.unreachable) {
                        "Прямого прохода нет — маршрут ведёт как можно ближе"
                    } else {
                        val nm = activeRoute.maneuvers.count { it.isTurn }
                        buildString {
                            if (accessible) append("Без лестниц · ")
                            if (nm == 0) append("без поворотов")
                            else append("$nm ${pluralRu(nm, "манёвр", "манёвра", "манёвров")}")
                            if (activeAdminClosureCount > 0) append(" · учтены перекрытия: $activeAdminClosureCount")
                            append(if (expanded) " · ↓ скрыть шаги" else " · ↑ по шагам")
                        }
                    }
                    Text(
                        text = infoText,
                        color = if (activeRoute.unreachable) IosYa.WARN_ORANGE else IosYa.TEXT2,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onToggleExpand)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Action row: Accessible | "Поехали" | Settings
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (accessible) IosYa.ACC_ACTIVE_BG else IosYa.CARD)
                        .clickable(onClick = onToggleAccessible),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Accessible,
                        contentDescription = "Без лестниц и эскалаторов",
                        tint = if (accessible) IosYa.BLUE else IosYa.ICON,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Spacer(Modifier.width(12.dp))

                val canGo = routes.isNotEmpty()
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (canGo) IosYa.BLUE else IosYa.BLUE.copy(alpha = 0.4f),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clickable(enabled = canGo, onClick = onStartGuidance),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Поехали",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(IosYa.CARD)
                        .clickable(onClick = onOpenSettings),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Настройки",
                        tint = IosYa.ICON,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            // Expandable step-by-step maneuvers
            if (expanded && activeRoute != null) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = IosYa.DIVIDER)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Маршрут по шагам",
                    color = IosYa.TEXT2,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    var prevS = 0.0
                    for (m in activeRoute.maneuvers.filter { it.type != IosMType.START }) {
                        val segDist = max(1.0, m.s - prevS)
                        prevS = m.s
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onTapManeuver(m) }
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = maneuverIcon(m),
                                contentDescription = null,
                                tint = IosYa.ICON,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val stepTitle = if (m.type == IosMType.FINISH) {
                                    "Прибытие" + (toPlace?.title?.let { " · $it" } ?: "")
                                } else {
                                    m.text
                                }
                                Text(
                                    text = stepTitle,
                                    color = IosYa.TEXT,
                                    fontSize = 15.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (m.type != IosMType.FINISH && m.hint.isNotEmpty()) {
                                    Text(
                                        text = m.hint,
                                        color = IosYa.TEXT2,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = fmtDistRu(segDist),
                                color = IosYa.TEXT2,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IosGuideEtaSheet(
    route: IosRoute,
    remDist: Double,
    remTime: Double,
    progress: Float,
    stepIdx: Int,
    voiceMode: IosVoiceMode,
    expanded: Boolean,
    bottomSafeDp: androidx.compose.ui.unit.Dp,
    onToggleExpand: () -> Unit,
    onOverview: () -> Unit,
    onPrevStep: () -> Unit,
    onNextStep: () -> Unit,
    onCycleVoice: () -> Unit,
    onAskFinish: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        color = Color.White,
        shadowElevation = 10.dp,
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottomSafeDp + 12.dp),
        ) {
            IosSheetHandle(onToggleExpand)

            // Main ETA Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(IosYa.CARD)
                        .clickable(onClick = onOverview),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Route,
                        contentDescription = "Обзор маршрута",
                        tint = IosYa.ICON,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onToggleExpand,
                        ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = fmtDistRu(remDist),
                            color = IosYa.TEXT,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatEtaClock(remTime),
                            color = IosYa.TEXT,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = fmtMinRu(remTime),
                            color = IosYa.TEXT,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        color = IosYa.GREEN,
                        trackColor = Color(0xFFB5B4AF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(IosYa.CARD)
                        .clickable(onClick = onAskFinish),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Завершить маршрут",
                        tint = IosYa.ICON,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            if (expanded) {
                Spacer(Modifier.height(14.dp))
                // Step preview controls for manual walk-through
                if (route.maneuvers.size > 2) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(IosYa.CARD)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable(enabled = stepIdx > 1, onClick = onPrevStep),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = "Предыдущий шаг",
                                tint = if (stepIdx > 1) IosYa.TEXT else IosYa.TEXT2.copy(alpha = 0.4f),
                            )
                        }
                        Text(
                            text = "Шаг $stepIdx из ${(route.maneuvers.size - 1).coerceAtLeast(1)}",
                            color = IosYa.TEXT,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable(enabled = stepIdx + 1 < route.maneuvers.size, onClick = onNextStep),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Следующий шаг",
                                tint = if (stepIdx + 1 < route.maneuvers.size) IosYa.TEXT else IosYa.TEXT2.copy(alpha = 0.4f),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    IosGuideTile(
                        icon = Icons.Rounded.Route,
                        label = "Обзор",
                        modifier = Modifier.weight(1f),
                        onClick = onOverview,
                    )
                    IosGuideTile(
                        icon = voiceModeIcon(voiceMode),
                        label = when (voiceMode) {
                            IosVoiceMode.OFF -> "Звук выкл"
                            IosVoiceMode.IMPORTANT -> "Важные"
                            IosVoiceMode.ALL -> "Все подсказки"
                        },
                        modifier = Modifier.weight(1f),
                        onClick = onCycleVoice,
                    )
                }

                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = IosYa.RED_TINT,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAskFinish),
                ) {
                    Text(
                        text = "Завершить маршрут",
                        color = IosYa.RED,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 13.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun IosGuideTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = IosYa.CARD,
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
        ) {
            Icon(icon, contentDescription = label, tint = IosYa.ICON, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                color = IosYa.TEXT,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// =========================================================================
// Full-Screen Search / Directions Overlay ("Маршрут")
// =========================================================================

@Composable
private fun IosSearchOverlay(
    site: IosFloor2Site,
    searchItems: List<IosSearchItem>,
    editFrom: Boolean,
    autoFocus: Boolean,
    fromTitle: String?,
    toTitle: String?,
    suggestions: List<UpcomingRouteSuggestion>,
    topSafeDp: androidx.compose.ui.unit.Dp,
    bottomSafeDp: androidx.compose.ui.unit.Dp,
    onSwitchField: (Boolean) -> Unit,
    onClose: () -> Unit,
    onPickItem: (IosSearchItem) -> Unit,
    onPickSuggestion: (UpcomingRouteSuggestion) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val historyTitles = remember { readHistory() }

    LaunchedEffect(autoFocus) {
        if (autoFocus) runCatching { focusRequester.requestFocus() }
    }

    val results = remember(query, selectedCategory, searchItems) {
        when {
            query.isNotBlank() -> querySearchItems(searchItems, query, limit = 40)
            selectedCategory != null -> categorySearchItems(searchItems, selectedCategory!!, limit = 40)
            else -> emptyList()
        }
    }

    val nonEmptyCats = remember(searchItems) {
        IosCategories.CHIPS.filter { (id, _) -> categorySearchItems(searchItems, id, limit = 1).isNotEmpty() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .imePadding()
            .padding(top = topSafeDp, bottom = bottomSafeDp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {},
    ) {
        // Header: Back + "Маршрут"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(IosYa.CARD)
                    .clickable {
                        focusManager.clearFocus()
                        onClose()
                    },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Назад",
                    tint = IosYa.ICON,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = "Маршрут",
                color = IosYa.TEXT,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(44.dp))
        }

        // From / To selector rows
        IosEndpointRow(
            dotColor = Color(0xFFF44336),
            label = fromTitle ?: "Откуда (по умолчанию Вход № 1)",
            active = editFrom,
            onClick = { onSwitchField(true) },
        )
        HorizontalDivider(
            color = Color(0xFFE6E6E6),
            modifier = Modifier.padding(start = 60.dp, end = 16.dp),
        )
        IosEndpointRow(
            dotColor = IosYa.BLUE,
            label = toTitle ?: "Куда",
            active = !editFrom,
            onClick = { onSwitchField(false) },
        )

        // Search input field
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFF0F0F0))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = if (editFrom) "Откуда: зал, стенд 9–31, вход…" else "Куда: зал, стенд 9–31, сервис…",
                            color = IosYa.TEXT2,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            if (it.isNotBlank()) selectedCategory = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = IosYa.TEXT, fontSize = 17.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                if (query.isNotEmpty() || selectedCategory != null) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Очистить",
                        tint = IosYa.TEXT2,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable {
                                query = ""
                                selectedCategory = null
                            },
                    )
                }
            }
        }

        // Body: Results OR Category Chips + Enrolled Suggestions + History
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            if (query.isNotBlank() || selectedCategory != null) {
                if (selectedCategory != null && query.isBlank()) {
                    val catLabel = IosCategories.CHIPS.firstOrNull { it.first == selectedCategory }?.second ?: ""
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = catLabel,
                                color = IosYa.BLUE,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "Все категории",
                                color = IosYa.TEXT2,
                                fontSize = 13.sp,
                                modifier = Modifier.clickable { selectedCategory = null },
                            )
                        }
                    }
                }
                if (results.isEmpty()) {
                    item {
                        Text(
                            text = "Ничего не найдено",
                            color = IosYa.TEXT2,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                        )
                    }
                } else {
                    items(results) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    focusManager.clearFocus()
                                    onPickItem(item)
                                }
                                .padding(horizontal = 22.dp, vertical = 11.dp),
                        ) {
                            Text(
                                text = item.title,
                                color = IosYa.TEXT,
                                fontSize = 16.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.sub.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.sub,
                                    color = IosYa.TEXT2,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            } else {
                // Category chips grid (4 per row)
                item {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                        val rows = nonEmptyCats.chunked(4)
                        for (rowItems in rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            ) {
                                for ((id, label) in rowItems) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                focusManager.clearFocus()
                                                selectedCategory = id
                                            },
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(60.dp)
                                                .clip(CircleShape)
                                                .background(IosYa.CHIP_BG),
                                        ) {
                                            Icon(
                                                imageVector = categoryIcon(id),
                                                contentDescription = label,
                                                tint = IosYa.ICON,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = label,
                                            color = IosYa.TEXT,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                                repeat(4 - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                // Enrolled sessions / meetings suggestions
                if (suggestions.isNotEmpty() && !editFrom) {
                    item {
                        Text(
                            text = "Вы записаны",
                            color = IosYa.BLUE,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 22.dp, top = 14.dp, end = 16.dp, bottom = 4.dp),
                        )
                    }
                    items(suggestions.take(5)) { s ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    focusManager.clearFocus()
                                    onPickSuggestion(s)
                                }
                                .padding(horizontal = 22.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = s.title,
                                color = IosYa.TEXT,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = listOf(s.timeLabel, s.venueLabel.ifBlank { s.poiTitle })
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = meta,
                                    color = IosYa.TEXT2,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Recent destination history
                if (historyTitles.isNotEmpty()) {
                    val histItems = historyTitles.mapNotNull { h ->
                        val matches = querySearchItems(searchItems, h, limit = 5)
                        matches.firstOrNull { it.title == h } ?: matches.firstOrNull()
                    }
                    if (histItems.isNotEmpty()) {
                        item {
                            Text(
                                text = "История",
                                color = IosYa.TEXT2,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(start = 22.dp, top = 14.dp, end = 16.dp, bottom = 4.dp),
                            )
                        }
                        items(histItems) { item ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        focusManager.clearFocus()
                                        onPickItem(item)
                                    }
                                    .padding(horizontal = 22.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    color = IosYa.TEXT,
                                    fontSize = 16.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item.sub.isNotBlank()) {
                                    Text(
                                        text = item.sub,
                                        color = IosYa.TEXT2,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IosEndpointRow(
    dotColor: Color,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(26.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.22f)),
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            color = if (active) IosYa.TEXT else IosYa.TEXT2,
            fontSize = 17.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun maneuverIcon(m: IosManeuver): ImageVector = when (m.type) {
    IosMType.START -> Icons.Rounded.Straight
    IosMType.TAKE_LEFT -> Icons.Rounded.TurnSlightLeft
    IosMType.TAKE_RIGHT -> Icons.Rounded.TurnSlightRight
    IosMType.TURN_LEFT -> Icons.Rounded.TurnLeft
    IosMType.TURN_RIGHT -> Icons.Rounded.TurnRight
    IosMType.HARD_LEFT -> Icons.Rounded.TurnSharpLeft
    IosMType.HARD_RIGHT -> Icons.Rounded.TurnSharpRight
    IosMType.UTURN -> if (m.angle >= 0.0) Icons.Rounded.UTurnLeft else Icons.Rounded.UTurnRight
    IosMType.FINISH -> Icons.Rounded.Flag
}

private fun voiceModeIcon(m: IosVoiceMode): ImageVector = when (m) {
    IosVoiceMode.OFF -> Icons.AutoMirrored.Rounded.VolumeOff
    IosVoiceMode.IMPORTANT -> Icons.Rounded.NotificationsActive
    IosVoiceMode.ALL -> Icons.AutoMirrored.Rounded.VolumeUp
}

private fun categoryIcon(id: String): ImageVector = when (id) {
    "hall" -> Icons.Rounded.MeetingRoom
    "meet" -> Icons.Rounded.Groups
    "entrance" -> Icons.Rounded.DoorFront
    "food" -> Icons.Rounded.Coffee
    "wc" -> Icons.Rounded.Wc
    "escalator" -> Icons.Rounded.Escalator
    "lift" -> Icons.Rounded.Elevator
    "stair" -> Icons.Rounded.Stairs
    else -> Icons.Rounded.Info
}
