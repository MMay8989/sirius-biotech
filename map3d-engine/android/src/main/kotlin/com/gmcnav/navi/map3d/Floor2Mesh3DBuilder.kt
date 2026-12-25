package com.gmcnav.navi.map3d

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Canonical Floor-2 coordinate frame & zero-drift transforms shared across programmatic 3D geometry
 * and Samsung Galaxy S24 Ultra photogrammetry (.glb) / 3D Gaussian Splat (.splat / .spz) overlays.
 *
 * Frame: Floor2LocalMetric (Right-Handed, Z-Up, 1.0 unit = 1.0 CAD Floor-2 metre).
 *   +lx = geographic azimuth 180.78° (~South), +ly = 90.78° (~East), +lz = Up (0.00 m = Floor-2 slab).
 *   PlanAbsolute = (lx + 200.0, ly + 110.0, lz + 5.25).
 *   glTF Y-Up    = (gx = lx, gy = lz, gz = -ly), det(M_Z_TO_Y) = +1 (zero mirroring!).
 */
object Floor2Coords {
    const val CENTER_X = 200.0
    const val CENTER_Y = 110.0
    const val FLOOR2_ELEV_M = 5.25
    const val NORTH_HEADING_RAD = -1.584349
    const val NORTH_ROT_RAD = 1.584349
    const val BIOTECH_PDF_ROT_RAD = 0.307178 // +17.60° CW display angle

    /** Fitted concentric arc center of Зал «Атом» amphitheater (Floor-2 local metres). */
    const val ATOM_CENTER_LX = 125.96f
    const val ATOM_CENTER_LY = 98.29f

    /** Column-major 4x4 Floor2 Z-Up -> glTF Y-Up: (lx, ly, lz) -> (lx, lz, -ly), det = +1. */
    val M_Z_TO_Y = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 0f, -1f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f,
    )

    /** Column-major 4x4 glTF Y-Up -> Floor2 Z-Up: (gx, gy, gz) -> (gx, -gz, gy), det = +1. */
    val M_Y_TO_Z = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, -1f, 0f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun identity4x4() = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun absToLocalX(ax: Double, cx: Double = CENTER_X): Float = (ax - cx).toFloat()
    fun absToLocalY(ay: Double, cy: Double = CENTER_Y): Float = (ay - cy).toFloat()
    fun localToAbsX(lx: Float, cx: Double = CENTER_X): Double = lx.toDouble() + cx
    fun localToAbsY(ly: Float, cy: Double = CENTER_Y): Double = ly.toDouble() + cy

    /** Transforms a glTF Y-Up point (gx, gy, gz) into Floor2LocalMetric (lx, ly, lz). */
    fun gltfYUpToFloor2ZUp(gx: Float, gy: Float, gz: Float, out: FloatArray, off: Int = 0) {
        out[off] = gx
        out[off + 1] = -gz
        out[off + 2] = gy
    }

    /** Transforms a glTF Y-Up quaternion (qx, qy, qz, qw) by +90° about X (M_Y_TO_Z) into Z-Up. */
    fun gltfQuatToFloor2ZUp(qx: Float, qy: Float, qz: Float, qw: Float, out: FloatArray, off: Int = 0) {
        // q_rotX(+90°) = (sin(45°), 0, 0, cos(45°)) = (s, 0, 0, s)
        val s = 0.70710678f
        // q_out = q_rotX * q_in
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

    /** Column-major 4x4 matrix multiply: out = a * b. */
    fun mulMat4(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        val r = if (out === a || out === b) FloatArray(16) else out
        for (col in 0 until 4) {
            val b0 = b[col * 4]; val b1 = b[col * 4 + 1]; val b2 = b[col * 4 + 2]; val b3 = b[col * 4 + 3]
            r[col * 4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            r[col * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            r[col * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            r[col * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
        if (r !== out) System.arraycopy(r, 0, out, 0, 16)
        return out
    }

    /** Column-major 4x4 point transform. */
    fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray, off: Int = 0) {
        val w = m[3] * x + m[7] * y + m[11] * z + m[15]
        val iw = if (abs(w) > 1e-7f) 1f / w else 1f
        out[off] = (m[0] * x + m[4] * y + m[8] * z + m[12]) * iw
        out[off + 1] = (m[1] * x + m[5] * y + m[9] * z + m[13]) * iw
        out[off + 2] = (m[2] * x + m[6] * y + m[10] * z + m[14]) * iw
    }

    /** Column-major 3x3 upper-left normal transform + normalize. */
    fun transformNormal(m: FloatArray, nx: Float, ny: Float, nz: Float, out: FloatArray, off: Int = 0) {
        val rx = m[0] * nx + m[4] * ny + m[8] * nz
        val ry = m[1] * nx + m[5] * ny + m[9] * nz
        val rz = m[2] * nx + m[6] * ny + m[10] * nz
        val len = sqrt(rx * rx + ry * ry + rz * rz)
        val inv = if (len > 1e-7f) 1f / len else 1f
        out[off] = rx * inv
        out[off + 1] = ry * inv
        out[off + 2] = rz * inv
    }

    /** Determinant of upper-left 3x3 of a column-major 4x4 matrix. */
    fun det3(m: FloatArray): Float =
        m[0] * (m[5] * m[10] - m[9] * m[6]) -
            m[4] * (m[1] * m[10] - m[9] * m[2]) +
            m[8] * (m[1] * m[6] - m[5] * m[2])
}

/** Visual theme matching mv/navigator clean daylight and dark palettes. */
enum class Map3DTheme { LIGHT, DARK }

/** Palette values for a given Map3DTheme. */
data class Map3DPalette(
    val clearRgb: FloatArray,
    val skyHorizonRgb: FloatArray,
    val skyZenithRgb: FloatArray,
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
    val escStep: Int,
    val escGlass: Int,
    val escHandrail: Int,
    val escUpRgb: FloatArray,
    val escDownRgb: FloatArray,
    val routeCoreRgb: FloatArray,
    val routeCasingRgb: FloatArray,
    val routeAltRgb: FloatArray,
    val routePassedRgb: FloatArray,
    val closureRedRgb: FloatArray,
    val closureStripeRgb: FloatArray,
) {
    companion object {
        fun of(theme: Map3DTheme): Map3DPalette = when (theme) {
            Map3DTheme.LIGHT -> Map3DPalette(
                clearRgb = rgb(0xECEFEA),
                skyHorizonRgb = rgb(0xF4F8F7),
                skyZenithRgb = rgb(0xDCE9EC),
                sunSkyRgb = floatArrayOf(1.00f, 1.00f, 1.00f),
                sunGroundRgb = floatArrayOf(0.784f, 0.839f, 0.871f),
                plinthTop = 0xE4EFEF,
                plinthSide = 0xC3DFDC,
                slabTop = 0xF7FBFB,
                slabSide = 0xD6E5E5,
                tileGridRgb = rgb(0xB8D4D1),
                islandTop = 0xDAEEEC,
                islandSide = 0xC7E1DF,
                islandRim = 0xC3DFDC,
                wallTop = 0xB0BECB,
                wallSide = 0x94A3B8,
                wallRim = 0xE2E8F0,
                hallGlass = 0x0F9D8A,
                hallPlinth = 0x0B7A6B,
                hallCornice = 0x0F9D8A,
                hallFloor = 0xD5F0EC,
                shelterGlass = 0x7C3AED,
                shelterDark = 0x5B21B6,
                shelterFloor = 0xEDE9FE,
                wcTop = 0xAEB6BE,
                wcSide = 0x959FA8,
                foyerPlenary = 0xC8EBE6,
                foyerZima = 0x249BA0,
                serviceBlue = 0x1EA7E1,
                serviceDesk = 0x0C7FB0,
                atomTierTop = 0xE8F4F2,
                atomTierRiser = 0xCBE2DE,
                atomSeat = 0xD4BFA8,
                atomStage = 0xD8C7B2,
                atomAisle = 0x94A3B8,
                boothCarpet = 0xF0FAF9,
                boothWall = 0xFFFFFF,
                boothFascia = 0x0F9D8A,
                boothCounterTop = 0x249BA0,
                escWell = 0x1E293B,
                escStep = 0xCBD5E1,
                escGlass = 0x94A3B8,
                escHandrail = 0x1E293B,
                escUpRgb = rgb(0x38B2AC),
                escDownRgb = rgb(0x60A5FA),
                routeCoreRgb = rgb(0x196EFF),
                routeCasingRgb = rgb(0xFFFFFF),
                routeAltRgb = rgb(0x8CAFE8),
                routePassedRgb = rgb(0xAAB2BE),
                closureRedRgb = rgb(0xDC2626),
                closureStripeRgb = rgb(0xFFFFFF),
            )

            Map3DTheme.DARK -> Map3DPalette(
                clearRgb = rgb(0x0F161D),
                skyHorizonRgb = rgb(0x172430),
                skyZenithRgb = rgb(0x0A1016),
                sunSkyRgb = floatArrayOf(0.20f, 0.31f, 0.41f),
                sunGroundRgb = floatArrayOf(0.06f, 0.09f, 0.11f),
                plinthTop = 0x121C24,
                plinthSide = 0x1D2C39,
                slabTop = 0x17222D,
                slabSide = 0x1F2E3D,
                tileGridRgb = rgb(0x263545),
                islandTop = 0x1C3038,
                islandSide = 0x16262E,
                islandRim = 0x27414B,
                wallTop = 0x475A6E,
                wallSide = 0x334354,
                wallRim = 0x64748B,
                hallGlass = 0x2EC4C9,
                hallPlinth = 0x0F6D72,
                hallCornice = 0x2EC4C9,
                hallFloor = 0x123338,
                shelterGlass = 0xA78BFA,
                shelterDark = 0x6D28D9,
                shelterFloor = 0x261A42,
                wcTop = 0x2E3B47,
                wcSide = 0x222D37,
                foyerPlenary = 0x13363B,
                foyerZima = 0x0F6D72,
                serviceBlue = 0x0284C7,
                serviceDesk = 0x0369A1,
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
                escStep = 0x334155,
                escGlass = 0x64748B,
                escHandrail = 0x0F172A,
                escUpRgb = rgb(0x2EC4C9),
                escDownRgb = rgb(0x60A5FA),
                routeCoreRgb = rgb(0x3B82F6),
                routeCasingRgb = rgb(0xE2E8F0),
                routeAltRgb = rgb(0x60A5FA),
                routePassedRgb = rgb(0x475569),
                closureRedRgb = rgb(0xEF4444),
                closureStripeRgb = rgb(0x1E293B),
            )
        }

        private fun rgb(hex: Int) = floatArrayOf(
            ((hex ushr 16) and 0xFF) / 255f,
            ((hex ushr 8) and 0xFF) / 255f,
            (hex and 0xFF) / 255f,
        )
    }
}

/**
 * Interleaved static/dynamic triangle mesh buffer ready for OpenGL ES 3.0 VBO/IBO upload.
 * Vertex layout (11 floats = 44 bytes):
 *   loc 0: aPos   vec3 (lx, ly, lz)
 *   loc 1: aNorm  vec3 (nx, ny, nz)
 *   loc 2: aColor vec4 (r, g, b, a)
 *   loc 3: aAo    float (analytical ground-contact AO in [0.76..1.0], or UV.u for glass mullions)
 */
class MeshLayer(
    val name: String,
    val vertices: FloatBuffer,
    val indices: IntBuffer,
    val vertexCount: Int,
    val indexCount: Int,
    val topZ: Float,
    val rimRgb: FloatArray = floatArrayOf(0.886f, 0.910f, 0.941f),
    val transparent: Boolean = false,
    val suppressKey: String = name,
) {
    val triangleCount: Int get() = indexCount / 3
    val gpuBytes: Long get() = vertexCount.toLong() * FLOATS_PER_VERTEX * 4L + indexCount.toLong() * 4L

    companion object {
        const val FLOATS_PER_VERTEX = 11
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }
}

/**
 * Interleaved UV ribbon buffer for animated 3D route ribbon and escalator chevron belts.
 * Vertex layout (6 floats = 24 bytes):
 *   loc 0: aPos   vec3 (lx, ly, lz)
 *   loc 1: aUv    vec2 (arcLenM, acrossV in [-1..+1])
 *   loc 2: aParam float (dirSign / opacity weight)
 */
class RibbonLayer(
    val name: String,
    val vertices: FloatBuffer,
    val indices: IntBuffer,
    val vertexCount: Int,
    val indexCount: Int,
) {
    val triangleCount: Int get() = indexCount / 3
    val gpuBytes: Long get() = vertexCount.toLong() * FLOATS_PER_VERTEX * 4L + indexCount.toLong() * 4L

    companion object {
        const val FLOATS_PER_VERTEX = 6
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }
}

/**
 * Animated 3D hazard barrier buffer for red Admin Closures (circle & polygon).
 * Vertex layout (9 floats = 36 bytes):
 *   loc 0: aPos   vec3 (lx, ly, lz)
 *   loc 1: aNorm  vec3 (nx, ny, nz)
 *   loc 2: aUv    vec2 (arcLenM, heightM)
 *   loc 3: aKind  float (0 = solid curb/rail/stanchion, 1 = scrolling 45° hazard wall, 2 = ground hatch)
 */
class HazardLayer(
    val vertices: FloatBuffer,
    val indices: IntBuffer,
    val vertexCount: Int,
    val indexCount: Int,
    val signBadges: List<PoiBadge3D>,
) {
    val triangleCount: Int get() = indexCount / 3
    val gpuBytes: Long get() = vertexCount.toLong() * FLOATS_PER_VERTEX * 4L + indexCount.toLong() * 4L

    companion object {
        const val FLOATS_PER_VERTEX = 9
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }
}

/** Floating 3D billboard POI badge (halls, booths 9–31, escalators, WCs, admin closures). */
data class PoiBadge3D(
    val id: String,
    val title: String,
    val shortTitle: String,
    val category: String,
    val lx: Float,
    val ly: Float,
    val lz: Float,
    val tetherBaseZ: Float,
    val accentArgb: Int,
    val badgeNumber: Int? = null,
    val roomId: Int = 0,
    val priority: Int = 1,
)

/** Live Admin Closure descriptor matching GET /api/v1/map/config closures[] & com.gmcnav.navi.core.Closure. */
data class AdminClosure3D(
    val id: String,
    val title: String,
    val reason: String = "",
    val floor: Int = 2,
    val kind: Kind = Kind.CIRCLE,
    val lx: Float = 0f,
    val ly: Float = 0f,
    val radiusM: Float = 4.0f,
    val polygonLocal: List<FloatArray> = emptyList(),
    val active: Boolean = true,
) {
    enum class Kind { CIRCLE, POLYGON }

    companion object {
        /** Parses a closure item from GET /api/v1/map/config (already in Floor-2 local metres). */
        fun fromConfigJson(o: JSONObject): AdminClosure3D {
            val kind = if (o.optString("kind", "circle").equals("polygon", ignoreCase = true)) {
                Kind.POLYGON
            } else {
                Kind.CIRCLE
            }
            val poly = ArrayList<FloatArray>()
            val arr = o.optJSONArray("polygon")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val pt = arr.optJSONArray(i) ?: continue
                    if (pt.length() >= 2) {
                        poly.add(floatArrayOf(pt.getDouble(0).toFloat(), pt.getDouble(1).toFloat()))
                    }
                }
            }
            val lx = if (o.has("x") && !o.isNull("x")) o.getDouble("x").toFloat()
            else if (poly.isNotEmpty()) poly.map { it[0] }.average().toFloat() else 0f
            val ly = if (o.has("y") && !o.isNull("y")) o.getDouble("y").toFloat()
            else if (poly.isNotEmpty()) poly.map { it[1] }.average().toFloat() else 0f
            return AdminClosure3D(
                id = o.optString("id", ""),
                title = o.optString("title", "Проход закрыт"),
                reason = o.optString("reason", ""),
                floor = o.optInt("floor", 2),
                kind = kind,
                lx = lx,
                ly = ly,
                radiusM = o.optDouble("radius_m", 4.0).toFloat().coerceIn(0.5f, 60f),
                polygonLocal = poly,
                active = o.optBoolean("active", true),
            )
        }

        /** Adapts com.gmcnav.navi.core.Closure (absolute plan metres) into Floor-2 local metres. */
        fun fromPlanAbsolute(
            id: Int,
            floor: Int,
            absX: Double,
            absY: Double,
            radiusM: Double,
            title: String = "Перекрыто",
            centerX: Double = Floor2Coords.CENTER_X,
            centerY: Double = Floor2Coords.CENTER_Y,
        ): AdminClosure3D = AdminClosure3D(
            id = "closure_$id",
            title = title.ifBlank { "Перекрыто" },
            floor = floor,
            kind = Kind.CIRCLE,
            lx = (absX - centerX).toFloat(),
            ly = (absY - centerY).toFloat(),
            radiusM = radiusM.toFloat().coerceIn(0.5f, 60f),
            active = true,
        )
    }
}

/** Route polyline input for 3D glowing ribbon generation (coordinates in Floor-2 local metres). */
data class RouteLeg3D(
    val floor: Int,
    val xsLocal: FloatArray,
    val ysLocal: FloatArray,
    val ss: FloatArray,
) {
    companion object {
        /** Adapts com.gmcnav.navi.core.Route.Leg (absolute plan metres) into Floor-2 local metres. */
        fun fromPlanAbsolute(
            floor: Int,
            absXs: DoubleArray,
            absYs: DoubleArray,
            ss: DoubleArray,
            centerX: Double = Floor2Coords.CENTER_X,
            centerY: Double = Floor2Coords.CENTER_Y,
        ): RouteLeg3D = RouteLeg3D(
            floor = floor,
            xsLocal = FloatArray(absXs.size) { (absXs[it] - centerX).toFloat() },
            ysLocal = FloatArray(absYs.size) { (absYs[it] - centerY).toFloat() },
            ss = FloatArray(ss.size) { ss[it].toFloat() },
        )
    }
}

/** Dynamic route bundle (active glowing ribbon, passed tail, alternatives, goal pin). */
data class Route3DState(
    val activeLegs: List<RouteLeg3D> = emptyList(),
    val progressM: Float = -1f,
    val alternativeLegs: List<List<RouteLeg3D>> = emptyList(),
    val goalLocal: FloatArray? = null,
    val startLocal: FloatArray? = null,
)

/** Generated GPU-ready route meshes. */
data class Route3DMeshes(
    val activeRibbon: RibbonLayer?,
    val activeHalo: RibbonLayer?,
    val activeShadow: RibbonLayer?,
    val passedRibbon: RibbonLayer?,
    val alternativeRibbons: List<RibbonLayer>,
    val goalLocal: FloatArray?,
)

/** Parsed optional S24 Ultra photogrammetry .glb mesh transformed into Floor2LocalMetric (lx, ly, lz). */
data class GlbOverlayMesh(
    val chunkId: String,
    val layer: MeshLayer,
    val aabbLocal: FloatArray, // [minX, minY, minZ, maxX, maxY, maxZ]
    val featherMarginM: Float = 1.5f,
    val suppressLayers: Set<String> = setOf("walls", "booths", "floor_tiles", "service_islands"),
)

/**
 * Parsed optional S24 Ultra quantized 3D Gaussian Splat (.splat / .spz) cloud in Floor2LocalMetric (lx, ly, lz).
 * Stored in compact interleaved GPU-friendly format for back-to-front sorting & instanced quad splatting.
 *
 * Interleaved splat stride = 11 floats (44 bytes):
 *   [lx, ly, lz, scaleX, scaleY, scaleZ, r, g, b, alpha, radiusApprox]
 */
data class GaussianSplatCloud(
    val chunkId: String,
    val count: Int,
    val positionsLocal: FloatArray,   // 3 * count (for fast CPU radix/depth sort)
    val interleaved: FloatBuffer,     // 11 * count direct buffer
    val aabbLocal: FloatArray,        // [minX, minY, minZ, maxX, maxY, maxZ]
    val featherMarginM: Float = 1.5f,
    val suppressLayers: Set<String> = setOf("walls", "booths", "floor_tiles", "service_islands"),
) {
    val gpuBytes: Long get() = count.toLong() * FLOATS_PER_SPLAT * 4L

    companion object {
        const val FLOATS_PER_SPLAT = 11
        const val STRIDE_BYTES = FLOATS_PER_SPLAT * 4
    }
}

/** Parsed floor2_scan_manifest.json streaming chunk metadata. */
data class ScanChunkEntry(
    val chunkId: String,
    val label: String,
    val aabbLocal: FloatArray,
    val featherMarginM: Float,
    val registrationRmseM: Float,
    val spzUrl: String?,
    val glbUrl: String?,
    val deltaTransformLocal4x4: FloatArray,
    val suppressProgrammaticLayers: Set<String>,
)

/** Topology & performance telemetry emitted by Floor2Mesh3DBuilder for automated QA gates G1–G9. */
data class BuildStats(
    val buildTimeMs: Double,
    val weldedWallVerts: Int,
    val wallBoundaryEdges: Int,
    val nonManifoldWallEdges: Int,
    val outerShellTriCount: Int,
    val outerShellMaxZ: Float,
    val serviceIslandCount: Int,
    val hallCount: Int,
    val boothCount: Int,
    val escalatorCount: Int,
    val atomRiserCount: Int,
    val atomSeatSegments: Int,
    val atomAisleSegments: Int,
    val carvedPortalCount: Int,
    val totalTriangles: Int,
    val totalGpuBytes: Long,
)

/** Complete programmatic 3D Floor-2 scene built from floor2.bin + places.json (+ optional event-map.json). */
data class Floor2Scene3D(
    val theme: Map3DTheme,
    val palette: Map3DPalette,
    val centerX: Double,
    val centerY: Double,
    val northHeadingRad: Double,
    val bboxLocal: FloatArray, // [minX, minY, maxX, maxY]
    // Opaque structural passes
    val outerPlinth: MeshLayer,
    val corridorSlab: MeshLayer,
    val floorAccents: MeshLayer,
    val serviceIslands: MeshLayer,
    val islandAoSkirt: MeshLayer,
    val wcCores: MeshLayer,
    val walls: MeshLayer,
    val wallRim: MeshLayer,
    val doorThresholds: MeshLayer,
    val hallPlinthsAndCornices: MeshLayer,
    val atomAmphitheater: MeshLayer,
    val booths3D: MeshLayer,
    val booths2DFootprint: MeshLayer,
    val escalatorSolids: MeshLayer,
    // Translucent glass passes
    val hallGlassWalls: MeshLayer,
    val hallGlassRoofs: MeshLayer,
    val escalatorGlass: MeshLayer,
    // Animated escalator chevron belts
    val escalatorBelts: RibbonLayer,
    // Interactive metadata & badges
    val badges: List<PoiBadge3D>,
    val hallPolygons: Map<String, List<FloatArray>>,
    val boothRects: Map<Int, FloatArray>, // boothNumber -> [minX, minY, maxX, maxY, fx, fy]
    val stats: BuildStats,
) {
    fun allOpaqueLayers(): List<MeshLayer> = listOf(
        outerPlinth,
        corridorSlab,
        floorAccents,
        serviceIslands,
        wcCores,
        walls,
        wallRim,
        doorThresholds,
        hallPlinthsAndCornices,
        atomAmphitheater,
        booths3D,
        escalatorSolids,
    )
}

/**
 * Deterministic, pure-Kotlin programmatic 3D Floor-2 mesh generator for Sirius.Biotech 2026/2027.
 *
 * Parses the exact sanitized `floor2.bin` (`room_xy/room_idx/room_rgb`, `wall_xy/wall_idx`,
 * `door_xy`, `stair_xy`, `furn_xy`) + `places.json` (+ optional `event-map.json`) and generates
 * OpenGL ES 3.0 direct buffers (< 4.5 MB GPU RAM, ~45K tris, < 15 ms cold build) plus optional
 * S24 Ultra `.glb` / `.splat` / `.spz` aligned overlays in the exact same `(lx, ly, lz)` frame.
 */
object Floor2Mesh3DBuilder {

    // Exact Floor-2 metric extrusion heights (metres above Floor-2 slab z = 0.00 m)
    const val Z_OUTER_PLINTH_MIN = -0.35f
    const val Z_OUTER_PLINTH_MAX = -0.02f
    const val Z_SLAB_MIN = -0.30f
    const val Z_SLAB_MAX = 0.00f
    const val Z_FOYER_MAX = 0.02f
    const val Z_SERVICE_STRIP_MAX = 0.15f
    const val Z_WC_MAX = 3.20f
    const val Z_ISLAND_MAX = 3.60f
    const val Z_WALL_MAX = 3.80f
    const val Z_SHELTER_MAX = 4.00f
    const val Z_HALL_MAX = 4.20f
    const val Z_BOOTH_MAX = 2.80f
    const val Z_ESCALATOR_MIN = -2.80f
    const val Z_ROUTE_ACTIVE = 0.35f
    const val Z_ROUTE_TOP = 0.41f
    const val Z_CLOSURE_WALL_MAX = 1.65f
    const val Z_CLOSURE_SIGN = 2.45f

    private const val COLOR_OUTER_OR_ISLAND = 0xDAEEEC
    private const val COLOR_CORRIDOR_SLAB = 0xF7FBFB
    private const val COLOR_HALL_TEAL = 0x0F9D8A
    private const val COLOR_FOYER_ZIMA = 0x249BA0
    private const val COLOR_FOYER_PLENARY = 0xC8EBE6
    private const val COLOR_SHELTER_PURPLE = 0x7C3AED
    private const val COLOR_WC_GRAY = 0xAEB6BE
    private const val COLOR_SERVICE_BLUE = 0x1EA7E1
    private const val COLOR_BOOTH_WHITE = 0xFFFFFF

    // =========================================================================
    // 1. floor2.bin & places.json Parsers
    // =========================================================================

    class Floor2BinRaw(
        val wallXY: FloatArray,
        val wallIdx: IntArray,
        val roomXY: FloatArray,
        val roomIdx: IntArray,
        val roomRgb: ByteArray,
        val doorXY: FloatArray,
        val stairXY: FloatArray,
        val furnXY: FloatArray,
    )

    class PlacePoi(
        val id: String,
        val name: String,
        val shortName: String,
        val category: String,
        val roomId: Int,
        val hallNumber: Int?,
        val boothNumber: Int?,
        val lx: Float,
        val ly: Float,
    )

    class EscalatorConn(
        val id: Int,
        val name: String,
        val lx: Float,
        val ly: Float,
        val bboxLocal: FloatArray?, // [minX, minY, maxX, maxY]
    )

    class PlacesParsed(
        val centerX: Double,
        val centerY: Double,
        val northHeadingRad: Double,
        val pois: List<PlacePoi>,
        val conns: List<EscalatorConn>,
    )

    /** Parses the exact binary layout of `floor2.bin` (uint32 headerLen + JSON tensor descriptors + 4-byte aligned data). */
    fun parseFloor2Bin(bytes: ByteArray): Floor2BinRaw {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerLen = bb.getInt(0)
        val hdr = JSONArray(String(bytes, 4, headerLen, Charsets.UTF_8))
        val dataBase = (4 + headerLen + 3) and 3.inv()
        val slices = HashMap<String, Pair<Int, Int>>()
        for (i in 0 until hdr.length()) {
            val h = hdr.getJSONObject(i)
            slices[h.getString("k")] = (dataBase + h.getInt("off")) to h.getInt("len")
        }
        fun floats(key: String): FloatArray {
            val (off, len) = slices[key] ?: return FloatArray(0)
            if (len <= 0) return FloatArray(0)
            val out = FloatArray(len / 4)
            ByteBuffer.wrap(bytes, off, len).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
            return out
        }
        fun ints(key: String): IntArray {
            val (off, len) = slices[key] ?: return IntArray(0)
            if (len <= 0) return IntArray(0)
            val out = IntArray(len / 4)
            ByteBuffer.wrap(bytes, off, len).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(out)
            return out
        }
        fun rawBytes(key: String): ByteArray {
            val (off, len) = slices[key] ?: return ByteArray(0)
            if (len <= 0) return ByteArray(0)
            return bytes.copyOfRange(off, off + len)
        }
        return Floor2BinRaw(
            wallXY = floats("wall_xy"),
            wallIdx = ints("wall_idx"),
            roomXY = floats("room_xy"),
            roomIdx = ints("room_idx"),
            roomRgb = rawBytes("room_rgb"),
            doorXY = floats("door_xy"),
            stairXY = floats("stair_xy"),
            furnXY = floats("furn_xy"),
        )
    }

    /** Parses `places.json` for Floor-2 center, true-north heading, POIs (halls, booths 9–31, WCs, services), and escalator conns. */
    fun parsePlacesJson(text: String): PlacesParsed {
        val root = JSONObject(text)
        val cArr = root.optJSONArray("center")
        val cx = cArr?.optDouble(0, Floor2Coords.CENTER_X) ?: Floor2Coords.CENTER_X
        val cy = cArr?.optDouble(1, Floor2Coords.CENTER_Y) ?: Floor2Coords.CENTER_Y

        val northHeading = root.optJSONObject("geo")?.optJSONArray("plan_to_lonlat")?.let { m ->
            val a = m.getJSONArray(0).getDouble(0)
            val b0 = m.getJSONArray(0).getDouble(1)
            val c0 = m.getJSONArray(1).getDouble(0)
            val d0 = m.getJSONArray(1).getDouble(1)
            val det = a * d0 - c0 * b0
            if (abs(det) > 1e-18) atan2(-c0 / det, a / det) else Floor2Coords.NORTH_HEADING_RAD
        } ?: Floor2Coords.NORTH_HEADING_RAD

        val pois = ArrayList<PlacePoi>()
        val pArr = root.optJSONArray("pois")
        if (pArr != null) {
            for (i in 0 until pArr.length()) {
                val o = pArr.getJSONObject(i)
                val loc = o.optJSONArray("local")
                val absPt = o.optJSONArray("abs")
                val lx = when {
                    loc != null && loc.length() >= 2 -> loc.getDouble(0).toFloat()
                    absPt != null && absPt.length() >= 2 -> (absPt.getDouble(0) - cx).toFloat()
                    else -> continue
                }
                val ly = when {
                    loc != null && loc.length() >= 2 -> loc.getDouble(1).toFloat()
                    absPt != null && absPt.length() >= 2 -> (absPt.getDouble(1) - cy).toFloat()
                    else -> continue
                }
                val hallNum = if (o.has("hallNumber") && !o.isNull("hallNumber")) o.optInt("hallNumber") else null
                val boothNum = if (o.has("boothNumber") && !o.isNull("boothNumber")) o.optInt("boothNumber") else null
                pois.add(
                    PlacePoi(
                        id = o.optString("id", "poi_$i"),
                        name = o.optString("name", ""),
                        shortName = o.optString("shortName", o.optString("name", "")),
                        category = o.optString("category", "service"),
                        roomId = o.optInt("roomId", 0),
                        hallNumber = hallNum,
                        boothNumber = boothNum,
                        lx = lx,
                        ly = ly,
                    ),
                )
            }
        }

        val conns = ArrayList<EscalatorConn>()
        val connArr = root.optJSONArray("conn")
        if (connArr != null) {
            for (i in 0 until connArr.length()) {
                val o = connArr.getJSONObject(i)
                val posObj = o.optJSONObject("pos") ?: continue
                val f2 = posObj.optJSONArray("2") ?: continue
                val lx = (f2.getDouble(0) - cx).toFloat()
                val ly = (f2.getDouble(1) - cy).toFloat()
                val bbArr = o.optJSONArray("bbox")
                val bbLocal = if (bbArr != null && bbArr.length() >= 4) {
                    floatArrayOf(
                        (bbArr.getDouble(0) - cx).toFloat(),
                        (bbArr.getDouble(1) - cy).toFloat(),
                        (bbArr.getDouble(2) - cx).toFloat(),
                        (bbArr.getDouble(3) - cy).toFloat(),
                    )
                } else null
                conns.add(EscalatorConn(o.optInt("id", 0), o.optString("name", "Эскалатор"), lx, ly, bbLocal))
            }
        }
        return PlacesParsed(cx, cy, northHeading, pois, conns)
    }

    // =========================================================================
    // 2. Main Programmatic 3D Scene Builder
    // =========================================================================

    /**
     * Builds the complete metric 3D Floor-2 scene from `floor2.bin` + `places.json` (+ optional `event-map.json`).
     */
    fun buildScene(
        floor2BinBytes: ByteArray,
        placesJsonText: String,
        eventMapJsonText: String? = null,
        theme: Map3DTheme = Map3DTheme.LIGHT,
    ): Floor2Scene3D {
        val t0 = System.nanoTime()
        val raw = parseFloor2Bin(floor2BinBytes)
        val places = parsePlacesJson(placesJsonText)
        val pal = Map3DPalette.of(theme)

        // Optional carved doorways & rich hall/booth overrides from event-map.json (also inferred from door_xy!)
        val carvedDoorCenters = parseCarvedDoorways(eventMapJsonText, raw.doorXY)

        // 1. Order-safe semantic decomposition of room_idx (669 triangles -> 72 connected components)
        val components = decomposeRoomComponents(raw)
        var seenCorridorSlab = false
        val outerComps = ArrayList<RoomComponent>()
        val corridorComps = ArrayList<RoomComponent>()
        val islandComps = ArrayList<RoomComponent>()
        val hallComps = ArrayList<RoomComponent>()
        val shelterComps = ArrayList<RoomComponent>()
        val wcComps = ArrayList<RoomComponent>()
        val foyerComps = ArrayList<RoomComponent>()
        val serviceComps = ArrayList<RoomComponent>()
        val boothPairFrames = ArrayList<RoomComponent>()
        val boothPairWhites = ArrayList<RoomComponent>()

        var ci = 0
        while (ci < components.size) {
            val comp = components[ci]
            when (comp.colorHex) {
                COLOR_CORRIDOR_SLAB -> {
                    seenCorridorSlab = true
                    corridorComps.add(comp)
                }
                COLOR_OUTER_OR_ISLAND -> {
                    if (!seenCorridorSlab) outerComps.add(comp) else islandComps.add(comp)
                }
                COLOR_HALL_TEAL -> {
                    val next = components.getOrNull(ci + 1)
                    if (next != null && next.colorHex == COLOR_BOOTH_WHITE && aabbOverlaps(comp.bbox, next.bbox)) {
                        boothPairFrames.add(comp)
                        boothPairWhites.add(next)
                        ci += 2
                        continue
                    } else {
                        hallComps.add(comp)
                    }
                }
                COLOR_BOOTH_WHITE -> boothPairWhites.add(comp)
                COLOR_SHELTER_PURPLE -> shelterComps.add(comp)
                COLOR_WC_GRAY -> wcComps.add(comp)
                COLOR_FOYER_PLENARY, COLOR_FOYER_ZIMA -> foyerComps.add(comp)
                COLOR_SERVICE_BLUE -> serviceComps.add(comp)
            }
            ci++
        }

        // Compute Floor-2 local bounding box
        val bbox = floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (i in raw.roomXY.indices step 2) {
            val x = raw.roomXY[i]; val y = raw.roomXY[i + 1]
            if (x < bbox[0]) bbox[0] = x
            if (y < bbox[1]) bbox[1] = y
            if (x > bbox[2]) bbox[2] = x
            if (y > bbox[3]) bbox[3] = y
        }

        // Resolve the 3 twin-bank escalator specs up-front so their recessed shafts cut cleanly
        // through BOTH outerPlinth (z = -0.02 m) and corridorSlab (z = 0.00 m) in the depth buffer!
        val escSpecs = resolveEscalatorSpecs(raw.stairXY, places.conns)
        val escCutouts = escSpecs.map { e ->
            val halfRun = e.runLen * 0.5f
            val halfW = min(2.4f, e.totalWidth * 0.38f)
            val uRamp1 = halfRun - 1.4f
            val uMid = 0.5f * (-halfRun + uRamp1)
            val halfU = 0.5f * (uRamp1 + halfRun)
            CutoutObb(
                cx = e.centerX + uMid * e.ux,
                cy = e.centerY + uMid * e.uy,
                halfU = halfU,
                halfV = halfW,
                ux = e.ux,
                uy = e.uy,
            )
        }

        // 2. Layer 0: Outer Building Plinth (z = -0.35..-0.02 m, NEVER burying corridors or escalator shafts!)
        val outerBuilder = MeshAcc()
        var outerTriCount = 0
        for (c in outerComps) {
            outerTriCount += c.tris.size
            extrudeRoomComponent(
                raw, c, Z_OUTER_PLINTH_MIN, Z_OUTER_PLINTH_MAX,
                pal.plinthTop, pal.plinthSide, alpha = 1f, aoBottom = 0.86f, aoTop = 1.0f,
                emitTop = true, emitSides = true, out = outerBuilder, cutouts = escCutouts,
            )
        }
        val outerPlinth = outerBuilder.build("outer_plinth", Z_OUTER_PLINTH_MAX, rgbHex(pal.islandRim))

        // 3. Layer 1a: Walkable Floor-2 Corridor Slab (z = -0.30..0.00 m, with exact OBB cutouts for the 3 escalator shafts!)
        val slabBuilder = MeshAcc()
        for (c in corridorComps) {
            extrudeRoomComponent(
                raw, c, Z_SLAB_MIN, Z_SLAB_MAX,
                pal.slabTop, pal.slabSide, alpha = 1f, aoBottom = 0.88f, aoTop = 1.0f,
                emitTop = true, emitSides = true, out = slabBuilder, cutouts = escCutouts,
            )
        }
        val corridorSlab = slabBuilder.build("floor_tiles", Z_SLAB_MAX, rgbHex(pal.slabSide))

        // 4. Layer 1b: Foyers, Service Strips (Партнеринг tables + Консультации desks), Hall carpets
        val accentBuilder = MeshAcc()
        for (c in foyerComps) {
            val col = if (c.colorHex == COLOR_FOYER_ZIMA) pal.foyerZima else pal.foyerPlenary
            extrudeRoomComponent(
                raw, c, 0.002f, Z_FOYER_MAX, col, col,
                alpha = 1f, aoBottom = 0.94f, aoTop = 1f, emitTop = true, emitSides = true, out = accentBuilder,
            )
        }
        for (c in serviceComps) {
            extrudeRoomComponent(
                raw, c, 0.002f, Z_SERVICE_STRIP_MAX, pal.serviceBlue, pal.serviceDesk,
                alpha = 1f, aoBottom = 0.85f, aoTop = 1f, emitTop = true, emitSides = true, out = accentBuilder,
            )
            // Procedural furniture on blue service strips (Partnering tables or Consultation desks)
            val w = c.bbox[2] - c.bbox[0]
            val h = c.bbox[3] - c.bbox[1]
            if (w > 20f) {
                // Партнеринг strip: 20 low B2B tables along x
                val nTables = 20
                val step = (w - 4f) / max(1, nTables - 1)
                val cy = (c.bbox[1] + c.bbox[3]) * 0.5f
                for (t in 0 until nTables) {
                    val tx = c.bbox[0] + 2f + t * step
                    addBox(accentBuilder, tx - 0.45f, cy - 0.45f, Z_SERVICE_STRIP_MAX, tx + 0.45f, cy + 0.45f, 0.78f, pal.boothWall, pal.serviceDesk, 0.84f)
                }
            } else if (h > 15f) {
                // Консультации по биопроцессам: consultation desks along y
                val nDesks = 8
                val step = (h - 3f) / max(1, nDesks - 1)
                val cx = (c.bbox[0] + c.bbox[2]) * 0.5f
                for (t in 0 until nDesks) {
                    val ty = c.bbox[1] + 1.5f + t * step
                    addBox(accentBuilder, cx - 0.65f, ty - 0.95f, Z_SERVICE_STRIP_MAX, cx + 0.65f, ty + 0.95f, 0.95f, pal.boothWall, pal.serviceDesk, 0.84f)
                }
            }
        }
        for (c in hallComps) {
            emitFlatComponent(raw, c, 0.015f, pal.hallFloor, 1f, accentBuilder)
        }
        for (c in shelterComps) {
            emitFlatComponent(raw, c, 0.015f, pal.shelterFloor, 1f, accentBuilder)
        }
        val floorAccents = accentBuilder.build("floor_accents", 0.95f, rgbHex(pal.serviceBlue))

        // 5. Layer 1c: Public WC Cores (z = 0.00..3.20 m)
        val wcBuilder = MeshAcc()
        for (c in wcComps) {
            extrudeRoomComponent(
                raw, c, 0f, Z_WC_MAX, pal.wcTop, pal.wcSide,
                alpha = 1f, aoBottom = 0.78f, aoTop = 1f, emitTop = true, emitSides = true, out = wcBuilder,
            )
        }
        val wcCores = wcBuilder.build("wc_cores", Z_WC_MAX, rgbHex(pal.wallRim))

        // 6. Layer 2: Covered Pale-Mint Service Islands (5 components, z = 0.00..3.60 m + parapet rim + 1.10 m AO skirt)
        val islandBuilder = MeshAcc()
        val aoSkirtBuilder = MeshAcc()
        for (c in islandComps) {
            extrudeRoomComponent(
                raw, c, 0f, Z_ISLAND_MAX, pal.islandTop, pal.islandSide,
                alpha = 1f, aoBottom = 0.78f, aoTop = 1f, emitTop = true, emitSides = true, out = islandBuilder,
            )
            val bndEdges = extractComponentBoundaryEdges(raw, c)
            // Inset 0.18 m parapet rim highlight at z = 3.62 m
            for (e in bndEdges) {
                addThickRibbonEdge(
                    islandBuilder, e.x0, e.y0, e.x1, e.y1,
                    z = Z_ISLAND_MAX + 0.02f, halfWidth = 0.09f, colorHex = pal.islandRim, alpha = 1f,
                )
            }
            // Analytical 1.10 m outward ground-contact AO skirt at z = 0.006 m
            emitGroundContactAoSkirt(bndEdges, z = 0.006f, skirtWidthM = 1.10f, innerAlpha = 0.24f, out = aoSkirtBuilder)
        }
        val serviceIslands = islandBuilder.build("service_islands", Z_ISLAND_MAX, rgbHex(pal.islandRim))
        val islandAoSkirt = aoSkirtBuilder.build("island_ao_skirt", 0.01f, rgbHex(pal.islandRim), transparent = true, suppressKey = "service_islands")

        // 7. Layer 3a: Architectural Walls (mandatory 0.1 mm vertex weld, CW->CCW flip, z = 0.00..3.80 m)
        val wallRes = buildExtrudedWalls(raw, pal)

        // 8. Layer 3b: Door Thresholds (door_xy) & 9 Carved NW Conference Portal Frames
        val doorBuilder = MeshAcc()
        val totalDoorSegs = raw.doorXY.size / 4
        val carvedStart = max(0, totalDoorSegs - 9)
        for (i in 0 until totalDoorSegs) {
            val x0 = raw.doorXY[i * 4]; val y0 = raw.doorXY[i * 4 + 1]
            val x1 = raw.doorXY[i * 4 + 2]; val y1 = raw.doorXY[i * 4 + 3]
            val isCarved = i >= carvedStart
            addThickRibbonEdge(
                doorBuilder, x0, y0, x1, y1,
                z = 0.015f, halfWidth = if (isCarved) 0.12f else 0.08f,
                colorHex = if (isCarved) pal.hallGlass else pal.wallSide, alpha = 1f,
            )
            if (isCarved) {
                // Architectural open portal frame: twin jamb posts + transom lintel z = 2.65..3.80 m
                emitCarvedPortalFrame(doorBuilder, x0, y0, x1, y1, pal.hallPlinth, pal.hallCornice)
            }
        }
        val doorThresholds = doorBuilder.build("doors", Z_WALL_MAX, rgbHex(pal.wallRim), suppressKey = "walls")

        // 9. Layer 4: Active Biotech Halls (z = 0.00..4.20 m) + Укрытие (4.00 m) + Hero Atom Amphitheater
        val hallSolidBuilder = MeshAcc()
        val hallGlassBuilder = MeshAcc()
        val hallRoofBuilder = MeshAcc()
        val hallPolygons = LinkedHashMap<String, List<FloatArray>>()
        var atomPolygon: List<FloatArray> = emptyList()

        val hallPois = places.pois.filter { it.category == "hall" || it.category == "shelter" }
        val allHallComps = hallComps.map { it to false } + shelterComps.map { it to true }

        for ((comp, isShelter) in allHallComps) {
            val bndEdges = extractComponentBoundaryEdges(raw, comp)
            val loop = tracePrimaryPolygonLoop(bndEdges)
            val compCx = (comp.bbox[0] + comp.bbox[2]) * 0.5f
            val compCy = (comp.bbox[1] + comp.bbox[3]) * 0.5f
            val matchedPoi = hallPois.minByOrNull { hypot((it.lx - compCx).toDouble(), (it.ly - compCy).toDouble()) }
            val hallId = matchedPoi?.id ?: "hall_${comp.firstTri}"
            if (loop.size >= 3) hallPolygons[hallId] = loop
            if (hallId == "atom" || matchedPoi?.roomId == 1165) atomPolygon = loop

            val zMax = if (isShelter) Z_SHELTER_MAX else Z_HALL_MAX
            val plinthCol = if (isShelter) pal.shelterDark else pal.hallPlinth
            val glassCol = if (isShelter) pal.shelterGlass else pal.hallGlass
            val corniceCol = if (isShelter) pal.shelterGlass else pal.hallCornice

            // Three-zone architectural glass envelope (leaving clean open gaps at carved doorways)
            var arcU = 0f
            for (e in bndEdges) {
                val mx = (e.x0 + e.x1) * 0.5f
                val my = (e.y0 + e.y1) * 0.5f
                val segLen = hypot((e.x1 - e.x0).toDouble(), (e.y1 - e.y0).toDouble()).toFloat()
                val nearDoorway = carvedDoorCenters.any { d ->
                    hypot((mx - d[0]).toDouble(), (my - d[1]).toDouble()) < max(1.6f, d[2] * 0.55f)
                }
                if (!nearDoorway) {
                    // Opaque base plinth (z = 0.00..0.75 m)
                    addVerticalWallQuad(hallSolidBuilder, e.x0, e.y0, e.x1, e.y1, 0f, 0.75f, plinthCol, 1f, 0.78f, 0.94f)
                    // Translucent tinted glass curtain (z = 0.75..zMax-0.25 m), aAo carries arcLenM for 2.4 m mullions!
                    addGlassCurtainQuad(hallGlassBuilder, e.x0, e.y0, e.x1, e.y1, 0.75f, zMax - 0.25f, glassCol, 0.34f, arcU, arcU + segLen)
                }
                // Continuous opaque accent cornice header (z = zMax-0.25..zMax)
                addVerticalWallQuad(hallSolidBuilder, e.x0, e.y0, e.x1, e.y1, zMax - 0.25f, zMax, corniceCol, 1f, 0.96f, 1.0f)
                addThickRibbonEdge(hallSolidBuilder, e.x0, e.y0, e.x1, e.y1, zMax + 0.01f, 0.08f, corniceCol, 1f)
                arcU += segLen
            }
            // Subtle translucent roof cap at z = zMax (Atom stays extra translucent so stepped tiers shine!)
            val roofAlpha = if (hallId == "atom" || matchedPoi?.roomId == 1165) 0.08f else 0.18f
            emitFlatComponent(raw, comp, zMax, glassCol, roofAlpha, hallRoofBuilder)
        }
        val hallPlinthsAndCornices = hallSolidBuilder.build("halls_solid", Z_HALL_MAX, rgbHex(pal.hallCornice))
        val hallGlassWalls = hallGlassBuilder.build("halls_glass", Z_HALL_MAX, rgbHex(pal.hallGlass), transparent = true)
        val hallGlassRoofs = hallRoofBuilder.build("halls_roof", Z_HALL_MAX, rgbHex(pal.hallGlass), transparent = true)

        // 10. Hero Geometry: Зал «Атом» 12-Tier Stepped Amphitheater from furn_xy
        val atomRes = buildAtomAmphitheater(raw.furnXY, atomPolygon, pal)

        // 11. Layer 5: Exhibition Booths 9–31 (23 U-shaped open-front 3D cubicles, z = 0.00..2.80 m)
        val booth3DBuilder = MeshAcc()
        val booth2DBuilder = MeshAcc()
        val boothRects = LinkedHashMap<Int, FloatArray>()
        val boothPois = places.pois.filter { it.category == "booth" && it.boothNumber != null }

        for (bi in boothPairFrames.indices) {
            val frameComp = boothPairFrames[bi]
            val whiteComp = boothPairWhites.getOrNull(bi)
            // Keep flat 2D footprint for pitch = 0° parity
            emitFlatComponent(raw, frameComp, 0.018f, pal.hallGlass, 1f, booth2DBuilder)
            if (whiteComp != null) emitFlatComponent(raw, whiteComp, 0.024f, pal.boothWall, 1f, booth2DBuilder)

            val minX = frameComp.bbox[0]; val minY = frameComp.bbox[1]
            val maxX = frameComp.bbox[2]; val maxY = frameComp.bbox[3]
            val cx = (minX + maxX) * 0.5f; val cy = (minY + maxY) * 0.5f
            val poi = boothPois.minByOrNull { hypot((it.lx - cx).toDouble(), (it.ly - cy).toDouble()) }
            val num = poi?.boothNumber ?: (9 + bi)

            // Verified front opening direction fHat facing the walkable Exhibition Promenade
            val (fx, fy) = when {
                num == 9 -> 0f to -1f       // South onto promenade intersection
                num in 10..17 -> -1f to 0f  // West onto Main Exhibition Promenade
                else -> 1f to 0f            // East onto Main Exhibition Promenade (18..31)
            }
            boothRects[num] = floatArrayOf(minX, minY, maxX, maxY, fx, fy)
            emitExhibitionBooth3D(booth3DBuilder, minX, minY, maxX, maxY, fx, fy, pal)
        }
        val booths3D = booth3DBuilder.build("booths", Z_BOOTH_MAX, rgbHex(pal.boothFascia))
        val booths2DFootprint = booth2DBuilder.build("booths_2d", 0.03f, rgbHex(pal.boothFascia), suppressKey = "booths")

        // 12. Layer 6: Public Escalators (3 Twin-Bank Sloped 3D Assemblies from stair_xy + places.json conns)
        val escRes = buildSlopedEscalators(escSpecs, pal)

        // 13. Floating 3D Billboard POI Badges (Halls, Booths 9–31, Escalators, WCs, Services)
        val badges = buildPoiBadges(places, pal)

        val elapsedMs = (System.nanoTime() - t0) / 1e6
        val allLayers = listOf(
            outerPlinth, corridorSlab, floorAccents, serviceIslands, islandAoSkirt, wcCores,
            wallRes.walls, wallRes.rim, doorThresholds, hallPlinthsAndCornices, atomRes.layer,
            booths3D, booths2DFootprint, escRes.solids, hallGlassWalls, hallGlassRoofs, escRes.glass,
        )
        val totalTris = allLayers.sumOf { it.triangleCount } + escRes.belts.triangleCount
        val totalBytes = allLayers.sumOf { it.gpuBytes } + escRes.belts.gpuBytes

        val stats = BuildStats(
            buildTimeMs = elapsedMs,
            weldedWallVerts = wallRes.weldedVerts,
            wallBoundaryEdges = wallRes.boundaryEdges,
            nonManifoldWallEdges = wallRes.nonManifoldEdges,
            outerShellTriCount = outerTriCount,
            outerShellMaxZ = Z_OUTER_PLINTH_MAX,
            serviceIslandCount = islandComps.size,
            hallCount = hallComps.size + shelterComps.size,
            boothCount = boothRects.size,
            escalatorCount = escRes.count,
            atomRiserCount = atomRes.riserCount,
            atomSeatSegments = atomRes.seatSegCount,
            atomAisleSegments = atomRes.aisleSegCount,
            carvedPortalCount = totalDoorSegs - carvedStart,
            totalTriangles = totalTris,
            totalGpuBytes = totalBytes,
        )

        return Floor2Scene3D(
            theme = theme,
            palette = pal,
            centerX = places.centerX,
            centerY = places.centerY,
            northHeadingRad = places.northHeadingRad,
            bboxLocal = bbox,
            outerPlinth = outerPlinth,
            corridorSlab = corridorSlab,
            floorAccents = floorAccents,
            serviceIslands = serviceIslands,
            islandAoSkirt = islandAoSkirt,
            wcCores = wcCores,
            walls = wallRes.walls,
            wallRim = wallRes.rim,
            doorThresholds = doorThresholds,
            hallPlinthsAndCornices = hallPlinthsAndCornices,
            atomAmphitheater = atomRes.layer,
            booths3D = booths3D,
            booths2DFootprint = booths2DFootprint,
            escalatorSolids = escRes.solids,
            hallGlassWalls = hallGlassWalls,
            hallGlassRoofs = hallGlassRoofs,
            escalatorGlass = escRes.glass,
            escalatorBelts = escRes.belts,
            badges = badges,
            hallPolygons = hallPolygons,
            boothRects = boothRects,
            stats = stats,
        )
    }

    // =========================================================================
    // 3. Dynamic 3D Glowing Route Ribbon (z = 0.35 m)
    // =========================================================================

    /**
     * Builds the elevated glowing 3D route ribbon (`z = 0.35..0.41 m`), soft drop shadow (`z = 0.025 m`),
     * outer luminous halo (`z = 0.32 m`), passed grey tail (`z = 0.14 m`), and alternative routes (`z = 0.22 m`).
     */
    fun buildRouteRibbon(state: Route3DState, floor: Int = 2): Route3DMeshes {
        val activePts = ArrayList<FloatArray>()
        val passedPts = ArrayList<FloatArray>()
        val prog = state.progressM

        for (leg in state.activeLegs) {
            if (leg.floor != floor || leg.xsLocal.size < 2) continue
            for (k in leg.xsLocal.indices) {
                val s = leg.ss.getOrElse(k) { 0f }
                val pt = floatArrayOf(leg.xsLocal[k], leg.ysLocal[k])
                if (prog > 0f && k > 0) {
                    val sPrev = leg.ss.getOrElse(k - 1) { 0f }
                    if (sPrev < prog && s > prog) {
                        val t = ((prog - sPrev) / max(1e-5f, s - sPrev)).coerceIn(0f, 1f)
                        val split = floatArrayOf(
                            leg.xsLocal[k - 1] + (leg.xsLocal[k] - leg.xsLocal[k - 1]) * t,
                            leg.ysLocal[k - 1] + (leg.ysLocal[k] - leg.ysLocal[k - 1]) * t,
                        )
                        passedPts.add(split)
                        activePts.add(split)
                    }
                }
                if (prog > 0f && s < prog) {
                    passedPts.add(pt)
                } else {
                    if (prog > 0f && s == prog) passedPts.add(pt)
                    activePts.add(pt)
                }
            }
        }

        val smoothedActive = smoothRoutePolyline(activePts, dpEps = 0.12f, filletRadius = 0.75f)
        val smoothedPassed = smoothRoutePolyline(passedPts, dpEps = 0.12f, filletRadius = 0.55f)

        val activeRibbon = if (smoothedActive.size >= 2) {
            buildExtrudedBeveledRibbon("route_active", smoothedActive, zBase = Z_ROUTE_ACTIVE, zTop = Z_ROUTE_TOP, halfWidth = 0.68f, param = 1.0f)
        } else null

        val activeHalo = if (smoothedActive.size >= 2) {
            buildFlatRibbonStrip("route_halo", smoothedActive, z = 0.32f, halfWidth = 1.05f, param = 1.0f)
        } else null

        val activeShadow = if (smoothedActive.size >= 2) {
            buildFlatRibbonStrip("route_shadow", smoothedActive, z = 0.025f, halfWidth = 0.825f, param = 1.0f)
        } else null

        val passedRibbon = if (smoothedPassed.size >= 2) {
            buildFlatRibbonStrip("route_passed", smoothedPassed, z = 0.14f, halfWidth = 0.475f, param = 0.0f)
        } else null

        val altRibbons = state.alternativeLegs.mapIndexedNotNull { idx, legs ->
            val pts = ArrayList<FloatArray>()
            for (leg in legs) {
                if (leg.floor != floor) continue
                for (k in leg.xsLocal.indices) pts.add(floatArrayOf(leg.xsLocal[k], leg.ysLocal[k]))
            }
            val sm = smoothRoutePolyline(pts, dpEps = 0.15f, filletRadius = 0.65f)
            if (sm.size >= 2) buildFlatRibbonStrip("route_alt_$idx", sm, z = 0.22f, halfWidth = 0.50f, param = 0.78f) else null
        }

        return Route3DMeshes(
            activeRibbon = activeRibbon,
            activeHalo = activeHalo,
            activeShadow = activeShadow,
            passedRibbon = passedRibbon,
            alternativeRibbons = altRibbons,
            goalLocal = state.goalLocal,
        )
    }

    // =========================================================================
    // 4. Dynamic 3D Red Admin Closure Barriers (Circle & Polygon)
    // =========================================================================

    /**
     * Builds 3D red Admin Closure barricade meshes (`z = 0.00..1.65 m` hazard stripe walls,
     * ground caution discs/polygons at `z = 0.035 m`, steel stanchions, top neon rail,
     * and floating «No Entry» billboard anchors at `z = 2.45 m`).
     */
    fun buildClosureBarriers(closures: List<AdminClosure3D>, floor: Int = 2): HazardLayer {
        val acc = HazardAcc()
        val badges = ArrayList<PoiBadge3D>()

        for (c in closures) {
            if (!c.active || c.floor != floor) continue
            if (c.kind == AdminClosure3D.Kind.POLYGON && c.polygonLocal.size >= 3) {
                val poly = ensureCcw(c.polygonLocal)
                // Ground hazard footprint (ear-clip triangulated at z = 0.035 m)
                val tris = earClipTriangulate(poly)
                val baseIdx = acc.vCount
                for (p in poly) acc.vert(p[0], p[1], 0.035f, 0f, 0f, 1f, p[0], p[1], 2f)
                for (i in tris.indices step 3) acc.tri(baseIdx + tris[i], baseIdx + tris[i + 1], baseIdx + tris[i + 2])

                // Perimeter barricade walls + stanchion posts
                var arcU = 0f
                for (i in poly.indices) {
                    val a = poly[i]; val b = poly[(i + 1) % poly.size]
                    val len = hypot((b[0] - a[0]).toDouble(), (b[1] - a[1]).toDouble()).toFloat()
                    if (len < 1e-3f) continue
                    emitBarricadeSpan(acc, a[0], a[1], b[0], b[1], arcU, arcU + len)
                    emitStanchion(acc, a[0], a[1])
                    val sub = floor(len / 3.5f).toInt()
                    for (k in 1 until sub) {
                        val t = k.toFloat() / sub
                        emitStanchion(acc, a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
                    }
                    arcU += len
                }
                val cx = poly.map { it[0] }.average().toFloat()
                val cy = poly.map { it[1] }.average().toFloat()
                badges.add(
                    PoiBadge3D(
                        id = "closure_${c.id}",
                        title = c.title.ifBlank { "Проход закрыт" },
                        shortTitle = c.title.ifBlank { "Закрыто" },
                        category = "closure",
                        lx = cx, ly = cy, lz = Z_CLOSURE_SIGN, tetherBaseZ = Z_CLOSURE_WALL_MAX,
                        accentArgb = 0xFFDC2626.toInt(), priority = 10,
                    ),
                )
            } else {
                // Circle closure: 32-segment cylindrical barricade wall + ground disc + stanchions
                val segs = 32
                val r = c.radiusM.coerceIn(0.5f, 60f)
                val centerIdx = acc.vert(c.lx, c.ly, 0.035f, 0f, 0f, 1f, c.lx, c.ly, 2f)
                val ringPts = Array(segs) { i ->
                    val a = (2.0 * PI * i / segs).toFloat()
                    floatArrayOf(c.lx + r * cos(a), c.ly + r * sin(a))
                }
                val ringBase = acc.vCount
                for (p in ringPts) acc.vert(p[0], p[1], 0.035f, 0f, 0f, 1f, p[0], p[1], 2f)
                for (i in 0 until segs) acc.tri(centerIdx, ringBase + i, ringBase + (i + 1) % segs)

                var arcU = 0f
                val circum = (2.0 * PI * r).toFloat()
                val postStep = max(2.5f, circum / 12f)
                var nextPost = 0f
                for (i in 0 until segs) {
                    val a = ringPts[i]; val b = ringPts[(i + 1) % segs]
                    val len = hypot((b[0] - a[0]).toDouble(), (b[1] - a[1]).toDouble()).toFloat()
                    emitBarricadeSpan(acc, a[0], a[1], b[0], b[1], arcU, arcU + len)
                    if (arcU >= nextPost) {
                        emitStanchion(acc, a[0], a[1])
                        nextPost += postStep
                    }
                    arcU += len
                }
                badges.add(
                    PoiBadge3D(
                        id = "closure_${c.id}",
                        title = c.title.ifBlank { "Проход закрыт" },
                        shortTitle = c.title.ifBlank { "Закрыто" },
                        category = "closure",
                        lx = c.lx, ly = c.ly, lz = Z_CLOSURE_SIGN, tetherBaseZ = Z_CLOSURE_WALL_MAX,
                        accentArgb = 0xFFDC2626.toInt(), priority = 10,
                    ),
                )
            }
        }
        return acc.build(badges)
    }

    // =========================================================================
    // 5. Optional Aligned S24 Ultra .glb & Quantized .splat / .spz Overlays
    // =========================================================================

    /** Parses `floor2_scan_manifest.json` defining S24 Ultra streaming chunks & zero-drift delta transforms. */
    fun parseScanManifest(jsonText: String): List<ScanChunkEntry> {
        val root = JSONObject(jsonText)
        val chunks = root.optJSONArray("chunks") ?: return emptyList()
        val out = ArrayList<ScanChunkEntry>(chunks.length())
        for (i in 0 until chunks.length()) {
            val o = chunks.getJSONObject(i)
            val ab = o.getJSONArray("aabbLocal")
            val aabb = FloatArray(6) { ab.getDouble(it).toFloat() }
            val dt = o.optJSONArray("deltaTransformLocal4x4")
            val mat = if (dt != null && dt.length() == 16) FloatArray(16) { dt.getDouble(it).toFloat() } else Floor2Coords.identity4x4()
            val sup = HashSet<String>()
            val sa = o.optJSONArray("suppressProgrammaticLayers")
            if (sa != null) for (k in 0 until sa.length()) sup.add(sa.getString(k))
            val formats = o.optJSONObject("formats")
            out.add(
                ScanChunkEntry(
                    chunkId = o.getString("chunkId"),
                    label = o.optString("label", o.getString("chunkId")),
                    aabbLocal = aabb,
                    featherMarginM = o.optDouble("featherMarginM", 1.5).toFloat(),
                    registrationRmseM = o.optDouble("registrationRmseM", 0.0).toFloat(),
                    spzUrl = formats?.optJSONObject("spz")?.optString("url")?.takeIf { it.isNotBlank() },
                    glbUrl = formats?.optJSONObject("glb")?.optString("url")?.takeIf { it.isNotBlank() },
                    deltaTransformLocal4x4 = mat,
                    suppressProgrammaticLayers = sup,
                ),
            )
        }
        return out
    }

    /**
     * Loads a binary glTF 2.0 (`.glb`) S24 Ultra photogrammetry chunk and transforms all vertices & normals
     * from canonical glTF Y-Up into Floor2LocalMetric Z-Up via `deltaTransformLocal4x4 * M_Y_TO_Z * nodeMatrix`
     * (strictly proper rotation, det = +1, zero alignment drift with `floor2.bin`!).
     */
    fun loadGlbOverlay(
        glbBytes: ByteArray,
        chunkId: String = "s24_glb_overlay",
        deltaTransformLocal4x4: FloatArray = Floor2Coords.identity4x4(),
        featherMarginM: Float = 1.5f,
        suppressLayers: Set<String> = setOf("walls", "booths", "floor_tiles", "service_islands"),
    ): GlbOverlayMesh {
        require(glbBytes.size >= 20) { "GLB too small (${glbBytes.size} bytes)" }
        val bb = ByteBuffer.wrap(glbBytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.getInt(0)
        require(magic == 0x46546C67) { "Invalid GLB magic: 0x${magic.toString(16)} (expected glTF)" }
        val version = bb.getInt(4)
        require(version == 2) { "Unsupported glTF version: $version" }

        var offset = 12
        var jsonChunk: JSONObject? = null
        var binOffset = -1
        var binLength = 0
        while (offset + 8 <= glbBytes.size) {
            val chunkLen = bb.getInt(offset)
            val chunkType = bb.getInt(offset + 4)
            val dataStart = offset + 8
            when (chunkType) {
                0x4E4F534A -> jsonChunk = JSONObject(String(glbBytes, dataStart, chunkLen, Charsets.UTF_8))
                0x004E4942 -> { binOffset = dataStart; binLength = chunkLen }
            }
            offset = dataStart + chunkLen
        }
        val gltf = requireNotNull(jsonChunk) { "GLB missing JSON chunk" }
        require(binOffset >= 0 && binLength > 0) { "GLB missing BIN chunk" }

        val bufferViews = gltf.getJSONArray("bufferViews")
        val accessors = gltf.getJSONArray("accessors")
        val meshes = gltf.optJSONArray("meshes") ?: JSONArray()
        val nodes = gltf.optJSONArray("nodes") ?: JSONArray()
        val materials = gltf.optJSONArray("materials") ?: JSONArray()

        val rootYToZ = Floor2Coords.mulMat4(deltaTransformLocal4x4, Floor2Coords.M_Y_TO_Z)
        val acc = MeshAcc()
        val aabb = floatArrayOf(
            Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY,
        )

        fun readFloatAccessor(accIdx: Int, expectedComp: Int): FloatArray {
            val a = accessors.getJSONObject(accIdx)
            val bv = bufferViews.getJSONObject(a.getInt("bufferView"))
            val count = a.getInt("count")
            val stride = bv.optInt("byteStride", expectedComp * 4).coerceAtLeast(expectedComp * 4)
            val start = binOffset + bv.optInt("byteOffset", 0) + a.optInt("byteOffset", 0)
            val out = FloatArray(count * expectedComp)
            for (i in 0 until count) {
                val p = start + i * stride
                for (c in 0 until expectedComp) out[i * expectedComp + c] = bb.getFloat(p + c * 4)
            }
            return out
        }

        fun readIndexAccessor(accIdx: Int): IntArray {
            val a = accessors.getJSONObject(accIdx)
            val bv = bufferViews.getJSONObject(a.getInt("bufferView"))
            val count = a.getInt("count")
            val compType = a.getInt("componentType")
            val start = binOffset + bv.optInt("byteOffset", 0) + a.optInt("byteOffset", 0)
            return IntArray(count) { i ->
                when (compType) {
                    5121 -> glbBytes[start + i].toInt() and 0xFF
                    5123 -> bb.getShort(start + i * 2).toInt() and 0xFFFF
                    5125 -> bb.getInt(start + i * 4)
                    else -> throw IllegalArgumentException("Unsupported GLB index componentType=$compType")
                }
            }
        }

        fun appendMesh(meshIdx: Int, worldMat: FloatArray) {
            val mesh = meshes.getJSONObject(meshIdx)
            val prims = mesh.getJSONArray("primitives")
            val ptOut = FloatArray(3)
            val nOut = FloatArray(3)
            for (pi in 0 until prims.length()) {
                val prim = prims.getJSONObject(pi)
                val mode = prim.optInt("mode", 4)
                if (mode != 4) continue // TRIANGLES only
                val attrs = prim.getJSONObject("attributes")
                if (!attrs.has("POSITION")) continue
                val pos = readFloatAccessor(attrs.getInt("POSITION"), 3)
                val vCount = pos.size / 3
                val norms = if (attrs.has("NORMAL")) readFloatAccessor(attrs.getInt("NORMAL"), 3) else null
                val cols = if (attrs.has("COLOR_0")) {
                    val ca = accessors.getJSONObject(attrs.getInt("COLOR_0"))
                    val nComp = if (ca.optString("type") == "VEC4") 4 else 3
                    readFloatAccessor(attrs.getInt("COLOR_0"), nComp) to nComp
                } else null

                // Fallback PBR baseColorFactor from material
                var mr = 0.85f; var mg = 0.87f; var mb = 0.86f; var ma = 1f
                if (prim.has("material")) {
                    val mat = materials.optJSONObject(prim.getInt("material"))
                    val pbr = mat?.optJSONObject("pbrMetallicRoughness")
                    val bcf = pbr?.optJSONArray("baseColorFactor")
                    if (bcf != null && bcf.length() >= 4) {
                        mr = bcf.getDouble(0).toFloat(); mg = bcf.getDouble(1).toFloat()
                        mb = bcf.getDouble(2).toFloat(); ma = bcf.getDouble(3).toFloat()
                    }
                }

                val baseVertex = acc.vCount
                for (vi in 0 until vCount) {
                    Floor2Coords.transformPoint(worldMat, pos[vi * 3], pos[vi * 3 + 1], pos[vi * 3 + 2], ptOut)
                    if (ptOut[0] < aabb[0]) aabb[0] = ptOut[0]
                    if (ptOut[1] < aabb[1]) aabb[1] = ptOut[1]
                    if (ptOut[2] < aabb[2]) aabb[2] = ptOut[2]
                    if (ptOut[0] > aabb[3]) aabb[3] = ptOut[0]
                    if (ptOut[1] > aabb[4]) aabb[4] = ptOut[1]
                    if (ptOut[2] > aabb[5]) aabb[5] = ptOut[2]

                    if (norms != null) {
                        Floor2Coords.transformNormal(worldMat, norms[vi * 3], norms[vi * 3 + 1], norms[vi * 3 + 2], nOut)
                    } else {
                        nOut[0] = 0f; nOut[1] = 0f; nOut[2] = 1f
                    }
                    val cr = cols?.let { it.first[vi * it.second] } ?: mr
                    val cg = cols?.let { it.first[vi * it.second + 1] } ?: mg
                    val cb = cols?.let { it.first[vi * it.second + 2] } ?: mb
                    val ca = cols?.let { if (it.second >= 4) it.first[vi * it.second + 3] else 1f } ?: ma
                    acc.vertRaw(ptOut[0], ptOut[1], ptOut[2], nOut[0], nOut[1], nOut[2], cr, cg, cb, ca, 1.0f)
                }

                if (prim.has("indices")) {
                    val idx = readIndexAccessor(prim.getInt("indices"))
                    for (k in 0 until idx.size - 2 step 3) {
                        acc.tri(baseVertex + idx[k], baseVertex + idx[k + 1], baseVertex + idx[k + 2])
                    }
                } else {
                    for (k in 0 until vCount - 2 step 3) {
                        acc.tri(baseVertex + k, baseVertex + k + 1, baseVertex + k + 2)
                    }
                }
            }
        }

        fun nodeLocalMatrix(n: JSONObject): FloatArray {
            n.optJSONArray("matrix")?.let { m ->
                if (m.length() == 16) return FloatArray(16) { m.getDouble(it).toFloat() }
            }
            val t = n.optJSONArray("translation")
            val r = n.optJSONArray("rotation")
            val s = n.optJSONArray("scale")
            val tx = t?.optDouble(0, 0.0)?.toFloat() ?: 0f
            val ty = t?.optDouble(1, 0.0)?.toFloat() ?: 0f
            val tz = t?.optDouble(2, 0.0)?.toFloat() ?: 0f
            val sx = s?.optDouble(0, 1.0)?.toFloat() ?: 1f
            val sy = s?.optDouble(1, 1.0)?.toFloat() ?: 1f
            val sz = s?.optDouble(2, 1.0)?.toFloat() ?: 1f
            val qx = r?.optDouble(0, 0.0)?.toFloat() ?: 0f
            val qy = r?.optDouble(1, 0.0)?.toFloat() ?: 0f
            val qz = r?.optDouble(2, 0.0)?.toFloat() ?: 0f
            val qw = r?.optDouble(3, 1.0)?.toFloat() ?: 1f
            val xx = qx * qx; val yy = qy * qy; val zz = qz * qz
            val xy = qx * qy; val xz = qx * qz; val yz = qy * qz
            val wx = qw * qx; val wy = qw * qy; val wz = qw * qz
            return floatArrayOf(
                (1f - 2f * (yy + zz)) * sx, (2f * (xy + wz)) * sx, (2f * (xz - wy)) * sx, 0f,
                (2f * (xy - wz)) * sy, (1f - 2f * (xx + zz)) * sy, (2f * (yz + wx)) * sy, 0f,
                (2f * (xz + wy)) * sz, (2f * (yz - wx)) * sz, (1f - 2f * (xx + yy)) * sz, 0f,
                tx, ty, tz, 1f,
            )
        }

        fun visitNode(nodeIdx: Int, parentMat: FloatArray) {
            val n = nodes.getJSONObject(nodeIdx)
            val world = Floor2Coords.mulMat4(parentMat, nodeLocalMatrix(n))
            if (n.has("mesh")) appendMesh(n.getInt("mesh"), world)
            val children = n.optJSONArray("children")
            if (children != null) {
                for (i in 0 until children.length()) visitNode(children.getInt(i), world)
            }
        }

        val scenes = gltf.optJSONArray("scenes")
        if (scenes != null && scenes.length() > 0) {
            val scene = scenes.getJSONObject(gltf.optInt("scene", 0))
            val rootNodes = scene.optJSONArray("nodes")
            if (rootNodes != null) {
                for (i in 0 until rootNodes.length()) visitNode(rootNodes.getInt(i), rootYToZ)
            }
        } else {
            for (mi in 0 until meshes.length()) appendMesh(mi, rootYToZ)
        }

        return GlbOverlayMesh(
            chunkId = chunkId,
            layer = acc.build("glb_$chunkId", 5.5f, floatArrayOf(1f, 1f, 1f)),
            aabbLocal = aabb,
            featherMarginM = featherMarginM,
            suppressLayers = suppressLayers,
        )
    }

    /**
     * Loads a quantized S24 Ultra 3D Gaussian Splat overlay in either:
     * - Standard 32-byte `.splat` format (`pos[3]f32, scale[3]f32, rgba[4]u8, rot[4]u8`), OR
     * - Gzipped Niantic/Khronos `.spz` quantized binary format (`magic = 0x5053474E "NGSP"`).
     *
     * Automatically transforms splats from glTF Y-Up into canonical Floor2LocalMetric (lx, ly, lz)
     * via `deltaTransformLocal4x4 * M_Y_TO_Z` (or identity if [inputIsAlreadyFloor2ZUp] is true).
     */
    fun loadSplatOverlay(
        bytes: ByteArray,
        chunkId: String = "s24_splat_overlay",
        deltaTransformLocal4x4: FloatArray = Floor2Coords.identity4x4(),
        inputIsAlreadyFloor2ZUp: Boolean = false,
        maxSplats: Int = 250_000,
        featherMarginM: Float = 1.5f,
        suppressLayers: Set<String> = setOf("walls", "booths", "floor_tiles", "service_islands"),
    ): GaussianSplatCloud {
        val raw = if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        } else bytes

        val mat = if (inputIsAlreadyFloor2ZUp) deltaTransformLocal4x4 else Floor2Coords.mulMat4(deltaTransformLocal4x4, Floor2Coords.M_Y_TO_Z)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val isSpz = raw.size >= 16 && bb.getInt(0) == 0x5053474E // "NGSP"
        return if (isSpz) {
            parseSpzUncompressed(raw, bb, mat, chunkId, maxSplats, featherMarginM, suppressLayers)
        } else {
            parseStandardSplat32(raw, bb, mat, chunkId, maxSplats, featherMarginM, suppressLayers)
        }
    }

    private fun parseStandardSplat32(
        raw: ByteArray,
        bb: ByteBuffer,
        mat: FloatArray,
        chunkId: String,
        maxSplats: Int,
        featherMarginM: Float,
        suppressLayers: Set<String>,
    ): GaussianSplatCloud {
        val total = raw.size / 32
        val step = max(1, ceil(total.toDouble() / maxSplats).toInt())
        val count = (total + step - 1) / step
        val positions = FloatArray(count * 3)
        val buf = allocFloatBuffer(count * GaussianSplatCloud.FLOATS_PER_SPLAT)
        val aabb = floatArrayOf(
            Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY,
        )
        val pt = FloatArray(3)
        var outIdx = 0
        var i = 0
        while (i < total && outIdx < count) {
            val off = i * 32
            val x = bb.getFloat(off); val y = bb.getFloat(off + 4); val z = bb.getFloat(off + 8)
            val sx = bb.getFloat(off + 12).coerceIn(0.004f, 2.0f)
            val sy = bb.getFloat(off + 16).coerceIn(0.004f, 2.0f)
            val sz = bb.getFloat(off + 20).coerceIn(0.004f, 2.0f)
            val r = (raw[off + 24].toInt() and 0xFF) / 255f
            val g = (raw[off + 25].toInt() and 0xFF) / 255f
            val b = (raw[off + 26].toInt() and 0xFF) / 255f
            val a = (raw[off + 27].toInt() and 0xFF) / 255f

            Floor2Coords.transformPoint(mat, x, y, z, pt)
            positions[outIdx * 3] = pt[0]; positions[outIdx * 3 + 1] = pt[1]; positions[outIdx * 3 + 2] = pt[2]
            expandAabb(aabb, pt[0], pt[1], pt[2])
            val approxRadius = ((sx + sy + sz) / 3f).coerceIn(0.008f, 1.5f)
            buf.put(pt[0]).put(pt[1]).put(pt[2])
                .put(sx).put(sz).put(sy)
                .put(r).put(g).put(b).put(a)
                .put(approxRadius)
            outIdx++
            i += step
        }
        buf.position(0)
        return GaussianSplatCloud(chunkId, outIdx, positions, buf, aabb, featherMarginM, suppressLayers)
    }

    private fun parseSpzUncompressed(
        raw: ByteArray,
        bb: ByteBuffer,
        mat: FloatArray,
        chunkId: String,
        maxSplats: Int,
        featherMarginM: Float,
        suppressLayers: Set<String>,
    ): GaussianSplatCloud {
        // SPZ v2 header (16 bytes): magic(u32), version(u32), numPoints(u32), shDegree(u8), fracBits(u8), flags(u8), reserved(u8)
        val version = bb.getInt(4)
        val numPoints = bb.getInt(8)
        val fracBits = raw[13].toInt() and 0xFF
        val scaleDiv = (1 shl fracBits).toFloat()
        val posBytes = if (version >= 2) 9 else 6 // 24-bit signed fixed-point per xyz in v2+
        val posStart = 16
        val alphaStart = posStart + numPoints * posBytes
        val colorStart = alphaStart + numPoints
        val scaleStart = colorStart + numPoints * 3

        val step = max(1, ceil(numPoints.toDouble() / maxSplats).toInt())
        val count = (numPoints + step - 1) / step
        val positions = FloatArray(count * 3)
        val buf = allocFloatBuffer(count * GaussianSplatCloud.FLOATS_PER_SPLAT)
        val aabb = floatArrayOf(
            Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY,
        )
        val pt = FloatArray(3)
        var outIdx = 0
        var i = 0
        while (i < numPoints && outIdx < count) {
            val pOff = posStart + i * posBytes
            val x = if (version >= 2) readSigned24(raw, pOff) / scaleDiv else bb.getShort(pOff).toFloat() / scaleDiv
            val y = if (version >= 2) readSigned24(raw, pOff + 3) / scaleDiv else bb.getShort(pOff + 2).toFloat() / scaleDiv
            val z = if (version >= 2) readSigned24(raw, pOff + 6) / scaleDiv else bb.getShort(pOff + 4).toFloat() / scaleDiv
            val a = if (alphaStart + i < raw.size) (raw[alphaStart + i].toInt() and 0xFF) / 255f else 1f
            val r = if (colorStart + i * 3 + 2 < raw.size) ((raw[colorStart + i * 3].toInt() and 0xFF) / 255f) else 0.8f
            val g = if (colorStart + i * 3 + 2 < raw.size) ((raw[colorStart + i * 3 + 1].toInt() and 0xFF) / 255f) else 0.8f
            val b = if (colorStart + i * 3 + 2 < raw.size) ((raw[colorStart + i * 3 + 2].toInt() and 0xFF) / 255f) else 0.8f
            val sx = if (scaleStart + i * 3 + 2 < raw.size) exp(((raw[scaleStart + i * 3].toInt() and 0xFF) / 16f) - 10f).coerceIn(0.005f, 1.5f) else 0.03f
            val sy = if (scaleStart + i * 3 + 2 < raw.size) exp(((raw[scaleStart + i * 3 + 1].toInt() and 0xFF) / 16f) - 10f).coerceIn(0.005f, 1.5f) else 0.03f
            val sz = if (scaleStart + i * 3 + 2 < raw.size) exp(((raw[scaleStart + i * 3 + 2].toInt() and 0xFF) / 16f) - 10f).coerceIn(0.005f, 1.5f) else 0.03f

            Floor2Coords.transformPoint(mat, x, y, z, pt)
            positions[outIdx * 3] = pt[0]; positions[outIdx * 3 + 1] = pt[1]; positions[outIdx * 3 + 2] = pt[2]
            expandAabb(aabb, pt[0], pt[1], pt[2])
            val radius = ((sx + sy + sz) / 3f).coerceIn(0.008f, 1.2f)
            buf.put(pt[0]).put(pt[1]).put(pt[2])
                .put(sx).put(sz).put(sy)
                .put(r).put(g).put(b).put(a)
                .put(radius)
            outIdx++
            i += step
        }
        buf.position(0)
        return GaussianSplatCloud(chunkId, outIdx, positions, buf, aabb, featherMarginM, suppressLayers)
    }

    private fun readSigned24(b: ByteArray, off: Int): Int {
        var v = (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16)
        if ((v and 0x800000) != 0) v = v or -0x1000000
        return v
    }

    // =========================================================================
    // 6. Architectural Wall Welding & Extrusion (11,107 verts, 11,181 edges, 0 non-manifold)
    // =========================================================================

    private class WallBuildResult(
        val walls: MeshLayer,
        val rim: MeshLayer,
        val weldedVerts: Int,
        val boundaryEdges: Int,
        val nonManifoldEdges: Int,
    )

    private fun buildExtrudedWalls(raw: Floor2BinRaw, pal: Map3DPalette): WallBuildResult {
        val rawVertCount = raw.wallXY.size / 2
        val weldMap = HashMap<Long, Int>(rawVertCount / 2)
        val wx = ArrayList<Float>(12_000)
        val wy = ArrayList<Float>(12_000)
        val remap = IntArray(rawVertCount)

        for (i in 0 until rawVertCount) {
            val x = raw.wallXY[i * 2]
            val y = raw.wallXY[i * 2 + 1]
            val qx = (x * 10_000.0).roundToLong()
            val qy = (y * 10_000.0).roundToLong()
            val key = (qx shl 32) xor (qy and 0xFFFFFFFFL)
            val id = weldMap.getOrPut(key) {
                val nid = wx.size
                wx.add(x); wy.add(y)
                nid
            }
            remap[i] = id
        }

        // Remap triangles, flip CW -> CCW for upward +Z top caps, count directed half-edges
        val nTri = raw.wallIdx.size / 3
        val ccwTris = IntArray(nTri * 3)
        var validTris = 0
        val edgeCount = HashMap<Long, Int>(nTri * 2)

        fun packEdge(a: Int, b: Int): Long = (a.toLong() shl 32) or (b.toLong() and 0xFFFFFFFFL)

        for (t in 0 until nTri) {
            val a = remap[raw.wallIdx[t * 3]]
            var b = remap[raw.wallIdx[t * 3 + 1]]
            var c = remap[raw.wallIdx[t * 3 + 2]]
            if (a == b || b == c || c == a) continue
            val area2 = (wx[b] - wx[a]) * (wy[c] - wy[a]) - (wy[b] - wy[a]) * (wx[c] - wx[a])
            if (abs(area2) < 1e-10f) continue
            if (area2 < 0f) { val tmp = b; b = c; c = tmp }
            val dst = validTris * 3
            ccwTris[dst] = a; ccwTris[dst + 1] = b; ccwTris[dst + 2] = c
            validTris++
            edgeCount[packEdge(a, b)] = (edgeCount[packEdge(a, b)] ?: 0) + 1
            edgeCount[packEdge(b, c)] = (edgeCount[packEdge(b, c)] ?: 0) + 1
            edgeCount[packEdge(c, a)] = (edgeCount[packEdge(c, a)] ?: 0) + 1
        }

        var nonManifold = 0
        var boundaryCount = 0
        val acc = MeshAcc(initialVerts = wx.size + 46_000, initialIndices = validTris * 3 + 70_000)

        // Top caps (z = 3.80 m, upward normal +Z, aAo = 1.0)
        val tr = ((pal.wallTop ushr 16) and 0xFF) / 255f
        val tg = ((pal.wallTop ushr 8) and 0xFF) / 255f
        val tb = (pal.wallTop and 0xFF) / 255f
        for (i in wx.indices) {
            acc.vertRaw(wx[i], wy[i], Z_WALL_MAX, 0f, 0f, 1f, tr, tg, tb, 1f, 1f)
        }
        for (t in 0 until validTris) {
            val base = t * 3
            acc.tri(ccwTris[base], ccwTris[base + 1], ccwTris[base + 2])
        }

        // Exterior boundary half-edges -> crisp flat-shaded vertical sidewalls (z = 0..3.80 m)
        // Architectural crown rim highlight is rendered in FS_ARCH (smoothstep uTopZ-0.18..uTopZ)
        // plus subtle crisp rim bevel strips on primary wall spans (>= 1.5 m), keeping GPU RAM < 4.5 MB!
        val rimAcc = MeshAcc(initialVerts = 2_048, initialIndices = 4_096)
        for ((k, cnt) in edgeCount) {
            if (cnt > 1) nonManifold++
            val u = (k ushr 32).toInt()
            val v = (k and 0xFFFFFFFFL).toInt()
            val twinCnt = edgeCount[packEdge(v, u)] ?: 0
            if (twinCnt == 0) {
                boundaryCount++
                val ux = wx[u]; val uy = wy[u]; val vx = wx[v]; val vy = wy[v]
                addVerticalWallQuad(
                    acc, ux, uy, vx, vy,
                    zMin = 0f, zMax = Z_WALL_MAX,
                    colorHex = pal.wallSide, alpha = 1f,
                    aoBottom = 0.76f, aoTop = 1.0f,
                )
                val segLen2 = (vx - ux) * (vx - ux) + (vy - uy) * (vy - uy)
                if (segLen2 >= 2.25f) {
                    addThickRibbonEdge(
                        rimAcc, ux, uy, vx, vy,
                        z = Z_WALL_MAX + 0.008f, halfWidth = 0.028f,
                        colorHex = pal.wallRim, alpha = 1f,
                    )
                }
            }
        }

        return WallBuildResult(
            walls = acc.build("walls", Z_WALL_MAX, rgbHex(pal.wallRim)),
            rim = rimAcc.build("walls_rim", Z_WALL_MAX + 0.01f, rgbHex(pal.wallRim), suppressKey = "walls"),
            weldedVerts = wx.size,
            boundaryEdges = boundaryCount,
            nonManifoldEdges = nonManifold,
        )
    }

    // =========================================================================
    // 7. Hero Зал «Атом» 12-Tier Stepped Amphitheater from furn_xy
    // =========================================================================

    private class AtomBuildResult(
        val layer: MeshLayer,
        val riserCount: Int,
        val seatSegCount: Int,
        val aisleSegCount: Int,
    )

    private fun buildAtomAmphitheater(
        furnXY: FloatArray,
        atomPolygon: List<FloatArray>,
        pal: Map3DPalette,
    ): AtomBuildResult {
        val acc = MeshAcc()
        val ox = Floor2Coords.ATOM_CENTER_LX
        val oy = Floor2Coords.ATOM_CENTER_LY
        val nTiers = 12
        val rStart = 10.40f
        val dr = 1.52f
        val dz = 0.25f

        // 1. Speaker Stage Podium (r < 10.4 m clipped to Atom polygon, z = 0..0.45 m)
        val stageArcSegs = 24
        val startAng = (PI * 0.56).toFloat()
        val endAng = (PI * 1.44).toFloat()
        val stageCenterIdx = acc.vertHex(ox - 2.5f, oy, 0.45f, 0f, 0f, 1f, pal.atomStage, 1f, 1f)
        val stagePts = ArrayList<FloatArray>()
        for (i in 0..stageArcSegs) {
            val a = startAng + (endAng - startAng) * i / stageArcSegs
            val px = ox + (rStart - 0.35f) * cos(a)
            val py = oy + (rStart - 0.35f) * sin(a)
            if (atomPolygon.size < 3 || pointInPolygon(px, py, atomPolygon)) {
                stagePts.add(floatArrayOf(px, py))
            }
        }
        if (stagePts.size >= 2) {
            val ringBase = acc.vCount
            for (p in stagePts) acc.vertHex(p[0], p[1], 0.45f, 0f, 0f, 1f, pal.atomStage, 1f, 1f)
            for (i in 0 until stagePts.size - 1) {
                acc.tri(stageCenterIdx, ringBase + i, ringBase + i + 1)
                addVerticalWallQuad(acc, stagePts[i][0], stagePts[i][1], stagePts[i + 1][0], stagePts[i + 1][1], 0f, 0.45f, pal.hallPlinth, 1f, 0.80f, 1f)
            }
        }

        // 2. 12 Concentric Stepped Annular Risers (z = 0.25..3.00 m, strictly inside Atom polygon)
        val arcSteps = 44
        for (k in 0 until nTiers) {
            val rInner = rStart + k * dr
            val rOuter = rInner + dr
            val zTop = 0.25f + k * dz
            val zPrev = if (k == 0) 0f else zTop - dz
            for (s in 0 until arcSteps) {
                val a0 = startAng + (endAng - startAng) * s / arcSteps
                val a1 = startAng + (endAng - startAng) * (s + 1) / arcSteps
                val midA = 0.5f * (a0 + a1)
                val midR = 0.5f * (rInner + rOuter)
                val mx = ox + midR * cos(midA); val my = oy + midR * sin(midA)
                if (atomPolygon.size >= 3 && !pointInPolygon(mx, my, atomPolygon)) continue

                val ix0 = ox + rInner * cos(a0); val iy0 = oy + rInner * sin(a0)
                val ix1 = ox + rInner * cos(a1); val iy1 = oy + rInner * sin(a1)
                val ox0 = ox + rOuter * cos(a0); val oy0 = oy + rOuter * sin(a0)
                val ox1 = ox + rOuter * cos(a1); val oy1 = oy + rOuter * sin(a1)

                // Top horizontal tread of tier k
                val v0 = acc.vertHex(ix0, iy0, zTop, 0f, 0f, 1f, pal.atomTierTop, 1f, 0.96f)
                val v1 = acc.vertHex(ox0, oy0, zTop, 0f, 0f, 1f, pal.atomTierTop, 1f, 1.00f)
                val v2 = acc.vertHex(ox1, oy1, zTop, 0f, 0f, 1f, pal.atomTierTop, 1f, 1.00f)
                val v3 = acc.vertHex(ix1, iy1, zTop, 0f, 0f, 1f, pal.atomTierTop, 1f, 0.96f)
                acc.tri(v0, v1, v2); acc.tri(v0, v2, v3)

                // Crisp 0.25 m vertical step riser facing the stage
                addVerticalWallQuad(acc, ix1, iy1, ix0, iy0, zPrev, zTop, pal.atomTierRiser, 1f, 0.80f, 0.98f)
            }
        }

        // 3. Data-driven curved seat rows (tangential) + stepped radial aisle curbs from furn_xy
        var seatCount = 0
        var aisleCount = 0
        val nSegs = furnXY.size / 4
        for (i in 0 until nSegs) {
            val x0 = furnXY[i * 4]; val y0 = furnXY[i * 4 + 1]
            val x1 = furnXY[i * 4 + 2]; val y1 = furnXY[i * 4 + 3]
            val dx = x1 - x0; val dy = y1 - y0
            val segLen = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (segLen < 0.05f) continue
            val mx = 0.5f * (x0 + x1); val my = 0.5f * (y0 + y1)
            val rx = mx - ox; val ry = my - oy
            val r = hypot(rx.toDouble(), ry.toDouble()).toFloat().coerceAtLeast(0.1f)
            val dotAbs = abs((dx / segLen) * (rx / r) + (dy / segLen) * (ry / r))
            val tierIdx = floor((r - rStart) / dr).toInt().coerceIn(0, nTiers - 1)
            val zFloor = 0.25f + tierIdx * dz

            if (dotAbs < 0.5f) {
                // Tangential seatback bench (+0.58 m above tier, 0.36 m thick)
                seatCount++
                emitOrientedBar(acc, x0, y0, x1, y1, zFloor, zFloor + 0.58f, halfThick = 0.18f, topHex = pal.atomSeat, sideHex = pal.atomTierRiser)
            } else {
                // Radial stairway/aisle divider curb (+0.10 m above tier, 0.14 m wide)
                aisleCount++
                emitOrientedBar(acc, x0, y0, x1, y1, zFloor, zFloor + 0.10f, halfThick = 0.07f, topHex = pal.atomAisle, sideHex = pal.atomTierRiser)
            }
        }

        return AtomBuildResult(
            layer = acc.build("atom_amphitheater", 3.60f, rgbHex(pal.atomSeat)),
            riserCount = nTiers,
            seatSegCount = seatCount,
            aisleSegCount = aisleCount,
        )
    }

    // =========================================================================
    // 8. Exhibition Booths 9–31 (U-Shaped Open-Front 3D Cubicles, z = 0..2.80 m)
    // =========================================================================

    private fun emitExhibitionBooth3D(
        acc: MeshAcc,
        minX: Float, minY: Float, maxX: Float, maxY: Float,
        fx: Float, fy: Float,
        pal: Map3DPalette,
    ) {
        val tWall = 0.14f
        val zPlinth = 0.08f
        val zFasciaMin = 2.45f
        val zMax = Z_BOOTH_MAX

        // 1. Carpet plinth (z = 0.00..0.08 m)
        addBox(acc, minX, minY, 0f, maxX, maxY, zPlinth, pal.boothCarpet, pal.boothFascia, 0.88f)

        // 2. Three solid partition walls (back + left + right) + front fascia header beam + reception counter
        val w = maxX - minX
        val h = maxY - minY
        when {
            fx > 0.5f -> { // Front open East (+X), back wall West (-X)
                addBox(acc, minX, minY, zPlinth, minX + tWall, maxY, zMax, pal.boothWall, pal.boothWall, 0.80f) // Back
                addBox(acc, minX, minY, zPlinth, maxX, minY + tWall, zMax, pal.boothWall, pal.boothWall, 0.80f) // Right
                addBox(acc, minX, maxY - tWall, zPlinth, maxX, maxY, zMax, pal.boothWall, pal.boothWall, 0.80f) // Left
                // Teal fascia header across East front
                addBox(acc, maxX - 0.22f, minY, zFasciaMin, maxX, maxY, zMax, pal.boothFascia, pal.hallPlinth, 0.96f)
                // Reception counter inset 0.55 m behind East front
                val cw = h * 0.45f; val cy = 0.5f * (minY + maxY)
                addBox(acc, maxX - 1.10f, cy - cw * 0.5f, zPlinth, maxX - 0.55f, cy + cw * 0.5f, 1.02f, pal.boothCounterTop, pal.boothWall, 0.84f)
            }
            fx < -0.5f -> { // Front open West (-X), back wall East (+X)
                addBox(acc, maxX - tWall, minY, zPlinth, maxX, maxY, zMax, pal.boothWall, pal.boothWall, 0.80f) // Back
                addBox(acc, minX, minY, zPlinth, maxX, minY + tWall, zMax, pal.boothWall, pal.boothWall, 0.80f) // Left
                addBox(acc, minX, maxY - tWall, zPlinth, maxX, maxY, zMax, pal.boothWall, pal.boothWall, 0.80f) // Right
                // Teal fascia header across West front
                addBox(acc, minX, minY, zFasciaMin, minX + 0.22f, maxY, zMax, pal.boothFascia, pal.hallPlinth, 0.96f)
                // Reception counter inset 0.55 m behind West front
                val cw = h * 0.45f; val cy = 0.5f * (minY + maxY)
                addBox(acc, minX + 0.55f, cy - cw * 0.5f, zPlinth, minX + 1.10f, cy + cw * 0.5f, 1.02f, pal.boothCounterTop, pal.boothWall, 0.84f)
            }
            else -> { // Front open South (-Y, Booth 9), back wall North (+Y)
                addBox(acc, minX, maxY - tWall, zPlinth, maxX, maxY, zMax, pal.boothWall, pal.boothWall, 0.80f) // Back
                addBox(acc, minX, minY, zPlinth, minX + tWall, maxY, zMax, pal.boothWall, pal.boothWall, 0.80f) // Left
                addBox(acc, maxX - tWall, minY, zPlinth, maxX, maxY, zMax, pal.boothWall, pal.boothWall, 0.80f) // Right
                // Teal fascia header across South front
                addBox(acc, minX, minY, zFasciaMin, maxX, minY + 0.22f, zMax, pal.boothFascia, pal.hallPlinth, 0.96f)
                // Reception counter inset 0.55 m behind South front
                val cw = w * 0.45f; val cx = 0.5f * (minX + maxX)
                addBox(acc, cx - cw * 0.5f, minY + 0.55f, zPlinth, cx + cw * 0.5f, minY + 1.10f, 1.02f, pal.boothCounterTop, pal.boothWall, 0.84f)
            }
        }
    }

    // =========================================================================
    // 9. Public Escalators (3 Twin-Bank Sloped 3D Assemblies from stair_xy + conns)
    // =========================================================================

    private class EscalatorBuildResult(
        val solids: MeshLayer,
        val glass: MeshLayer,
        val belts: RibbonLayer,
        val count: Int,
    )

    private data class EscalatorSpec(
        val centerX: Float, val centerY: Float,
        val ux: Float, val uy: Float, // Upward unit axis pointing toward Floor-2 landing
        val runLen: Float, val totalWidth: Float,
    )

    private data class CutoutObb(
        val cx: Float,
        val cy: Float,
        val halfU: Float,
        val halfV: Float,
        val ux: Float,
        val uy: Float,
    )

    private fun resolveEscalatorSpecs(
        stairXY: FloatArray,
        conns: List<EscalatorConn>,
    ): List<EscalatorSpec> {
        // Cluster stair_xy segments to their nearest EscalatorConn (or fallback to verified 3 specs)
        val specs = ArrayList<EscalatorSpec>()
        val nSegs = stairXY.size / 4
        if (conns.isNotEmpty() && nSegs > 0) {
            val clusters = Array(conns.size) { ArrayList<FloatArray>() }
            for (i in 0 until nSegs) {
                val mx = 0.5f * (stairXY[i * 4] + stairXY[i * 4 + 2])
                val my = 0.5f * (stairXY[i * 4 + 1] + stairXY[i * 4 + 3])
                var best = 0; var bestD = Float.POSITIVE_INFINITY
                for (ci in conns.indices) {
                    val d = hypot((mx - conns[ci].lx).toDouble(), (my - conns[ci].ly).toDouble()).toFloat()
                    if (d < bestD) { bestD = d; best = ci }
                }
                clusters[best].add(floatArrayOf(stairXY[i * 4], stairXY[i * 4 + 1], stairXY[i * 4 + 2], stairXY[i * 4 + 3]))
            }
            for (ci in conns.indices) {
                val segs = clusters[ci]
                if (segs.isEmpty()) continue
                var sx = 0.0; var sy = 0.0; var cnt = 0
                for (s in segs) { sx += s[0] + s[2]; sy += s[1] + s[3]; cnt += 2 }
                val cx = (sx / cnt).toFloat(); val cy = (sy / cnt).toFloat()
                // Principal run axis via 2D covariance
                var cxx = 0.0; var cxy = 0.0; var cyy = 0.0
                for (s in segs) {
                    for (k in 0..1) {
                        val dx = s[k * 2] - cx; val dy = s[k * 2 + 1] - cy
                        cxx += dx * dx; cxy += dx * dy; cyy += dy * dy
                    }
                }
                val theta = 0.5 * atan2(2.0 * cxy, cxx - cyy)
                var ux = cos(theta).toFloat(); var uy = sin(theta).toFloat()
                // Orient +u toward Floor-2 top landing (conn.lx, conn.ly)
                if ((conns[ci].lx - cx) * ux + (conns[ci].ly - cy) * uy < 0f) { ux = -ux; uy = -uy }
                val vx = -uy; val vy = ux
                var minU = Float.POSITIVE_INFINITY; var maxU = Float.NEGATIVE_INFINITY
                var minV = Float.POSITIVE_INFINITY; var maxV = Float.NEGATIVE_INFINITY
                for (s in segs) {
                    for (k in 0..1) {
                        val dx = s[k * 2] - cx; val dy = s[k * 2 + 1] - cy
                        val u = dx * ux + dy * uy; val v = dx * vx + dy * vy
                        if (u < minU) minU = u; if (u > maxU) maxU = u
                        if (v < minV) minV = v; if (v > maxV) maxV = v
                    }
                }
                specs.add(
                    EscalatorSpec(
                        centerX = cx + 0.5f * (minU + maxU) * ux + 0.5f * (minV + maxV) * vx,
                        centerY = cy + 0.5f * (minU + maxU) * uy + 0.5f * (minV + maxV) * vy,
                        ux = ux, uy = uy,
                        runLen = (maxU - minU).coerceIn(8.5f, 15.0f),
                        totalWidth = (maxV - minV).coerceIn(4.2f, 9.0f),
                    ),
                )
            }
        }
        if (specs.isEmpty()) {
            specs.add(EscalatorSpec(-54.39f, 7.41f, 0.4738f, -0.8806f, 12.66f, 8.62f))
            specs.add(EscalatorSpec(67.92f, 28.25f, 0.5212f, 0.8534f, 11.34f, 6.93f))
            specs.add(EscalatorSpec(-69.36f, 121.83f, -1.0f, 0.0052f, 12.32f, 5.56f))
        }
        return specs
    }

    private fun buildSlopedEscalators(
        specs: List<EscalatorSpec>,
        pal: Map3DPalette,
    ): EscalatorBuildResult {
        val solidAcc = MeshAcc()
        val glassAcc = MeshAcc()
        val beltAcc = RibbonAcc()

        for (e in specs) {
            val vx = -e.uy; val vy = e.ux
            val halfRun = e.runLen * 0.5f
            val halfW = min(2.4f, e.totalWidth * 0.38f)
            val zBot = Z_ESCALATOR_MIN
            val zTop = 0.0f
            val uRamp0 = -halfRun + 1.2f
            val uRamp1 = halfRun - 1.4f

            fun worldPt(u: Float, v: Float, z: Float) = floatArrayOf(
                e.centerX + u * e.ux + v * vx,
                e.centerY + u * e.uy + v * vy,
                z,
            )

            // 1. Recessed floor-well shaft bottom & inward-facing sidewalls (z = -2.80..0.00 m)
            val wb0 = worldPt(-halfRun, -halfW, zBot); val wb1 = worldPt(uRamp1, -halfW, zBot)
            val wb2 = worldPt(uRamp1, halfW, zBot); val wb3 = worldPt(-halfRun, halfW, zBot)
            emitQuad(solidAcc, wb0, wb1, wb2, wb3, 0f, 0f, 1f, pal.escWell, 1f, 0.8f)
            // Inward-facing pit walls framing the exact slab cutout opening
            addVerticalWallQuad(solidAcc, wb1[0], wb1[1], wb0[0], wb0[1], zBot, zTop, pal.escWell, 1f, 0.72f, 0.92f)
            addVerticalWallQuad(solidAcc, wb3[0], wb3[1], wb2[0], wb2[1], zBot, zTop, pal.escWell, 1f, 0.72f, 0.92f)
            addVerticalWallQuad(solidAcc, wb0[0], wb0[1], wb3[0], wb3[1], zBot, zTop, pal.escWell, 1f, 0.72f, 0.92f)
            addVerticalWallQuad(solidAcc, wb2[0], wb2[1], wb1[0], wb1[1], zBot, zTop, pal.escWell, 1f, 0.72f, 0.92f)

            // 2. Twin parallel sloped decks (Right lane UP +1, Left lane DOWN -1)
            val laneOffsets = floatArrayOf(-halfW * 0.48f, halfW * 0.48f)
            val laneDirs = floatArrayOf(-1f, 1f)
            val laneHalfW = 0.60f
            val slopeLen = max(2f, uRamp1 - uRamp0)
            val slopeHyp = hypot(slopeLen.toDouble(), (zTop - zBot).toDouble()).toFloat()
            val nz = slopeLen / slopeHyp
            val nu = -(zTop - zBot) / slopeHyp
            val snx = nu * e.ux; val sny = nu * e.uy

            for (li in 0..1) {
                val vc = laneOffsets[li]
                val dir = laneDirs[li]
                // Sloped metallic tread deck + animated chevron overlay (+0.03 m)
                val p0 = worldPt(uRamp0, vc - laneHalfW, zBot)
                val p1 = worldPt(uRamp1, vc - laneHalfW, zTop)
                val p2 = worldPt(uRamp1, vc + laneHalfW, zTop)
                val p3 = worldPt(uRamp0, vc + laneHalfW, zBot)
                emitQuad(solidAcc, p0, p1, p2, p3, snx, sny, nz, pal.escStep, 1f, 0.95f)

                // Top comb landing sitting cleanly above intact corridorSlab (z = +0.01 m)
                val t0 = worldPt(uRamp1, vc - laneHalfW, zTop + 0.01f)
                val t1 = worldPt(halfRun, vc - laneHalfW, zTop + 0.01f)
                val t2 = worldPt(halfRun, vc + laneHalfW, zTop + 0.01f)
                val t3 = worldPt(uRamp1, vc + laneHalfW, zTop + 0.01f)
                emitQuad(solidAcc, t0, t1, t2, t3, 0f, 0f, 1f, pal.escStep, 1f, 1f)

                // Ribbed step cleats along inclined ramp
                val nSteps = (slopeLen / 0.48f).toInt().coerceIn(8, 22)
                for (st in 1 until nSteps) {
                    val f = st.toFloat() / nSteps
                    val us = uRamp0 + f * slopeLen
                    val zs = zBot + f * (zTop - zBot) + 0.015f
                    val sa = worldPt(us, vc - laneHalfW + 0.05f, zs)
                    val sb = worldPt(us, vc + laneHalfW - 0.05f, zs)
                    addThickRibbonEdge(solidAcc, sa[0], sa[1], sb[0], sb[1], zs, 0.035f, pal.escHandrail, 1f)
                }

                // Animated directional chevron belt slightly above ramp
                val b0 = worldPt(uRamp0, vc - laneHalfW * 0.82f, zBot + 0.03f)
                val b1 = worldPt(uRamp1, vc - laneHalfW * 0.82f, zTop + 0.03f)
                val b2 = worldPt(uRamp1, vc + laneHalfW * 0.82f, zTop + 0.03f)
                val b3 = worldPt(uRamp0, vc + laneHalfW * 0.82f, zBot + 0.03f)
                val bi0 = beltAcc.vert(b0[0], b0[1], b0[2], 0f, -1f, dir)
                val bi1 = beltAcc.vert(b1[0], b1[1], b1[2], slopeLen, -1f, dir)
                val bi2 = beltAcc.vert(b2[0], b2[1], b2[2], slopeLen, 1f, dir)
                val bi3 = beltAcc.vert(b3[0], b3[1], b3[2], 0f, 1f, dir)
                beltAcc.tri(bi0, bi1, bi2); beltAcc.tri(bi0, bi2, bi3)
            }

            // 3. Three glass balustrades (outer left, center divider, outer right) rising +1.05 m + charcoal handrails
            val railVs = floatArrayOf(-halfW, 0f, halfW)
            for (rv in railVs) {
                val g0 = worldPt(uRamp0, rv, zBot); val g1 = worldPt(uRamp1, rv, zTop)
                val g2 = worldPt(uRamp1, rv, zTop + 1.05f); val g3 = worldPt(uRamp0, rv, zBot + 1.05f)
                emitQuad(glassAcc, g0, g1, g2, g3, vx, vy, 0f, pal.escGlass, 0.30f, 0f)
                // Flat landing return balustrade
                val l0 = worldPt(uRamp1, rv, zTop); val l1 = worldPt(halfRun, rv, zTop)
                val l2 = worldPt(halfRun, rv, zTop + 1.05f); val l3 = worldPt(uRamp1, rv, zTop + 1.05f)
                emitQuad(glassAcc, l0, l1, l2, l3, vx, vy, 0f, pal.escGlass, 0.30f, 0f)
                // Matte charcoal top handrail bar (0.09 m wide)
                addSlopedBar(solidAcc, g3, g2, halfW = 0.045f, halfH = 0.04f, vx = vx, vy = vy, colorHex = pal.escHandrail)
                addSlopedBar(solidAcc, l3, l2, halfW = 0.045f, halfH = 0.04f, vx = vx, vy = vy, colorHex = pal.escHandrail)
            }
        }

        return EscalatorBuildResult(
            solids = solidAcc.build("escalators", 1.10f, rgbHex(pal.escStep)),
            glass = glassAcc.build("escalators_glass", 1.10f, rgbHex(pal.escGlass), transparent = true, suppressKey = "escalators"),
            belts = beltAcc.build("escalators_belts"),
            count = specs.size,
        )
    }

    // =========================================================================
    // 10. POI 3D Billboard Badge Construction
    // =========================================================================

    private fun buildPoiBadges(places: PlacesParsed, pal: Map3DPalette): List<PoiBadge3D> {
        val out = ArrayList<PoiBadge3D>(places.pois.size)
        for (p in places.pois) {
            when (p.category) {
                "hall" -> out.add(
                    PoiBadge3D(
                        id = p.id, title = p.name, shortTitle = p.shortName, category = p.category,
                        lx = p.lx, ly = p.ly, lz = 4.85f, tetherBaseZ = Z_HALL_MAX,
                        accentArgb = (0xFF000000 or pal.hallGlass.toLong()).toInt(),
                        badgeNumber = p.hallNumber, roomId = p.roomId, priority = 5,
                    ),
                )
                "shelter" -> out.add(
                    PoiBadge3D(
                        id = p.id, title = p.name, shortTitle = p.shortName, category = p.category,
                        lx = p.lx, ly = p.ly, lz = 4.65f, tetherBaseZ = Z_SHELTER_MAX,
                        accentArgb = (0xFF000000 or pal.shelterGlass.toLong()).toInt(),
                        roomId = p.roomId, priority = 4,
                    ),
                )
                "booth" -> out.add(
                    PoiBadge3D(
                        id = p.id, title = p.name, shortTitle = p.shortName, category = p.category,
                        lx = p.lx, ly = p.ly, lz = 3.25f, tetherBaseZ = Z_BOOTH_MAX,
                        accentArgb = (0xFF000000 or pal.boothFascia.toLong()).toInt(),
                        badgeNumber = p.boothNumber, roomId = p.roomId, priority = 3,
                    ),
                )
                "entrance", "escalator" -> out.add(
                    PoiBadge3D(
                        id = p.id, title = p.name, shortTitle = p.shortName, category = p.category,
                        lx = p.lx, ly = p.ly, lz = 2.60f, tetherBaseZ = 1.05f,
                        accentArgb = 0xFF0F9D8A.toInt(), roomId = p.roomId, priority = 4,
                    ),
                )
                "wc" -> out.add(
                    PoiBadge3D(
                        id = p.id, title = "WC", shortTitle = "WC", category = p.category,
                        lx = p.lx, ly = p.ly, lz = 3.55f, tetherBaseZ = Z_WC_MAX,
                        accentArgb = 0xFF64748B.toInt(), roomId = p.roomId, priority = 2,
                    ),
                )
                else -> out.add(
                    PoiBadge3D(
                        id = p.id, title = p.name, shortTitle = p.shortName, category = p.category,
                        lx = p.lx, ly = p.ly, lz = 1.95f, tetherBaseZ = 0.15f,
                        accentArgb = (0xFF000000 or pal.serviceBlue.toLong()).toInt(),
                        roomId = p.roomId, priority = 2,
                    ),
                )
            }
        }
        out.sortByDescending { it.priority }
        return out
    }

    // =========================================================================
    // 11. Geometry Primitives, Component Decomposition & Ear-Clipping Utilities
    // =========================================================================

    private class RoomComponent(
        val firstTri: Int,
        val colorHex: Int,
        val tris: IntArray,
        val bbox: FloatArray, // [minX, minY, maxX, maxY]
    )

    private data class Edge2D(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    private fun decomposeRoomComponents(raw: Floor2BinRaw): List<RoomComponent> {
        val vCount = raw.roomXY.size / 2
        val nTri = raw.roomIdx.size / 3
        val parent = IntArray(vCount) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) { parent[r] = parent[parent[r]]; r = parent[r] }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }
        for (t in 0 until nTri) {
            val a = raw.roomIdx[t * 3]; val b = raw.roomIdx[t * 3 + 1]; val c = raw.roomIdx[t * 3 + 2]
            union(a, b); union(b, c)
        }
        val groups = LinkedHashMap<Int, ArrayList<Int>>()
        for (t in 0 until nTri) {
            val root = find(raw.roomIdx[t * 3])
            groups.getOrPut(root) { ArrayList() }.add(t)
        }
        return groups.values.map { list ->
            val v0 = raw.roomIdx[list[0] * 3]
            val hex = ((raw.roomRgb[v0 * 3].toInt() and 0xFF) shl 16) or
                ((raw.roomRgb[v0 * 3 + 1].toInt() and 0xFF) shl 8) or
                (raw.roomRgb[v0 * 3 + 2].toInt() and 0xFF)
            var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
            for (t in list) {
                for (k in 0..2) {
                    val vi = raw.roomIdx[t * 3 + k]
                    val x = raw.roomXY[vi * 2]; val y = raw.roomXY[vi * 2 + 1]
                    if (x < minX) minX = x; if (y < minY) minY = y
                    if (x > maxX) maxX = x; if (y > maxY) maxY = y
                }
            }
            RoomComponent(list[0], hex, list.toIntArray(), floatArrayOf(minX, minY, maxX, maxY))
        }.sortedBy { it.firstTri }
    }

    private fun extractComponentBoundaryEdges(raw: Floor2BinRaw, comp: RoomComponent): List<Edge2D> {
        val edges = HashMap<Long, Pair<Int, Int>>(comp.tris.size * 3)
        fun key(a: Int, b: Int) = (a.toLong() shl 32) or (b.toLong() and 0xFFFFFFFFL)
        for (t in comp.tris) {
            val a = raw.roomIdx[t * 3]; val b = raw.roomIdx[t * 3 + 1]; val c = raw.roomIdx[t * 3 + 2]
            edges[key(a, b)] = a to b
            edges[key(b, c)] = b to c
            edges[key(c, a)] = c to a
        }
        val out = ArrayList<Edge2D>()
        for ((_, uv) in edges) {
            val (u, v) = uv
            if (!edges.containsKey(key(v, u))) {
                out.add(Edge2D(raw.roomXY[u * 2], raw.roomXY[u * 2 + 1], raw.roomXY[v * 2], raw.roomXY[v * 2 + 1]))
            }
        }
        return out
    }

    private fun tracePrimaryPolygonLoop(edges: List<Edge2D>): List<FloatArray> {
        if (edges.isEmpty()) return emptyList()
        fun ptKey(x: Float, y: Float) = ((x * 1000.0).roundToLong() shl 32) xor ((y * 1000.0).roundToLong() and 0xFFFFFFFFL)
        val nextMap = HashMap<Long, Edge2D>(edges.size)
        for (e in edges) nextMap[ptKey(e.x0, e.y0)] = e
        val visited = HashSet<Long>()
        var bestLoop = emptyList<FloatArray>()
        for (e in edges) {
            val k0 = ptKey(e.x0, e.y0)
            if (!visited.add(k0)) continue
            val loop = ArrayList<FloatArray>()
            var cur: Edge2D? = e
            var guard = 0
            while (cur != null && guard < edges.size + 2) {
                loop.add(floatArrayOf(cur.x0, cur.y0))
                val nk = ptKey(cur.x1, cur.y1)
                if (nk == k0) break
                visited.add(nk)
                cur = nextMap[nk]
                guard++
            }
            if (loop.size > bestLoop.size) bestLoop = loop
        }
        return bestLoop
    }

    private fun extrudeRoomComponent(
        raw: Floor2BinRaw,
        comp: RoomComponent,
        zMin: Float,
        zMax: Float,
        topHex: Int,
        sideHex: Int,
        alpha: Float,
        aoBottom: Float,
        aoTop: Float,
        emitTop: Boolean,
        emitSides: Boolean,
        out: MeshAcc,
        cutouts: List<CutoutObb> = emptyList(),
    ) {
        if (emitTop) {
            if (cutouts.isEmpty()) {
                emitFlatComponent(raw, comp, zMax, topHex, alpha, out)
            } else {
                emitFlatComponentWithCutouts(raw, comp, zMax, topHex, alpha, cutouts, out)
            }
        }
        if (emitSides) {
            val bnd = extractComponentBoundaryEdges(raw, comp)
            for (e in bnd) {
                addVerticalWallQuad(out, e.x0, e.y0, e.x1, e.y1, zMin, zMax, sideHex, alpha, aoBottom, aoTop)
            }
        }
    }

    private fun clipPolyHalfPlane(poly: List<FloatArray>, axis: Int, value: Float, keepLe: Boolean): List<FloatArray> {
        if (poly.size < 3) return emptyList()
        val out = ArrayList<FloatArray>(poly.size + 1)
        var s = poly.last()
        var sIn = if (keepLe) s[axis] <= value + 1e-5f else s[axis] >= value - 1e-5f
        for (e in poly) {
            val eIn = if (keepLe) e[axis] <= value + 1e-5f else e[axis] >= value - 1e-5f
            if (eIn != sIn) {
                val denom = e[axis] - s[axis]
                val t = if (abs(denom) > 1e-8f) ((value - s[axis]) / denom).coerceIn(0f, 1f) else 0.5f
                val inter = floatArrayOf(s[0] + t * (e[0] - s[0]), s[1] + t * (e[1] - s[1]))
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

    private fun polygonArea2(poly: List<FloatArray>): Double {
        var area2 = 0.0
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[(i + 1) % poly.size]
            area2 += a[0].toDouble() * b[1] - b[0].toDouble() * a[1]
        }
        return area2
    }

    /**
     * Subtracts oriented 2D rectangles (escalator floor-well cutouts) from a room component's
     * triangles via exact Sutherland-Hodgman half-plane splitting (1:1 parity with Python GLB & iOS).
     */
    private fun emitFlatComponentWithCutouts(
        raw: Floor2BinRaw,
        comp: RoomComponent,
        z: Float,
        colorHex: Int,
        alpha: Float,
        cutouts: List<CutoutObb>,
        out: MeshAcc,
    ) {
        var polys = ArrayList<List<FloatArray>>(comp.tris.size)
        for (t in comp.tris) {
            val a = raw.roomIdx[t * 3]; val b = raw.roomIdx[t * 3 + 1]; val c = raw.roomIdx[t * 3 + 2]
            val tri = listOf(
                floatArrayOf(raw.roomXY[a * 2], raw.roomXY[a * 2 + 1]),
                floatArrayOf(raw.roomXY[b * 2], raw.roomXY[b * 2 + 1]),
                floatArrayOf(raw.roomXY[c * 2], raw.roomXY[c * 2 + 1]),
            )
            polys.add(ensureCcw(tri))
        }

        for (obb in cutouts) {
            val vx = -obb.uy; val vy = obb.ux
            val nextPolys = ArrayList<List<FloatArray>>(polys.size + 16)
            for (poly in polys) {
                var minU = Float.POSITIVE_INFINITY; var maxU = Float.NEGATIVE_INFINITY
                var minV = Float.POSITIVE_INFINITY; var maxV = Float.NEGATIVE_INFINITY
                val uv = ArrayList<FloatArray>(poly.size)
                for (pt in poly) {
                    val dx = pt[0] - obb.cx; val dy = pt[1] - obb.cy
                    val u = dx * obb.ux + dy * obb.uy
                    val v = dx * vx + dy * vy
                    if (u < minU) minU = u; if (u > maxU) maxU = u
                    if (v < minV) minV = v; if (v > maxV) maxV = v
                    uv.add(floatArrayOf(u, v))
                }
                if (maxU <= -obb.halfU + 1e-5f || minU >= obb.halfU - 1e-5f ||
                    maxV <= -obb.halfV + 1e-5f || minV >= obb.halfV - 1e-5f
                ) {
                    nextPolys.add(poly)
                    continue
                }
                var rem: List<FloatArray> = uv
                val pieces = ArrayList<List<FloatArray>>(4)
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
                        floatArrayOf(
                            obb.cx + p[0] * obb.ux + p[1] * vx,
                            obb.cy + p[0] * obb.uy + p[1] * vy,
                        )
                    }
                    if (abs(polygonArea2(world)) > 2e-5) {
                        nextPolys.add(ensureCcw(world))
                    }
                }
            }
            polys = nextPolys
        }

        // Every clipped piece of a triangle is strictly convex -> exact CCW fan triangulation
        for (poly in polys) {
            if (poly.size < 3) continue
            val v0 = out.vertHex(poly[0][0], poly[0][1], z, 0f, 0f, 1f, colorHex, alpha, 1f)
            var vPrev = out.vertHex(poly[1][0], poly[1][1], z, 0f, 0f, 1f, colorHex, alpha, 1f)
            for (k in 2 until poly.size) {
                val vCur = out.vertHex(poly[k][0], poly[k][1], z, 0f, 0f, 1f, colorHex, alpha, 1f)
                out.tri(v0, vPrev, vCur)
                vPrev = vCur
            }
        }
    }

    private fun emitFlatComponent(raw: Floor2BinRaw, comp: RoomComponent, z: Float, colorHex: Int, alpha: Float, out: MeshAcc) {
        val localIdx = HashMap<Int, Int>(comp.tris.size * 2)
        for (t in comp.tris) {
            val a = raw.roomIdx[t * 3]; val b = raw.roomIdx[t * 3 + 1]; val c = raw.roomIdx[t * 3 + 2]
            val ia = localIdx.getOrPut(a) { out.vertHex(raw.roomXY[a * 2], raw.roomXY[a * 2 + 1], z, 0f, 0f, 1f, colorHex, alpha, 1f) }
            val ib = localIdx.getOrPut(b) { out.vertHex(raw.roomXY[b * 2], raw.roomXY[b * 2 + 1], z, 0f, 0f, 1f, colorHex, alpha, 1f) }
            val ic = localIdx.getOrPut(c) { out.vertHex(raw.roomXY[c * 2], raw.roomXY[c * 2 + 1], z, 0f, 0f, 1f, colorHex, alpha, 1f) }
            out.tri(ia, ib, ic)
        }
    }

    private fun emitGroundContactAoSkirt(edges: List<Edge2D>, z: Float, skirtWidthM: Float, innerAlpha: Float, out: MeshAcc) {
        for (e in edges) {
            val dx = e.x1 - e.x0; val dy = e.y1 - e.y0
            val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (len < 1e-4f) continue
            val nx = dy / len; val ny = -dx / len // Outward normal for CCW polygon
            val ox0 = e.x0 + nx * skirtWidthM; val oy0 = e.y0 + ny * skirtWidthM
            val ox1 = e.x1 + nx * skirtWidthM; val oy1 = e.y1 + ny * skirtWidthM
            val v0 = out.vertHex(e.x0, e.y0, z, 0f, 0f, 1f, 0x0F2A2E, innerAlpha, 1f)
            val v1 = out.vertHex(ox0, oy0, z, 0f, 0f, 1f, 0x0F2A2E, 0f, 1f)
            val v2 = out.vertHex(ox1, oy1, z, 0f, 0f, 1f, 0x0F2A2E, 0f, 1f)
            val v3 = out.vertHex(e.x1, e.y1, z, 0f, 0f, 1f, 0x0F2A2E, innerAlpha, 1f)
            out.tri(v0, v1, v2); out.tri(v0, v2, v3)
        }
    }

    private fun emitCarvedPortalFrame(acc: MeshAcc, x0: Float, y0: Float, x1: Float, y1: Float, jambHex: Int, lintelHex: Int) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 0.4f) return
        val ux = dx / len; val uy = dy / len
        // Twin jamb posts (0.16 x 0.36 x 3.80 m) at each doorway end
        emitOrientedBar(acc, x0, y0, x0 + ux * 0.16f, y0 + uy * 0.16f, 0f, Z_WALL_MAX, 0.18f, jambHex, jambHex)
        emitOrientedBar(acc, x1 - ux * 0.16f, y1 - uy * 0.16f, x1, y1, 0f, Z_WALL_MAX, 0.18f, jambHex, jambHex)
        // Overhead transom lintel (z = 2.65..3.80 m, preserving 2.65 m open headroom)
        emitOrientedBar(acc, x0, y0, x1, y1, 2.65f, Z_WALL_MAX, 0.18f, lintelHex, jambHex)
    }

    private fun addVerticalWallQuad(
        acc: MeshAcc,
        x0: Float, y0: Float, x1: Float, y1: Float,
        zMin: Float, zMax: Float,
        colorHex: Int, alpha: Float,
        aoBottom: Float, aoTop: Float,
    ) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 1e-4f) return
        val nx = dy / len; val ny = -dx / len
        val v0 = acc.vertHex(x0, y0, zMin, nx, ny, 0f, colorHex, alpha, aoBottom)
        val v1 = acc.vertHex(x1, y1, zMin, nx, ny, 0f, colorHex, alpha, aoBottom)
        val v2 = acc.vertHex(x1, y1, zMax, nx, ny, 0f, colorHex, alpha, aoTop)
        val v3 = acc.vertHex(x0, y0, zMax, nx, ny, 0f, colorHex, alpha, aoTop)
        acc.tri(v0, v1, v2); acc.tri(v0, v2, v3)
    }

    private fun addGlassCurtainQuad(
        acc: MeshAcc,
        x0: Float, y0: Float, x1: Float, y1: Float,
        zMin: Float, zMax: Float,
        colorHex: Int, alpha: Float,
        u0: Float, u1: Float,
    ) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 1e-4f) return
        val nx = dy / len; val ny = -dx / len
        val v0 = acc.vertHex(x0, y0, zMin, nx, ny, 0f, colorHex, alpha, u0)
        val v1 = acc.vertHex(x1, y1, zMin, nx, ny, 0f, colorHex, alpha, u1)
        val v2 = acc.vertHex(x1, y1, zMax, nx, ny, 0f, colorHex, alpha, u1)
        val v3 = acc.vertHex(x0, y0, zMax, nx, ny, 0f, colorHex, alpha, u0)
        acc.tri(v0, v1, v2); acc.tri(v0, v2, v3)
    }

    private fun addThickRibbonEdge(acc: MeshAcc, x0: Float, y0: Float, x1: Float, y1: Float, z: Float, halfWidth: Float, colorHex: Int, alpha: Float) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 1e-4f) return
        val nx = (-dy / len) * halfWidth; val ny = (dx / len) * halfWidth
        val v0 = acc.vertHex(x0 - nx, y0 - ny, z, 0f, 0f, 1f, colorHex, alpha, 1f)
        val v1 = acc.vertHex(x1 - nx, y1 - ny, z, 0f, 0f, 1f, colorHex, alpha, 1f)
        val v2 = acc.vertHex(x1 + nx, y1 + ny, z, 0f, 0f, 1f, colorHex, alpha, 1f)
        val v3 = acc.vertHex(x0 + nx, y0 + ny, z, 0f, 0f, 1f, colorHex, alpha, 1f)
        acc.tri(v0, v1, v2); acc.tri(v0, v2, v3)
    }

    private fun emitOrientedBar(
        acc: MeshAcc, x0: Float, y0: Float, x1: Float, y1: Float,
        zMin: Float, zMax: Float, halfThick: Float, topHex: Int, sideHex: Int,
    ) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 1e-4f) return
        val nx = (-dy / len) * halfThick; val ny = (dx / len) * halfThick
        val p0x = x0 - nx; val p0y = y0 - ny
        val p1x = x1 - nx; val p1y = y1 - ny
        val p2x = x1 + nx; val p2y = y1 + ny
        val p3x = x0 + nx; val p3y = y0 + ny
        val v0 = acc.vertHex(p0x, p0y, zMax, 0f, 0f, 1f, topHex, 1f, 1f)
        val v1 = acc.vertHex(p1x, p1y, zMax, 0f, 0f, 1f, topHex, 1f, 1f)
        val v2 = acc.vertHex(p2x, p2y, zMax, 0f, 0f, 1f, topHex, 1f, 1f)
        val v3 = acc.vertHex(p3x, p3y, zMax, 0f, 0f, 1f, topHex, 1f, 1f)
        acc.tri(v0, v1, v2); acc.tri(v0, v2, v3)
        addVerticalWallQuad(acc, p0x, p0y, p1x, p1y, zMin, zMax, sideHex, 1f, 0.82f, 1f)
        addVerticalWallQuad(acc, p1x, p1y, p2x, p2y, zMin, zMax, sideHex, 1f, 0.82f, 1f)
        addVerticalWallQuad(acc, p2x, p2y, p3x, p3y, zMin, zMax, sideHex, 1f, 0.82f, 1f)
        addVerticalWallQuad(acc, p3x, p3y, p0x, p0y, zMin, zMax, sideHex, 1f, 0.82f, 1f)
    }

    private fun addBox(
        acc: MeshAcc,
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        topHex: Int, sideHex: Int, aoBottom: Float,
    ) {
        val t0 = acc.vertHex(minX, minY, maxZ, 0f, 0f, 1f, topHex, 1f, 1f)
        val t1 = acc.vertHex(maxX, minY, maxZ, 0f, 0f, 1f, topHex, 1f, 1f)
        val t2 = acc.vertHex(maxX, maxY, maxZ, 0f, 0f, 1f, topHex, 1f, 1f)
        val t3 = acc.vertHex(minX, maxY, maxZ, 0f, 0f, 1f, topHex, 1f, 1f)
        acc.tri(t0, t1, t2); acc.tri(t0, t2, t3)
        addVerticalWallQuad(acc, minX, minY, maxX, minY, minZ, maxZ, sideHex, 1f, aoBottom, 1f)
        addVerticalWallQuad(acc, maxX, minY, maxX, maxY, minZ, maxZ, sideHex, 1f, aoBottom, 1f)
        addVerticalWallQuad(acc, maxX, maxY, minX, maxY, minZ, maxZ, sideHex, 1f, aoBottom, 1f)
        addVerticalWallQuad(acc, minX, maxY, minX, minY, minZ, maxZ, sideHex, 1f, aoBottom, 1f)
    }

    private fun emitQuad(
        acc: MeshAcc, p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        nx: Float, ny: Float, nz: Float, colorHex: Int, alpha: Float, ao: Float,
    ) {
        val v0 = acc.vertHex(p0[0], p0[1], p0[2], nx, ny, nz, colorHex, alpha, ao)
        val v1 = acc.vertHex(p1[0], p1[1], p1[2], nx, ny, nz, colorHex, alpha, ao)
        val v2 = acc.vertHex(p2[0], p2[1], p2[2], nx, ny, nz, colorHex, alpha, ao)
        val v3 = acc.vertHex(p3[0], p3[1], p3[2], nx, ny, nz, colorHex, alpha, ao)
        acc.tri(v0, v1, v2); acc.tri(v0, v2, v3)
    }

    private fun addSlopedBar(acc: MeshAcc, a: FloatArray, b: FloatArray, halfW: Float, halfH: Float, vx: Float, vy: Float, colorHex: Int) {
        val dx = vx * halfW; val dy = vy * halfW
        val a0 = floatArrayOf(a[0] - dx, a[1] - dy, a[2] + halfH)
        val b0 = floatArrayOf(b[0] - dx, b[1] - dy, b[2] + halfH)
        val b1 = floatArrayOf(b[0] + dx, b[1] + dy, b[2] + halfH)
        val a1 = floatArrayOf(a[0] + dx, a[1] + dy, a[2] + halfH)
        emitQuad(acc, a0, b0, b1, a1, 0f, 0f, 1f, colorHex, 1f, 1f)
        val a0b = floatArrayOf(a[0] - dx, a[1] - dy, a[2] - halfH)
        val b0b = floatArrayOf(b[0] - dx, b[1] - dy, b[2] - halfH)
        emitQuad(acc, a0b, b0b, b0, a0, -vx, -vy, 0f, colorHex, 1f, 0.9f)
        val a1b = floatArrayOf(a[0] + dx, a[1] + dy, a[2] - halfH)
        val b1b = floatArrayOf(b[0] + dx, b[1] + dy, b[2] - halfH)
        emitQuad(acc, a1, b1, b1b, a1b, vx, vy, 0f, colorHex, 1f, 0.9f)
    }

    private fun emitBarricadeSpan(acc: HazardAcc, x0: Float, y0: Float, x1: Float, y1: Float, u0: Float, u1: Float) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 1e-4f) return
        val nx = dy / len; val ny = -dx / len
        // Opaque red/white curb (z = 0.00..0.28 m, kind = 0)
        emitHazardQuad(acc, x0, y0, x1, y1, 0f, 0.28f, nx, ny, u0, u1, 0f)
        // Translucent scrolling 45° red/white hazard energy barrier (z = 0.28..1.50 m, kind = 1)
        emitHazardQuad(acc, x0, y0, x1, y1, 0.28f, 1.50f, nx, ny, u0, u1, 1f)
        // Neon-red top rail (z = 1.50..1.65 m, kind = 0)
        emitHazardQuad(acc, x0, y0, x1, y1, 1.50f, Z_CLOSURE_WALL_MAX, nx, ny, u0, u1, 0f)
    }

    private fun emitHazardQuad(
        acc: HazardAcc, x0: Float, y0: Float, x1: Float, y1: Float,
        zMin: Float, zMax: Float, nx: Float, ny: Float, u0: Float, u1: Float, kind: Float,
    ) {
        val v0 = acc.vert(x0, y0, zMin, nx, ny, 0f, u0, zMin, kind)
        val v1 = acc.vert(x1, y1, zMin, nx, ny, 0f, u1, zMin, kind)
        val v2 = acc.vert(x1, y1, zMax, nx, ny, 0f, u1, zMax, kind)
        val v3 = acc.vert(x0, y0, zMax, nx, ny, 0f, u0, zMax, kind)
        acc.tri(v0, v1, v2); acc.tri(v0, v2, v3)
    }

    private fun emitStanchion(acc: HazardAcc, x: Float, y: Float) {
        val r = 0.08f
        val zTop = 1.68f
        val pts = arrayOf(
            floatArrayOf(x - r, y - r), floatArrayOf(x + r, y - r),
            floatArrayOf(x + r, y + r), floatArrayOf(x - r, y + r),
        )
        for (i in 0..3) {
            val a = pts[i]; val b = pts[(i + 1) % 4]
            val dx = b[0] - a[0]; val dy = b[1] - a[1]
            val l = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            emitHazardQuad(acc, a[0], a[1], b[0], b[1], 0f, zTop, dy / l, -dx / l, 0f, 0f, 3f)
        }
    }

    private fun parseCarvedDoorways(eventMapJsonText: String?, doorXY: FloatArray): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        if (eventMapJsonText != null) {
            runCatching {
                val arr = JSONObject(eventMapJsonText).optJSONArray("carvedDoorways") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val c = o.getJSONArray("centerLocal")
                    out.add(floatArrayOf(c.getDouble(0).toFloat(), c.getDouble(1).toFloat(), o.optDouble("widthM", 2.7).toFloat()))
                }
            }
        }
        if (out.isEmpty()) {
            // Last 9 segments of door_xy in floor2.bin are always the 9 carved NW conference doorways
            val total = doorXY.size / 4
            for (i in max(0, total - 9) until total) {
                val x0 = doorXY[i * 4]; val y0 = doorXY[i * 4 + 1]
                val x1 = doorXY[i * 4 + 2]; val y1 = doorXY[i * 4 + 3]
                val w = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat()
                out.add(floatArrayOf(0.5f * (x0 + x1), 0.5f * (y0 + y1), w))
            }
        }
        return out
    }

    private fun smoothRoutePolyline(pts: List<FloatArray>, dpEps: Float, filletRadius: Float): List<FloatArray> {
        if (pts.size <= 2) return pts
        val simplified = douglasPeucker(pts, dpEps)
        if (simplified.size <= 2) return simplified
        val out = ArrayList<FloatArray>(simplified.size * 4)
        out.add(simplified.first())
        for (i in 1 until simplified.size - 1) {
            val prev = simplified[i - 1]; val cur = simplified[i]; val next = simplified[i + 1]
            val v1x = prev[0] - cur[0]; val v1y = prev[1] - cur[1]
            val v2x = next[0] - cur[0]; val v2y = next[1] - cur[1]
            val l1 = hypot(v1x.toDouble(), v1y.toDouble()).toFloat()
            val l2 = hypot(v2x.toDouble(), v2y.toDouble()).toFloat()
            if (l1 < 0.05f || l2 < 0.05f) continue
            val d = minOf(filletRadius, l1 * 0.42f, l2 * 0.42f)
            val pAx = cur[0] + (v1x / l1) * d; val pAy = cur[1] + (v1y / l1) * d
            val pBx = cur[0] + (v2x / l2) * d; val pBy = cur[1] + (v2y / l2) * d
            // Quadratic Bezier corner fillet (4 smooth sub-segments)
            for (s in 0..4) {
                val t = s / 4f; val omt = 1f - t
                val bx = omt * omt * pAx + 2f * omt * t * cur[0] + t * t * pBx
                val by = omt * omt * pAy + 2f * omt * t * cur[1] + t * t * pBy
                out.add(floatArrayOf(bx, by))
            }
        }
        out.add(simplified.last())
        return out
    }

    private fun douglasPeucker(pts: List<FloatArray>, eps: Float): List<FloatArray> {
        if (pts.size <= 2) return pts
        var maxDist = 0f; var idx = 0
        val a = pts.first(); val b = pts.last()
        val dx = b[0] - a[0]; val dy = b[1] - a[1]
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        for (i in 1 until pts.size - 1) {
            val p = pts[i]
            val d = if (len < 1e-5f) hypot((p[0] - a[0]).toDouble(), (p[1] - a[1]).toDouble()).toFloat()
            else abs((p[0] - a[0]) * dy - (p[1] - a[1]) * dx) / len
            if (d > maxDist) { maxDist = d; idx = i }
        }
        return if (maxDist > eps) {
            val left = douglasPeucker(pts.subList(0, idx + 1), eps)
            val right = douglasPeucker(pts.subList(idx, pts.size), eps)
            left.dropLast(1) + right
        } else listOf(a, b)
    }

    private fun buildFlatRibbonStrip(name: String, pts: List<FloatArray>, z: Float, halfWidth: Float, param: Float): RibbonLayer {
        val acc = RibbonAcc()
        var arcU = 0f
        for (i in pts.indices) {
            if (i > 0) arcU += hypot((pts[i][0] - pts[i - 1][0]).toDouble(), (pts[i][1] - pts[i - 1][1]).toDouble()).toFloat()
            val (nx, ny) = miterNormal(pts, i)
            val lx = pts[i][0] + nx * halfWidth; val ly = pts[i][1] + ny * halfWidth
            val rx = pts[i][0] - nx * halfWidth; val ry = pts[i][1] - ny * halfWidth
            acc.vert(lx, ly, z, arcU, -1f, param)
            acc.vert(rx, ry, z, arcU, 1f, param)
            if (i > 0) {
                val base = (i - 1) * 2
                acc.tri(base, base + 1, base + 3)
                acc.tri(base, base + 3, base + 2)
            }
        }
        return acc.build(name)
    }

    private fun buildExtrudedBeveledRibbon(name: String, pts: List<FloatArray>, zBase: Float, zTop: Float, halfWidth: Float, param: Float): RibbonLayer {
        val acc = RibbonAcc()
        var arcU = 0f
        val innerHW = halfWidth * 0.88f
        for (i in pts.indices) {
            if (i > 0) arcU += hypot((pts[i][0] - pts[i - 1][0]).toDouble(), (pts[i][1] - pts[i - 1][1]).toDouble()).toFloat()
            val (nx, ny) = miterNormal(pts, i)
            val p = pts[i]
            // 4-vertex beveled profile per station: outerL(zBase), innerL(zTop), innerR(zTop), outerR(zBase)
            acc.vert(p[0] + nx * halfWidth, p[1] + ny * halfWidth, zBase, arcU, -1.0f, param)
            acc.vert(p[0] + nx * innerHW, p[1] + ny * innerHW, zTop, arcU, -0.78f, param)
            acc.vert(p[0] - nx * innerHW, p[1] - ny * innerHW, zTop, arcU, 0.78f, param)
            acc.vert(p[0] - nx * halfWidth, p[1] - ny * halfWidth, zBase, arcU, 1.0f, param)
            if (i > 0) {
                val b0 = (i - 1) * 4; val b1 = i * 4
                for (k in 0..2) {
                    acc.tri(b0 + k, b0 + k + 1, b1 + k + 1)
                    acc.tri(b0 + k, b1 + k + 1, b1 + k)
                }
            }
        }
        return acc.build(name)
    }

    private fun miterNormal(pts: List<FloatArray>, i: Int): Pair<Float, Float> {
        val prev = pts[max(0, i - 1)]
        val next = pts[min(pts.size - 1, i + 1)]
        val dx = next[0] - prev[0]; val dy = next[1] - prev[1]
        val l = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1e-5f)
        return (-dy / l) to (dx / l)
    }

    private fun aabbOverlaps(a: FloatArray, b: FloatArray): Boolean =
        a[0] <= b[2] + 0.05f && a[2] >= b[0] - 0.05f && a[1] <= b[3] + 0.05f && a[3] >= b[1] - 0.05f

    private fun pointInPolygon(x: Float, y: Float, poly: List<FloatArray>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val xi = poly[i][0]; val yi = poly[i][1]
            val xj = poly[j][0]; val yj = poly[j][1]
            if (((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { abs(it) > 1e-7f } ?: 1e-7f) + xi)) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    private fun ensureCcw(poly: List<FloatArray>): List<FloatArray> {
        var area2 = 0.0
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[(i + 1) % poly.size]
            area2 += a[0].toDouble() * b[1] - b[0].toDouble() * a[1]
        }
        return if (area2 < 0.0) poly.reversed() else poly
    }

    /** Robust ear-clipping triangulator for arbitrary simple polygons (Admin Closure polygons & masked zones). */
    fun earClipTriangulate(ccwPoly: List<FloatArray>): IntArray {
        val n = ccwPoly.size
        if (n < 3) return IntArray(0)
        val rem = MutableList(n) { it }
        val tris = ArrayList<Int>((n - 2) * 3)
        var guard = n * n + 10
        while (rem.size > 3 && guard-- > 0) {
            var clipped = false
            for (i in rem.indices) {
                val iPrev = rem[(i + rem.size - 1) % rem.size]
                val iCurr = rem[i]
                val iNext = rem[(i + 1) % rem.size]
                val a = ccwPoly[iPrev]; val b = ccwPoly[iCurr]; val c = ccwPoly[iNext]
                val cross = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
                if (cross <= 1e-6f) continue
                var containsOther = false
                for (other in rem) {
                    if (other == iPrev || other == iCurr || other == iNext) continue
                    if (pointInTri(ccwPoly[other], a, b, c)) { containsOther = true; break }
                }
                if (!containsOther) {
                    tris.add(iPrev); tris.add(iCurr); tris.add(iNext)
                    rem.removeAt(i)
                    clipped = true
                    break
                }
            }
            if (!clipped) break
        }
        if (rem.size == 3) { tris.add(rem[0]); tris.add(rem[1]); tris.add(rem[2]) }
        return tris.toIntArray()
    }

    private fun pointInTri(p: FloatArray, a: FloatArray, b: FloatArray, c: FloatArray): Boolean {
        val d1 = (p[0] - b[0]) * (a[1] - b[1]) - (a[0] - b[0]) * (p[1] - b[1])
        val d2 = (p[0] - c[0]) * (b[1] - c[1]) - (b[0] - c[0]) * (p[1] - c[1])
        val d3 = (p[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (p[1] - a[1])
        val hasNeg = (d1 < 0f) || (d2 < 0f) || (d3 < 0f)
        val hasPos = (d1 > 0f) || (d2 > 0f) || (d3 > 0f)
        return !(hasNeg && hasPos)
    }

    private fun expandAabb(aabb: FloatArray, x: Float, y: Float, z: Float) {
        if (x < aabb[0]) aabb[0] = x; if (y < aabb[1]) aabb[1] = y; if (z < aabb[2]) aabb[2] = z
        if (x > aabb[3]) aabb[3] = x; if (y > aabb[4]) aabb[4] = y; if (z > aabb[5]) aabb[5] = z
    }

    private fun rgbHex(hex: Int) = floatArrayOf(
        ((hex ushr 16) and 0xFF) / 255f,
        ((hex ushr 8) and 0xFF) / 255f,
        (hex and 0xFF) / 255f,
    )

    private fun allocFloatBuffer(size: Int): FloatBuffer =
        ByteBuffer.allocateDirect(max(4, size * 4)).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun allocIntBuffer(size: Int): IntBuffer =
        ByteBuffer.allocateDirect(max(4, size * 4)).order(ByteOrder.nativeOrder()).asIntBuffer()

    // =========================================================================
    // 12. Fast Primitive Accumulators (Zero Boxing Overhead)
    // =========================================================================

    private class MeshAcc(initialVerts: Int = 512, initialIndices: Int = 1024) {
        private var verts = FloatArray(initialVerts * MeshLayer.FLOATS_PER_VERTEX)
        private var idxs = IntArray(initialIndices)
        var vCount = 0; private set
        var iCount = 0; private set

        fun vertHex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, hex: Int, alpha: Float, ao: Float): Int =
            vertRaw(x, y, z, nx, ny, nz, ((hex ushr 16) and 0xFF) / 255f, ((hex ushr 8) and 0xFF) / 255f, (hex and 0xFF) / 255f, alpha, ao)

        fun vertRaw(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float, a: Float, ao: Float): Int {
            val need = (vCount + 1) * MeshLayer.FLOATS_PER_VERTEX
            if (need > verts.size) verts = verts.copyOf(max(need, verts.size * 2))
            val o = vCount * MeshLayer.FLOATS_PER_VERTEX
            verts[o] = x; verts[o + 1] = y; verts[o + 2] = z
            verts[o + 3] = nx; verts[o + 4] = ny; verts[o + 5] = nz
            verts[o + 6] = r; verts[o + 7] = g; verts[o + 8] = b; verts[o + 9] = a
            verts[o + 10] = ao
            return vCount++
        }

        fun tri(a: Int, b: Int, c: Int) {
            if (iCount + 3 > idxs.size) idxs = idxs.copyOf(max(iCount + 3, idxs.size * 2))
            idxs[iCount++] = a; idxs[iCount++] = b; idxs[iCount++] = c
        }

        fun build(name: String, topZ: Float, rimRgb: FloatArray, transparent: Boolean = false, suppressKey: String = name): MeshLayer {
            val vb = allocFloatBuffer(vCount * MeshLayer.FLOATS_PER_VERTEX).apply { put(verts, 0, vCount * MeshLayer.FLOATS_PER_VERTEX); position(0) }
            val ib = allocIntBuffer(iCount).apply { put(idxs, 0, iCount); position(0) }
            return MeshLayer(name, vb, ib, vCount, iCount, topZ, rimRgb, transparent, suppressKey)
        }
    }

    private class RibbonAcc(initialVerts: Int = 256, initialIndices: Int = 512) {
        private var verts = FloatArray(initialVerts * RibbonLayer.FLOATS_PER_VERTEX)
        private var idxs = IntArray(initialIndices)
        var vCount = 0; private set
        var iCount = 0; private set

        fun vert(x: Float, y: Float, z: Float, u: Float, v: Float, param: Float): Int {
            val need = (vCount + 1) * RibbonLayer.FLOATS_PER_VERTEX
            if (need > verts.size) verts = verts.copyOf(max(need, verts.size * 2))
            val o = vCount * RibbonLayer.FLOATS_PER_VERTEX
            verts[o] = x; verts[o + 1] = y; verts[o + 2] = z
            verts[o + 3] = u; verts[o + 4] = v; verts[o + 5] = param
            return vCount++
        }

        fun tri(a: Int, b: Int, c: Int) {
            if (iCount + 3 > idxs.size) idxs = idxs.copyOf(max(iCount + 3, idxs.size * 2))
            idxs[iCount++] = a; idxs[iCount++] = b; idxs[iCount++] = c
        }

        fun build(name: String): RibbonLayer {
            val vb = allocFloatBuffer(vCount * RibbonLayer.FLOATS_PER_VERTEX).apply { put(verts, 0, vCount * RibbonLayer.FLOATS_PER_VERTEX); position(0) }
            val ib = allocIntBuffer(iCount).apply { put(idxs, 0, iCount); position(0) }
            return RibbonLayer(name, vb, ib, vCount, iCount)
        }
    }

    private class HazardAcc(initialVerts: Int = 256, initialIndices: Int = 512) {
        private var verts = FloatArray(initialVerts * HazardLayer.FLOATS_PER_VERTEX)
        private var idxs = IntArray(initialIndices)
        var vCount = 0; private set
        var iCount = 0; private set

        fun vert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, kind: Float): Int {
            val need = (vCount + 1) * HazardLayer.FLOATS_PER_VERTEX
            if (need > verts.size) verts = verts.copyOf(max(need, verts.size * 2))
            val o = vCount * HazardLayer.FLOATS_PER_VERTEX
            verts[o] = x; verts[o + 1] = y; verts[o + 2] = z
            verts[o + 3] = nx; verts[o + 4] = ny; verts[o + 5] = nz
            verts[o + 6] = u; verts[o + 7] = v; verts[o + 8] = kind
            return vCount++
        }

        fun tri(a: Int, b: Int, c: Int) {
            if (iCount + 3 > idxs.size) idxs = idxs.copyOf(max(iCount + 3, idxs.size * 2))
            idxs[iCount++] = a; idxs[iCount++] = b; idxs[iCount++] = c
        }

        fun build(badges: List<PoiBadge3D>): HazardLayer {
            val vb = allocFloatBuffer(vCount * HazardLayer.FLOATS_PER_VERTEX).apply { put(verts, 0, vCount * HazardLayer.FLOATS_PER_VERTEX); position(0) }
            val ib = allocIntBuffer(iCount).apply { put(idxs, 0, iCount); position(0) }
            return HazardLayer(vb, ib, vCount, iCount, badges)
        }
    }
}
