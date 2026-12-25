@file:Suppress("TooManyFunctions", "MagicNumber")

package ru.siriusbiotech.app.map3d.ios

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

// =============================================================================
// 1. Canonical Floor-2 Coordinates & S24 Ultra Photogrammetry Drop-In Slot
// =============================================================================

/**
 * Canonical Floor-2 metric coordinate system shared 1:1 across Android OpenGL ES 3.0,
 * iOS Metal / Compose Skia, WebGL2, and Samsung Galaxy S24 Ultra photogrammetry (.glb / .spz).
 *
 * Frame: `Floor2LocalMetric` (Right-Handed, Z-Up, 1.0 unit = 1.0 CAD Floor-2 m).
 *   - `+lx`: azimuth 180.78 deg (~South)
 *   - `+ly`: azimuth 90.78 deg (~East)
 *   - `+lz`: Up (`0.00 m` = Floor-2 walkable slab; datum `5.25 m` above Floor 1)
 *   - `PlanAbsolute = (lx + 200.0, ly + 110.0, lz + 5.25)`
 *   - `glTF Y-Up    = (gx = lx, gy = lz, gz = -ly)`, `det(M_Z_TO_Y) = +1` (no mirroring!)
 */
object IosFloor2Coords {
    const val CENTER_X: Double = 200.0
    const val CENTER_Y: Double = 110.0
    const val FLOOR2_ELEV_M: Double = 5.25
    const val NORTH_HEADING_RAD: Double = -1.584349
    const val NORTH_ROT_RAD: Double = 1.584349
    const val BIOTECH_PDF_ROT_RAD: Double = 0.307178 // +17.60 deg CW display orientation
    const val DEG_TO_RAD: Double = PI / 180.0
    const val RAD_TO_DEG: Double = 180.0 / PI

    /** Column-major 4x4 Floor2 Z-Up -> glTF Y-Up (`det = +1`). */
    val M_Z_TO_Y: FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 0f, -1f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f,
    )

    /** Column-major 4x4 glTF Y-Up -> Floor2 Z-Up (`det = +1`). */
    val M_Y_TO_Z: FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, -1f, 0f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun identity4x4(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun absToLocalX(ax: Double, cx: Double = CENTER_X): Float = (ax - cx).toFloat()
    fun absToLocalY(ay: Double, cy: Double = CENTER_Y): Float = (ay - cy).toFloat()

    /** Transforms glTF Y-Up point `(gx, gy, gz)` -> `Floor2LocalMetric (lx, ly, lz)`. */
    fun gltfYUpToFloor2ZUp(gx: Float, gy: Float, gz: Float, out: FloatArray, off: Int = 0) {
        out[off] = gx
        out[off + 1] = -gz
        out[off + 2] = gy
    }

    /** Transforms glTF Y-Up quaternion `(qx, qy, qz, qw)` by +90 deg about X (`M_Y_TO_Z`) for 3DGS splats. */
    fun gltfQuatToFloor2ZUp(qx: Float, qy: Float, qz: Float, qw: Float, out: FloatArray, off: Int = 0) {
        val s = 0.70710678f
        val rx = s * qw + s * qx
        val ry = s * qy - s * qz
        val rz = s * qz + s * qy
        val rw = s * qw - s * qx
        val inv = 1f / max(1e-7f, sqrt(rx * rx + ry * ry + rz * rz + rw * rw))
        out[off] = rx * inv
        out[off + 1] = ry * inv
        out[off + 2] = rz * inv
        out[off + 3] = rw * inv
    }

    /** Column-major 4x4 matrix multiply: `out = a * b`. */
    fun mulMat4(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        val r = if (out === a || out === b) FloatArray(16) else out
        for (col in 0 until 4) {
            val b0 = b[col * 4]; val b1 = b[col * 4 + 1]; val b2 = b[col * 4 + 2]; val b3 = b[col * 4 + 3]
            r[col * 4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            r[col * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            r[col * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            r[col * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
        if (r !== out) r.copyInto(out)
        return out
    }

    /** Column-major 4x4 perspective point projection. */
    fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray, off: Int = 0) {
        val w = m[3] * x + m[7] * y + m[11] * z + m[15]
        val iw = if (abs(w) > 1e-7f) 1f / w else 1f
        out[off] = (m[0] * x + m[4] * y + m[8] * z + m[12]) * iw
        out[off + 1] = (m[1] * x + m[5] * y + m[9] * z + m[13]) * iw
        out[off + 2] = (m[2] * x + m[6] * y + m[10] * z + m[14]) * iw
    }

    /** 1.5 m signed-distance feather mask matching `IosFloor2MetalShader.metal:photoZoneAlphaFactor`. */
    fun photoZoneAlphaFactor(lx: Float, ly: Float, clipAabb: FloatArray, photoFade: Float): Float {
        if (photoFade <= 0.001f || clipAabb.size < 4) return 1f
        val dLoX = lx - clipAabb[0]
        val dLoY = ly - clipAabb[1]
        val dHiX = clipAabb[2] - lx
        val dHiY = clipAabb[3] - ly
        val insideDist = min(min(dLoX, dLoY), min(dHiX, dHiY))
        val clipMask = smoothstep(-0.75f, 0.75f, insideDist)
        return lerp(1f, 1f - clipMask, photoFade)
    }

    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    fun wrapAngleRad(a: Double): Double {
        var v = a
        while (v > PI) v -= 2.0 * PI
        while (v <= -PI) v += 2.0 * PI
        return v
    }

    fun det3(m: FloatArray): Float =
        m[0] * (m[5] * m[10] - m[9] * m[6]) -
            m[4] * (m[1] * m[10] - m[9] * m[2]) +
            m[8] * (m[1] * m[6] - m[5] * m[2])
}

/** Three map presentation modes matching `programmatic_3d_floor2_spec.md` §3.4. */
enum class IosMap3DViewMode { PROGRAMMATIC_2D, PROGRAMMATIC_3D, HYBRID_3D_PHOTO }

/** Daylight & Dark architectural color themes matching Android `Map3DTheme`. */
enum class IosMap3DTheme { LIGHT, DARK }

/** Streaming S24 Ultra photogrammetry / 3DGS chunk descriptor (`floor2_scan_manifest.json`). */
data class IosFloor2ScanChunk(
    val chunkId: String,
    val label: String,
    val aabbLocal: FloatArray, // [minX, minY, minZ, maxX, maxY, maxZ]
    val featherMarginM: Float = 1.5f,
    val spzUrl: String? = null,
    val glbUrl: String? = null,
    val deltaTransformLocal4x4: FloatArray = IosFloor2Coords.identity4x4(),
    val suppressProgrammaticLayers: Set<String> = setOf("walls", "booths", "floor_tiles", "service_islands"),
)

data class IosFloor2ScanManifest(
    val revision: String = "",
    val chunks: List<IosFloor2ScanChunk> = emptyList(),
)

// =============================================================================
// 2. Theme Palettes (1:1 Android Light / Dark Parity)
// =============================================================================

data class IosMap3DPalette(
    val clearColor: Color,
    val skyHorizon: Color,
    val skyZenith: Color,
    val sunSkyRgb: FloatArray,
    val sunGroundRgb: FloatArray,
    val plinthTop: Int,
    val plinthSide: Int,
    val slabTop: Int,
    val slabSide: Int,
    val tileGridRgb: FloatArray,
    val islandTop: Int,
    val islandSide: Int,
    val islandRim: Int,
    val wallTop: Int,
    val wallSide: Int,
    val wallRim: Int,
    val hallGlass: Int,
    val hallPlinth: Int,
    val hallCornice: Int,
    val hallCrown: Int,
    val hallFloor: Int,
    val shelterGlass: Int,
    val shelterDark: Int,
    val shelterFloor: Int,
    val wcTop: Int,
    val wcSide: Int,
    val foyerPlenary: Int,
    val foyerZima: Int,
    val serviceBlue: Int,
    val serviceDesk: Int,
    val atomTierTop: Int,
    val atomTierRiser: Int,
    val atomSeat: Int,
    val atomStage: Int,
    val atomAisle: Int,
    val boothCarpet: Int,
    val boothWall: Int,
    val boothFascia: Int,
    val boothCounterTop: Int,
    val escWell: Int,
    val escBottom: Int,
    val escStep: Int,
    val escComb: Int,
    val escGlass: Int,
    val escHandrail: Int,
    val escUpHex: Int,
    val escDownHex: Int,
    val routeCore: Color,
    val routeCasing: Color,
    val routeAlt: Color,
    val routePassed: Color,
    val closureRed: Color,
    val closureStripe: Color,
    val hudSurface: Color,
    val hudInk: Color,
    val hudActiveBg: Color,
    val hudActiveInk: Color,
) {
    companion object {
        fun of(theme: IosMap3DTheme): IosMap3DPalette = when (theme) {
            IosMap3DTheme.LIGHT -> IosMap3DPalette(
                clearColor = Color(0xFFECEFEA),
                skyHorizon = Color(0xFFF4F8F7),
                skyZenith = Color(0xFFDCE9EC),
                sunSkyRgb = floatArrayOf(1.00f, 1.00f, 1.00f),
                sunGroundRgb = floatArrayOf(0.784f, 0.839f, 0.871f),
                plinthTop = 0xE4EFEF,
                plinthSide = 0xC3DFDC,
                slabTop = 0xF7FBFB,
                slabSide = 0xD6E5E5,
                tileGridRgb = hexToRgb(0xB8D4D1),
                islandTop = 0xDAEEEC,
                islandSide = 0xC7E1DF,
                islandRim = 0xB8D8D5,
                wallTop = 0xB0BECB,
                wallSide = 0x94A3B8,
                wallRim = 0xE2E8F0,
                hallGlass = 0x0F9D8A,
                hallPlinth = 0x0B7A6B,
                hallCornice = 0x0F9D8A,
                hallCrown = 0x5EEAD4,
                hallFloor = 0xD5F0EC,
                shelterGlass = 0x7C3AED,
                shelterDark = 0x5B21B6,
                shelterFloor = 0xEDE9FE,
                wcTop = 0xAEB6BE,
                wcSide = 0x959FA8,
                foyerPlenary = 0xC8EBE6,
                foyerZima = 0x249BA0,
                serviceBlue = 0x1EA7E1,
                serviceDesk = 0xFFFFFF,
                atomTierTop = 0xE6F4F1,
                atomTierRiser = 0x8AB5AF,
                atomSeat = 0xC89D7C,
                atomStage = 0xD8C2A6,
                atomAisle = 0x0F766E,
                boothCarpet = 0xE6F5F4,
                boothWall = 0xFFFFFF,
                boothFascia = 0x0F9D8A,
                boothCounterTop = 0x249BA0,
                escWell = 0x1E293B,
                escBottom = 0x0F172A,
                escStep = 0xCBD5E1,
                escComb = 0xFACC15,
                escGlass = 0x94A3B8,
                escHandrail = 0x1E293B,
                escUpHex = 0x38B2AC,
                escDownHex = 0x60A5FA,
                routeCore = Color(0xFF196EFF),
                routeCasing = Color(0xFFFFFFFF),
                routeAlt = Color(0xFF8CAFE8),
                routePassed = Color(0xFFAAB2BE),
                closureRed = Color(0xFFDC2626),
                closureStripe = Color(0xFFFFFFFF),
                hudSurface = Color(0xFFFFFFFF),
                hudInk = Color(0xFF0F172A),
                hudActiveBg = Color(0xFFE6F5F4),
                hudActiveInk = Color(0xFF0F6D72),
            )
            IosMap3DTheme.DARK -> IosMap3DPalette(
                clearColor = Color(0xFF0F161D),
                skyHorizon = Color(0xFF172430),
                skyZenith = Color(0xFF0A1016),
                sunSkyRgb = floatArrayOf(0.20f, 0.31f, 0.41f),
                sunGroundRgb = floatArrayOf(0.06f, 0.09f, 0.11f),
                plinthTop = 0x121C24,
                plinthSide = 0x1D2C39,
                slabTop = 0x17222D,
                slabSide = 0x1F2E3D,
                tileGridRgb = hexToRgb(0x263545),
                islandTop = 0x1C3038,
                islandSide = 0x16262E,
                islandRim = 0x27414B,
                wallTop = 0x475A6E,
                wallSide = 0x334354,
                wallRim = 0x64748B,
                hallGlass = 0x2EC4C9,
                hallPlinth = 0x0F6D72,
                hallCornice = 0x2EC4C9,
                hallCrown = 0x5EEAD4,
                hallFloor = 0x123338,
                shelterGlass = 0xA78BFA,
                shelterDark = 0x6D28D9,
                shelterFloor = 0x261A42,
                wcTop = 0x2E3B47,
                wcSide = 0x222D37,
                foyerPlenary = 0x13363B,
                foyerZima = 0x0F6D72,
                serviceBlue = 0x0284C7,
                serviceDesk = 0x1F2E3D,
                atomTierTop = 0x213640,
                atomTierRiser = 0x192B33,
                atomSeat = 0x2B4652,
                atomStage = 0x3B342E,
                atomAisle = 0x5EEAD4,
                boothCarpet = 0x1A2B36,
                boothWall = 0x243444,
                boothFascia = 0x2EC4C9,
                boothCounterTop = 0x0F6D72,
                escWell = 0x090E14,
                escBottom = 0x05080C,
                escStep = 0x334155,
                escComb = 0xFACC15,
                escGlass = 0x64748B,
                escHandrail = 0x0F172A,
                escUpHex = 0x2EC4C9,
                escDownHex = 0x60A5FA,
                routeCore = Color(0xFF3B82F6),
                routeCasing = Color(0xFFE2E8F0),
                routeAlt = Color(0xFF60A5FA),
                routePassed = Color(0xFF475569),
                closureRed = Color(0xFFEF4444),
                closureStripe = Color(0xFF1E293B),
                hudSurface = Color(0xFF17222D),
                hudInk = Color(0xFFF1F5F9),
                hudActiveBg = Color(0xFF0F3B40),
                hudActiveInk = Color(0xFF5EEAD4),
            )
        }

        fun hexToRgb(hex: Int): FloatArray = floatArrayOf(
            ((hex ushr 16) and 0xFF) / 255f,
            ((hex ushr 8) and 0xFF) / 255f,
            (hex and 0xFF) / 255f,
        )
    }
}

// =============================================================================
// 3. Pure-Kotlin Binary `floor2.bin` Parser (Zero JVM / Android Dependencies)
// =============================================================================

/** Raw decoded tensors from sanitized `floor2.bin` (`447,508` bytes). */
data class Floor2BinaryData(
    val wallXy: FloatArray,      // [N*2]
    val wallIdx: IntArray,       // [T*3]
    val roomXy: FloatArray,      // [R*2]
    val roomIdx: IntArray,       // [RT*3]
    val roomRgb: ByteArray,      // [R*3] unsigned RGB bytes
    val doorXy: FloatArray,      // [D*4] pairs of endpoints
    val stairXy: FloatArray,     // [S*4]
    val furnXy: FloatArray,      // [F*4]
    val extraLines: Map<String, FloatArray> = emptyMap(),
)

/**
 * Pure Kotlin Multiplatform binary parser for `floor2.bin`.
 * Format:
 *   bytes[0..3]         = uint32 LE headerLen
 *   bytes[4..4+hl-1]    = UTF-8 JSON array of {k, dtype, shape, off, len}
 *   dataBase            = (4 + headerLen + 3) & ~3
 */
object IosFloor2BinParser {
    private data class TensorDesc(val k: String, val dtype: String, val off: Int, val len: Int)

    fun parse(bytes: ByteArray): Floor2BinaryData {
        require(bytes.size >= 8) { "floor2.bin truncated (${bytes.size} bytes)" }
        val headerLen = readU32LE(bytes, 0)
        require(headerLen > 0 && 4 + headerLen <= bytes.size) { "Invalid floor2.bin headerLen=$headerLen" }
        val headerJson = bytes.decodeToString(4, 4 + headerLen)
        val dataBase = (4 + headerLen + 3) and 3.inv()
        val descs = parseTensorDescriptors(headerJson)

        fun floats(key: String): FloatArray {
            val d = descs[key] ?: return FloatArray(0)
            if (d.len <= 0) return FloatArray(0)
            val count = d.len / 4
            val out = FloatArray(count)
            var p = dataBase + d.off
            for (i in 0 until count) {
                out[i] = Float.fromBits(readI32LE(bytes, p))
                p += 4
            }
            return out
        }

        fun ints(key: String): IntArray {
            val d = descs[key] ?: return IntArray(0)
            if (d.len <= 0) return IntArray(0)
            val count = d.len / 4
            val out = IntArray(count)
            var p = dataBase + d.off
            for (i in 0 until count) {
                out[i] = readI32LE(bytes, p)
                p += 4
            }
            return out
        }

        fun ubytes(key: String): ByteArray {
            val d = descs[key] ?: return ByteArray(0)
            if (d.len <= 0) return ByteArray(0)
            return bytes.copyOfRange(dataBase + d.off, dataBase + d.off + d.len)
        }

        val extras = LinkedHashMap<String, FloatArray>()
        for (ek in listOf("roof_xy", "fence_xy", "path_xy", "edit_xy")) {
            val arr = floats(ek)
            if (arr.isNotEmpty()) extras[ek] = arr
        }

        return Floor2BinaryData(
            wallXy = floats("wall_xy"),
            wallIdx = ints("wall_idx"),
            roomXy = floats("room_xy"),
            roomIdx = ints("room_idx"),
            roomRgb = ubytes("room_rgb"),
            doorXy = floats("door_xy"),
            stairXy = floats("stair_xy"),
            furnXy = floats("furn_xy"),
            extraLines = extras,
        )
    }

    private fun readI32LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun readU32LE(b: ByteArray, off: Int): Int = readI32LE(b, off)

    /** Lightweight zero-dependency JSON parser specifically for floor2.bin tensor header arrays. */
    private fun parseTensorDescriptors(json: String): Map<String, TensorDesc> {
        val out = LinkedHashMap<String, TensorDesc>()
        val objRegex = Regex("""\{[^{}]*\}""")
        val strField = { body: String, key: String ->
            Regex(""""$key"\s*:\s*"([^"]*)"""").find(body)?.groupValues?.get(1).orEmpty()
        }
        val intField = { body: String, key: String ->
            Regex(""""$key"\s*:\s*(-?\d+)""").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }
        for (match in objRegex.findAll(json)) {
            val body = match.value
            val k = strField(body, "k")
            if (k.isNotEmpty()) {
                out[k] = TensorDesc(
                    k = k,
                    dtype = strField(body, "dtype"),
                    off = intField(body, "off"),
                    len = intField(body, "len"),
                )
            }
        }
        return out
    }
}

// =============================================================================
// 4. Domain Inputs: Routes, Admin Closures, Masked Zones, POI Overrides, Badges
// =============================================================================

data class IosPoiBadge3D(
    val id: String,
    val title: String,
    val shortTitle: String,
    val category: String,
    val lx: Float,
    val ly: Float,
    val lz: Float,
    val tetherBaseZ: Float,
    val accentHex: Int,
    val badgeNumber: Int? = null,
    val roomId: Int = 0,
    val priority: Int = 1,
)

data class IosAdminClosure3D(
    val id: String,
    val title: String,
    val reason: String = "",
    val floor: Int = 2,
    val kind: Kind = Kind.CIRCLE,
    val lx: Float = 0f,
    val ly: Float = 0f,
    val radiusM: Float = 4.0f,
    val polygonLocal: List<Pair<Float, Float>> = emptyList(),
    val active: Boolean = true,
) {
    enum class Kind { CIRCLE, POLYGON }
}

data class IosMaskedZone3D(
    val id: String,
    val label: String,
    val floor: Int = 2,
    val polygonLocal: List<Pair<Float, Float>>,
    val active: Boolean = true,
)

data class IosPoiOverride3D(
    val poiId: String,
    val name: String? = null,
    val shortName: String? = null,
    val lx: Float? = null,
    val ly: Float? = null,
    val hidden: Boolean = false,
)

data class IosRouteLeg3D(
    val pointsLocal: List<Pair<Float, Float>>,
    val progressMetres: Float = 0f,
    val isAlternative: Boolean = false,
    val altDeltaMin: Int = 0,
    val routeId: String = "active",
)

data class IosUserPose3D(
    val lx: Float,
    val ly: Float,
    val headingRad: Float = 0f,
    val accuracyM: Float = 2.5f,
)

sealed interface IosMap3DHitResult {
    data class Closure(val closure: IosAdminClosure3D) : IosMap3DHitResult
    data class Booth(val boothNumber: Int, val name: String, val lx: Float, val ly: Float) : IosMap3DHitResult
    data class Hall(val hallId: String, val name: String, val roomId: Int, val lx: Float, val ly: Float) : IosMap3DHitResult
    data class AltRoute(val routeId: String) : IosMap3DHitResult
    data class Poi(val badge: IosPoiBadge3D) : IosMap3DHitResult
    data class Ground(val lx: Float, val ly: Float) : IosMap3DHitResult
}

// =============================================================================
// 5. GPU Metal Buffer Representations & Skia 3D Face Representation
// =============================================================================

/**
 * Interleaved 11-float (44-byte) vertex buffer matching `IosFloor2MetalShader.metal:ArchVertexIn`
 * AND Android OpenGL ES 3.0 `MeshLayer` 1:1.
 */
class MetalArchBuffer(
    val name: String,
    val vertices: FloatArray,
    val indices: IntArray,
    val topZ: Float,
    val transparent: Boolean = false,
    val isFloorGrid: Boolean = false,
    val isGlass: Boolean = false,
    val suppressKey: String = name,
) {
    val vertexCount: Int get() = vertices.size / FLOATS_PER_VERTEX
    val triangleCount: Int get() = indices.size / 3

    companion object {
        const val FLOATS_PER_VERTEX = 11 // pos(3), norm(3), color(4), ao(1)
        const val STRIDE_BYTES = 44
    }
}

/**
 * Interleaved 6-float (24-byte) vertex buffer matching `IosFloor2MetalShader.metal:RibbonVertexIn`.
 */
class MetalRibbonBuffer(
    val name: String,
    val vertices: FloatArray,
    val indices: IntArray,
) {
    val vertexCount: Int get() = vertices.size / FLOATS_PER_VERTEX
    val triangleCount: Int get() = indices.size / 3

    companion object {
        const val FLOATS_PER_VERTEX = 6 // pos(3), uv(2), param(1)
        const val STRIDE_BYTES = 24
    }
}

/**
 * Interleaved 9-float (36-byte) vertex buffer matching `IosFloor2MetalShader.metal:HazardVertexIn`.
 */
class MetalHazardBuffer(
    val vertices: FloatArray,
    val indices: IntArray,
) {
    val vertexCount: Int get() = vertices.size / FLOATS_PER_VERTEX
    val triangleCount: Int get() = indices.size / 3

    companion object {
        const val FLOATS_PER_VERTEX = 9 // pos(3), norm(3), uv(2), kind(1)
        const val STRIDE_BYTES = 36
    }
}

/** Flat-shaded 3D primitive (triangle or quad) optimized for Compose/Skia 3D projective drawing. */
class SkiaPrimitive3D(
    val xs: FloatArray, // 3 or 4 vertices in Floor2LocalMetric
    val ys: FloatArray,
    val zs: FloatArray,
    val nx: Float,
    val ny: Float,
    val nz: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val alpha: Float,
    val ao: Float,
    val layerOrder: Int,   // Painter bucket: 0=plinth, 1=slab, 2=carpet/service, 3=walls/islands/booths/tiers, 4=glass, 5=escalators
    val rimTopZ: Float = 0f,
    val doubleSided: Boolean = false,
    val suppressKey: String = "",
) {
    val cx: Float = xs.average().toFloat()
    val cy: Float = ys.average().toFloat()
    val cz: Float = zs.average().toFloat()
}

/** Complete built 3D scene backing BOTH Compose/Skia projective rendering AND native iOS Metal MTKView. */
data class Floor2Scene3D(
    val archBuffers: List<MetalArchBuffer>,
    val escalatorRibbon: MetalRibbonBuffer,
    val skiaPrimitives: List<SkiaPrimitive3D>,
    val badges: List<IosPoiBadge3D>,
    val boothFootprints2D: List<SkiaPrimitive3D>, // Drawn flat only when extrudeK < 0.05
    val wallWeldedVerts: Int,
    val wallBoundaryEdges: Int,
    val wallNonManifoldEdges: Int,
    val atomCenterLx: Float,
    val atomCenterLy: Float,
    val atomTierCount: Int,
    val bboxLocal: FloatArray, // [minX, minY, maxX, maxY]
) {
    val totalMetalTriangles: Int get() = archBuffers.sumOf { it.triangleCount } + escalatorRibbon.triangleCount
}

/** Native Metal pipeline descriptor & uniform packer for `IosFloor2MetalShader.metal`. */
object IosMetalPipelineBridge {
    const val SHADER_SOURCE_FILE = "IosFloor2MetalShader.metal"
    const val FN_SKY_VERT = "skyBackdropVertex"
    const val FN_SKY_FRAG = "skyBackdropFragment"
    const val FN_WALL_VERT = "archWallVertex"
    const val FN_WALL_FRAG = "archWallFragment"
    const val FN_SLAB_VERT = "floorSlabVertex"
    const val FN_SLAB_FRAG = "floorSlabFragment"
    const val FN_GLASS_VERT = "glassHallVertex"
    const val FN_GLASS_FRAG = "glassHallFragment"
    const val FN_ESC_VERT = "escalatorBeltVertex"
    const val FN_ESC_FRAG = "escalatorBeltFragment"
    const val FN_ROUTE_VERT = "routeRibbonVertex"
    const val FN_ROUTE_FRAG = "routeRibbonFragment"
    const val FN_ROUTE_GLOW_FRAG = "routeGlowFragment"
    const val FN_ROUTE_SHADOW_FRAG = "routeShadowFragment"
    const val FN_CLOSURE_VERT = "closureBarrierVertex"
    const val FN_CLOSURE_FRAG = "closureBarrierFragment"
    const val FN_PIN_VERT = "pinRippleVertex"
    const val FN_PIN_FRAG = "pinRippleFragment"
    const val FN_AO_SKIRT_FRAG = "aoSkirtFragment"

    /**
     * Packs `FrameUniforms` (44 floats = 176 bytes, 16-byte aligned) matching
     * `IosFloor2MetalShader.metal:FrameUniforms` byte-for-byte.
     */
    fun packFrameUniforms(
        camera: IosCamera3DController,
        palette: IosMap3DPalette,
        timeSec: Float,
        photoClipAabb: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
        photoFade: Float = 0f,
        isDark: Boolean = false,
        out: FloatArray = FloatArray(44),
    ): FloatArray {
        // [0..15]: float4x4 viewProj (Metal z in [0, 1])
        camera.metalViewProjMat.copyInto(out, 0, 0, 16)
        // [16..19]: eyePosAndTime
        out[16] = camera.eyePos[0]; out[17] = camera.eyePos[1]; out[18] = camera.eyePos[2]; out[19] = timeSec
        // [20..23]: sunDirAndExtrudeK (normalized(-0.42, -0.58, 0.70))
        out[20] = -0.41931f; out[21] = -0.57905f; out[22] = 0.69885f; out[23] = camera.extrudeK
        // [24..27]: skyColorAndScale
        out[24] = palette.sunSkyRgb[0]; out[25] = palette.sunSkyRgb[1]; out[26] = palette.sunSkyRgb[2]; out[27] = camera.scale
        // [28..31]: groundColorAndFade
        out[28] = palette.sunGroundRgb[0]; out[29] = palette.sunGroundRgb[1]; out[30] = palette.sunGroundRgb[2]; out[31] = photoFade
        // [32..35]: photoClipAabb
        out[32] = photoClipAabb[0]; out[33] = photoClipAabb[1]; out[34] = photoClipAabb[2]; out[35] = photoClipAabb[3]
        // [36..39]: skyHorizonColor + pitchNorm
        out[36] = palette.skyHorizon.red; out[37] = palette.skyHorizon.green; out[38] = palette.skyHorizon.blue
        out[39] = (camera.pitchDeg / 62f).coerceIn(0f, 1f)
        // [40..43]: skyZenithColor + isDarkTheme
        out[40] = palette.skyZenith.red; out[41] = palette.skyZenith.green; out[42] = palette.skyZenith.blue
        out[43] = if (isDark) 1f else 0f
        return out
    }
}

// =============================================================================
// 6. Programmatic 3D Floor-2 Geometry Extruder (1:1 Spec & Android Parity)
// =============================================================================

object IosFloor2MeshBuilder {
    private data class BoothDef(
        val number: Int,
        val name: String,
        val lx: Float,
        val ly: Float,
        val w: Float,
        val d: Float,
        val fx: Float,
        val fy: Float,
    )

    private data class EscalatorDef(
        val id: String,
        val name: String,
        val cx: Float,
        val cy: Float,
        val runLen: Float,
        val totalW: Float,
        val ux: Float,
        val uy: Float,
        val badgeLx: Float,
        val badgeLy: Float,
    )

    private data class HallMeta(
        val id: String,
        val name: String,
        val shortName: String,
        val roomId: Int,
        val lx: Float,
        val ly: Float,
        val isShelter: Boolean = false,
        val isAtom: Boolean = false,
        val priority: Int = 3,
    )

    private val BOOTHS: List<BoothDef> = listOf(
        BoothDef(9, "ТД ХИММЕД", -71.45f, 93.25f, 4.6f, 4.4f, 0f, -1f),
        BoothDef(10, "Eminence", -65.15f, 89.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(11, "Компания Хеликон", -65.15f, 83.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(12, "ДИАЭМ", -65.15f, 77.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(13, "BioEngine", -65.15f, 71.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(14, "Озон фармацевтика / Мабскейл", -65.15f, 65.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(15, "Физлабприбор", -65.15f, 59.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(16, "Лакопа", -65.15f, 53.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(17, "Артбиолент", -65.15f, 47.95f, 3.4f, 3.6f, -1f, 0f),
        BoothDef(18, "АстраЗенека", -79.25f, 80.35f, 4.6f, 4.4f, 1f, 0f),
        BoothDef(19, "Генериум", -83.15f, 70.15f, 4.6f, 4.4f, 1f, 0f),
        BoothDef(20, "Биолайн", -83.15f, 46.15f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(21, "НИИ ХимРар", -82.55f, 40.45f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(22, "Биомирикс", -82.55f, 35.05f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(23, "Владисарт", -82.55f, 29.65f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(24, "Биолабмикс", -82.55f, 23.95f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(25, "Компания Пущинские Лаборатории", -82.55f, 18.55f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(26, "АлианБио", -82.55f, 13.15f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(27, "Гринвэн", -83.15f, 7.45f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(28, "Техноинфо", -83.45f, 2.05f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(29, "Фармсервис", -84.65f, -3.35f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(30, "БМК Групп", -85.55f, -9.05f, 3.4f, 3.6f, 1f, 0f),
        BoothDef(31, "Информац. партнер", -87.05f, -14.45f, 3.4f, 3.6f, 1f, 0f),
    )

    private val ESCALATORS: List<EscalatorDef> = listOf(
        EscalatorDef("entrance_1", "Вход № 1", -54.39f, 7.41f, 12.66f, 6.20f, 0.4738f, -0.8806f, -51.95f, 2.65f),
        EscalatorDef("entrance_2", "Вход № 2", 67.92f, 28.25f, 11.34f, 5.80f, 0.5212f, 0.8534f, 71.95f, 34.75f),
        EscalatorDef("escalator_mini", "Постерная сессия", -69.36f, 121.83f, 12.32f, 5.20f, -1.0000f, 0.0052f, -75.95f, 121.75f),
    )

    private val HALL_CATALOG: List<HallMeta> = listOf(
        HallMeta("hall_1", "1. Зал «Мишень»", "1. Мишень", 1245, -132.65f, 140.95f),
        HallMeta("hall_2", "2. Зал «Зима»", "2. Зима", 1579, -74.15f, -63.95f),
        HallMeta("hall_3", "3. Зал «Молекула»", "3. Молекула", 1139, -98.75f, 173.65f),
        HallMeta("hall_4", "4. Зал «Геном»", "4. Геном", 1067, -99.65f, 189.55f),
        HallMeta("hall_5", "5. Зал «Вектор»", "5. Вектор", 1141, -59.45f, 161.95f),
        HallMeta("hall_6", "6. Зал «Лиганд»", "6. Лиганд", 1138, -131.15f, 173.65f),
        HallMeta("hall_7", "7. Зал «Динамика»", "7. Динамика", 1162, -132.65f, 157.15f),
        HallMeta("hall_8", "8. Комната спикеров", "8. Спикеры", 1066, -131.15f, 189.55f),
        HallMeta("plenary", "Зал пленарных заседаний", "Пленарный зал", 1055, 4.15f, 173.95f, priority = 4),
        HallMeta("atom", "Зал «Атом»", "Зал «Атом»", 1165, 123.55f, 98.05f, isAtom = true, priority = 4),
        HallMeta("library", "Библиотека", "Библиотека", 1325, 82.45f, 98.05f),
        HallMeta("ukrytie", "Укрытие", "Укрытие", 1251, -103.25f, 140.95f, isShelter = true, priority = 2),
    )

    /** Dynamic array accumulator for interleaved Metal buffers. */
    private class ArchAccum(
        val name: String,
        val topZ: Float,
        val transparent: Boolean = false,
        val isFloorGrid: Boolean = false,
        val isGlass: Boolean = false,
        val suppressKey: String = name,
    ) {
        private var verts = FloatArray(1024 * 11)
        private var vLen = 0
        private var idxs = IntArray(1024 * 3)
        private var iLen = 0
        var vCount = 0; private set

        private fun ensureVerts(extraFloats: Int) {
            if (vLen + extraFloats > verts.size) {
                verts = verts.copyOf(max(verts.size * 2, vLen + extraFloats))
            }
        }

        private fun ensureIdxs(extraInts: Int) {
            if (iLen + extraInts > idxs.size) {
                idxs = idxs.copyOf(max(idxs.size * 2, iLen + extraInts))
            }
        }

        fun addVertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float, a: Float, ao: Float): Int {
            ensureVerts(11)
            val id = vCount++
            verts[vLen++] = x; verts[vLen++] = y; verts[vLen++] = z
            verts[vLen++] = nx; verts[vLen++] = ny; verts[vLen++] = nz
            verts[vLen++] = r; verts[vLen++] = g; verts[vLen++] = b; verts[vLen++] = a
            verts[vLen++] = ao
            return id
        }

        fun addTri(i0: Int, i1: Int, i2: Int) {
            ensureIdxs(3)
            idxs[iLen++] = i0; idxs[iLen++] = i1; idxs[iLen++] = i2
        }

        fun build(): MetalArchBuffer = MetalArchBuffer(
            name = name,
            vertices = verts.copyOf(vLen),
            indices = idxs.copyOf(iLen),
            topZ = topZ,
            transparent = transparent,
            isFloorGrid = isFloorGrid,
            isGlass = isGlass,
            suppressKey = suppressKey,
        )
    }

    private class RibbonAccum(val name: String) {
        private var verts = FloatArray(256 * 6)
        private var vLen = 0
        private var idxs = IntArray(256 * 3)
        private var iLen = 0
        var vCount = 0; private set

        fun addVertex(x: Float, y: Float, z: Float, u: Float, v: Float, param: Float): Int {
            if (vLen + 6 > verts.size) verts = verts.copyOf(max(verts.size * 2, vLen + 6))
            val id = vCount++
            verts[vLen++] = x; verts[vLen++] = y; verts[vLen++] = z
            verts[vLen++] = u; verts[vLen++] = v; verts[vLen++] = param
            return id
        }

        fun addTri(i0: Int, i1: Int, i2: Int) {
            if (iLen + 3 > idxs.size) idxs = idxs.copyOf(max(idxs.size * 2, iLen + 3))
            idxs[iLen++] = i0; idxs[iLen++] = i1; idxs[iLen++] = i2
        }

        fun build(): MetalRibbonBuffer = MetalRibbonBuffer(name, verts.copyOf(vLen), idxs.copyOf(iLen))
    }

    private data class RoomComponent(
        val triList: IntArray, // tri indices into roomIdx / 3
        val colorHex: Int,
        val semantic: String,
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float,
    )

    /**
     * Programmatically extrudes the complete Floor-2 3D scene directly from `floor2.bin`.
     * Matches Android `Floor2Mesh3DBuilder` and Python `generate_floor2_3d_glb.py` 1:1.
     */
    fun buildScene(
        bin: Floor2BinaryData,
        theme: IosMap3DTheme = IosMap3DTheme.LIGHT,
        poiOverrides: Map<String, IosPoiOverride3D> = emptyMap(),
        maskedZones: List<IosMaskedZone3D> = emptyList(),
    ): Floor2Scene3D {
        val pal = IosMap3DPalette.of(theme)
        val skiaPrims = ArrayList<SkiaPrimitive3D>(48_000)
        val booth2dPrims = ArrayList<SkiaPrimitive3D>(120)

        val bPlinth = ArchAccum("outer_plinth", topZ = -0.02f, suppressKey = "floor_tiles")
        val bSlab = ArchAccum("floor_slab", topZ = 0f, isFloorGrid = true, suppressKey = "floor_tiles")
        val bFoyer = ArchAccum("foyers_services", topZ = 0.15f, suppressKey = "floor_tiles")
        val bIslands = ArchAccum("service_islands", topZ = 3.60f, suppressKey = "service_islands")
        val bWcs = ArchAccum("public_wcs", topZ = 3.20f, suppressKey = "walls")
        val bWalls = ArchAccum("walls", topZ = 3.80f, suppressKey = "walls")
        val bHallsOpaque = ArchAccum("halls_opaque", topZ = 4.20f, suppressKey = "halls")
        val bHallsGlass = ArchAccum("halls_glass", topZ = 4.20f, transparent = true, isGlass = true, suppressKey = "halls")
        val bAtom = ArchAccum("atom_amphitheater", topZ = 3.60f, suppressKey = "halls")
        val bBooths = ArchAccum("booths", topZ = 2.80f, suppressKey = "booths")
        val bEscSolid = ArchAccum("escalators_solid", topZ = 1.05f, suppressKey = "escalators")
        val bEscGlass = ArchAccum("escalators_glass", topZ = 1.05f, transparent = true, isGlass = true, suppressKey = "escalators")
        val bEscRibbon = RibbonAccum("escalators_belt")

        // Helpers that simultaneously feed Metal interleaved buffers AND Skia 3D primitives
        fun rgb(hex: Int): FloatArray = IosMap3DPalette.hexToRgb(hex)

        fun emitTri(
            acc: ArchAccum,
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            nx: Float, ny: Float, nz: Float,
            hex: Int, alpha: Float, ao: Float,
            layerOrder: Int,
            rimTopZ: Float = 0f,
            doubleSided: Boolean = false,
            toSkia: MutableList<SkiaPrimitive3D>? = skiaPrims,
        ) {
            val c = rgb(hex)
            val i0 = acc.addVertex(x0, y0, z0, nx, ny, nz, c[0], c[1], c[2], alpha, ao)
            val i1 = acc.addVertex(x1, y1, z1, nx, ny, nz, c[0], c[1], c[2], alpha, ao)
            val i2 = acc.addVertex(x2, y2, z2, nx, ny, nz, c[0], c[1], c[2], alpha, ao)
            acc.addTri(i0, i1, i2)
            (toSkia ?: skiaPrims).add(
                SkiaPrimitive3D(
                    xs = floatArrayOf(x0, x1, x2),
                    ys = floatArrayOf(y0, y1, y2),
                    zs = floatArrayOf(z0, z1, z2),
                    nx = nx, ny = ny, nz = nz,
                    r = c[0], g = c[1], b = c[2], alpha = alpha, ao = ao,
                    layerOrder = layerOrder, rimTopZ = rimTopZ,
                    doubleSided = doubleSided, suppressKey = acc.suppressKey,
                ),
            )
        }

        fun emitQuad(
            acc: ArchAccum,
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float,
            hex: Int, alpha: Float,
            aoBot: Float, aoTop: Float,
            layerOrder: Int,
            rimTopZ: Float = 0f,
            doubleSided: Boolean = false,
            u0: Float = aoBot, u1: Float = aoBot,
        ) {
            val c = rgb(hex)
            val i0 = acc.addVertex(x0, y0, z0, nx, ny, nz, c[0], c[1], c[2], alpha, u0)
            val i1 = acc.addVertex(x1, y1, z1, nx, ny, nz, c[0], c[1], c[2], alpha, u1)
            val i2 = acc.addVertex(x2, y2, z2, nx, ny, nz, c[0], c[1], c[2], alpha, if (acc.isGlass) u1 else aoTop)
            val i3 = acc.addVertex(x3, y3, z3, nx, ny, nz, c[0], c[1], c[2], alpha, if (acc.isGlass) u0 else aoTop)
            acc.addTri(i0, i1, i2)
            acc.addTri(i0, i2, i3)
            skiaPrims.add(
                SkiaPrimitive3D(
                    xs = floatArrayOf(x0, x1, x2, x3),
                    ys = floatArrayOf(y0, y1, y2, y3),
                    zs = floatArrayOf(z0, z1, z2, z3),
                    nx = nx, ny = ny, nz = nz,
                    r = c[0], g = c[1], b = c[2], alpha = alpha, ao = 0.5f * (aoBot + aoTop),
                    layerOrder = layerOrder, rimTopZ = rimTopZ,
                    doubleSided = doubleSided, suppressKey = acc.suppressKey,
                ),
            )
        }

        fun emitOrientedBox(
            acc: ArchAccum,
            cx: Float, cy: Float, z0: Float, z1: Float,
            lenU: Float, widV: Float, ux: Float, uy: Float,
            sideHex: Int, topHex: Int = sideHex,
            aoBot: Float = 0.80f, layerOrder: Int = 3, rimTopZ: Float = 0f,
        ) {
            val vx = -uy; val vy = ux
            val hu = 0.5f * lenU; val hv = 0.5f * widV
            val px = floatArrayOf(
                cx - hu * ux - hv * vx,
                cx + hu * ux - hv * vx,
                cx + hu * ux + hv * vx,
                cx - hu * ux + hv * vx,
            )
            val py = floatArrayOf(
                cy - hu * uy - hv * vy,
                cy + hu * uy - hv * vy,
                cy + hu * uy + hv * vy,
                cy - hu * uy + hv * vy,
            )
            // Top face
            emitQuad(
                acc,
                px[0], py[0], z1, px[1], py[1], z1, px[2], py[2], z1, px[3], py[3], z1,
                0f, 0f, 1f, topHex, 1f, 1f, 1f, layerOrder,
            )
            // 4 side faces (CCW outward)
            val fnx = floatArrayOf(-vx, ux, vx, -ux)
            val fny = floatArrayOf(-vy, uy, vy, -uy)
            for (fi in 0 until 4) {
                val nfi = (fi + 1) and 3
                emitQuad(
                    acc,
                    px[fi], py[fi], z0,
                    px[nfi], py[nfi], z0,
                    px[nfi], py[nfi], z1,
                    px[fi], py[fi], z1,
                    fnx[fi], fny[fi], 0f, sideHex, 1f, aoBot, 1f, layerOrder, rimTopZ,
                )
            }
        }

        fun emitSegmentBox(
            acc: ArchAccum,
            x0: Float, y0: Float, x1: Float, y1: Float,
            thickness: Float, z0: Float, z1: Float,
            hex: Int, topHex: Int = hex, aoBot: Float = 0.82f, layerOrder: Int = 3, rimTopZ: Float = 0f,
        ) {
            val dx = x1 - x0; val dy = y1 - y0
            val len = hypot(dx, dy)
            if (len < 1e-4f) return
            emitOrientedBox(
                acc, 0.5f * (x0 + x1), 0.5f * (y0 + y1), z0, z1,
                len, thickness, dx / len, dy / len, hex, topHex, aoBot, layerOrder, rimTopZ,
            )
        }

        // Escalator shaft cutout OBBs punched cleanly through BOTH outer plinth & corridor slab
        val escCutouts = ESCALATORS.map { esc ->
            val halfR = 0.5f * esc.runLen
            val halfW = 0.5f * esc.totalW
            val uTopStart = halfR - 1.4f
            val uMid = 0.5f * (-halfR + uTopStart)
            val halfU = 0.5f * (uTopStart + halfR)
            CutoutObb(
                cx = esc.cx + uMid * esc.ux,
                cy = esc.cy + uMid * esc.uy,
                halfU = halfU,
                halfV = halfW,
                ux = esc.ux,
                uy = esc.uy,
            )
        }

        // ---------------------------------------------------------------------
        // A. Order-Safe Room Components Classification (Invariant #1)
        // ---------------------------------------------------------------------
        val roomComps = classifyRoomComponents(bin)
        val hallBoundaryLoops = ArrayList<Pair<RoomComponent, List<Pair<Float, Float>>>>()

        for (comp in roomComps) {
            when (comp.semantic) {
                "OUTER_SHELL_BASE" -> extrudeTriComponent(
                    bin.roomXy, bin.roomIdx, comp.triList, -0.35f, -0.02f,
                    bPlinth, pal.plinthTop, pal.plinthSide, 0.86f, 0, ::emitTri, ::emitQuad,
                    cutouts = escCutouts,
                )
                "CORRIDOR_SLAB" -> extrudeTriComponent(
                    bin.roomXy, bin.roomIdx, comp.triList, -0.30f, 0.00f,
                    bSlab, pal.slabTop, pal.slabSide, 0.84f, 1, ::emitTri, ::emitQuad,
                    cutouts = escCutouts,
                )
                "SERVICE_ISLAND_MASSING" -> extrudeTriComponent(
                    bin.roomXy, bin.roomIdx, comp.triList, 0.00f, 3.60f,
                    bIslands, pal.islandTop, pal.islandSide, 0.78f, 3, ::emitTri, ::emitQuad, rimTopZ = 3.60f,
                )
                "HALL_FOYER" -> {
                    val col = if (comp.colorHex == 0x249BA0) pal.foyerZima else pal.foyerPlenary
                    extrudeTriComponent(
                        bin.roomXy, bin.roomIdx, comp.triList, 0.00f, 0.025f,
                        bFoyer, col, col, 0.96f, 2, ::emitTri, ::emitQuad,
                    )
                }
                "PUBLIC_WC" -> extrudeTriComponent(
                    bin.roomXy, bin.roomIdx, comp.triList, 0.00f, 3.20f,
                    bWcs, pal.wcTop, pal.wcSide, 0.78f, 3, ::emitTri, ::emitQuad,
                )
                "SERVICE_STRIP" -> extrudeTriComponent(
                    bin.roomXy, bin.roomIdx, comp.triList, 0.00f, 0.15f,
                    bFoyer, pal.serviceBlue, pal.serviceBlue, 0.88f, 2, ::emitTri, ::emitQuad,
                )
                "HALL_TEAL", "SHELTER_PURPLE" -> {
                    val isShelter = comp.semantic == "SHELTER_PURPLE"
                    val isAtom = !isShelter && comp.minX > 100f && comp.maxX > 135f
                    val zTop = if (isShelter) 4.00f else 4.20f
                    val carpetHex = if (isShelter) pal.shelterFloor else pal.hallFloor
                    val plinthHex = if (isShelter) pal.shelterDark else pal.hallPlinth
                    val glassHex = if (isShelter) pal.shelterGlass else pal.hallGlass
                    val corniceHex = if (isShelter) pal.shelterGlass else pal.hallCornice
                    val ceilAlpha = if (isAtom) 0.07f else if (isShelter) 0.16f else 0.14f

                    // Interior acoustic floor (z = 0.015 m) & translucent ceiling cap (z = zTop)
                    for (ti in comp.triList) {
                        val a = bin.roomIdx[ti * 3]; val b = bin.roomIdx[ti * 3 + 1]; val c = bin.roomIdx[ti * 3 + 2]
                        val ax = bin.roomXy[a * 2]; val ay = bin.roomXy[a * 2 + 1]
                        val bx = bin.roomXy[b * 2]; val by = bin.roomXy[b * 2 + 1]
                        val cx = bin.roomXy[c * 2]; val cy = bin.roomXy[c * 2 + 1]
                        emitTri(bHallsOpaque, ax, ay, 0.015f, bx, by, 0.015f, cx, cy, 0.015f, 0f, 0f, 1f, carpetHex, 1f, 1f, 2)
                        emitTri(bHallsGlass, ax, ay, zTop, bx, by, zTop, cx, cy, zTop, 0f, 0f, 1f, glassHex, ceilAlpha, 1f, 4, doubleSided = true)
                    }

                    // Three-zone perimeter glazing envelope from exact boundary edges
                    val bnd = extractComponentBoundaryEdges(bin.roomXy, bin.roomIdx, comp.triList)
                    var arcU = 0f
                    for (e in bnd) {
                        val dx = e.x1 - e.x0; val dy = e.y1 - e.y0
                        val segLen = hypot(dx, dy)
                        if (segLen < 0.08f) continue
                        val nx = dy / segLen; val ny = -dx / segLen
                        val zGlassTop = zTop - 0.25f
                        // 1. Solid base plinth (0.00..0.75 m)
                        emitSegmentBox(bHallsOpaque, e.x0, e.y0, e.x1, e.y1, 0.14f, 0f, 0.75f, plinthHex, plinthHex, 0.78f, 3)
                        // 2. Translucent tinted glazing (0.75..zGlassTop)
                        emitQuad(
                            bHallsGlass,
                            e.x0, e.y0, 0.75f, e.x1, e.y1, 0.75f, e.x1, e.y1, zGlassTop, e.x0, e.y0, zGlassTop,
                            nx, ny, 0f, glassHex, if (isShelter) 0.36f else 0.32f, 0.92f, 1f, 4,
                            doubleSided = true, u0 = arcU, u1 = arcU + segLen,
                        )
                        // 3. Opaque accent cornice header (zGlassTop..zTop)
                        emitSegmentBox(bHallsOpaque, e.x0, e.y0, e.x1, e.y1, 0.18f, zGlassTop, zTop, corniceHex, corniceHex, 0.92f, 3, rimTopZ = zTop)
                        arcU += segLen
                    }
                    if (isAtom) {
                        hallBoundaryLoops.add(comp to orderBoundaryLoop(bnd))
                    }
                }
                "BOOTH_2D_FOOTPRINT" -> {
                    // Store flat 2D footprint for pitch=0° parity; hidden when 3D cubicles render
                    for (ti in comp.triList) {
                        val a = bin.roomIdx[ti * 3]; val b = bin.roomIdx[ti * 3 + 1]; val c = bin.roomIdx[ti * 3 + 2]
                        emitTri(
                            bBooths,
                            bin.roomXy[a * 2], bin.roomXy[a * 2 + 1], 0.01f,
                            bin.roomXy[b * 2], bin.roomXy[b * 2 + 1], 0.01f,
                            bin.roomXy[c * 2], bin.roomXy[c * 2 + 1], 0.01f,
                            0f, 0f, 1f, comp.colorHex, 1f, 1f, 2, toSkia = booth2dPrims,
                        )
                    }
                }
            }
        }

        // Dynamic Admin Masked Zones extruded with pale-mint service island shader (z = 0..3.60 m)
        for (mz in maskedZones) {
            if (!mz.active || mz.floor != 2 || mz.polygonLocal.size < 3) continue
            val poly = ensureCcw(mz.polygonLocal)
            val tris = earClipTriangulate(poly)
            for (t in tris) {
                val p0 = poly[t[0]]; val p1 = poly[t[1]]; val p2 = poly[t[2]]
                emitTri(bIslands, p0.first, p0.second, 3.60f, p1.first, p1.second, 3.60f, p2.first, p2.second, 3.60f, 0f, 0f, 1f, pal.islandTop, 1f, 1f, 3)
            }
            for (i in poly.indices) {
                val p0 = poly[i]; val p1 = poly[(i + 1) % poly.size]
                val dx = p1.first - p0.first; val dy = p1.second - p0.second
                val len = hypot(dx, dy)
                if (len < 1e-4f) continue
                emitQuad(
                    bIslands,
                    p0.first, p0.second, 0f, p1.first, p1.second, 0f, p1.first, p1.second, 3.60f, p0.first, p0.second, 3.60f,
                    dy / len, -dx / len, 0f, pal.islandSide, 1f, 0.78f, 1f, 3, rimTopZ = 3.60f,
                )
            }
        }

        // Partnering 20 B2B tables & Consultation desks (Layer 1b)
        for (k in 0 until 20) {
            val tx = 4.0f + k * (40.0f / 19.0f)
            emitOrientedBox(bFoyer, tx, 125.0f, 0.15f, 0.75f, 0.90f, 0.90f, 1f, 0f, pal.serviceDesk, pal.boothCounterTop, 0.84f, 3)
        }
        for (k in 0 until 6) {
            val ty = 88.0f + k * (23.0f / 5.0f)
            emitOrientedBox(bFoyer, -130.8f, ty, 0.15f, 0.95f, 0.75f, 1.45f, 1f, 0f, pal.serviceDesk, pal.boothCounterTop, 0.84f, 3)
        }

        // ---------------------------------------------------------------------
        // B. Welded Architectural Walls (Layer 3a) — Exact 0.1 mm Welding (G2)
        // ---------------------------------------------------------------------
        val wallTopo = buildWeldedWalls(bin, bWalls, pal, ::emitTri, ::emitQuad)

        // ---------------------------------------------------------------------
        // C. Door Thresholds & 9 Carved NW Conference Portal Frames (Layer 3b)
        // ---------------------------------------------------------------------
        val doorCount = bin.doorXy.size / 4
        val carvedStart = max(0, doorCount - 9)
        for (di in carvedStart until doorCount) {
            val x0 = bin.doorXy[di * 4]; val y0 = bin.doorXy[di * 4 + 1]
            val x1 = bin.doorXy[di * 4 + 2]; val y1 = bin.doorXy[di * 4 + 3]
            val dx = x1 - x0; val dy = y1 - y0
            val len = hypot(dx, dy)
            if (len < 0.5f) continue
            val ux = dx / len; val uy = dy / len
            emitOrientedBox(bHallsOpaque, x0, y0, 0f, 3.80f, 0.18f, 0.36f, ux, uy, pal.hallCornice, pal.hallCornice, 0.80f, 3)
            emitOrientedBox(bHallsOpaque, x1, y1, 0f, 3.80f, 0.18f, 0.36f, ux, uy, pal.hallCornice, pal.hallCornice, 0.80f, 3)
            emitOrientedBox(bHallsOpaque, 0.5f * (x0 + x1), 0.5f * (y0 + y1), 2.65f, 3.80f, len + 0.18f, 0.34f, ux, uy, pal.hallCornice, pal.hallCornice, 0.92f, 3)
        }

        // ---------------------------------------------------------------------
        // D. Hero Geometry: Зал «Атом» 12-Tier Stepped Amphitheater from furn_xy
        // ---------------------------------------------------------------------
        val atomCenter = fitAtomConcentricCenter(bin.furnXy)
        val atomPoly = hallBoundaryLoops.firstOrNull()?.second?.let { ensureCcw(it) }
        val atomTiersBuilt = buildAtomAmphitheater(
            bin.furnXy, atomCenter.first, atomCenter.second, atomPoly, bAtom, pal, ::emitTri, ::emitQuad, ::emitSegmentBox,
        )

        // ---------------------------------------------------------------------
        // E. Exhibition Booths 9-31 (Layer 5: 23 U-Shaped Open-Front Cubicles)
        // ---------------------------------------------------------------------
        val wallT = 0.14f
        val badges = ArrayList<IosPoiBadge3D>(64)

        for (b in BOOTHS) {
            val ov = poiOverrides["booth_${b.number}"] ?: poiOverrides["stand-${b.number}"]
            if (ov?.hidden == true) continue
            val bx = ov?.lx ?: b.lx
            val by = ov?.ly ?: b.ly
            val ux = b.fx; val uy = b.fy
            val vx = -uy; val vy = ux
            val depthF = if (abs(ux) > 0.5f) b.w else b.d
            val spanW = if (abs(ux) > 0.5f) b.d else b.w

            // Carpet plinth (0..0.08 m)
            emitOrientedBox(bBooths, bx, by, 0f, 0.08f, depthF, spanW, ux, uy, pal.boothFascia, pal.boothCarpet, 0.85f, 3)
            // Back wall (-u, 0.08..2.80 m)
            val backOff = -0.5f * (depthF - wallT)
            emitOrientedBox(bBooths, bx + backOff * ux, by + backOff * uy, 0.08f, 2.80f, wallT, spanW, ux, uy, pal.boothWall, pal.boothWall, 0.78f, 3, rimTopZ = 2.80f)
            // Left & Right side walls (±v, 0.08..2.80 m)
            val sideOff = 0.5f * (spanW - wallT)
            for (sgn in floatArrayOf(-1f, 1f)) {
                emitOrientedBox(bBooths, bx + sgn * sideOff * vx, by + sgn * sideOff * vy, 0.08f, 2.80f, depthF, wallT, ux, uy, pal.boothWall, pal.boothWall, 0.78f, 3, rimTopZ = 2.80f)
            }
            // Teal fascia header beam across open front (2.45..2.80 m)
            val frontOff = 0.5f * (depthF - 0.22f)
            emitOrientedBox(bBooths, bx + frontOff * ux, by + frontOff * uy, 2.45f, 2.80f, 0.22f, spanW, ux, uy, pal.boothFascia, pal.boothFascia, 0.92f, 3)
            // Reception counter (0.08..1.02 m)
            val cntOff = 0.5f * depthF - 0.55f - 0.275f
            emitOrientedBox(bBooths, bx + cntOff * ux, by + cntOff * uy, 0.08f, 1.02f, 0.55f, 0.46f * spanW, ux, uy, pal.boothWall, pal.boothCounterTop, 0.82f, 3)

            val labelName = ov?.name ?: b.name
            badges.add(
                IosPoiBadge3D(
                    id = "booth_${b.number}",
                    title = "${b.number} · $labelName",
                    shortTitle = "${b.number}",
                    category = "booth",
                    lx = bx, ly = by, lz = 3.25f, tetherBaseZ = 2.80f,
                    accentHex = pal.boothFascia, badgeNumber = b.number, roomId = 1108, priority = 1,
                ),
            )
        }

        // ---------------------------------------------------------------------
        // F. 3 Twin-Bank Sloped Public Escalators (Layer 6)
        // ---------------------------------------------------------------------
        for (esc in ESCALATORS) {
            buildEscalator(esc, bEscSolid, bEscGlass, bEscRibbon, pal, ::emitQuad, ::emitOrientedBox)
            badges.add(
                IosPoiBadge3D(
                    id = esc.id,
                    title = esc.name,
                    shortTitle = esc.name,
                    category = "entrance",
                    lx = esc.badgeLx, ly = esc.badgeLy, lz = 2.60f, tetherBaseZ = 1.05f,
                    accentHex = pal.escUpHex, roomId = 1108, priority = 3,
                ),
            )
        }

        // Hall & key service floating 3D badges
        for (hm in HALL_CATALOG) {
            val ov = poiOverrides[hm.id]
            if (ov?.hidden == true) continue
            badges.add(
                IosPoiBadge3D(
                    id = hm.id,
                    title = ov?.name ?: hm.name,
                    shortTitle = ov?.shortName ?: hm.shortName,
                    category = if (hm.isShelter) "shelter" else "hall",
                    lx = ov?.lx ?: hm.lx,
                    ly = ov?.ly ?: hm.ly,
                    lz = if (hm.isShelter) 4.65f else 4.85f,
                    tetherBaseZ = if (hm.isShelter) 4.00f else 4.20f,
                    accentHex = if (hm.isShelter) pal.shelterGlass else pal.hallCornice,
                    roomId = hm.roomId,
                    priority = hm.priority,
                ),
            )
        }
        badges.sortByDescending { it.priority }

        // Compute tight Floor-2 local bbox
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var i = 0
        while (i < bin.roomXy.size) {
            val x = bin.roomXy[i]; val y = bin.roomXy[i + 1]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            i += 2
        }
        if (!minX.isFinite()) { minX = -147.5f; minY = -80.3f; maxX = 162.4f; maxY = 204.4f }

        return Floor2Scene3D(
            archBuffers = listOf(
                bPlinth.build(), bSlab.build(), bFoyer.build(), bIslands.build(),
                bWcs.build(), bWalls.build(), bHallsOpaque.build(), bAtom.build(),
                bBooths.build(), bEscSolid.build(), bHallsGlass.build(), bEscGlass.build(),
            ),
            escalatorRibbon = bEscRibbon.build(),
            skiaPrimitives = skiaPrims,
            badges = badges,
            boothFootprints2D = booth2dPrims,
            wallWeldedVerts = wallTopo.first,
            wallBoundaryEdges = wallTopo.second,
            wallNonManifoldEdges = wallTopo.third,
            atomCenterLx = atomCenter.first,
            atomCenterLy = atomCenter.second,
            atomTierCount = atomTiersBuilt,
            bboxLocal = floatArrayOf(minX, minY, maxX, maxY),
        )
    }

    /** Exact 0.1 mm wall vertex welding, CW->CCW flip, boundary half-edge extraction & 3.80 m extrusion. */
    private fun buildWeldedWalls(
        bin: Floor2BinaryData,
        bWalls: ArchAccum,
        pal: IosMap3DPalette,
        emitTri: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Int, Float, Float, Int, Float, Boolean, MutableList<SkiaPrimitive3D>?) -> Unit,
        emitQuad: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Int, Float, Float, Float, Int, Float, Boolean, Float, Float) -> Unit,
    ): Triple<Int, Int, Int> {
        val rawVerts = bin.wallXy.size / 2
        val keyToId = HashMap<Long, Int>(rawVerts / 2)
        val remap = IntArray(rawVerts)
        val wx = FloatArray(rawVerts)
        val wy = FloatArray(rawVerts)
        var weldedCount = 0

        for (vi in 0 until rawVerts) {
            val x = bin.wallXy[vi * 2]
            val y = bin.wallXy[vi * 2 + 1]
            val qx = (x.toDouble() * 10000.0).roundToLong()
            val qy = (y.toDouble() * 10000.0).roundToLong()
            val key = (qx shl 32) xor (qy and 0xFFFFFFFFL)
            val existing = keyToId[key]
            if (existing != null) {
                remap[vi] = existing
            } else {
                val id = weldedCount++
                keyToId[key] = id
                wx[id] = x; wy[id] = y
                remap[vi] = id
            }
        }

        val triCount = bin.wallIdx.size / 3
        val edgeCounts = HashMap<Long, Int>(triCount * 3)
        fun packEdge(u: Int, v: Int): Long = (u.toLong() shl 32) or (v.toLong() and 0xFFFFFFFFL)

        for (ti in 0 until triCount) {
            val a0 = remap[bin.wallIdx[ti * 3]]
            var b0 = remap[bin.wallIdx[ti * 3 + 1]]
            var c0 = remap[bin.wallIdx[ti * 3 + 2]]
            if (a0 == b0 || b0 == c0 || c0 == a0) continue
            val area2 = (wx[b0] - wx[a0]) * (wy[c0] - wy[a0]) - (wx[c0] - wx[a0]) * (wy[b0] - wy[a0])
            if (abs(area2) <= 1e-10f) continue
            if (area2 < 0f) {
                val tmp = b0; b0 = c0; c0 = tmp // Flip CW -> CCW upward top cap
            }
            emitTri(bWalls, wx[a0], wy[a0], 3.80f, wx[b0], wy[b0], 3.80f, wx[c0], wy[c0], 3.80f, 0f, 0f, 1f, pal.wallTop, 1f, 1f, 3, 0f, false, null)
            val e1 = packEdge(a0, b0); edgeCounts[e1] = (edgeCounts[e1] ?: 0) + 1
            val e2 = packEdge(b0, c0); edgeCounts[e2] = (edgeCounts[e2] ?: 0) + 1
            val e3 = packEdge(c0, a0); edgeCounts[e3] = (edgeCounts[e3] ?: 0) + 1
        }

        var bndCount = 0
        var nonManifold = 0
        for ((key, cnt) in edgeCounts) {
            if (cnt > 1) nonManifold++
            val u = (key ushr 32).toInt()
            val v = (key and 0xFFFFFFFFL).toInt()
            if (!edgeCounts.containsKey(packEdge(v, u))) {
                bndCount++
                val ux = wx[u]; val uy = wy[u]; val vx = wx[v]; val vy = wy[v]
                val dx = vx - ux; val dy = vy - uy
                val len = hypot(dx, dy)
                if (len > 1e-5f) {
                    emitQuad(
                        bWalls, ux, uy, 0f, vx, vy, 0f, vx, vy, 3.80f, ux, uy, 3.80f,
                        dy / len, -dx / len, 0f, pal.wallSide, 1f, 0.76f, 1f, 3, 3.80f, false, 0.76f, 0.76f,
                    )
                }
            }
        }
        return Triple(weldedCount, bndCount, nonManifold)
    }

    /** Fits exact concentric arc center of Atom amphitheater from `furn_xy` (matches Python GLB builder). */
    private fun fitAtomConcentricCenter(furnXy: FloatArray): Pair<Float, Float> {
        val segs = furnXy.size / 4
        if (segs < 10) return 134.415f to 103.293f
        var cx = 136.78; var cy = 101.93
        repeat(6) {
            var sxx = 0.0; var sxy = 0.0; var syy = 0.0; var bx = 0.0; var by = 0.0
            var used = 0
            for (i in 0 until segs) {
                val x0 = furnXy[i * 4].toDouble(); val y0 = furnXy[i * 4 + 1].toDouble()
                val x1 = furnXy[i * 4 + 2].toDouble(); val y1 = furnXy[i * 4 + 3].toDouble()
                val dx = x1 - x0; val dy = y1 - y0
                val dl = hypot(dx, dy)
                if (dl <= 0.3) continue
                val ux = dx / dl; val uy = dy / dl
                val mx = 0.5 * (x0 + x1); val my = 0.5 * (y0 + y1)
                val rx = mx - cx; val ry = my - cy
                val rl = hypot(rx, ry).coerceAtLeast(1e-6)
                if (abs(ux * (rx / rl) + uy * (ry / rl)) < 0.35) {
                    val rhs = ux * mx + uy * my
                    sxx += ux * ux; sxy += ux * uy; syy += uy * uy
                    bx += ux * rhs; by += uy * rhs
                    used++
                }
            }
            val det = sxx * syy - sxy * sxy
            if (used >= 10 && abs(det) > 1e-8) {
                cx = (syy * bx - sxy * by) / det
                cy = (-sxy * bx + sxx * by) / det
            }
        }
        return cx.toFloat() to cy.toFloat()
    }

    private fun buildAtomAmphitheater(
        furnXy: FloatArray,
        acx: Float,
        acy: Float,
        atomPolyCcw: List<Pair<Float, Float>>?,
        bAtom: ArchAccum,
        pal: IosMap3DPalette,
        emitTri: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Int, Float, Float, Int, Float, Boolean, MutableList<SkiaPrimitive3D>?) -> Unit,
        emitQuad: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Int, Float, Float, Float, Int, Float, Boolean, Float, Float) -> Unit,
        emitSegmentBox: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Int, Int, Float, Int, Float) -> Unit,
    ): Int {
        val segs = furnXy.size / 4
        if (segs == 0) return 0
        var rMin = Float.POSITIVE_INFINITY; var rMax = 0f
        for (i in 0 until segs) {
            val mx = 0.5f * (furnXy[i * 4] + furnXy[i * 4 + 2])
            val my = 0.5f * (furnXy[i * 4 + 1] + furnXy[i * 4 + 3])
            val r = hypot(mx - acx, my - acy)
            if (r < rMin) rMin = r
            if (r > rMax) rMax = r
        }
        val rStage = max(10.4f, floor(rMin - 0.8f))
        val polyMaxR = atomPolyCcw?.maxOfOrNull { hypot(it.first - acx, it.second - acy) } ?: rMax
        val rMaxTier = min(rMax, polyMaxR - 0.15f)
        val tierCount = 12
        val pitchR = max(0.5f, (rMaxTier - rStage) / tierCount)

        var builtTiers = 0
        if (atomPolyCcw != null && atomPolyCcw.size >= 3) {
            // Semicircular raised presentation stage podium (z = 0.015..0.45 m)
            val stageCircle = List(36) { k ->
                val a = (2.0 * PI * k / 36.0)
                (acx + 11.2f * cos(a).toFloat()) to (acy + 11.2f * sin(a).toFloat())
            }
            val stageClip = clipPolyToConvex(stageCircle, atomPolyCcw)
            if (stageClip.size >= 3) {
                for (k in 1 until stageClip.size - 1) {
                    emitTri(
                        bAtom,
                        stageClip[0].first, stageClip[0].second, 0.45f,
                        stageClip[k].first, stageClip[k].second, 0.45f,
                        stageClip[k + 1].first, stageClip[k + 1].second, 0.45f,
                        0f, 0f, 1f, pal.atomStage, 1f, 1f, 3, 0f, false, null,
                    )
                }
            }

            // 12 Concentric Stepped Annular Tiers (z = 0.25..3.00 m)
            val sectors = 42
            for (k in 0 until tierCount) {
                val rIn = rStage + k * pitchR
                val rOut = rIn + pitchR
                val zTier = 0.25f + k * 0.25f
                val zBase = max(0.015f, zTier - 0.25f)
                var hasGeo = false
                for (si in 0 until sectors) {
                    val a0 = 2.0 * PI * si / sectors
                    val a1 = 2.0 * PI * (si + 1) / sectors
                    val quad = listOf(
                        (acx + rIn * cos(a0).toFloat()) to (acy + rIn * sin(a0).toFloat()),
                        (acx + rOut * cos(a0).toFloat()) to (acy + rOut * sin(a0).toFloat()),
                        (acx + rOut * cos(a1).toFloat()) to (acy + rOut * sin(a1).toFloat()),
                        (acx + rIn * cos(a1).toFloat()) to (acy + rIn * sin(a1).toFloat()),
                    )
                    val clipped = clipPolyToConvex(quad, atomPolyCcw)
                    if (clipped.size < 3) continue
                    hasGeo = true
                    for (t in 1 until clipped.size - 1) {
                        emitTri(
                            bAtom,
                            clipped[0].first, clipped[0].second, zTier,
                            clipped[t].first, clipped[t].second, zTier,
                            clipped[t + 1].first, clipped[t + 1].second, zTier,
                            0f, 0f, 1f, pal.atomTierTop, 1f, 1f, 3, 0f, false, null,
                        )
                    }
                    // Inner step riser facing stage
                    for (ei in clipped.indices) {
                        val e0 = clipped[ei]; val e1 = clipped[(ei + 1) % clipped.size]
                        val rm = hypot(0.5f * (e0.first + e1.first) - acx, 0.5f * (e0.second + e1.second) - acy)
                        if (abs(rm - rIn) < 0.25f) {
                            val dx = e1.first - e0.first; val dy = e1.second - e0.second
                            val len = hypot(dx, dy)
                            if (len > 1e-4f) {
                                emitQuad(
                                    bAtom, e0.first, e0.second, zBase, e1.first, e1.second, zBase,
                                    e1.first, e1.second, zTier, e0.first, e0.second, zTier,
                                    dy / len, -dx / len, 0f, pal.atomTierRiser, 1f, 0.78f, 1f, 3, 0f, false, 0.78f, 0.78f,
                                )
                            }
                        }
                    }
                }
                if (hasGeo) builtTiers++
            }
        } else {
            builtTiers = tierCount
        }

        // Extrude all 353 furn_xy curved seat rows & radial aisle curbs onto their stepped tier
        for (i in 0 until segs) {
            val x0 = furnXy[i * 4]; val y0 = furnXy[i * 4 + 1]
            val x1 = furnXy[i * 4 + 2]; val y1 = furnXy[i * 4 + 3]
            val dx = x1 - x0; val dy = y1 - y0
            val dl = hypot(dx, dy)
            if (dl < 1e-4f) continue
            val ux = dx / dl; val uy = dy / dl
            val mx = 0.5f * (x0 + x1); val my = 0.5f * (y0 + y1)
            val rm = hypot(mx - acx, my - acy).coerceAtLeast(1e-5f)
            val dot = abs(ux * ((mx - acx) / rm) + uy * ((my - acy) / rm))
            val tierIdx = floor((rm - rStage) / pitchR).toInt().coerceIn(0, tierCount - 1)
            val zFloor = 0.25f + 0.25f * tierIdx
            if (dot < 0.5f) {
                emitSegmentBox(bAtom, x0, y0, x1, y1, 0.40f, zFloor, zFloor + 0.58f, pal.atomSeat, pal.atomSeat, 0.78f, 3, 0f)
            } else {
                emitSegmentBox(bAtom, x0, y0, x1, y1, 0.16f, zFloor, zFloor + 0.14f, pal.atomAisle, pal.atomAisle, 0.85f, 3, 0f)
            }
        }
        return builtTiers
    }

    private fun buildEscalator(
        esc: EscalatorDef,
        bSolid: ArchAccum,
        bGlass: ArchAccum,
        bRibbon: RibbonAccum,
        pal: IosMap3DPalette,
        emitQuad: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Int, Float, Float, Float, Int, Float, Boolean, Float, Float) -> Unit,
        emitOrientedBox: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Int, Int, Float, Int, Float) -> Unit,
    ) {
        val vx = -esc.uy; val vy = esc.ux
        val halfR = 0.5f * esc.runLen
        val halfW = 0.5f * esc.totalW
        val zBot = -2.80f
        val uTopStart = halfR - 1.4f
        val uBotEnd = -halfR + 1.2f
        val laneW = min(1.35f, esc.totalW * 0.34f)

        fun px(u: Float, v: Float) = esc.cx + u * esc.ux + v * vx
        fun py(u: Float, v: Float) = esc.cy + u * esc.uy + v * vy

        // Recessed shaft bottom (z = -2.80 m) & 4 inward-facing pit walls framing the slab cutout
        emitQuad(
            bSolid,
            px(-halfR, -halfW), py(-halfR, -halfW), zBot,
            px(uTopStart, -halfW), py(uTopStart, -halfW), zBot,
            px(uTopStart, halfW), py(uTopStart, halfW), zBot,
            px(-halfR, halfW), py(-halfR, halfW), zBot,
            0f, 0f, 1f, pal.escBottom, 1f, 0.8f, 0.8f, 5, 0f, false, 0.8f, 0.8f,
        )
        // Side wall v = -halfW (inward normal +v)
        emitQuad(
            bSolid,
            px(uTopStart, -halfW), py(uTopStart, -halfW), zBot,
            px(-halfR, -halfW), py(-halfR, -halfW), zBot,
            px(-halfR, -halfW), py(-halfR, -halfW), 0f,
            px(uTopStart, -halfW), py(uTopStart, -halfW), 0f,
            vx, vy, 0f, pal.escWell, 1f, 0.72f, 0.92f, 5, 0f, false, 0.72f, 0.72f,
        )
        // Side wall v = +halfW (inward normal -v)
        emitQuad(
            bSolid,
            px(-halfR, halfW), py(-halfR, halfW), zBot,
            px(uTopStart, halfW), py(uTopStart, halfW), zBot,
            px(uTopStart, halfW), py(uTopStart, halfW), 0f,
            px(-halfR, halfW), py(-halfR, halfW), 0f,
            -vx, -vy, 0f, pal.escWell, 1f, 0.72f, 0.92f, 5, 0f, false, 0.72f, 0.72f,
        )
        // Back pit wall u = -halfR (inward normal +u)
        emitQuad(
            bSolid,
            px(-halfR, -halfW), py(-halfR, -halfW), zBot,
            px(-halfR, halfW), py(-halfR, halfW), zBot,
            px(-halfR, halfW), py(-halfR, halfW), 0f,
            px(-halfR, -halfW), py(-halfR, -halfW), 0f,
            esc.ux, esc.uy, 0f, pal.escWell, 1f, 0.72f, 0.92f, 5, 0f, false, 0.72f, 0.72f,
        )
        // Top landing pit riser u = uTopStart (inward normal -u)
        emitQuad(
            bSolid,
            px(uTopStart, halfW), py(uTopStart, halfW), zBot,
            px(uTopStart, -halfW), py(uTopStart, -halfW), zBot,
            px(uTopStart, -halfW), py(uTopStart, -halfW), 0f,
            px(uTopStart, halfW), py(uTopStart, halfW), 0f,
            -esc.ux, -esc.uy, 0f, pal.escWell, 1f, 0.72f, 0.92f, 5, 0f, false, 0.72f, 0.72f,
        )

        // Twin sloped decks + Metal animated chevron ribbons (UP right lane, DOWN left lane)
        val lanes = arrayOf(-0.26f * esc.totalW to 1f, 0.26f * esc.totalW to -1f)
        for ((vCtr, dirSign) in lanes) {
            // Top flat landing + yellow comb warning strip
            emitOrientedBox(bSolid, px(halfR - 0.70f, vCtr), py(halfR - 0.70f, vCtr), -0.18f, 0.01f, 1.40f, laneW, esc.ux, esc.uy, pal.escStep, pal.escStep, 0.85f, 5, 0f)
            emitOrientedBox(bSolid, px(halfR - 0.12f, vCtr), py(halfR - 0.12f, vCtr), 0.01f, 0.03f, 0.24f, laneW, esc.ux, esc.uy, pal.escComb, pal.escComb, 1f, 5, 0f)

            // 12 aluminum step treads along incline
            val steps = 12
            val du = (uTopStart - uBotEnd) / steps
            val dz = (0f - zBot) / steps
            for (s in 0 until steps) {
                val us = uBotEnd + (s + 0.5f) * du
                val zs = zBot + (s + 1) * dz
                emitOrientedBox(bSolid, px(us, vCtr), py(us, vCtr), zs - dz - 0.06f, zs, du * 1.02f, laneW, esc.ux, esc.uy, pal.escStep, pal.escStep, 0.78f, 5, 0f)
            }

            // Metal animated chevron belt ribbon
            val hwL = 0.48f * laneW
            val slopeLen = hypot(uTopStart - uBotEnd, -zBot)
            val i0 = bRibbon.addVertex(px(uBotEnd, vCtr - hwL), py(uBotEnd, vCtr - hwL), zBot + 0.05f, 0f, -1f, dirSign)
            val i1 = bRibbon.addVertex(px(uBotEnd, vCtr + hwL), py(uBotEnd, vCtr + hwL), zBot + 0.05f, 0f, 1f, dirSign)
            val i2 = bRibbon.addVertex(px(uTopStart, vCtr + hwL), py(uTopStart, vCtr + hwL), 0.05f, slopeLen, 1f, dirSign)
            val i3 = bRibbon.addVertex(px(uTopStart, vCtr - hwL), py(uTopStart, vCtr - hwL), 0.05f, slopeLen, -1f, dirSign)
            bRibbon.addTri(i0, i1, i2); bRibbon.addTri(i0, i2, i3)
        }

        // Three glass balustrades (+1.05 m) + charcoal handrails
        val hBal = 1.05f
        for (bv in floatArrayOf(-0.26f * esc.totalW - 0.58f * laneW, 0f, 0.26f * esc.totalW + 0.58f * laneW)) {
            emitQuad(
                bGlass,
                px(uBotEnd, bv), py(uBotEnd, bv), zBot,
                px(uTopStart, bv), py(uTopStart, bv), 0f,
                px(uTopStart, bv), py(uTopStart, bv), hBal,
                px(uBotEnd, bv), py(uBotEnd, bv), zBot + hBal,
                vx, vy, 0f, pal.escGlass, 0.30f, 0.92f, 1f, 5, 0f, true, 0f, 1f,
            )
            emitOrientedBox(
                bSolid, px(0.5f * (uTopStart + halfR), bv), py(0.5f * (uTopStart + halfR), bv),
                hBal, hBal + 0.08f, halfR - uTopStart, 0.11f, esc.ux, esc.uy, pal.escHandrail, pal.escHandrail, 0.95f, 5, 0f,
            )
        }
    }

    // --- Pure-Kotlin Polygon & Component Topology Helpers ---

    private data class Edge2D(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    private data class CutoutObb(
        val cx: Float,
        val cy: Float,
        val halfU: Float,
        val halfV: Float,
        val ux: Float,
        val uy: Float,
    )

    private fun classifyRoomComponents(bin: Floor2BinaryData): List<RoomComponent> {
        val triCount = bin.roomIdx.size / 3
        val vertCount = bin.roomXy.size / 2
        val adj = Array(vertCount) { ArrayList<Int>(4) }
        for (ti in 0 until triCount) {
            adj[bin.roomIdx[ti * 3]].add(ti)
            adj[bin.roomIdx[ti * 3 + 1]].add(ti)
            adj[bin.roomIdx[ti * 3 + 2]].add(ti)
        }
        val seen = BooleanArray(triCount)
        val raw = ArrayList<RoomComponent>()
        val stack = IntArray(triCount)

        for (ti in 0 until triCount) {
            if (seen[ti]) continue
            var sp = 0
            stack[sp++] = ti; seen[ti] = true
            val tris = ArrayList<Int>()
            while (sp > 0) {
                val cur = stack[--sp]
                tris.add(cur)
                for (k in 0 until 3) {
                    val v = bin.roomIdx[cur * 3 + k]
                    for (nt in adj[v]) {
                        if (!seen[nt]) { seen[nt] = true; stack[sp++] = nt }
                    }
                }
            }
            tris.sort()
            val v0 = bin.roomIdx[tris[0] * 3]
            val hex = ((bin.roomRgb[v0 * 3].toInt() and 0xFF) shl 16) or
                ((bin.roomRgb[v0 * 3 + 1].toInt() and 0xFF) shl 8) or
                (bin.roomRgb[v0 * 3 + 2].toInt() and 0xFF)
            var mnX = Float.POSITIVE_INFINITY; var mnY = Float.POSITIVE_INFINITY
            var mxX = Float.NEGATIVE_INFINITY; var mxY = Float.NEGATIVE_INFINITY
            for (t in tris) {
                for (k in 0 until 3) {
                    val vi = bin.roomIdx[t * 3 + k]
                    val x = bin.roomXy[vi * 2]; val y = bin.roomXy[vi * 2 + 1]
                    if (x < mnX) mnX = x; if (x > mxX) mxX = x
                    if (y < mnY) mnY = y; if (y > mxY) mxY = y
                }
            }
            raw.add(RoomComponent(tris.toIntArray(), hex, "", mnX, mnY, mxX, mxY))
        }

        val out = ArrayList<RoomComponent>(raw.size)
        var seenCorridor = false
        var i = 0
        while (i < raw.size) {
            val c = raw[i]
            if (c.colorHex == 0x0F9D8A && i + 1 < raw.size && raw[i + 1].colorHex == 0xFFFFFF) {
                val n = raw[i + 1]
                if (n.minX >= c.minX - 0.25f && n.minY >= c.minY - 0.25f && n.maxX <= c.maxX + 0.25f && n.maxY <= c.maxY + 0.25f) {
                    out.add(c.copy(semantic = "BOOTH_2D_FOOTPRINT"))
                    out.add(n.copy(semantic = "BOOTH_2D_FOOTPRINT"))
                    i += 2; continue
                }
            }
            val sem = when (c.colorHex) {
                0xF7FBFB -> { seenCorridor = true; "CORRIDOR_SLAB" }
                0xDAEEEC -> if (seenCorridor) "SERVICE_ISLAND_MASSING" else "OUTER_SHELL_BASE"
                0x0F9D8A -> "HALL_TEAL"
                0xC8EBE6, 0x249BA0 -> "HALL_FOYER"
                0x7C3AED -> "SHELTER_PURPLE"
                0xAEB6BE -> "PUBLIC_WC"
                0x1EA7E1 -> "SERVICE_STRIP"
                else -> "HALL_FOYER"
            }
            out.add(c.copy(semantic = sem))
            i++
        }
        return out
    }

    private fun extractComponentBoundaryEdges(xy: FloatArray, idx: IntArray, tris: IntArray): List<Edge2D> {
        val edges = HashSet<Long>(tris.size * 3)
        fun pack(u: Int, v: Int): Long = (u.toLong() shl 32) or (v.toLong() and 0xFFFFFFFFL)
        for (ti in tris) {
            val a = idx[ti * 3]; var b = idx[ti * 3 + 1]; var c = idx[ti * 3 + 2]
            val area2 = (xy[b * 2] - xy[a * 2]) * (xy[c * 2 + 1] - xy[a * 2 + 1]) -
                (xy[c * 2] - xy[a * 2]) * (xy[b * 2 + 1] - xy[a * 2 + 1])
            if (area2 < 0f) { val t = b; b = c; c = t }
            edges.add(pack(a, b)); edges.add(pack(b, c)); edges.add(pack(c, a))
        }
        val bnd = ArrayList<Edge2D>()
        for (k in edges) {
            val u = (k ushr 32).toInt(); val v = (k and 0xFFFFFFFFL).toInt()
            if (!edges.contains(pack(v, u))) {
                bnd.add(Edge2D(xy[u * 2], xy[u * 2 + 1], xy[v * 2], xy[v * 2 + 1]))
            }
        }
        return bnd
    }

    private fun orderBoundaryLoop(edges: List<Edge2D>): List<Pair<Float, Float>> {
        if (edges.isEmpty()) return emptyList()
        val nextMap = HashMap<Long, Edge2D>(edges.size)
        fun qKey(x: Float, y: Float): Long =
            ((x.toDouble() * 1000.0).roundToLong() shl 32) xor ((y.toDouble() * 1000.0).roundToLong() and 0xFFFFFFFFL)
        for (e in edges) nextMap[qKey(e.x0, e.y0)] = e
        val out = ArrayList<Pair<Float, Float>>(edges.size)
        var cur: Edge2D? = edges.first()
        val visited = HashSet<Long>(edges.size)
        while (cur != null) {
            val k = qKey(cur.x0, cur.y0)
            if (!visited.add(k)) break
            out.add(cur.x0 to cur.y0)
            cur = nextMap[qKey(cur.x1, cur.y1)]
        }
        return out
    }

    private fun clipPolyHalfPlane(
        poly: List<Pair<Float, Float>>,
        axis: Int,
        value: Float,
        keepLe: Boolean,
    ): List<Pair<Float, Float>> {
        if (poly.size < 3) return emptyList()
        fun coord(p: Pair<Float, Float>) = if (axis == 0) p.first else p.second
        val out = ArrayList<Pair<Float, Float>>(poly.size + 1)
        var s = poly.last()
        var sIn = if (keepLe) coord(s) <= value + 1e-5f else coord(s) >= value - 1e-5f
        for (e in poly) {
            val eIn = if (keepLe) coord(e) <= value + 1e-5f else coord(e) >= value - 1e-5f
            if (eIn != sIn) {
                val denom = coord(e) - coord(s)
                val t = if (abs(denom) > 1e-8f) ((value - coord(s)) / denom).coerceIn(0f, 1f) else 0.5f
                val inter = (s.first + t * (e.first - s.first)) to (s.second + t * (e.second - s.second))
                out.add(inter)
                if (eIn) out.add(e)
            } else if (eIn) {
                out.add(e)
            }
            s = e
            sIn = eIn
        }
        return if (out.size >= 3) out else emptyList()
    }

    private fun subtractObbsFromTriangles(
        xy: FloatArray,
        idx: IntArray,
        tris: IntArray,
        cutouts: List<CutoutObb>,
    ): List<List<Pair<Float, Float>>> {
        var polys = ArrayList<List<Pair<Float, Float>>>(tris.size)
        for (ti in tris) {
            val a = idx[ti * 3]; val b = idx[ti * 3 + 1]; val c = idx[ti * 3 + 2]
            polys.add(
                ensureCcw(
                    listOf(
                        xy[a * 2] to xy[a * 2 + 1],
                        xy[b * 2] to xy[b * 2 + 1],
                        xy[c * 2] to xy[c * 2 + 1],
                    ),
                ),
            )
        }
        for (obb in cutouts) {
            val vx = -obb.uy; val vy = obb.ux
            val nextPolys = ArrayList<List<Pair<Float, Float>>>(polys.size + 16)
            for (poly in polys) {
                var minU = Float.POSITIVE_INFINITY; var maxU = Float.NEGATIVE_INFINITY
                var minV = Float.POSITIVE_INFINITY; var maxV = Float.NEGATIVE_INFINITY
                val uv = ArrayList<Pair<Float, Float>>(poly.size)
                for (pt in poly) {
                    val dx = pt.first - obb.cx; val dy = pt.second - obb.cy
                    val u = dx * obb.ux + dy * obb.uy
                    val v = dx * vx + dy * vy
                    if (u < minU) minU = u; if (u > maxU) maxU = u
                    if (v < minV) minV = v; if (v > maxV) maxV = v
                    uv.add(u to v)
                }
                if (maxU <= -obb.halfU + 1e-5f || minU >= obb.halfU - 1e-5f ||
                    maxV <= -obb.halfV + 1e-5f || minV >= obb.halfV - 1e-5f
                ) {
                    nextPolys.add(poly)
                    continue
                }
                var rem: List<Pair<Float, Float>> = uv
                val pieces = ArrayList<List<Pair<Float, Float>>>(4)
                val pLeft = clipPolyHalfPlane(rem, 0, -obb.halfU, keepLe = true)
                if (pLeft.isNotEmpty()) pieces.add(pLeft)
                rem = clipPolyHalfPlane(rem, 0, -obb.halfU, keepLe = false)

                val pRight = clipPolyHalfPlane(rem, 0, obb.halfU, keepLe = false)
                if (pRight.isNotEmpty()) pieces.add(pRight)
                rem = clipPolyHalfPlane(rem, 0, obb.halfU, keepLe = true)

                val pBot = clipPolyHalfPlane(rem, 1, -obb.halfV, keepLe = true)
                if (pBot.isNotEmpty()) pieces.add(pBot)
                rem = clipPolyHalfPlane(rem, 1, -obb.halfV, keepLe = false)

                val pTop = clipPolyHalfPlane(rem, 1, obb.halfV, keepLe = false)
                if (pTop.isNotEmpty()) pieces.add(pTop)

                for (pieceUv in pieces) {
                    val world = pieceUv.map { p ->
                        (obb.cx + p.first * obb.ux + p.second * vx) to (obb.cy + p.first * obb.uy + p.second * vy)
                    }
                    var area2 = 0.0
                    for (k in world.indices) {
                        val p0 = world[k]; val p1 = world[(k + 1) % world.size]
                        area2 += p0.first.toDouble() * p1.second - p1.first.toDouble() * p0.second
                    }
                    if (abs(area2) > 2e-5) nextPolys.add(ensureCcw(world))
                }
            }
            polys = nextPolys
        }
        return polys
    }

    private fun extrudeTriComponent(
        xy: FloatArray,
        idx: IntArray,
        tris: IntArray,
        zMin: Float,
        zMax: Float,
        acc: ArchAccum,
        topHex: Int,
        sideHex: Int,
        aoBot: Float,
        layerOrder: Int,
        emitTri: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Int, Float, Float, Int, Float, Boolean, MutableList<SkiaPrimitive3D>?) -> Unit,
        emitQuad: (ArchAccum, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Int, Float, Float, Float, Int, Float, Boolean, Float, Float) -> Unit,
        rimTopZ: Float = 0f,
        cutouts: List<CutoutObb> = emptyList(),
    ) {
        if (cutouts.isEmpty()) {
            for (ti in tris) {
                val a = idx[ti * 3]; var b = idx[ti * 3 + 1]; var c = idx[ti * 3 + 2]
                val area2 = (xy[b * 2] - xy[a * 2]) * (xy[c * 2 + 1] - xy[a * 2 + 1]) -
                    (xy[c * 2] - xy[a * 2]) * (xy[b * 2 + 1] - xy[a * 2 + 1])
                if (area2 < 0f) { val t = b; b = c; c = t }
                emitTri(
                    acc,
                    xy[a * 2], xy[a * 2 + 1], zMax,
                    xy[b * 2], xy[b * 2 + 1], zMax,
                    xy[c * 2], xy[c * 2 + 1], zMax,
                    0f, 0f, 1f, topHex, 1f, 1f, layerOrder, 0f, false, null,
                )
            }
        } else {
            val cutPolys = subtractObbsFromTriangles(xy, idx, tris, cutouts)
            for (poly in cutPolys) {
                if (poly.size < 3) continue
                val p0 = poly[0]
                for (k in 1 until poly.size - 1) {
                    val p1 = poly[k]; val p2 = poly[k + 1]
                    emitTri(
                        acc,
                        p0.first, p0.second, zMax,
                        p1.first, p1.second, zMax,
                        p2.first, p2.second, zMax,
                        0f, 0f, 1f, topHex, 1f, 1f, layerOrder, 0f, false, null,
                    )
                }
            }
        }
        if (zMax > zMin + 1e-4f) {
            for (e in extractComponentBoundaryEdges(xy, idx, tris)) {
                val dx = e.x1 - e.x0; val dy = e.y1 - e.y0
                val len = hypot(dx, dy)
                if (len < 1e-5f) continue
                emitQuad(
                    acc,
                    e.x0, e.y0, zMin, e.x1, e.y1, zMin, e.x1, e.y1, zMax, e.x0, e.y0, zMax,
                    dy / len, -dx / len, 0f, sideHex, 1f, aoBot, 1f, layerOrder, rimTopZ, false, aoBot, aoBot,
                )
            }
        }
    }

    fun ensureCcw(pts: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        var area2 = 0.0
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            area2 += a.first.toDouble() * b.second.toDouble() - b.first.toDouble() * a.second.toDouble()
        }
        return if (area2 < 0.0) pts.reversed() else pts
    }

    fun earClipTriangulate(polyCcw: List<Pair<Float, Float>>): List<IntArray> {
        val n = polyCcw.size
        if (n < 3) return emptyList()
        if (n == 3) return listOf(intArrayOf(0, 1, 2))
        val idx = MutableList(n) { it }
        val tris = ArrayList<IntArray>(n - 2)
        fun cross(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>) =
            (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)

        var guard = n * n + 8
        while (idx.size > 3 && guard-- > 0) {
            val m = idx.size
            var clipped = false
            for (i in 0 until m) {
                val ip = idx[(i - 1 + m) % m]; val ic = idx[i]; val inext = idx[(i + 1) % m]
                val a = polyCcw[ip]; val b = polyCcw[ic]; val c = polyCcw[inext]
                if (cross(a, b, c) <= 1e-6f) continue
                var blocked = false
                for (j in idx) {
                    if (j == ip || j == ic || j == inext) continue
                    val p = polyCcw[j]
                    if (cross(a, b, p) >= -1e-6f && cross(b, c, p) >= -1e-6f && cross(c, a, p) >= -1e-6f) {
                        blocked = true; break
                    }
                }
                if (!blocked) {
                    tris.add(intArrayOf(ip, ic, inext))
                    idx.removeAt(i); clipped = true; break
                }
            }
            if (!clipped) {
                tris.add(intArrayOf(idx[0], idx[1], idx[2]))
                idx.removeAt(1)
            }
        }
        if (idx.size == 3) tris.add(intArrayOf(idx[0], idx[1], idx[2]))
        return tris
    }

    private fun clipPolyToConvex(subject: List<Pair<Float, Float>>, clipCcw: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        var out = subject
        for (i in clipCcw.indices) {
            if (out.isEmpty()) return emptyList()
            val a = clipCcw[i]; val b = clipCcw[(i + 1) % clipCcw.size]
            val ex = b.first - a.first; val ey = b.second - a.second
            val inp = out; val next = ArrayList<Pair<Float, Float>>(inp.size + 1)
            var s = inp.last()
            var sIn = ex * (s.second - a.second) - ey * (s.first - a.first) >= -1e-5f
            for (e in inp) {
                val eIn = ex * (e.second - a.second) - ey * (e.first - a.first) >= -1e-5f
                if (eIn) {
                    if (!sIn) next.add(intersectSegLine(s, e, a, b))
                    next.add(e)
                } else if (sIn) {
                    next.add(intersectSegLine(s, e, a, b))
                }
                s = e; sIn = eIn
            }
            out = next
        }
        return if (out.size >= 3) out else emptyList()
    }

    private fun intersectSegLine(
        s: Pair<Float, Float>, e: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>,
    ): Pair<Float, Float> {
        val d1x = e.first - s.first; val d1y = e.second - s.second
        val d2x = b.first - a.first; val d2y = b.second - a.second
        val denom = d1x * d2y - d1y * d2x
        if (abs(denom) < 1e-8f) return (0.5f * (s.first + e.first)) to (0.5f * (s.second + e.second))
        val t = (((a.first - s.first) * d2y - (a.second - s.second) * d2x) / denom).coerceIn(0f, 1f)
        return (s.first + t * d1x) to (s.second + t * d1y)
    }

    /**
     * Smooths a route polyline (Douglas-Peucker 0.12 m + 0.75 m circular corner fillets)
     * matching `programmatic_3d_floor2_spec.md` §1.7A.
     */
    fun smoothRoutePolyline(points: List<Pair<Float, Float>>, filletRadiusM: Float = 0.75f): List<Pair<Float, Float>> {
        if (points.size < 3) return points
        val simplified = douglasPeucker(points, 0.12f)
        if (simplified.size < 3) return simplified
        val out = ArrayList<Pair<Float, Float>>(simplified.size * 3)
        out.add(simplified.first())
        for (i in 1 until simplified.size - 1) {
            val p0 = simplified[i - 1]; val p1 = simplified[i]; val p2 = simplified[i + 1]
            val d1x = p0.first - p1.first; val d1y = p0.second - p1.second
            val d2x = p2.first - p1.first; val d2y = p2.second - p1.second
            val l1 = hypot(d1x, d1y); val l2 = hypot(d2x, d2y)
            val r = min(filletRadiusM, min(l1, l2) * 0.42f)
            if (r < 0.08f) {
                out.add(p1); continue
            }
            val aStart = (p1.first + d1x / l1 * r) to (p1.second + d1y / l1 * r)
            val aEnd = (p1.first + d2x / l2 * r) to (p1.second + d2y / l2 * r)
            // Quadratic Bezier 4-segment corner fillet
            for (step in 0..4) {
                val t = step / 4f; val mt = 1f - t
                val bx = mt * mt * aStart.first + 2f * mt * t * p1.first + t * t * aEnd.first
                val by = mt * mt * aStart.second + 2f * mt * t * p1.second + t * t * aEnd.second
                out.add(bx to by)
            }
        }
        out.add(simplified.last())
        return out
    }

    private fun douglasPeucker(pts: List<Pair<Float, Float>>, eps: Float): List<Pair<Float, Float>> {
        if (pts.size < 3) return pts
        val a = pts.first(); val b = pts.last()
        val dx = b.first - a.first; val dy = b.second - a.second
        val len = hypot(dx, dy).coerceAtLeast(1e-6f)
        var maxDist = 0f; var split = 0
        for (i in 1 until pts.size - 1) {
            val d = abs((pts[i].first - a.first) * dy - (pts[i].second - a.second) * dx) / len
            if (d > maxDist) { maxDist = d; split = i }
        }
        return if (maxDist > eps) {
            val left = douglasPeucker(pts.subList(0, split + 1), eps)
            val right = douglasPeucker(pts.subList(split, pts.size), eps)
            left.dropLast(1) + right
        } else {
            listOf(a, b)
        }
    }

    /** Builds Metal `HazardBuffer` for live Admin Closures (Circle & Polygon) matching Android 1:1. */
    fun buildAdminClosuresMetalBuffer(closures: List<IosAdminClosure3D>): MetalHazardBuffer {
        val verts = ArrayList<Float>(512)
        val idxs = ArrayList<Int>(256)
        var vCount = 0
        fun addV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, kind: Float): Int {
            verts.add(x); verts.add(y); verts.add(z)
            verts.add(nx); verts.add(ny); verts.add(nz)
            verts.add(u); verts.add(v); verts.add(kind)
            return vCount++
        }
        fun addWallSeg(x0: Float, y0: Float, x1: Float, y1: Float, u0: Float, u1: Float, z0: Float, z1: Float, kind: Float) {
            val dx = x1 - x0; val dy = y1 - y0
            val len = hypot(dx, dy).coerceAtLeast(1e-5f)
            val nx = dy / len; val ny = -dx / len
            val i0 = addV(x0, y0, z0, nx, ny, 0f, u0, z0, kind)
            val i1 = addV(x1, y1, z0, nx, ny, 0f, u1, z0, kind)
            val i2 = addV(x1, y1, z1, nx, ny, 0f, u1, z1, kind)
            val i3 = addV(x0, y0, z1, nx, ny, 0f, u0, z1, kind)
            idxs.add(i0); idxs.add(i1); idxs.add(i2); idxs.add(i0); idxs.add(i2); idxs.add(i3)
        }

        for (cl in closures) {
            if (!cl.active || cl.floor != 2) continue
            val loop: List<Pair<Float, Float>> = if (cl.kind == IosAdminClosure3D.Kind.CIRCLE) {
                val r = cl.radiusM.coerceIn(0.5f, 60f)
                List(32) { k ->
                    val a = 2.0 * PI * k / 32.0
                    (cl.lx + r * cos(a).toFloat()) to (cl.ly + r * sin(a).toFloat())
                }
            } else {
                if (cl.polygonLocal.size < 3) continue
                ensureCcw(cl.polygonLocal)
            }
            // Ground hazard footprint (kind = 2, z = 0.035 m)
            for (t in earClipTriangulate(loop)) {
                val p0 = loop[t[0]]; val p1 = loop[t[1]]; val p2 = loop[t[2]]
                val i0 = addV(p0.first, p0.second, 0.035f, 0f, 0f, 1f, p0.first, p0.second, 2f)
                val i1 = addV(p1.first, p1.second, 0.035f, 0f, 0f, 1f, p1.first, p1.second, 2f)
                val i2 = addV(p2.first, p2.second, 0.035f, 0f, 0f, 1f, p2.first, p2.second, 2f)
                idxs.add(i0); idxs.add(i1); idxs.add(i2)
            }
            // Perimeter 3-tier hazard barricade (0..0.28 curb, 0.28..1.50 hazard wall, 1.50..1.65 top rail)
            var uAcc = 0f
            for (i in loop.indices) {
                val p0 = loop[i]; val p1 = loop[(i + 1) % loop.size]
                val segLen = hypot(p1.first - p0.first, p1.second - p0.second)
                addWallSeg(p0.first, p0.second, p1.first, p1.second, uAcc, uAcc + segLen, 0f, 0.28f, 0f)
                addWallSeg(p0.first, p0.second, p1.first, p1.second, uAcc, uAcc + segLen, 0.28f, 1.50f, 1f)
                addWallSeg(p0.first, p0.second, p1.first, p1.second, uAcc, uAcc + segLen, 1.50f, 1.65f, 0f)
                uAcc += segLen
            }
        }
        return MetalHazardBuffer(verts.toFloatArray(), idxs.toIntArray())
    }
}

// =============================================================================
// 7. Smooth 2D <-> 3D Camera Controller (1:1 Android `Camera3DController` Parity)
// =============================================================================

/**
 * Analytic damped spring (mass = 1) matching Android `AnalyticSpring` & `Motion.kt:Spring` 1:1.
 * Velocity-preserving on mid-flight retargeting.
 */
class IosAnalyticSpring(
    private val epsPos: Double = 1e-3,
    private val epsVel: Double = 1e-2,
) {
    var running: Boolean = false; private set
    var value: Double = 0.0; private set
    var velocity: Double = 0.0; private set
    var target: Double = 0.0; private set

    private var a = 0.0; private var b = 0.0; private var w = 1.0
    private var z = 0.9; private var wd = 0.0; private var elapsed = 0.0

    fun snap(v: Double) {
        running = false; value = v; target = v; velocity = 0.0; elapsed = 0.0
    }

    fun animateTo(from: Double, to: Double, stiffness: Double = 280.0, damping: Double = 0.88, initialVel: Double = velocity) {
        value = from; target = to; a = from - to
        w = sqrt(max(1.0, stiffness)); z = damping.coerceIn(0.2, 2.0); elapsed = 0.0
        if (abs(a) < epsPos && abs(initialVel) < epsVel) {
            snap(to); return
        }
        if (z < 1.0) {
            wd = w * sqrt(1.0 - z * z)
            b = (initialVel + z * w * a) / wd
        } else {
            wd = 0.0
            b = initialVel + w * a
        }
        velocity = initialVel; running = true
    }

    fun step(dtSec: Double): Double {
        if (!running) return value
        elapsed += dtSec.coerceIn(0.0, 0.1)
        val t = elapsed
        val disp: Double; val vel: Double
        if (z < 1.0) {
            val e = exp(-z * w * t)
            val cw = cos(wd * t); val sw = sin(wd * t)
            disp = e * (a * cw + b * sw)
            vel = e * (-z * w * (a * cw + b * sw) + wd * (-a * sw + b * cw))
        } else {
            val e = exp(-w * t)
            disp = (a + b * t) * e
            vel = e * (b - w * (a + b * t))
        }
        value = target + disp; velocity = vel
        if ((abs(disp) < epsPos && abs(vel) < epsVel) || elapsed > 2.5) snap(target)
        return value
    }

    fun cancel() { running = false; velocity = 0.0 }
}

/**
 * Pure Kotlin Multiplatform 2D <-> 3D camera controller matching Android `Camera3DController` 1:1:
 * - Zero zoom jump on 2D (`pitch=0°`) <-> 3D (`pitch=52°`) toggle (`< 0.05 px` parity with 2D `Viewport`)
 * - Produces BOTH OpenGL/Skia `viewProjMat` (`z in [-1, 1]`) AND Metal `metalViewProjMat` (`z in [0, 1]`)
 * - Exact finger-anchored ray-plane `screenToGround(sx, sy)` and `worldToScreen(lx, ly, lz)`
 * - Exact Android spring physics (`k=280/320/260`, `ζ=0.88/0.90/0.92`), fling inertia `exp(-4.5 * dt)`, & `GUIDE` follow
 */
class IosCamera3DController {
    var cx: Float by mutableFloatStateOf(0f)
    var cy: Float by mutableFloatStateOf(60f)
    var scale: Float by mutableFloatStateOf(4f)
    var yaw: Float by mutableFloatStateOf(IosFloor2Coords.BIOTECH_PDF_ROT_RAD.toFloat())
    var pitchDeg: Float by mutableFloatStateOf(52f)
    var viewportW: Int = 1170
    var viewportH: Int = 2532
    var density: Float = 3f
    var northRotRad: Float by mutableFloatStateOf(IosFloor2Coords.NORTH_ROT_RAD.toFloat())

    val is3D: Boolean get() = pitchDeg >= 10f
    val fovYDeg: Float get() = IosFloor2Coords.lerp(14f, 45f, IosFloor2Coords.smoothstep(0f, 32f, pitchDeg))
    val extrudeK: Float get() = IosFloor2Coords.smoothstep(0.5f, 14f, pitchDeg)

    val eyeDistanceM: Float
        get() {
            val halfFov = fovYDeg * 0.5 * IosFloor2Coords.DEG_TO_RAD
            return (viewportH / (2.0 * max(0.1, scale.toDouble()) * tan(halfFov))).toFloat().coerceIn(3.5f, 900f)
        }

    val compassNeedleDeg: Float
        get() = (IosFloor2Coords.wrapAngleRad((yaw - northRotRad).toDouble()) * IosFloor2Coords.RAD_TO_DEG).toFloat()

    val showCompassReset: Boolean
        get() = abs(IosFloor2Coords.wrapAngleRad((yaw - northRotRad).toDouble())) > 0.05 || pitchDeg > 2.0f

    private val pitchSpring = IosAnalyticSpring(epsPos = 0.02, epsVel = 0.1)
    private val yawSpring = IosAnalyticSpring(epsPos = 5e-4, epsVel = 5e-3)
    private val cxSpring = IosAnalyticSpring(epsPos = 0.01, epsVel = 0.05)
    private val cySpring = IosAnalyticSpring(epsPos = 0.01, epsVel = 0.05)
    private val logScaleSpring = IosAnalyticSpring(epsPos = 5e-4, epsVel = 5e-3)

    private var flingVxPx = 0f; private var flingVyPx = 0f; private var flinging = false

    val viewMat = FloatArray(16)
    val projMat = FloatArray(16)
    val viewProjMat = FloatArray(16)
    val metalProjMat = FloatArray(16)
    val metalViewProjMat = FloatArray(16)
    val invViewProjMat = FloatArray(16)
    val eyePos = FloatArray(3)

    val isAnimating: Boolean
        get() = pitchSpring.running || yawSpring.running || cxSpring.running ||
            cySpring.running || logScaleSpring.running || flinging

    init { updateMatrices() }

    fun setViewportSize(w: Int, h: Int, dens: Float = density) {
        viewportW = max(1, w); viewportH = max(1, h); density = max(0.75f, dens)
        updateMatrices()
    }

    fun fitBbox(bbox: FloatArray, margin: Float = 0.88f, targetYaw: Float = yaw, animate: Boolean = false) {
        val bw = max(1f, bbox[2] - bbox[0]); val bh = max(1f, bbox[3] - bbox[1])
        val c = abs(cos(targetYaw)); val s = abs(sin(targetYaw))
        val rw = bw * c + bh * s; val rh = bw * s + bh * c
        val tx = 0.5f * (bbox[0] + bbox[2]); val ty = 0.5f * (bbox[1] + bbox[3])
        val ts = clampScale(min(viewportW / rw, viewportH / rh) * margin)
        if (animate) {
            focusOn(tx, ty, ts, targetYaw, pitchDeg)
        } else {
            cancelAnimations(); cx = tx; cy = ty; scale = ts; yaw = targetYaw; updateMatrices()
        }
    }

    fun toggle2D3D(): Boolean {
        val to3D = pitchDeg < 10f
        setPitchAnimated(if (to3D) 52f else 0f)
        return to3D
    }

    fun setPitchAnimated(targetPitchDeg: Float) {
        flinging = false
        pitchSpring.animateTo(pitchDeg.toDouble(), targetPitchDeg.coerceIn(0f, 62f).toDouble(), stiffness = 280.0, damping = 0.88)
    }

    fun resetCompassNorth(toggleBiotechPdfIfNorth: Boolean = true, resetPitchTo2D: Boolean = false) {
        flinging = false
        val deltaNorth = IosFloor2Coords.wrapAngleRad((northRotRad - yaw).toDouble())
        val goalYaw = if (toggleBiotechPdfIfNorth && abs(deltaNorth) < 0.06 && !resetPitchTo2D) {
            IosFloor2Coords.BIOTECH_PDF_ROT_RAD
        } else {
            northRotRad.toDouble()
        }
        val unwrapped = yaw.toDouble() + IosFloor2Coords.wrapAngleRad(goalYaw - yaw.toDouble())
        yawSpring.animateTo(yaw.toDouble(), unwrapped, stiffness = 320.0, damping = 0.90)
        if (resetPitchTo2D) pitchSpring.animateTo(pitchDeg.toDouble(), 0.0, stiffness = 280.0, damping = 0.88)
    }

    fun zoomByAnimated(factor: Float, anchorScreenX: Float? = null, anchorScreenY: Float? = null) {
        val targetScale = clampScale(scale * factor)
        if (anchorScreenX != null && anchorScreenY != null) {
            val g = FloatArray(2)
            if (screenToGround(anchorScreenX, anchorScreenY, g)) {
                val ratio = 1f - scale / targetScale
                cxSpring.animateTo(cx.toDouble(), (cx + (g[0] - cx) * ratio).toDouble(), stiffness = 300.0, damping = 0.92)
                cySpring.animateTo(cy.toDouble(), (cy + (g[1] - cy) * ratio).toDouble(), stiffness = 300.0, damping = 0.92)
            }
        }
        logScaleSpring.animateTo(ln(scale.toDouble()), ln(targetScale.toDouble()), stiffness = 300.0, damping = 0.92)
    }

    fun focusOn(
        targetLx: Float,
        targetLy: Float,
        targetScale: Float = max(scale, 8f * density),
        targetYaw: Float = yaw,
        targetPitchDeg: Float = pitchDeg,
    ) {
        flinging = false
        cxSpring.animateTo(cx.toDouble(), targetLx.toDouble(), stiffness = 260.0, damping = 0.92)
        cySpring.animateTo(cy.toDouble(), targetLy.toDouble(), stiffness = 260.0, damping = 0.92)
        logScaleSpring.animateTo(ln(scale.toDouble()), ln(clampScale(targetScale).toDouble()), stiffness = 260.0, damping = 0.92)
        val unwrapped = yaw.toDouble() + IosFloor2Coords.wrapAngleRad(targetYaw.toDouble() - yaw.toDouble())
        yawSpring.animateTo(yaw.toDouble(), unwrapped, stiffness = 260.0, damping = 0.92)
        pitchSpring.animateTo(pitchDeg.toDouble(), targetPitchDeg.coerceIn(0f, 62f).toDouble(), stiffness = 280.0, damping = 0.88)
    }

    fun applyGuideFollow(userLx: Float, userLy: Float, headingRad: Float) {
        cancelAnimations()
        val dYaw = IosFloor2Coords.wrapAngleRad((-headingRad - yaw).toDouble()).toFloat()
        yaw += dYaw * 0.25f
        val lookX = userLx + 6.0f * sin(headingRad)
        val lookY = userLy + 6.0f * cos(headingRad)
        cx += (lookX - cx) * 0.35f; cy += (lookY - cy) * 0.35f
        pitchDeg += (58f - pitchDeg) * 0.18f
        updateMatrices()
    }

    fun panByScreenDelta(prevSx: Float, prevSy: Float, nextSx: Float, nextSy: Float) {
        cancelAnimations()
        val p0 = FloatArray(2); val p1 = FloatArray(2)
        if (screenToGround(prevSx, prevSy, p0) && screenToGround(nextSx, nextSy, p1)) {
            cx -= (p1[0] - p0[0]); cy -= (p1[1] - p0[1])
        } else {
            val dxs = nextSx - prevSx; val dys = nextSy - prevSy
            val c = cos(yaw); val s = sin(yaw)
            cx -= (dxs * c + dys * s) / scale
            cy += (-dxs * s + dys * c) / scale
        }
        updateMatrices()
    }

    fun twoFingerPinchOrbit(prevMx: Float, prevMy: Float, nextMx: Float, nextMy: Float, scaleFactor: Float, deltaYawRad: Float) {
        cancelAnimations()
        val anchor = FloatArray(2)
        val hasAnchor = screenToGround(prevMx, prevMy, anchor)
        scale = clampScale(scale * scaleFactor)
        yaw += deltaYawRad
        updateMatrices()
        if (hasAnchor) {
            val after = FloatArray(2)
            if (screenToGround(nextMx, nextMy, after)) {
                cx += (anchor[0] - after[0]); cy += (anchor[1] - after[1])
                updateMatrices()
            }
        }
    }

    fun tiltByScreenDy(deltaYPx: Float) {
        pitchSpring.cancel()
        pitchDeg = (pitchDeg - (deltaYPx / density) * 0.35f).coerceIn(0f, 62f)
        updateMatrices()
    }

    fun finishTiltGesture() {
        if (pitchDeg in 0.05f..6.0f) setPitchAnimated(0f)
    }

    fun startFling(vxPxPerSec: Float, vyPxPerSec: Float) {
        if (hypot(vxPxPerSec.toDouble(), vyPxPerSec.toDouble()) < 40.0) return
        flingVxPx = vxPxPerSec; flingVyPx = vyPxPerSec; flinging = true
    }

    fun cancelAnimations() {
        pitchSpring.cancel(); yawSpring.cancel(); cxSpring.cancel(); cySpring.cancel(); logScaleSpring.cancel()
        flinging = false; flingVxPx = 0f; flingVyPx = 0f
    }

    fun step(dtSec: Double): Boolean {
        val dt = dtSec.coerceIn(0.0, 0.05)
        if (pitchSpring.running) pitchDeg = pitchSpring.step(dt).toFloat().coerceIn(0f, 62f)
        if (yawSpring.running) yaw = yawSpring.step(dt).toFloat()
        if (cxSpring.running) cx = cxSpring.step(dt).toFloat()
        if (cySpring.running) cy = cySpring.step(dt).toFloat()
        if (logScaleSpring.running) scale = clampScale(exp(logScaleSpring.step(dt)).toFloat())
        if (flinging) {
            val decay = exp(-4.5 * dt).toFloat()
            val dx = flingVxPx * dt.toFloat(); val dy = flingVyPx * dt.toFloat()
            val c = cos(yaw); val s = sin(yaw)
            cx -= (dx * c + dy * s) / scale
            cy += (-dx * s + dy * c) / scale
            flingVxPx *= decay; flingVyPx *= decay
            if (hypot(flingVxPx.toDouble(), flingVyPx.toDouble()) < 25.0) {
                flinging = false; flingVxPx = 0f; flingVyPx = 0f
            }
        }
        updateMatrices()
        return isAnimating
    }

    fun updateMatrices() {
        val theta = pitchDeg * IosFloor2Coords.DEG_TO_RAD
        val st = sin(theta).toFloat(); val ct = cos(theta).toFloat()
        val cyaw = cos(yaw); val syaw = sin(yaw)
        val fx = -syaw; val fy = cyaw
        val dist = eyeDistanceM
        val ex = cx - dist * st * fx; val ey = cy - dist * st * fy; val ez = dist * ct
        eyePos[0] = ex; eyePos[1] = ey; eyePos[2] = ez
        setLookAt(viewMat, ex, ey, ez, cx, cy, 0f, ct * fx, ct * fy, st)

        val aspect = viewportW.toFloat() / max(1, viewportH).toFloat()
        val zNear = max(0.45f, 0.025f * dist)
        val zFar = 4.2f * dist + 420f
        if (pitchDeg < 0.2f) {
            val halfH = viewportH / (2f * scale); val halfW = viewportW / (2f * scale)
            setOrthoGL(projMat, -halfW, halfW, -halfH, halfH, dist - 25f, dist + 25f)
            setOrthoMetal(metalProjMat, -halfW, halfW, -halfH, halfH, dist - 25f, dist + 25f)
        } else {
            setPerspectiveGL(projMat, fovYDeg, aspect, zNear, zFar)
            setPerspectiveMetal(metalProjMat, fovYDeg, aspect, zNear, zFar)
        }
        IosFloor2Coords.mulMat4(projMat, viewMat, viewProjMat)
        IosFloor2Coords.mulMat4(metalProjMat, viewMat, metalViewProjMat)
        invertMat4(viewProjMat, invViewProjMat)
    }

    fun worldToScreen(lx: Float, ly: Float, lz: Float, out: FloatArray): Boolean {
        val m = viewProjMat
        val cxp = m[0] * lx + m[4] * ly + m[8] * lz + m[12]
        val cyp = m[1] * lx + m[5] * ly + m[9] * lz + m[13]
        val czp = m[2] * lx + m[6] * ly + m[10] * lz + m[14]
        val cwp = m[3] * lx + m[7] * ly + m[11] * lz + m[15]
        if (cwp <= 1e-5f) return false
        val invW = 1f / cwp
        val ndcZ = czp * invW
        out[0] = (cxp * invW * 0.5f + 0.5f) * viewportW
        out[1] = (0.5f - cyp * invW * 0.5f) * viewportH
        if (out.size >= 3) out[2] = ndcZ
        return ndcZ in -1.05f..1.05f
    }

    fun screenToGround(sx: Float, sy: Float, out: FloatArray): Boolean {
        val ndcX = (2f * sx / viewportW) - 1f
        val ndcY = 1f - (2f * sy / viewportH)
        val pNear = FloatArray(3); val pFar = FloatArray(3)
        IosFloor2Coords.transformPoint(invViewProjMat, ndcX, ndcY, -1f, pNear)
        IosFloor2Coords.transformPoint(invViewProjMat, ndcX, ndcY, 1f, pFar)
        val dx = pFar[0] - pNear[0]; val dy = pFar[1] - pNear[1]; val dz = pFar[2] - pNear[2]
        if (dz >= -1e-4f) return false
        val t = -pNear[2] / dz
        if (t < 0f || !t.isFinite()) return false
        out[0] = pNear[0] + t * dx
        out[1] = pNear[1] + t * dy
        return true
    }

    private fun clampScale(s: Float): Float = s.coerceIn(0.6f * density / 3f, 120f * density)

    companion object {
        private fun setLookAt(
            m: FloatArray, ex: Float, ey: Float, ez: Float,
            tx: Float, ty: Float, tz: Float, ux: Float, uy: Float, uz: Float,
        ) {
            var fx = tx - ex; var fy = ty - ey; var fz = tz - ez
            val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-7f)
            fx /= fl; fy /= fl; fz /= fl
            var sx = fy * uz - fz * uy; var sy = fz * ux - fx * uz; var sz = fx * uy - fy * ux
            val sl = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-7f)
            sx /= sl; sy /= sl; sz /= sl
            val upX = sy * fz - sz * fy; val upY = sz * fx - sx * fz; val upZ = sx * fy - sy * fx
            m[0] = sx; m[1] = upX; m[2] = -fx; m[3] = 0f
            m[4] = sy; m[5] = upY; m[6] = -fy; m[7] = 0f
            m[8] = sz; m[9] = upZ; m[10] = -fz; m[11] = 0f
            m[12] = -(sx * ex + sy * ey + sz * ez)
            m[13] = -(upX * ex + upY * ey + upZ * ez)
            m[14] = (fx * ex + fy * ey + fz * ez)
            m[15] = 1f
        }

        private fun setPerspectiveGL(m: FloatArray, fovYDeg: Float, aspect: Float, zNear: Float, zFar: Float) {
            val f = (1.0 / tan(fovYDeg * 0.5 * IosFloor2Coords.DEG_TO_RAD)).toFloat()
            val nf = 1f / (zNear - zFar)
            m.fill(0f)
            m[0] = f / aspect; m[5] = f; m[10] = (zFar + zNear) * nf; m[11] = -1f; m[14] = 2f * zFar * zNear * nf
        }

        private fun setPerspectiveMetal(m: FloatArray, fovYDeg: Float, aspect: Float, zNear: Float, zFar: Float) {
            val f = (1.0 / tan(fovYDeg * 0.5 * IosFloor2Coords.DEG_TO_RAD)).toFloat()
            val nf = 1f / (zNear - zFar)
            m.fill(0f)
            m[0] = f / aspect; m[5] = f; m[10] = zFar * nf; m[11] = -1f; m[14] = zFar * zNear * nf
        }

        private fun setOrthoGL(m: FloatArray, l: Float, r: Float, b: Float, t: Float, n: Float, f: Float) {
            m.fill(0f)
            m[0] = 2f / (r - l); m[5] = 2f / (t - b); m[10] = -2f / (f - n)
            m[12] = -(r + l) / (r - l); m[13] = -(t + b) / (t - b); m[14] = -(f + n) / (f - n); m[15] = 1f
        }

        private fun setOrthoMetal(m: FloatArray, l: Float, r: Float, b: Float, t: Float, n: Float, f: Float) {
            m.fill(0f)
            m[0] = 2f / (r - l); m[5] = 2f / (t - b); m[10] = -1f / (f - n)
            m[12] = -(r + l) / (r - l); m[13] = -(t + b) / (t - b); m[14] = -n / (f - n); m[15] = 1f
        }

        fun invertMat4(m: FloatArray, out: FloatArray): Boolean {
            val inv = FloatArray(16)
            inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10]
            inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10]
            inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9]
            inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9]
            inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10]
            inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10]
            inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9]
            inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9]
            inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6]
            inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6]
            inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5]
            inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5]
            inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6]
            inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6]
            inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5]
            inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5]
            val det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12]
            if (abs(det) < 1e-10f) return false
            val idet = 1f / det
            for (i in 0 until 16) out[i] = inv[i] * idet
            return true
        }
    }
}

// =============================================================================
// 8. Pure Compose + Skia 3D Projective Renderer (60 FPS on iOS)
// =============================================================================

/**
 * Pure Kotlin Multiplatform / iOS Compose + Skia 3D projective renderer.
 * Draws the extruded Floor-2 geometry, 3D route ribbon, pulsing destination pin,
 * 3D red Admin closure barriers, and collision-culled floating billboards on any Compose `DrawScope`.
 */
class IosFloor2SkiaProjectiveRenderer {
    private val sunX = -0.41931f
    private val sunY = -0.57905f
    private val sunZ = 0.69885f
    private val scratchPt = FloatArray(3)
    private val scratchPath = Path()

    private class DrawItem(val prim: SkiaPrimitive3D, val sx: FloatArray, val sy: FloatArray, val depth: Float, val color: Color)

    private val drawList = ArrayList<DrawItem>(16_000)

    fun drawScene(
        scope: DrawScope,
        scene: Floor2Scene3D,
        camera: IosCamera3DController,
        palette: IosMap3DPalette,
        timeSec: Float,
        routes: List<IosRouteLeg3D>,
        closures: List<IosAdminClosure3D>,
        userPose: IosUserPose3D?,
        goalLocal: Pair<Float, Float>?,
        textMeasurer: TextMeasurer,
        photoFade: Float = 0f,
        photoClipAabb: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
    ) {
        val w = scope.size.width; val h = scope.size.height
        val extrudeK = camera.extrudeK

        // 1. Sky / Outdoor Ground Gradient Backdrop
        if (camera.pitchDeg > 8f) {
            scope.drawRect(
                brush = Brush.verticalGradient(
                    0f to palette.skyZenith,
                    0.45f to palette.skyHorizon,
                    1f to palette.clearColor,
                ),
                size = scope.size,
            )
        } else {
            scope.drawRect(color = palette.clearColor, size = scope.size)
        }

        // 2. Project, frustum/backface cull, light, and sort 3D primitives
        drawList.clear()
        val m = camera.viewProjMat
        val ex = camera.eyePos[0]; val ey = camera.eyePos[1]; val ez = camera.eyePos[2]
        val use2DBooths = extrudeK < 0.05f

        fun enqueuePrims(source: List<SkiaPrimitive3D>) {
            for (p in source) {
                if (use2DBooths && p.suppressKey == "booths" && p.layerOrder == 3) continue
                val vx = ex - p.cx; val vy = ey - p.cy; val vz = ez - p.cz * extrudeK
                var ndv = p.nx * vx + p.ny * vy + p.nz * vz
                if (!p.doubleSided && ndv <= 0f) continue
                val n = p.xs.size
                val sx = FloatArray(n); val sy = FloatArray(n)
                var depthSum = 0f
                var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
                var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
                var valid = true
                for (k in 0 until n) {
                    val lx = p.xs[k]; val ly = p.ys[k]; val lz = p.zs[k] * extrudeK
                    val cwp = m[3] * lx + m[7] * ly + m[11] * lz + m[15]
                    if (cwp <= 0.1f) { valid = false; break }
                    val invW = 1f / cwp
                    val cxp = (m[0] * lx + m[4] * ly + m[8] * lz + m[12]) * invW
                    val cyp = (m[1] * lx + m[5] * ly + m[9] * lz + m[13]) * invW
                    val czp = (m[2] * lx + m[6] * ly + m[10] * lz + m[14]) * invW
                    val px = (cxp * 0.5f + 0.5f) * w
                    val py = (0.5f - cyp * 0.5f) * h
                    sx[k] = px; sy[k] = py
                    if (px < minX) minX = px; if (px > maxX) maxX = px
                    if (py < minY) minY = py; if (py > maxY) maxY = py
                    depthSum += czp
                }
                if (!valid || maxX < -20f || minX > w + 20f || maxY < -20f || minY > h + 20f) continue

                // Skip sub-pixel sliver walls when zoomed far out for smooth 60 FPS on iOS
                if (p.layerOrder == 3 && (maxX - minX) < 0.7f && (maxY - minY) < 0.7f) continue

                // Photo-zone 1.5 m soft feather suppression
                var alpha = p.alpha
                if (photoFade > 0.001f) {
                    alpha *= IosFloor2Coords.photoZoneAlphaFactor(p.cx, p.cy, photoClipAabb, photoFade)
                    if (alpha < 0.015f) continue
                }

                // Exact spec Section 4.1 directional sun + hemisphere + AO lighting
                var nx = p.nx; var ny = p.ny; var nz = p.nz
                if (p.doubleSided && ndv < 0f) { nx = -nx; ny = -ny; nz = -nz; ndv = -ndv }
                val ndl = max(0f, nx * sunX + ny * sunY + nz * sunZ)
                val ht = nz * 0.5f + 0.5f
                val hr = palette.sunGroundRgb[0] * (1f - ht) + palette.sunSkyRgb[0] * ht
                val hg = palette.sunGroundRgb[1] * (1f - ht) + palette.sunSkyRgb[1] * ht
                val hb = palette.sunGroundRgb[2] * (1f - ht) + palette.sunSkyRgb[2] * ht
                val ao = IosFloor2Coords.lerp(1f, p.ao, extrudeK)
                var cr = p.r * (hr * 0.62f + 0.46f * ndl) * ao
                var cg = p.g * (hg * 0.62f + 0.46f * ndl) * ao
                var cb = p.b * (hb * 0.62f + 0.46f * ndl) * ao
                if (p.rimTopZ > 0f && abs(nz) < 0.85f) {
                    val crown = 0.07f * extrudeK
                    cr += crown; cg += crown; cb += crown
                }
                if (p.doubleSided && alpha < 0.9f) {
                    val vLen = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1e-5f)
                    val fresnel = (1f - (ndv / vLen).coerceIn(0f, 1f)).pow(2.4f)
                    alpha = (alpha + 0.32f * fresnel).coerceIn(alpha, 0.70f) * extrudeK
                    if (alpha < 0.015f) continue
                }

                drawList.add(
                    DrawItem(
                        prim = p,
                        sx = sx, sy = sy,
                        depth = depthSum / n,
                        color = Color(cr.coerceIn(0f, 1f), cg.coerceIn(0f, 1f), cb.coerceIn(0f, 1f), alpha.coerceIn(0f, 1f)),
                    ),
                )
            }
        }

        enqueuePrims(scene.skiaPrimitives)
        if (use2DBooths) enqueuePrims(scene.boothFootprints2D)

        // Layer-ordered back-to-front painter sort
        drawList.sortWith(compareBy<DrawItem> { it.prim.layerOrder }.thenByDescending { it.depth })

        for (item in drawList) {
            scratchPath.reset()
            scratchPath.moveTo(item.sx[0], item.sy[0])
            for (k in 1 until item.sx.size) scratchPath.lineTo(item.sx[k], item.sy[k])
            scratchPath.close()
            scope.drawPath(scratchPath, color = item.color, style = Fill)
        }

        // 3. Elevated 3D Glowing Route Ribbons (z = 0.35 m active, 0.22 m alt, 0.14 m passed)
        drawRoutes3D(scope, routes, camera, palette, timeSec, extrudeK)

        // 4. 3D Red Admin Closure Barriers (Circle & Polygon)
        drawClosures3D(scope, closures, camera, palette, timeSec, extrudeK, textMeasurer)

        // 5. User Position Accuracy Disc & Hovering Yellow 3D Arrow (z = 0.52 m)
        if (userPose != null) {
            drawUserArrow3D(scope, userPose, camera, extrudeK)
        }

        // 6. Pulsing 3D Destination Pin (dual ground ripples + beacon stem + bobbing teardrop head)
        if (goalLocal != null) {
            drawPulsingPin3D(scope, goalLocal.first, goalLocal.second, camera, palette, timeSec, extrudeK)
        }

        // 7. Screen-Space Collision-Culled 3D Floating Billboards (Halls, Booths 9-31, Entrances)
        drawFloatingBadges(scope, scene.badges, camera, extrudeK, textMeasurer)
    }

    private fun drawRoutes3D(
        scope: DrawScope,
        routes: List<IosRouteLeg3D>,
        camera: IosCamera3DController,
        palette: IosMap3DPalette,
        timeSec: Float,
        extrudeK: Float,
    ) {
        val pxPerM = camera.scale.coerceIn(1f, 80f)
        for (leg in routes) {
            val pts = IosFloor2MeshBuilder.smoothRoutePolyline(leg.pointsLocal)
            if (pts.size < 2) continue
            val zActive = IosFloor2Coords.lerp(0.04f, if (leg.isAlternative) 0.22f else 0.35f, extrudeK)

            val screenPts = ArrayList<Offset>(pts.size)
            val shadowPts = ArrayList<Offset>(pts.size)
            val arcLens = FloatArray(pts.size)
            var totalLen = 0f
            for (i in pts.indices) {
                if (i > 0) totalLen += hypot(pts[i].first - pts[i - 1].first, pts[i].second - pts[i - 1].second)
                arcLens[i] = totalLen
                if (camera.worldToScreen(pts[i].first, pts[i].second, zActive, scratchPt)) {
                    screenPts.add(Offset(scratchPt[0], scratchPt[1]))
                }
                if (!leg.isAlternative && extrudeK > 0.1f && camera.worldToScreen(pts[i].first, pts[i].second, 0.025f, scratchPt)) {
                    shadowPts.add(Offset(scratchPt[0], scratchPt[1]))
                }
            }
            if (screenPts.size < 2) continue

            // Projected floor drop shadow (z = 0.025 m)
            if (shadowPts.size >= 2) {
                val sp = Path().apply {
                    moveTo(shadowPts[0].x, shadowPts[0].y)
                    for (k in 1 until shadowPts.size) lineTo(shadowPts[k].x, shadowPts[k].y)
                }
                scope.drawPath(
                    sp,
                    color = Color(0x380F172A),
                    style = Stroke(width = (1.65f * pxPerM).coerceIn(6f, 34f), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            val path = Path().apply {
                moveTo(screenPts[0].x, screenPts[0].y)
                for (k in 1 until screenPts.size) lineTo(screenPts[k].x, screenPts[k].y)
            }
            val coreW = (if (leg.isAlternative) 1.00f else 1.36f) * pxPerM
            val strokeW = coreW.coerceIn(5f, 28f)

            if (!leg.isAlternative) {
                // Luminous outer halo
                scope.drawPath(
                    path,
                    color = palette.routeCore.copy(alpha = 0.24f),
                    style = Stroke(width = strokeW * 1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            // Crisp white outer casing
            scope.drawPath(
                path,
                color = palette.routeCasing.copy(alpha = if (leg.isAlternative) 0.78f else 0.98f),
                style = Stroke(width = strokeW * 1.18f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            // Glowing blue core
            scope.drawPath(
                path,
                color = if (leg.isAlternative) palette.routeAlt.copy(alpha = 0.80f) else palette.routeCore,
                style = Stroke(width = strokeW * 0.86f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            // Forward-scrolling animated white chevrons along active route (2.4 m/s, 3.2 m spacing)
            if (!leg.isAlternative && totalLen > 1.5f) {
                val spacing = 3.2f
                val phaseOffset = (timeSec * 2.4f) % spacing
                var d = phaseOffset
                while (d < totalLen - 0.5f) {
                    if (d >= leg.progressMetres) {
                        var seg = 0
                        while (seg < arcLens.size - 2 && arcLens[seg + 1] < d) seg++
                        val segLen = (arcLens[seg + 1] - arcLens[seg]).coerceAtLeast(1e-4f)
                        val t = ((d - arcLens[seg]) / segLen).coerceIn(0f, 1f)
                        val px = IosFloor2Coords.lerp(pts[seg].first, pts[seg + 1].first, t)
                        val py = IosFloor2Coords.lerp(pts[seg].second, pts[seg + 1].second, t)
                        val dirX = (pts[seg + 1].first - pts[seg].first) / segLen
                        val dirY = (pts[seg + 1].second - pts[seg].second) / segLen
                        if (camera.worldToScreen(px + dirX * 0.45f, py + dirY * 0.45f, zActive + 0.04f, scratchPt)) {
                            val tipX = scratchPt[0]; val tipY = scratchPt[1]
                            val leftX = -dirY; val leftY = dirX
                            if (camera.worldToScreen(px - dirX * 0.25f + leftX * 0.36f, py - dirY * 0.25f + leftY * 0.36f, zActive + 0.04f, scratchPt)) {
                                val lX = scratchPt[0]; val lY = scratchPt[1]
                                if (camera.worldToScreen(px - dirX * 0.25f - leftX * 0.36f, py - dirY * 0.25f - leftY * 0.36f, zActive + 0.04f, scratchPt)) {
                                    val chevPath = Path().apply {
                                        moveTo(lX, lY); lineTo(tipX, tipY); lineTo(scratchPt[0], scratchPt[1])
                                    }
                                    scope.drawPath(
                                        chevPath,
                                        color = Color.White.copy(alpha = 0.92f),
                                        style = Stroke(width = (strokeW * 0.16f).coerceIn(1.5f, 3.5f), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                    )
                                }
                            }
                        }
                    }
                    d += spacing
                }
            }
        }
    }

    private fun drawClosures3D(
        scope: DrawScope,
        closures: List<IosAdminClosure3D>,
        camera: IosCamera3DController,
        palette: IosMap3DPalette,
        timeSec: Float,
        extrudeK: Float,
        textMeasurer: TextMeasurer,
    ) {
        val wallH = 1.65f * extrudeK
        val pulse = 0.5f + 0.5f * sin(timeSec * 3.2f)
        for (cl in closures) {
            if (!cl.active || cl.floor != 2) continue
            val loop = if (cl.kind == IosAdminClosure3D.Kind.CIRCLE) {
                val r = cl.radiusM.coerceIn(0.5f, 60f)
                List(28) { k ->
                    val a = 2.0 * PI * k / 28.0
                    (cl.lx + r * cos(a).toFloat()) to (cl.ly + r * sin(a).toFloat())
                }
            } else {
                if (cl.polygonLocal.size < 3) continue
                IosFloor2MeshBuilder.ensureCcw(cl.polygonLocal)
            }

            // Ground hazard fill (z = 0.035 m)
            val groundPath = Path()
            var anyGround = false
            for (i in loop.indices) {
                if (camera.worldToScreen(loop[i].first, loop[i].second, 0.035f, scratchPt)) {
                    if (!anyGround) { groundPath.moveTo(scratchPt[0], scratchPt[1]); anyGround = true }
                    else groundPath.lineTo(scratchPt[0], scratchPt[1])
                }
            }
            if (anyGround) {
                groundPath.close()
                scope.drawPath(groundPath, color = palette.closureRed.copy(alpha = 0.22f + 0.06f * pulse), style = Fill)
                scope.drawPath(groundPath, color = palette.closureRed, style = Stroke(width = 2.5f))
            }

            // 3D hazard barricade walls (z = 0..1.65 m) with alternating red/white segments
            if (wallH > 0.08f) {
                val stripePhase = ((timeSec * 0.4f) % 1f)
                for (i in loop.indices) {
                    val p0 = loop[i]; val p1 = loop[(i + 1) % loop.size]
                    val s0 = FloatArray(3); val s1 = FloatArray(3); val s2 = FloatArray(3); val s3 = FloatArray(3)
                    if (camera.worldToScreen(p0.first, p0.second, 0f, s0) &&
                        camera.worldToScreen(p1.first, p1.second, 0f, s1) &&
                        camera.worldToScreen(p1.first, p1.second, wallH, s2) &&
                        camera.worldToScreen(p0.first, p0.second, wallH, s3)
                    ) {
                        val wp = Path().apply {
                            moveTo(s0[0], s0[1]); lineTo(s1[0], s1[1]); lineTo(s2[0], s2[1]); lineTo(s3[0], s3[1]); close()
                        }
                        val isStripe = ((i + (stripePhase * 4f).toInt()) % 2) == 0
                        scope.drawPath(
                            wp,
                            color = if (isStripe) palette.closureRed.copy(alpha = 0.56f) else palette.closureStripe.copy(alpha = 0.52f),
                            style = Fill,
                        )
                        // Neon-red top rail
                        scope.drawLine(palette.closureRed, Offset(s3[0], s3[1]), Offset(s2[0], s2[1]), strokeWidth = 3f)
                    }
                }
            }

            // Floating interactive «No Entry» billboard at z = 2.45 m
            val signLx = if (cl.kind == IosAdminClosure3D.Kind.CIRCLE) cl.lx else loop.map { it.first }.average().toFloat()
            val signLy = if (cl.kind == IosAdminClosure3D.Kind.CIRCLE) cl.ly else loop.map { it.second }.average().toFloat()
            val basePt = FloatArray(3)
            if (camera.worldToScreen(signLx, signLy, 2.45f * extrudeK + 0.1f, scratchPt)) {
                if (extrudeK > 0.1f && camera.worldToScreen(signLx, signLy, 0.04f, basePt)) {
                    scope.drawLine(palette.closureRed.copy(alpha = 0.7f), Offset(basePt[0], basePt[1]), Offset(scratchPt[0], scratchPt[1]), strokeWidth = 2f)
                }
                val c = Offset(scratchPt[0], scratchPt[1])
                scope.drawCircle(Color.White, radius = 15f, center = c)
                scope.drawCircle(palette.closureRed, radius = 12.5f, center = c)
                scope.drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(c.x - 7.5f, c.y - 2.2f),
                    size = Size(15f, 4.4f),
                    cornerRadius = CornerRadius(2f, 2f),
                )
                if (cl.title.isNotEmpty() && camera.scale > 5f) {
                    val layout = textMeasurer.measure(
                        cl.title,
                        TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    )
                    val bw = layout.size.width + 14f; val bh = layout.size.height + 6f
                    val topLeft = Offset(c.x - bw / 2f, c.y - 22f - bh)
                    scope.drawRoundRect(palette.closureRed, topLeft, Size(bw, bh), CornerRadius(6f, 6f))
                    scope.drawText(layout, topLeft = Offset(topLeft.x + 7f, topLeft.y + 3f))
                }
            }
        }
    }

    private fun drawUserArrow3D(scope: DrawScope, pose: IosUserPose3D, camera: IosCamera3DController, extrudeK: Float) {
        // Accuracy disc on floor (z = 0.03 m)
        val r = pose.accuracyM.coerceIn(1.0f, 15.0f)
        val discPath = Path()
        var started = false
        for (k in 0 until 20) {
            val a = 2.0 * PI * k / 20.0
            if (camera.worldToScreen(pose.lx + r * cos(a).toFloat(), pose.ly + r * sin(a).toFloat(), 0.03f, scratchPt)) {
                if (!started) { discPath.moveTo(scratchPt[0], scratchPt[1]); started = true }
                else discPath.lineTo(scratchPt[0], scratchPt[1])
            }
        }
        if (started) {
            discPath.close()
            scope.drawPath(discPath, color = Color(0x2E196EFF), style = Fill)
            scope.drawPath(discPath, color = Color(0x66196EFF), style = Stroke(width = 1.5f))
        }

        // Hovering two-tone yellow chevron arrow at z = 0.52 m
        val zArrow = IosFloor2Coords.lerp(0.06f, 0.52f, extrudeK)
        val fwdX = sin(pose.headingRad); val fwdY = cos(pose.headingRad)
        val rightX = cos(pose.headingRad); val rightY = -sin(pose.headingRad)
        val sz = (1.6f).coerceAtLeast(12f / camera.scale)
        val tip = FloatArray(3); val left = FloatArray(3); val back = FloatArray(3); val right = FloatArray(3)
        if (camera.worldToScreen(pose.lx + fwdX * sz, pose.ly + fwdY * sz, zArrow, tip) &&
            camera.worldToScreen(pose.lx - fwdX * sz * 0.7f - rightX * sz * 0.75f, pose.ly - fwdY * sz * 0.7f - rightY * sz * 0.75f, zArrow, left) &&
            camera.worldToScreen(pose.lx - fwdX * sz * 0.3f, pose.ly - fwdY * sz * 0.3f, zArrow, back) &&
            camera.worldToScreen(pose.lx - fwdX * sz * 0.7f + rightX * sz * 0.75f, pose.ly - fwdY * sz * 0.7f + rightY * sz * 0.75f, zArrow, right)
        ) {
            val pL = Path().apply { moveTo(tip[0], tip[1]); lineTo(left[0], left[1]); lineTo(back[0], back[1]); close() }
            val pR = Path().apply { moveTo(tip[0], tip[1]); lineTo(back[0], back[1]); lineTo(right[0], right[1]); close() }
            scope.drawPath(pL, color = Color(0xFFFFCC00), style = Fill)
            scope.drawPath(pR, color = Color(0xFFF0AA00), style = Fill)
            val outline = Path().apply { moveTo(tip[0], tip[1]); lineTo(left[0], left[1]); lineTo(back[0], back[1]); lineTo(right[0], right[1]); close() }
            scope.drawPath(outline, color = Color.White, style = Stroke(width = 2.4f, join = StrokeJoin.Round))
        }
    }

    private fun drawPulsingPin3D(
        scope: DrawScope,
        gx: Float,
        gy: Float,
        camera: IosCamera3DController,
        palette: IosMap3DPalette,
        timeSec: Float,
        extrudeK: Float,
    ) {
        // Dual phase-staggered expanding ground ripples (period = 1.8 s, r = 0.55 -> 2.90 m)
        for (phaseOff in floatArrayOf(0f, 0.5f)) {
            val t = ((timeSec / 1.8f) + phaseOff) % 1f
            val r = IosFloor2Coords.lerp(0.55f, 2.90f, t)
            val alpha = (1f - t) * (1f - t) * 0.65f
            val ringPath = Path()
            var started = false
            for (k in 0 until 24) {
                val a = 2.0 * PI * k / 24.0
                if (camera.worldToScreen(gx + r * cos(a).toFloat(), gy + r * sin(a).toFloat(), 0.04f, scratchPt)) {
                    if (!started) { ringPath.moveTo(scratchPt[0], scratchPt[1]); started = true }
                    else ringPath.lineTo(scratchPt[0], scratchPt[1])
                }
            }
            if (started) {
                ringPath.close()
                scope.drawPath(ringPath, color = palette.routeCore.copy(alpha = alpha), style = Stroke(width = 3f))
            }
        }

        // Glowing vertical beacon stem & bobbing 3D destination medallion
        val base = FloatArray(3); val head = FloatArray(3)
        val bobZ = (2.85f + 0.18f * sin(2.0 * PI * timeSec / 2.2).toFloat()) * extrudeK + 0.15f
        if (camera.worldToScreen(gx, gy, 0.04f, base) && camera.worldToScreen(gx, gy, bobZ, head)) {
            scope.drawLine(palette.routeCore, Offset(base[0], base[1]), Offset(head[0], head[1]), strokeWidth = 3f)
            val c = Offset(head[0], head[1])
            scope.drawCircle(palette.routeCore.copy(alpha = 0.28f), radius = 19f, center = c)
            scope.drawCircle(Color.White, radius = 14f, center = c)
            scope.drawCircle(Color(0xFF212121), radius = 11.5f, center = c)
            scope.drawCircle(palette.routeCore, radius = 4.5f, center = c)
        }
    }

    private fun drawFloatingBadges(
        scope: DrawScope,
        badges: List<IosPoiBadge3D>,
        camera: IosCamera3DController,
        extrudeK: Float,
        textMeasurer: TextMeasurer,
    ) {
        val placed = ArrayList<Rect>(badges.size)
        val basePt = FloatArray(3)
        val showFullBooth = camera.scale >= 10f

        for (b in badges) {
            if (b.category == "booth" && camera.scale < 3.2f) continue
            val zFloat = IosFloor2Coords.lerp(0.10f, b.lz, extrudeK)
            if (!camera.worldToScreen(b.lx, b.ly, zFloat, scratchPt)) continue
            val sx = scratchPt[0]; val sy = scratchPt[1]
            if (sx < 16f || sx > scope.size.width - 16f || sy < 16f || sy > scope.size.height - 16f) continue

            val text = if (b.category == "booth") {
                if (showFullBooth) b.title else b.shortTitle
            } else {
                if (camera.scale >= 6.5f) b.title else b.shortTitle
            }

            val isBoothPill = b.category == "booth"
            val style = TextStyle(
                color = if (isBoothPill) Color(0xFF0F172A) else Color.White,
                fontSize = if (isBoothPill) 11.sp else 12.sp,
                fontWeight = FontWeight.Bold,
            )
            val measured = textMeasurer.measure(text, style)
            val padX = if (isBoothPill) 7f else 9f
            val padY = 4f
            val bw = measured.size.width + padX * 2f
            val bh = measured.size.height + padY * 2f
            val rect = Rect(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f)

            // Collision culling matching NaviMapView.kt priority order
            var collides = false
            for (r in placed) {
                if (r.overlaps(rect.inflate(3f))) { collides = true; break }
            }
            if (collides) continue
            placed.add(rect)

            // Vertical 3D tether pin when tilted in 3D
            val accent = Color(0xFF000000L or (b.accentHex.toLong() and 0xFFFFFFL))
            if (extrudeK > 0.15f && camera.worldToScreen(b.lx, b.ly, b.tetherBaseZ * extrudeK, basePt)) {
                scope.drawLine(accent.copy(alpha = 0.78f), Offset(basePt[0], basePt[1]), Offset(sx, sy), strokeWidth = 1.6f)
                scope.drawCircle(accent, radius = 2.6f, center = Offset(basePt[0], basePt[1]))
            }

            // Pill shadow + body + border
            scope.drawRoundRect(
                color = Color(0x330F172A),
                topLeft = Offset(rect.left + 1f, rect.top + 2f),
                size = rect.size,
                cornerRadius = CornerRadius(bh / 2f, bh / 2f),
            )
            scope.drawRoundRect(
                color = if (isBoothPill) Color.White else accent,
                topLeft = rect.topLeft,
                size = rect.size,
                cornerRadius = CornerRadius(bh / 2f, bh / 2f),
            )
            scope.drawRoundRect(
                color = if (isBoothPill) accent else Color.White,
                topLeft = rect.topLeft,
                size = rect.size,
                cornerRadius = CornerRadius(bh / 2f, bh / 2f),
                style = Stroke(width = 1.6f),
            )
            scope.drawText(measured, topLeft = Offset(rect.left + padX, rect.top + padY))
        }
    }

    /** 3D Raycast tap priority: 1. Closure Sign (26 dp) -> 2. Booth -> 3. Hall -> 4. Alt Route -> 5. Floor POI -> Ground. */
    fun hitTest(
        sx: Float,
        sy: Float,
        scene: Floor2Scene3D,
        camera: IosCamera3DController,
        closures: List<IosAdminClosure3D>,
        routes: List<IosRouteLeg3D>,
    ): IosMap3DHitResult {
        val hitClosurePx = 26f * camera.density
        val hitBadgePx = 24f * camera.density
        val hitRoutePx = 18f * camera.density
        val extrudeK = camera.extrudeK
        val p = FloatArray(3)

        // 1. Closure Sign
        for (cl in closures) {
            if (!cl.active || cl.floor != 2) continue
            val lx = if (cl.kind == IosAdminClosure3D.Kind.CIRCLE) cl.lx else cl.polygonLocal.map { it.first }.average().toFloat()
            val ly = if (cl.kind == IosAdminClosure3D.Kind.CIRCLE) cl.ly else cl.polygonLocal.map { it.second }.average().toFloat()
            if (camera.worldToScreen(lx, ly, 2.45f * extrudeK + 0.1f, p) && hypot(p[0] - sx, p[1] - sy) <= hitClosurePx) {
                return IosMap3DHitResult.Closure(cl)
            }
        }
        // 2 & 3. Booths and Halls badges
        var bestBadge: IosPoiBadge3D? = null; var bestDist = hitBadgePx
        for (b in scene.badges) {
            if (camera.worldToScreen(b.lx, b.ly, IosFloor2Coords.lerp(0.10f, b.lz, extrudeK), p)) {
                val d = hypot(p[0] - sx, p[1] - sy)
                if (d < bestDist) { bestDist = d; bestBadge = b }
            }
        }
        bestBadge?.let { b ->
            return when {
                b.badgeNumber != null -> IosMap3DHitResult.Booth(b.badgeNumber, b.title, b.lx, b.ly)
                b.category == "hall" || b.category == "shelter" -> IosMap3DHitResult.Hall(b.id, b.title, b.roomId, b.lx, b.ly)
                else -> IosMap3DHitResult.Poi(b)
            }
        }
        // 4. Alternative routes
        for (leg in routes) {
            if (!leg.isAlternative) continue
            for (pt in leg.pointsLocal) {
                if (camera.worldToScreen(pt.first, pt.second, 0.22f * extrudeK, p) && hypot(p[0] - sx, p[1] - sy) <= hitRoutePx) {
                    return IosMap3DHitResult.AltRoute(leg.routeId)
                }
            }
        }
        // 5. Ground point fallback
        val g = FloatArray(2)
        return if (camera.screenToGround(sx, sy, g)) IosMap3DHitResult.Ground(g[0], g[1])
        else IosMap3DHitResult.Ground(camera.cx, camera.cy)
    }
}

// =============================================================================
// 9. Ready-to-Mount Interactive iOS Compose 3D Floor-2 Map Composable + HUD
// =============================================================================

/**
 * Interactive Sirius.Biotech 2026/2027 Floor-2 3D Map Composable for iOS Compose Multiplatform.
 *
 * Features 1:1 Android parity:
 * - Multi-touch gestures: 1-finger ground-anchored pan, 2-finger pinch + twist (`> 0.20 rad`),
 *   2-finger parallel vertical pitch tilt (`+0.35 deg/dp`, snap `< 6 deg`), single-tap 3D hit-test.
 * - Floating HUD controls: `2D/3D` toggle pill, optional `3D Фото` pill (when scan chunks exist),
 *   `+`/`-` zoom buttons, animated Compass North Reset circle, and Recenter button.
 */
@Composable
fun IosFloor2Map3DView(
    floor2BinBytes: ByteArray,
    modifier: Modifier = Modifier,
    theme: IosMap3DTheme = IosMap3DTheme.LIGHT,
    routes: List<IosRouteLeg3D> = emptyList(),
    closures: List<IosAdminClosure3D> = emptyList(),
    maskedZones: List<IosMaskedZone3D> = emptyList(),
    poiOverrides: Map<String, IosPoiOverride3D> = emptyMap(),
    userPose: IosUserPose3D? = null,
    goalLocal: Pair<Float, Float>? = null,
    scanManifest: IosFloor2ScanManifest? = null,
    camera: IosCamera3DController = remember { IosCamera3DController() },
    onHit: (IosMap3DHitResult) -> Unit = {},
    onLongPress: (lx: Float, ly: Float) -> Unit = { _, _ -> },
    onViewModeChanged: (IosMap3DViewMode) -> Unit = {},
) {
    val palette = remember(theme) { IosMap3DPalette.of(theme) }
    val scene = remember(floor2BinBytes, theme, poiOverrides, maskedZones) {
        val parsed = IosFloor2BinParser.parse(floor2BinBytes)
        IosFloor2MeshBuilder.buildScene(parsed, theme, poiOverrides, maskedZones)
    }
    val renderer = remember { IosFloor2SkiaProjectiveRenderer() }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current.density

    var frameTick by remember { mutableLongStateOf(0L) }
    var timeSec by remember { mutableFloatStateOf(0f) }
    var photoModeOn by remember { mutableStateOf(false) }
    var initializedFit by remember { mutableStateOf(false) }
    var lastTapMs by remember { mutableLongStateOf(0L) }
    var lastTapPos by remember { mutableStateOf(Offset.Zero) }

    // Vsync animation loop driving springs, fling inertia, route chevrons, and pulsing pins
    LaunchedEffect(camera) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) lastNs = nowNs
                val dt = (nowNs - lastNs) / 1_000_000_000.0
                lastNs = nowNs
                timeSec += dt.toFloat()
                camera.step(dt)
                frameTick = nowNs
            }
        }
    }

    val activeChunk by remember(scanManifest, photoModeOn, camera) {
        derivedStateOf {
            if (!photoModeOn) null
            else scanManifest?.chunks?.firstOrNull { ch ->
                ch.aabbLocal.size >= 6 &&
                    camera.cx in (ch.aabbLocal[0] - 20f)..(ch.aabbLocal[3] + 20f) &&
                    camera.cy in (ch.aabbLocal[1] - 20f)..(ch.aabbLocal[4] + 20f)
            }
        }
    }
    val is3D by remember(camera) { derivedStateOf { camera.is3D } }
    val showCompassReset by remember(camera) { derivedStateOf { camera.showCompassReset } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.clearColor)
            .onSizeChanged { sz ->
                camera.setViewportSize(sz.width, sz.height, density)
                if (!initializedFit && sz.width > 10 && sz.height > 10) {
                    camera.fitBbox(scene.bboxLocal, margin = 0.88f, targetYaw = IosFloor2Coords.BIOTECH_PDF_ROT_RAD.toFloat())
                    initializedFit = true
                }
            },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(scene, closures, routes) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val downPos = firstDown.position
                        val downUptimeMs = firstDown.uptimeMillis
                        var lastMoveMs = downUptimeMs
                        var vxPxPerSec = 0f
                        var vyPxPerSec = 0f
                        var moved = false
                        var wasMultiTouch = false
                        var rotAcc = 0f
                        var twistUnlocked = false
                        var tilting = false

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val active = event.changes.filter { it.pressed }
                            if (active.isEmpty()) {
                                if (tilting) camera.finishTiltGesture()
                                if (moved && !wasMultiTouch) {
                                    camera.startFling(vxPxPerSec, vyPxPerSec)
                                } else if (!moved && !wasMultiTouch) {
                                    val nowMs = event.changes.firstOrNull()?.uptimeMillis ?: downUptimeMs
                                    val holdMs = nowMs - downUptimeMs
                                    if (holdMs >= 550L) {
                                        val g = FloatArray(2)
                                        if (camera.screenToGround(downPos.x, downPos.y, g)) {
                                            onLongPress(g[0], g[1])
                                        }
                                    } else if (nowMs - lastTapMs < 300L &&
                                        hypot(downPos.x - lastTapPos.x, downPos.y - lastTapPos.y) < 36f * density
                                    ) {
                                        lastTapMs = 0L
                                        camera.zoomByAnimated(1.8f, downPos.x, downPos.y)
                                    } else {
                                        lastTapMs = nowMs
                                        lastTapPos = downPos
                                        onHit(renderer.hitTest(downPos.x, downPos.y, scene, camera, closures, routes))
                                    }
                                }
                                break
                            }
                            if (active.size >= 2) {
                                wasMultiTouch = true
                                val p0 = active[0]; val p1 = active[1]
                                val d0y = p0.position.y - p0.previousPosition.y
                                val d1y = p1.position.y - p1.previousPosition.y
                                val midDy = 0.5f * (d0y + d1y)
                                val zoom = event.calculateZoom()
                                val rotDeg = event.calculateRotation()
                                val rotRad = (rotDeg * IosFloor2Coords.DEG_TO_RAD).toFloat()
                                val curCentroid = event.calculateCentroid(useCurrent = true)
                                val prevC = event.calculateCentroid(useCurrent = false)

                                // Spec §2.3: 2-finger parallel vertical drag tilts pitch (+0.35 deg/dp)
                                val parallelVert = abs(d0y - d1y) < 0.45f * abs(midDy) && abs(midDy) > 1.5f && abs(zoom - 1f) < 0.08f
                                if (parallelVert && !twistUnlocked) {
                                    tilting = true
                                    camera.tiltByScreenDy(midDy)
                                } else {
                                    rotAcc += rotRad
                                    if (!twistUnlocked && abs(rotAcc) > 0.20f) twistUnlocked = true
                                    val applyYaw = if (twistUnlocked) rotRad else 0f
                                    camera.twoFingerPinchOrbit(prevC.x, prevC.y, curCentroid.x, curCentroid.y, zoom, applyYaw)
                                }
                                active.forEach { if (it.positionChanged()) it.consume() }
                            } else if (!wasMultiTouch) {
                                val ch = active[0]
                                val delta = ch.position - ch.previousPosition
                                if (hypot(ch.position.x - downPos.x, ch.position.y - downPos.y) > 8f * density) {
                                    moved = true
                                }
                                if (moved && (abs(delta.x) > 0.1f || abs(delta.y) > 0.1f)) {
                                    val dtS = ((ch.uptimeMillis - lastMoveMs).coerceAtLeast(1L)) / 1000f
                                    lastMoveMs = ch.uptimeMillis
                                    vxPxPerSec = vxPxPerSec * 0.55f + (delta.x / dtS) * 0.45f
                                    vyPxPerSec = vyPxPerSec * 0.55f + (delta.y / dtS) * 0.45f
                                    camera.panByScreenDelta(ch.previousPosition.x, ch.previousPosition.y, ch.position.x, ch.position.y)
                                    ch.consume()
                                }
                            }
                        }
                    }
                },
        ) {
            // Read frameTick so Compose redraws on vsync while camera / chevrons / pins animate
            @Suppress("UNUSED_EXPRESSION")
            frameTick
            val clipAabb = activeChunk?.aabbLocal?.let { floatArrayOf(it[0], it[1], it[3], it[4]) }
                ?: floatArrayOf(0f, 0f, 0f, 0f)
            renderer.drawScene(
                scope = this,
                scene = scene,
                camera = camera,
                palette = palette,
                timeSec = timeSec,
                routes = routes,
                closures = closures,
                userPose = userPose,
                goalLocal = goalLocal,
                textMeasurer = textMeasurer,
                photoFade = if (activeChunk != null) 1f else 0f,
                photoClipAabb = clipAabb,
            )
        }

        // Top-Right Floating HUD Controls (Floor 2 pill + 2D/3D toggle + optional 3D Фото pill)
        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            HudPillButton(
                label = "2",
                bg = palette.routeCore,
                fg = Color.White,
                onClick = { camera.fitBbox(scene.bboxLocal, animate = true) },
            )
            HudPillButton(
                label = if (is3D) "2D" else "3D",
                bg = if (is3D) palette.hudActiveBg else palette.hudSurface,
                fg = if (is3D) palette.hudActiveInk else palette.hudInk,
                onClick = {
                    val to3D = camera.toggle2D3D()
                    onViewModeChanged(
                        if (photoModeOn && to3D) IosMap3DViewMode.HYBRID_3D_PHOTO
                        else if (to3D) IosMap3DViewMode.PROGRAMMATIC_3D
                        else IosMap3DViewMode.PROGRAMMATIC_2D,
                    )
                },
            )
            if (scanManifest != null && scanManifest.chunks.isNotEmpty()) {
                HudPillButton(
                    label = "3D Фото",
                    bg = if (photoModeOn) palette.hudActiveBg else palette.hudSurface,
                    fg = if (photoModeOn) palette.hudActiveInk else palette.hudInk,
                    wide = true,
                    onClick = {
                        photoModeOn = !photoModeOn
                        if (photoModeOn && !is3D) camera.setPitchAnimated(52f)
                        onViewModeChanged(
                            if (photoModeOn) IosMap3DViewMode.HYBRID_3D_PHOTO
                            else if (is3D) IosMap3DViewMode.PROGRAMMATIC_3D
                            else IosMap3DViewMode.PROGRAMMATIC_2D,
                        )
                    },
                )
            }
        }

        // Mid-Right Zoom +/- Controls (×1.6 / ÷1.6 matching Android MainActivity.kt:1624)
        Column(
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HudPillButton("+", palette.hudSurface, palette.hudInk, onClick = { camera.zoomByAnimated(1.6f) })
            HudPillButton("−", palette.hudSurface, palette.hudInk, onClick = { camera.zoomByAnimated(1f / 1.6f) })
        }

        // Bottom-Right Compass North Reset + Recenter Controls
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showCompassReset) {
                Surface(
                    modifier = Modifier.size(52.dp).shadow(4.dp, CircleShape).clip(CircleShape)
                        .clickable { camera.resetCompassNorth(toggleBiotechPdfIfNorth = true) },
                    shape = CircleShape,
                    color = palette.hudSurface,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "N",
                            color = Color(0xFFDC2626),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.graphicsLayer { rotationZ = camera.compassNeedleDeg },
                        )
                    }
                }
            }
            Surface(
                modifier = Modifier.size(52.dp).shadow(4.dp, CircleShape).clip(CircleShape)
                    .clickable {
                        if (userPose != null) {
                            camera.focusOn(userPose.lx, userPose.ly, max(camera.scale, 10f * density), -userPose.headingRad, 52f)
                        } else {
                            camera.fitBbox(scene.bboxLocal, targetYaw = IosFloor2Coords.BIOTECH_PDF_ROT_RAD.toFloat(), animate = true)
                        }
                    },
                shape = CircleShape,
                color = palette.hudSurface,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(text = "➤", color = palette.routeCore, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun HudPillButton(
    label: String,
    bg: Color,
    fg: Color,
    wide: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier
            .then(if (wide) Modifier else Modifier.size(52.dp))
            .shadow(4.dp, shape)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = bg,
    ) {
        Box(
            modifier = if (wide) Modifier.padding(horizontal = 12.dp, vertical = 14.dp) else Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = label, color = fg, fontSize = if (wide) 13.sp else 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}
