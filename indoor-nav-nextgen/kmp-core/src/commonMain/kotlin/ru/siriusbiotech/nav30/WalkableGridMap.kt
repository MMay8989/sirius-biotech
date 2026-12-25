package ru.siriusbiotech.nav30

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 2D point in metres (either local center-relative or absolute plan coordinates).
 */
data class Point2D(
    val x: Double,
    val y: Double,
)

/**
 * Grid specification from `meta.json` / `places.json`.
 *
 * Coordinate convention:
 * - `col = floor((xAbs - x0) / res)`
 * - `row = floor((y1 - yAbs) / res)`
 * - `xAbs(col) = x0 + (col + 0.5) * res`
 * - `yAbs(row) = y1 - (row + 0.5) * res`
 */
data class GridSpec(
    val x0: Double,
    val y1: Double,
    val res: Double,
    val cols: Int,
    val rows: Int,
) {
    val invRes: Double = 1.0 / res
}

/**
 * Affine mapping `[xAbs, yAbs, 1] @ M = [lonDeg, latDeg]` from `meta.json` `geo.plan_to_lonlat`.
 *
 * Used to compute the exact per-site true-north plan azimuth instead of hardcoding `-81°`
 * (which caused a 66°–71° heading bug on Rekordov 15 in `mv`).
 */
data class GeoAffine(
    val m00: Double,
    val m01: Double,
    val m10: Double,
    val m11: Double,
    val m20: Double,
    val m21: Double,
) {
    /**
     * Plan `+y` azimuth clockwise from True North (radians, `(-pi, pi]`).
     *
     * For Sirius Floor 2: `+y` maps to `(dEast ≈ +1.0038, dNorth ≈ -0.0136) m/m`,
     * so `planYAzimuthCwFromTrueNorthRad ≈ +90.78°` (`northHeading ≈ -90.78°`).
     */
    val planYAzimuthCwFromTrueNorthRad: Double by lazy {
        val latRad = m21 * PI / 180.0
        val metersPerDegLat = 111_132.92
        val metersPerDegLon = 111_412.84 * cos(latRad)
        val dEastPerPlanY = m10 * metersPerDegLon
        val dNorthPerPlanY = m11 * metersPerDegLat
        atan2(dEastPerPlanY, dNorthPerPlanY)
    }

    /**
     * Exact rotation offset `Δ` such that `thetaPlan = wrap(psiMag + Δ)`, where `psiMag`
     * is magnetic yaw CW from Magnetic North and `thetaPlan` is Plan heading CW from Plan `+y`.
     *
     * `Δ = declinationRad - planYAzimuthCwFromTrueNorthRad`.
     * For Sirius (`declinationDeg = +7.5°` East, `planYAzimuth ≈ +90.78°`): `Δ ≈ -83.28°`.
     */
    fun magToPlanOffsetRad(magneticDeclinationDeg: Double = 7.5): Double {
        val declRad = magneticDeclinationDeg * PI / 180.0
        return wrapAngleRad(declRad - planYAzimuthCwFromTrueNorthRad)
    }
}

/**
 * Exact mapped doorway from `places.json` (`doors[]`), stored in absolute plan metres.
 */
data class DoorwayAnchor(
    val id: Int,
    val floor: Int,
    val xAbs: Double,
    val yAbs: Double,
    val widthM: Double,
    val roomIds: IntArray,
) {
    fun connectsRoom(roomId: Int): Boolean {
        for (r in roomIds) {
            if (r == roomId) return true
        }
        return false
    }

    fun connectsPair(roomA: Int, roomB: Int): Boolean {
        if (roomA == roomB) return false
        return connectsRoom(roomA) && connectsRoom(roomB)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DoorwayAnchor) return false
        return id == other.id && floor == other.floor && xAbs == other.xAbs &&
            yAbs == other.yAbs && widthM == other.widthM && roomIds.contentEquals(other.roomIds)
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + floor
        result = 31 * result + xAbs.hashCode()
        result = 31 * result + yAbs.hashCode()
        result = 31 * result + widthM.hashCode()
        result = 31 * result + roomIds.contentHashCode()
        return result
    }
}

/**
 * Result of querying the nearest mapped doorway around a room transition.
 */
data class DoorwayMatch(
    val door: DoorwayAnchor,
    val distanceM: Double,
    val exactRoomPairMatch: Boolean,
)

/**
 * Escalator or vertical connector anchor from `meta.json` (`conns[]`) / `places.json` (`conn[]`).
 * Stored in absolute plan metres.
 */
data class EscalatorAnchor(
    val id: Int,
    val name: String,
    val kind: String,
    val floor: Int,
    val xAbs: Double,
    val yAbs: Double,
    val bboxMinX: Double = xAbs - 4.0,
    val bboxMinY: Double = yAbs - 4.0,
    val bboxMaxX: Double = xAbs + 4.0,
    val bboxMaxY: Double = yAbs + 4.0,
)

/**
 * Optional soft obstacle polygon (e.g., Floor-2 exhibitor booths `Стенд 9..31` from `event-map.json`).
 */
data class BoothObstacle(
    val id: String,
    val name: String,
    val roomId: Int,
    val polygonAbs: List<Point2D>,
)

/**
 * Organizer-managed dynamic closure matching `/api/v1/map/config` (`ServerClosure`).
 *
 * When [coordinatesAreLocal] is `true` (default, matching `/api/v1/map/config`), coordinates are
 * automatically shifted by `WalkableGridMap.centerX/centerY` (`+[200.0, 110.0]`) into absolute plan metres.
 */
data class AdminClosure(
    val id: String,
    val title: String = "",
    val reason: String = "",
    val floor: Int = 2,
    val kind: String = "circle", // "circle" or "polygon"
    val x: Double? = null,
    val y: Double? = null,
    val radiusM: Double = 4.0,
    val polygon: List<Point2D> = emptyList(),
    val active: Boolean = true,
    val coordinatesAreLocal: Boolean = true,
)

/**
 * Organizer-managed masked/restricted zone polygon matching `/api/v1/map/config` (`ServerMaskedZone`).
 */
data class MaskedZone(
    val id: String,
    val label: String = "",
    val floor: Int = 2,
    val polygon: List<Point2D>,
    val active: Boolean = true,
    val coordinatesAreLocal: Boolean = true,
)

/**
 * Local corridor dominant-axis field value derived from the EDT gradient structure tensor.
 *
 * - [tangentRad]: undirected corridor tangent heading in `[0, pi)`, measured CW from Plan `+y`
 *   (same convention as particle heading `theta`, modulo `pi`).
 * - [coherence]: width-gated corridor anisotropy strength in `[0, 1]`. Approaches `1` inside narrow
 *   straight corridors and along the Curved Arc Atrium; smoothly drops to `0` at 4-way intersections
 *   and inside wide open halls (`Atom`, `Plenary`, `Zima`).
 */
data class CorridorFieldSample(
    val tangentRad: Double,
    val coherence: Double,
)

/**
 * Pure Kotlin Multiplatform walkable floorplan spatial index for `nav2.u16` + `meta.json` + Admin closures.
 *
 * Key properties:
 * 1. **Tight cropped ROI** (`8`-cell padding around walkable cells -> `1010 × 926` on Sirius Floor 2,
 *    6.1× less RAM than full `2334 × 2467` raster).
 * 2. **O(1) walkability, room ID, distance-to-wall EDT, and corridor-axis field lookups**.
 * 3. **Exact 4-connected supercover Amanatides-Woo / Bresenham DDA raycasting** (`crossesWall` /
 *    `supercoverPassable`) that blocks tunneling through all `1,153` single-cell `0.30 m` walls
 *    and prevents diagonal squeezing across all `50` corner pinches in `nav2.u16`.
 * 4. **Dynamic Admin Closures & Masked Zones** with atomic double-buffer swap and fast EDT/corridor rebuild.
 */
class WalkableGridMap private constructor(
    val title: String,
    val floorNumber: Int,
    val floorElevationM: Double,
    val centerX: Double,
    val centerY: Double,
    val grid: GridSpec,
    val geo: GeoAffine?,
    val roiColMin: Int,
    val roiRowMin: Int,
    val roiCols: Int,
    val roiRows: Int,
    private val staticRoomIds: IntArray,
    val staticWalkableCellCount: Int,
    val doorways: List<DoorwayAnchor>,
    val escalators: List<EscalatorAnchor>,
    val booths: List<BoothObstacle>,
) {
    private val roiSize: Int = roiCols * roiRows

    // Packed bitset for optional soft exhibitor booth obstacles (static from event-map.json).
    private val boothMask: LongArray = LongArray((roiSize + 63) ushr 6)
    val hasBoothLayer: Boolean

    // Atomically swapped immutable spatial snapshot rebuilt on every AdminClosure / MaskedZone update.
    private class DynamicSpatialState(
        val closureMask: LongArray,
        val activeClosureCount: Int,
        val blockedWalkableCells: Int,
        val edtMetres: FloatArray,
        val corridorTangentRad: FloatArray,
        val corridorCoherence: FloatArray,
    )

    @kotlin.concurrent.Volatile
    private var dynamicState: DynamicSpatialState

    // 5 m spatial hash over doorways for O(1) room-transition lookups.
    private val doorHashCellSize = 5.0
    private val doorHash: Map<Long, List<DoorwayAnchor>>

    init {
        var anyBooth = false
        for (booth in booths) {
            if (booth.polygonAbs.size >= 3) {
                rasterizePolygonAbs(booth.polygonAbs, dilateCells = 0, targetMask = boothMask)
                anyBooth = true
            }
        }
        hasBoothLayer = anyBooth

        // Build doorway spatial hash (index each door into its 3×3 neighborhood of 5 m cells).
        val buckets = HashMap<Long, MutableList<DoorwayAnchor>>()
        for (door in doorways) {
            val gx = floor(door.xAbs / doorHashCellSize).toInt()
            val gy = floor(door.yAbs / doorHashCellSize).toInt()
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val key = packCellKey(gx + dx, gy + dy)
                    buckets.getOrPut(key) { ArrayList(2) }.add(door)
                }
            }
        }
        doorHash = buckets

        // Initial dynamic state with no closures (call applyAdminClosures if initial closures exist).
        dynamicState = buildSpatialState(
            closureMask = LongArray((roiSize + 63) ushr 6),
            activeClosureCount = 0,
        )
    }

    /** Exact plan `+y` azimuth CW from True North (radians), or `+90.78°` fallback for Sirius Floor 2. */
    val planNorthAzimuthRad: Double
        get() = geo?.planYAzimuthCwFromTrueNorthRad ?: (90.78 * PI / 180.0)

    /** Offset `Δ` mapping magnetic yaw CW from Magnetic North into Plan heading CW from Plan `+y`. */
    fun magToPlanOffsetRad(magneticDeclinationDeg: Double = 7.5): Double {
        return geo?.magToPlanOffsetRad(magneticDeclinationDeg)
            ?: wrapAngleRad((magneticDeclinationDeg - 90.78) * PI / 180.0)
    }

    /** Converts center-local coordinates (`meta.json`, `event-map.json`, `/api/v1/map/config`) to absolute plan metres. */
    fun localToAbs(xLocal: Double, yLocal: Double): Point2D = Point2D(xLocal + centerX, yLocal + centerY)

    /** Converts absolute plan metres (`nav2.u16`, `places.json`, RBPF state) to center-local coordinates. */
    fun absToLocal(xAbs: Double, yAbs: Double): Point2D = Point2D(xAbs - centerX, yAbs - centerY)

    /** Converts absolute plan metres to ROI-relative cell column. */
    fun absXToRoiCol(xAbs: Double): Int = floor((xAbs - grid.x0) * grid.invRes).toInt() - roiColMin

    /** Converts absolute plan metres to ROI-relative cell row. */
    fun absYToRoiRow(yAbs: Double): Int = floor((grid.y1 - yAbs) * grid.invRes).toInt() - roiRowMin

    /** Converts ROI-relative cell column center to absolute plan X (metres). */
    fun roiColToAbsX(roiCol: Int): Double = grid.x0 + (roiCol + roiColMin + 0.5) * grid.res

    /** Converts ROI-relative cell row center to absolute plan Y (metres). */
    fun roiRowToAbsY(roiRow: Int): Double = grid.y1 - (roiRow + roiRowMin + 0.5) * grid.res

    /** Number of currently active Admin Closures + Masked Zones applied to this map. */
    val activeClosureCount: Int
        get() = dynamicState.activeClosureCount

    /** Number of statically walkable cells currently blocked by Admin Closures / Masked Zones. */
    val blockedWalkableCellCount: Int
        get() = dynamicState.blockedWalkableCells

    /**
     * Atomically applies a new set of Admin Closures and Masked Zones from `/api/v1/map/config`,
     * rebuilding the dynamic closure mask, 2D EDT, and corridor structure-tensor field and
     * swapping the snapshot atomically.
     */
    fun applyAdminClosures(
        closures: List<AdminClosure>,
        maskedZones: List<MaskedZone> = emptyList(),
    ) {
        val mask = LongArray((roiSize + 63) ushr 6)
        var count = 0

        for (cl in closures) {
            if (!cl.active || cl.floor != floorNumber) continue
            val kindNorm = cl.kind.trim().lowercase()
            if (kindNorm == "polygon" && cl.polygon.size >= 3) {
                val absPoly = if (cl.coordinatesAreLocal) {
                    cl.polygon.map { Point2D(it.x + centerX, it.y + centerY) }
                } else {
                    cl.polygon
                }
                // 1-cell (0.30 m) safety dilation matching nav30min_engine_spec §1.4
                rasterizePolygonAbs(absPoly, dilateCells = 1, targetMask = mask)
                count++
            } else if (cl.x != null && cl.y != null && cl.x.isFinite() && cl.y.isFinite()) {
                val ax = if (cl.coordinatesAreLocal) cl.x + centerX else cl.x
                val ay = if (cl.coordinatesAreLocal) cl.y + centerY else cl.y
                val rM = cl.radiusM.coerceIn(0.3, 60.0)
                rasterizeCircleAbs(ax, ay, rM, targetMask = mask)
                count++
            }
        }

        for (mz in maskedZones) {
            if (!mz.active || mz.floor != floorNumber || mz.polygon.size < 3) continue
            val absPoly = if (mz.coordinatesAreLocal) {
                mz.polygon.map { Point2D(it.x + centerX, it.y + centerY) }
            } else {
                mz.polygon
            }
            rasterizePolygonAbs(absPoly, dilateCells = 1, targetMask = mask)
            count++
        }

        dynamicState = buildSpatialState(closureMask = mask, activeClosureCount = count)
    }

    /** O(1) passability check in ROI cell coordinates (respects static `nav2.u16` AND dynamic Admin Closures). */
    fun isPassableCell(roiRow: Int, roiCol: Int): Boolean {
        if (roiRow < 0 || roiRow >= roiRows || roiCol < 0 || roiCol >= roiCols) return false
        val idx = roiRow * roiCols + roiCol
        if (staticRoomIds[idx] == 0) return false
        return !getBit(dynamicState.closureMask, idx)
    }

    /** O(1) walkability check in absolute plan metres (respects static walls AND active Admin Closures). */
    fun isWalkable(xAbs: Double, yAbs: Double): Boolean {
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        return isPassableCell(r, c)
    }

    /** O(1) static walkability check ignoring dynamic Admin Closures. */
    fun isStaticWalkable(xAbs: Double, yAbs: Double): Boolean {
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        if (r < 0 || r >= roiRows || c < 0 || c >= roiCols) return false
        return staticRoomIds[r * roiCols + c] != 0
    }

    /** O(1) check whether an absolute coordinate is specifically blocked by an active Admin Closure / Masked Zone. */
    fun isBlockedByAdminClosure(xAbs: Double, yAbs: Double): Boolean {
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        if (r < 0 || r >= roiRows || c < 0 || c >= roiCols) return false
        val idx = r * roiCols + c
        return staticRoomIds[idx] != 0 && getBit(dynamicState.closureMask, idx)
    }

    /** O(1) soft-obstacle check for exhibitor booths (`event-map.json`). */
    fun isInBooth(xAbs: Double, yAbs: Double): Boolean {
        if (!hasBoothLayer) return false
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        if (r < 0 || r >= roiRows || c < 0 || c >= roiCols) return false
        return getBit(boothMask, r * roiCols + c)
    }

    /** O(1) `nav2.u16` room ID lookup at `(xAbs, yAbs)` (`0` if wall, out-of-bounds, or blocked by closure). */
    fun roomIdAt(xAbs: Double, yAbs: Double): Int {
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        if (r < 0 || r >= roiRows || c < 0 || c >= roiCols) return 0
        val idx = r * roiCols + c
        if (getBit(dynamicState.closureMask, idx)) return 0
        return staticRoomIds[idx]
    }

    /** O(1) Euclidean Distance Transform lookup: metres to nearest wall or active Admin Closure (`0.0` if impassable). */
    fun distanceToWall(xAbs: Double, yAbs: Double): Double {
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        if (r < 0 || r >= roiRows || c < 0 || c >= roiCols) return 0.0
        return dynamicState.edtMetres[r * roiCols + c].toDouble()
    }

    /** O(1) corridor dominant-axis lookup `(tangentRad ∈ [0, π), coherence ∈ [0, 1])`. */
    fun corridorFieldAt(xAbs: Double, yAbs: Double): CorridorFieldSample {
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        if (r < 0 || r >= roiRows || c < 0 || c >= roiCols) {
            return CorridorFieldSample(0.0, 0.0)
        }
        val st = dynamicState
        val idx = r * roiCols + c
        return CorridorFieldSample(
            tangentRad = st.corridorTangentRad[idx].toDouble(),
            coherence = st.corridorCoherence[idx].toDouble(),
        )
    }

    /**
     * Zero-allocation O(1) corridor dominant-axis lookup writing `[tangentRad, coherence]`
     * into [out] (length >= 2). Returns `false` if out-of-bounds.
     */
    fun corridorFieldInto(xAbs: Double, yAbs: Double, out: DoubleArray): Boolean {
        val c = absXToRoiCol(xAbs)
        val r = absYToRoiRow(yAbs)
        if (r < 0 || r >= roiRows || c < 0 || c >= roiCols) {
            out[0] = 0.0
            out[1] = 0.0
            return false
        }
        val st = dynamicState
        val idx = r * roiCols + c
        out[0] = st.corridorTangentRad[idx].toDouble()
        out[1] = st.corridorCoherence[idx].toDouble()
        return true
    }

    /**
     * Exact 4-connected supercover Amanatides-Woo / Bresenham DDA line-of-sight predicate.
     *
     * Returns `true` if and only if the segment `(x0, y0) -> (x1, y1)` stays 100% inside
     * passable space (static `nav2.u16` AND not inside any active Admin Closure / Masked Zone),
     * with zero tunneling across `0.30 m` single-cell walls and zero diagonal corner-pinch squeezing.
     */
    fun supercoverPassable(x0: Double, y0: Double, x1: Double, y1: Double): Boolean {
        val st = dynamicState
        val closureMask = st.closureMask

        val fx0 = (x0 - grid.x0) * grid.invRes - roiColMin
        val fy0 = (grid.y1 - y0) * grid.invRes - roiRowMin
        val fx1 = (x1 - grid.x0) * grid.invRes - roiColMin
        val fy1 = (grid.y1 - y1) * grid.invRes - roiRowMin

        var c = floor(fx0).toInt()
        var r = floor(fy0).toInt()
        val cEnd = floor(fx1).toInt()
        val rEnd = floor(fy1).toInt()

        if (!isPassableFast(r, c, closureMask) || !isPassableFast(rEnd, cEnd, closureMask)) {
            return false
        }
        if (c == cEnd && r == rEnd) return true

        val dx = fx1 - fx0
        val dy = fy1 - fy0
        val stepC = if (dx >= 0.0) 1 else -1
        val stepR = if (dy >= 0.0) 1 else -1
        val tDeltaC = if (dx == 0.0) Double.POSITIVE_INFINITY else abs(1.0 / dx)
        val tDeltaR = if (dy == 0.0) Double.POSITIVE_INFINITY else abs(1.0 / dy)
        var tMaxC = if (dx == 0.0) {
            Double.POSITIVE_INFINITY
        } else {
            (if (stepC > 0) (c + 1.0 - fx0) else (fx0 - c)) * tDeltaC
        }
        var tMaxR = if (dy == 0.0) {
            Double.POSITIVE_INFINITY
        } else {
            (if (stepR > 0) (r + 1.0 - fy0) else (fy0 - r)) * tDeltaR
        }

        // Supercover corner-pinch guard: whenever the ray hits a grid vertex (|tMaxC - tMaxR| < eps)
        // OR transitions both axes within an infinitesimal corner, BOTH orthogonal bridge cells must
        // be passable so particles cannot squeeze diagonally through 50 corner pinches in nav2.u16.
        val maxSteps = abs(cEnd - c) + abs(rEnd - r) + 4
        var steps = 0
        while ((c != cEnd || r != rEnd) && steps < maxSteps) {
            steps++
            if (abs(tMaxC - tMaxR) < 1e-9) {
                val nc = c + stepC
                val nr = r + stepR
                if (!isPassableFast(r, nc, closureMask) ||
                    !isPassableFast(nr, c, closureMask) ||
                    !isPassableFast(nr, nc, closureMask)
                ) {
                    return false
                }
                c = nc
                r = nr
                tMaxC += tDeltaC
                tMaxR += tDeltaR
            } else if (tMaxC < tMaxR) {
                c += stepC
                tMaxC += tDeltaC
                if (!isPassableFast(r, c, closureMask)) return false
            } else {
                r += stepR
                tMaxR += tDeltaR
                if (!isPassableFast(r, c, closureMask)) return false
            }
        }
        return c == cEnd && r == rEnd
    }

    /**
     * Fast wall-crossing raycast: returns `true` if segment `(x0, y0) -> (x1, y1)` hits any wall,
     * out-of-bounds cell, diagonal corner pinch, or active Admin Closure.
     */
    fun crossesWall(x0: Double, y0: Double, x1: Double, y1: Double): Boolean =
        !supercoverPassable(x0, y0, x1, y1)

    /**
     * Soft-obstacle check: returns `true` if segment `(x0, y0) -> (x1, y1)` enters an exhibitor booth polygon.
     */
    fun crossesBooth(x0: Double, y0: Double, x1: Double, y1: Double): Boolean {
        if (!hasBoothLayer) return false
        val fx0 = (x0 - grid.x0) * grid.invRes - roiColMin
        val fy0 = (grid.y1 - y0) * grid.invRes - roiRowMin
        val fx1 = (x1 - grid.x0) * grid.invRes - roiColMin
        val fy1 = (grid.y1 - y1) * grid.invRes - roiRowMin

        var c = floor(fx0).toInt()
        var r = floor(fy0).toInt()
        val cEnd = floor(fx1).toInt()
        val rEnd = floor(fy1).toInt()

        if (isBoothCell(r, c) || isBoothCell(rEnd, cEnd)) return true
        if (c == cEnd && r == rEnd) return false

        val dx = fx1 - fx0
        val dy = fy1 - fy0
        val stepC = if (dx >= 0.0) 1 else -1
        val stepR = if (dy >= 0.0) 1 else -1
        val tDeltaC = if (dx == 0.0) Double.POSITIVE_INFINITY else abs(1.0 / dx)
        val tDeltaR = if (dy == 0.0) Double.POSITIVE_INFINITY else abs(1.0 / dy)
        var tMaxC = if (dx == 0.0) Double.POSITIVE_INFINITY else (if (stepC > 0) (c + 1.0 - fx0) else (fx0 - c)) * tDeltaC
        var tMaxR = if (dy == 0.0) Double.POSITIVE_INFINITY else (if (stepR > 0) (r + 1.0 - fy0) else (fy0 - r)) * tDeltaR

        val maxSteps = abs(cEnd - c) + abs(rEnd - r) + 4
        var steps = 0
        while ((c != cEnd || r != rEnd) && steps < maxSteps) {
            steps++
            if (tMaxC < tMaxR) {
                c += stepC
                tMaxC += tDeltaC
            } else {
                r += stepR
                tMaxR += tDeltaR
            }
            if (isBoothCell(r, c)) return true
        }
        return false
    }

    /**
     * Counts distinct wall-crossing transitions (`passable -> wall`) along segment `(x0, y0) -> (x1, y1)`.
     * Used by IEEE 802.11mc RTT NLOS widening and AP log-distance wall attenuation models.
     */
    fun countWallCrossings(x0: Double, y0: Double, x1: Double, y1: Double): Int {
        val fx0 = (x0 - grid.x0) * grid.invRes - roiColMin
        val fy0 = (grid.y1 - y0) * grid.invRes - roiRowMin
        val fx1 = (x1 - grid.x0) * grid.invRes - roiColMin
        val fy1 = (grid.y1 - y1) * grid.invRes - roiRowMin

        var c = floor(fx0).toInt()
        var r = floor(fy0).toInt()
        val cEnd = floor(fx1).toInt()
        val rEnd = floor(fy1).toInt()

        val dx = fx1 - fx0
        val dy = fy1 - fy0
        val stepC = if (dx >= 0.0) 1 else -1
        val stepR = if (dy >= 0.0) 1 else -1
        val tDeltaC = if (dx == 0.0) Double.POSITIVE_INFINITY else abs(1.0 / dx)
        val tDeltaR = if (dy == 0.0) Double.POSITIVE_INFINITY else abs(1.0 / dy)
        var tMaxC = if (dx == 0.0) Double.POSITIVE_INFINITY else (if (stepC > 0) (c + 1.0 - fx0) else (fx0 - c)) * tDeltaC
        var tMaxR = if (dy == 0.0) Double.POSITIVE_INFINITY else (if (stepR > 0) (r + 1.0 - fy0) else (fy0 - r)) * tDeltaR

        var prevWalkable = isStaticCellWalkable(r, c)
        var crossings = 0
        val maxSteps = abs(cEnd - c) + abs(rEnd - r) + 4
        var steps = 0
        while ((c != cEnd || r != rEnd) && steps < maxSteps) {
            steps++
            if (tMaxC < tMaxR) {
                c += stepC
                tMaxC += tDeltaC
            } else {
                r += stepR
                tMaxR += tDeltaR
            }
            val nowWalkable = isStaticCellWalkable(r, c)
            if (prevWalkable && !nowWalkable) {
                crossings++
            }
            prevWalkable = nowWalkable
        }
        return crossings
    }

    /**
     * Finds the nearest passable cell center within [maxRadiusM] of `(xAbs, yAbs)` using
     * expanding square rings (respects both static `nav2.u16` walls and active Admin Closures).
     */
    fun nearestWalkable(xAbs: Double, yAbs: Double, maxRadiusM: Double = 6.0): Point2D? {
        if (isWalkable(xAbs, yAbs)) return Point2D(xAbs, yAbs)
        val st = dynamicState
        val closureMask = st.closureMask
        val c0 = absXToRoiCol(xAbs)
        val r0 = absYToRoiRow(yAbs)
        val maxRadCells = (maxRadiusM * grid.invRes).toInt().coerceAtLeast(1)
        val maxDistSq = maxRadiusM * maxRadiusM

        var bestDistSq = Double.POSITIVE_INFINITY
        var bestX = Double.NaN
        var bestY = Double.NaN

        for (rad in 1..maxRadCells) {
            val minPossibleDist = (rad - 1).coerceAtLeast(0) * grid.res
            if (minPossibleDist * minPossibleDist > bestDistSq) break

            val rMin = (r0 - rad).coerceAtLeast(0)
            val rMax = (r0 + rad).coerceAtMost(roiRows - 1)
            val cMin = (c0 - rad).coerceAtLeast(0)
            val cMax = (c0 + rad).coerceAtMost(roiCols - 1)

            // Top and bottom edges of ring
            for (c in cMin..cMax) {
                if (r0 - rad in 0 until roiRows && isPassableFast(r0 - rad, c, closureMask)) {
                    val px = roiColToAbsX(c)
                    val py = roiRowToAbsY(r0 - rad)
                    val d2 = (px - xAbs) * (px - xAbs) + (py - yAbs) * (py - yAbs)
                    if (d2 <= maxDistSq && d2 < bestDistSq) {
                        bestDistSq = d2; bestX = px; bestY = py
                    }
                }
                if (r0 + rad in 0 until roiRows && isPassableFast(r0 + rad, c, closureMask)) {
                    val px = roiColToAbsX(c)
                    val py = roiRowToAbsY(r0 + rad)
                    val d2 = (px - xAbs) * (px - xAbs) + (py - yAbs) * (py - yAbs)
                    if (d2 <= maxDistSq && d2 < bestDistSq) {
                        bestDistSq = d2; bestX = px; bestY = py
                    }
                }
            }
            // Left and right edges of ring
            for (r in (rMin + 1) until rMax) {
                if (c0 - rad in 0 until roiCols && isPassableFast(r, c0 - rad, closureMask)) {
                    val px = roiColToAbsX(c0 - rad)
                    val py = roiRowToAbsY(r)
                    val d2 = (px - xAbs) * (px - xAbs) + (py - yAbs) * (py - yAbs)
                    if (d2 <= maxDistSq && d2 < bestDistSq) {
                        bestDistSq = d2; bestX = px; bestY = py
                    }
                }
                if (c0 + rad in 0 until roiCols && isPassableFast(r, c0 + rad, closureMask)) {
                    val px = roiColToAbsX(c0 + rad)
                    val py = roiRowToAbsY(r)
                    val d2 = (px - xAbs) * (px - xAbs) + (py - yAbs) * (py - yAbs)
                    if (d2 <= maxDistSq && d2 < bestDistSq) {
                        bestDistSq = d2; bestX = px; bestY = py
                    }
                }
            }
        }
        return if (bestX.isFinite()) Point2D(bestX, bestY) else null
    }

    /**
     * Bounded local walkable shortest-path step from `(x0, y0)` around concave pillars/escalator
     * islands toward `(xGoal, yGoal)`, returning a guaranteed wall-free point within [maxStepM]
     * of `(x0, y0)` that advances around the obstacle. Returns `null` if unreachable within
     * [maxSearchRadiusM].
     */
    fun stepAroundObstacle(
        x0: Double,
        y0: Double,
        xGoal: Double,
        yGoal: Double,
        maxStepM: Double,
        maxSearchRadiusM: Double = 22.0,
    ): Point2D? {
        if (!supercoverPassable(x0, y0, xGoal, yGoal)) {
            val st = dynamicState
            val closureMask = st.closureMask
            val sc = absXToRoiCol(x0)
            val sr = absYToRoiRow(y0)
            val gc = absXToRoiCol(xGoal)
            val gr = absYToRoiRow(yGoal)
            if (!isPassableFast(sr, sc, closureMask) || !isPassableFast(gr, gc, closureMask)) return null

            val pad = (maxSearchRadiusM * grid.invRes).toInt().coerceAtLeast(10)
            val cMin = (min(sc, gc) - pad).coerceAtLeast(0)
            val cMax = (max(sc, gc) + pad).coerceAtMost(roiCols - 1)
            val rMin = (min(sr, gr) - pad).coerceAtLeast(0)
            val rMax = (max(sr, gr) + pad).coerceAtMost(roiRows - 1)
            val w = cMax - cMin + 1
            val h = rMax - rMin + 1
            val boxSize = w * h
            if (boxSize <= 0 || boxSize > 65_536) return null

            val parent = IntArray(boxSize) { -1 }
            val queue = IntArray(boxSize)
            var qHead = 0
            var qTail = 0
            val startLocal = (sr - rMin) * w + (sc - cMin)
            val goalLocal = (gr - rMin) * w + (gc - cMin)
            parent[startLocal] = startLocal
            queue[qTail++] = startLocal

            var found = false
            while (qHead < qTail) {
                val cur = queue[qHead++]
                if (cur == goalLocal) {
                    found = true
                    break
                }
                val lr = cur / w
                val lc = cur % w
                val rr = rMin + lr
                val rc = cMin + lc
                // 4-connected neighbors guarantee supercover passability!
                if (lr > 0) {
                    val ni = cur - w
                    if (parent[ni] == -1 && isPassableFast(rr - 1, rc, closureMask)) {
                        parent[ni] = cur; queue[qTail++] = ni
                    }
                }
                if (lr + 1 < h) {
                    val ni = cur + w
                    if (parent[ni] == -1 && isPassableFast(rr + 1, rc, closureMask)) {
                        parent[ni] = cur; queue[qTail++] = ni
                    }
                }
                if (lc > 0) {
                    val ni = cur - 1
                    if (parent[ni] == -1 && isPassableFast(rr, rc - 1, closureMask)) {
                        parent[ni] = cur; queue[qTail++] = ni
                    }
                }
                if (lc + 1 < w) {
                    val ni = cur + 1
                    if (parent[ni] == -1 && isPassableFast(rr, rc + 1, closureMask)) {
                        parent[ni] = cur; queue[qTail++] = ni
                    }
                }
            }
            if (!found) return null

            // Backtrack from goal -> start, keeping the furthest node along the path that is
            // both <= maxStepM from (x0, y0) AND directly supercoverPassable from (x0, y0)!
            var cur = goalLocal
            var bestPt: Point2D? = null
            var bestPathProgress = -1
            var stepsFromGoal = 0
            while (cur != startLocal) {
                val lr = cur / w
                val lc = cur % w
                val px = roiColToAbsX(cMin + lc)
                val py = roiRowToAbsY(rMin + lr)
                if (hypot(px - x0, py - y0) <= maxStepM && supercoverPassable(x0, y0, px, py)) {
                    // Since we iterate goal -> start, the FIRST node matching this is furthest along path!
                    bestPt = Point2D(px, py)
                    bestPathProgress = stepsFromGoal
                    break
                }
                cur = parent[cur]
                stepsFromGoal++
            }
            if (bestPt != null && bestPathProgress >= 0) return bestPt
            return null
        }
        return Point2D(xGoal, yGoal)
    }

    /**
     * O(1) spatial-hash doorway lookup when a particle crosses between [fromRoomId] and [toRoomId].
     * Prefers an exact room-pair match over a nearby unrelated doorway.
     */
    fun nearestDoorway(
        xAbs: Double,
        yAbs: Double,
        fromRoomId: Int,
        toRoomId: Int,
        maxRadiusM: Double = 6.0,
    ): DoorwayMatch? {
        if (doorHash.isEmpty()) return null
        val gx = floor(xAbs / doorHashCellSize).toInt()
        val gy = floor(yAbs / doorHashCellSize).toInt()
        val candidates = doorHash[packCellKey(gx, gy)] ?: return null

        var bestExact: DoorwayAnchor? = null
        var bestExactDist = Double.POSITIVE_INFINITY
        var bestAny: DoorwayAnchor? = null
        var bestAnyDist = Double.POSITIVE_INFINITY

        for (door in candidates) {
            val d = hypot(xAbs - door.xAbs, yAbs - door.yAbs)
            if (d > maxRadiusM) continue
            if (fromRoomId != 0 && toRoomId != 0 && door.connectsPair(fromRoomId, toRoomId)) {
                if (d < bestExactDist) {
                    bestExactDist = d
                    bestExact = door
                }
            }
            if (d < bestAnyDist) {
                bestAnyDist = d
                bestAny = door
            }
        }
        return when {
            bestExact != null -> DoorwayMatch(bestExact, bestExactDist, exactRoomPairMatch = true)
            bestAny != null -> DoorwayMatch(bestAny, bestAnyDist, exactRoomPairMatch = false)
            else -> null
        }
    }

    // ------------------------------------------------------------------ private spatial precomputation

    private fun isPassableFast(roiRow: Int, roiCol: Int, closureMask: LongArray): Boolean {
        if (roiRow < 0 || roiRow >= roiRows || roiCol < 0 || roiCol >= roiCols) return false
        val idx = roiRow * roiCols + roiCol
        if (staticRoomIds[idx] == 0) return false
        return !getBit(closureMask, idx)
    }

    private fun isStaticCellWalkable(roiRow: Int, roiCol: Int): Boolean {
        if (roiRow < 0 || roiRow >= roiRows || roiCol < 0 || roiCol >= roiCols) return false
        return staticRoomIds[roiRow * roiCols + roiCol] != 0
    }

    private fun isBoothCell(roiRow: Int, roiCol: Int): Boolean {
        if (roiRow < 0 || roiRow >= roiRows || roiCol < 0 || roiCol >= roiCols) return false
        return getBit(boothMask, roiRow * roiCols + roiCol)
    }

    private fun buildSpatialState(
        closureMask: LongArray,
        activeClosureCount: Int,
    ): DynamicSpatialState {
        var blockedCount = 0
        for (idx in 0 until roiSize) {
            if (staticRoomIds[idx] != 0 && getBit(closureMask, idx)) {
                blockedCount++
            }
        }

        val edt = computeEuclideanDistanceTransform(closureMask)
        val (tangentRad, coherence) = computeCorridorStructureTensor(edt, closureMask)

        return DynamicSpatialState(
            closureMask = closureMask,
            activeClosureCount = activeClosureCount,
            blockedWalkableCells = blockedCount,
            edtMetres = edt,
            corridorTangentRad = tangentRad,
            corridorCoherence = coherence,
        )
    }

    /**
     * Exact linear-time 2-pass Felzenszwalb-Huttenlocher 2D Euclidean Distance Transform
     * (`O(roiRows * roiCols)`, ~25–40 ms on `1010 × 926`).
     */
    private fun computeEuclideanDistanceTransform(closureMask: LongArray): FloatArray {
        val inf = 1e12f
        val d2 = FloatArray(roiSize)
        for (idx in 0 until roiSize) {
            val passable = staticRoomIds[idx] != 0 && !getBit(closureMask, idx)
            d2[idx] = if (passable) inf else 0f
        }

        val maxDim = max(roiRows, roiCols)
        val f = FloatArray(maxDim)
        val out = FloatArray(maxDim)
        val v = IntArray(maxDim)
        val z = FloatArray(maxDim + 1)

        // Pass 1: along columns (vertical)
        for (c in 0 until roiCols) {
            for (r in 0 until roiRows) {
                f[r] = d2[r * roiCols + c]
            }
            edt1d(f, roiRows, out, v, z)
            for (r in 0 until roiRows) {
                d2[r * roiCols + c] = out[r]
            }
        }

        // Pass 2: along rows (horizontal)
        val resF = grid.res.toFloat()
        for (r in 0 until roiRows) {
            val rowOff = r * roiCols
            for (c in 0 until roiCols) {
                f[c] = d2[rowOff + c]
            }
            edt1d(f, roiCols, out, v, z)
            for (c in 0 until roiCols) {
                val distSqCells = out[c]
                d2[rowOff + c] = if (distSqCells <= 0f || distSqCells >= inf * 0.5f) {
                    0f
                } else {
                    sqrt(distSqCells) * resF
                }
            }
        }
        return d2
    }

    private fun edt1d(f: FloatArray, n: Int, out: FloatArray, v: IntArray, z: FloatArray) {
        var k = 0
        v[0] = 0
        z[0] = Float.NEGATIVE_INFINITY
        z[1] = Float.POSITIVE_INFINITY

        for (q in 1 until n) {
            val fq = f[q]
            var s = ((fq + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * (q - v[k]))
            while (s <= z[k]) {
                k--
                s = ((fq + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * (q - v[k]))
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = Float.POSITIVE_INFINITY
        }

        k = 0
        for (q in 0 until n) {
            while (z[k + 1] < q) {
                k++
            }
            val dq = q - v[k]
            out[q] = dq * dq + f[v[k]]
        }
    }

    /**
     * Computes the Corridor Structure-Tensor Field `(tangentRad, coherence)` from the EDT:
     *
     * 1. World-frame EDT gradient `∇D = (∂D/∂x, ∂D/∂y)` (`∂D/∂y` flips row sign).
     * 2. Separable Gaussian smoothing (`σ_T = 2.4 m`, ~8 cells) of `(gx*gx, gx*gy, gy*gy)`.
     * 3. Minor eigenvector of the 2×2 structure tensor gives the corridor tangent parallel to walls
     *    (works on BOTH straight corridors and the Curved Arc Atrium!).
     * 4. Coherence = `(λ1 - λ2) / (λ1 + λ2 + ε) * exp(-max(0, D - 2.5)^2 / (2 * 2.2^2))`.
     */
    private fun computeCorridorStructureTensor(
        edt: FloatArray,
        closureMask: LongArray,
    ): Pair<FloatArray, FloatArray> {
        val jxx = FloatArray(roiSize)
        val jxy = FloatArray(roiSize)
        val jyy = FloatArray(roiSize)

        val inv2Res = (0.5 / grid.res).toFloat()
        for (r in 1 until roiRows - 1) {
            val rowOff = r * roiCols
            for (c in 1 until roiCols - 1) {
                val idx = rowOff + c
                if (staticRoomIds[idx] == 0 || getBit(closureMask, idx)) continue
                val gx = (edt[idx + 1] - edt[idx - 1]) * inv2Res
                // Row increases downward (-y), so ∂D/∂y = -(D[r+1] - D[r-1]) / (2*res)
                val gy = -(edt[idx + roiCols] - edt[idx - roiCols]) * inv2Res
                jxx[idx] = gx * gx
                jxy[idx] = gx * gy
                jyy[idx] = gy * gy
            }
        }

        // Separable Gaussian blur with σ_T = 2.4 m (kernel radius = ceil(2.5 * σ_cells))
        val sigmaCells = (2.4 * grid.invRes).coerceAtLeast(1.0)
        val radius = (sigmaCells * 2.0).toInt().coerceIn(2, 16)
        val kernel = FloatArray(2 * radius + 1)
        var kSum = 0.0
        for (i in -radius..radius) {
            val w = exp(-(i * i) / (2.0 * sigmaCells * sigmaCells))
            kernel[i + radius] = w.toFloat()
            kSum += w
        }
        val invKSum = (1.0 / kSum).toFloat()
        for (i in kernel.indices) kernel[i] *= invKSum

        val tmp = FloatArray(roiSize)
        separableGaussianBlurInPlace(jxx, tmp, kernel, radius)
        separableGaussianBlurInPlace(jxy, tmp, kernel, radius)
        separableGaussianBlurInPlace(jyy, tmp, kernel, radius)

        val tangent = FloatArray(roiSize)
        val coherence = FloatArray(roiSize)

        for (idx in 0 until roiSize) {
            if (staticRoomIds[idx] == 0 || getBit(closureMask, idx)) continue
            val a = jxx[idx].toDouble()
            val b = jxy[idx].toDouble()
            val d = jyy[idx].toDouble()
            val trace = a + d
            if (trace < 1e-6) continue

            val diff = a - d
            val disc = hypot(diff, 2.0 * b)
            val l1 = 0.5 * (trace + disc)
            val l2 = 0.5 * (trace - disc)
            val aniso = ((l1 - l2) / (l1 + l2 + 1e-6)).coerceIn(0.0, 1.0)

            // Width gating: strong in corridors (D <= 2.5 m), decays smoothly in wide open halls
            val distM = edt[idx].toDouble()
            val excess = max(0.0, distM - 2.5)
            val widthGate = exp(-(excess * excess) / (2.0 * 2.2 * 2.2))
            coherence[idx] = (aniso * widthGate).toFloat()

            // Major eigenvector angle in standard math (CCW from +x): alphaMaj = 0.5 * atan2(2b, a - d)
            // Corridor tangent is perpendicular to EDT gradient (minor eigenvector):
            // (tx, ty) = (-sin(alphaMaj), cos(alphaMaj)).
            // Map heading CW from Plan +y is atan2(tx, ty), wrapped to [0, pi).
            val alphaMaj = 0.5 * atan2(2.0 * b, diff)
            val tx = -sin(alphaMaj)
            val ty = cos(alphaMaj)
            var headingCw = atan2(tx, ty)
            if (headingCw < 0.0) headingCw += PI
            if (headingCw >= PI) headingCw -= PI
            tangent[idx] = headingCw.toFloat()
        }

        return tangent to coherence
    }

    private fun separableGaussianBlurInPlace(
        data: FloatArray,
        tmp: FloatArray,
        kernel: FloatArray,
        radius: Int,
    ) {
        // Horizontal pass: data -> tmp
        for (r in 0 until roiRows) {
            val rowOff = r * roiCols
            for (c in 0 until roiCols) {
                var acc = 0f
                val kStart = max(-radius, -c)
                val kEnd = min(radius, roiCols - 1 - c)
                for (k in kStart..kEnd) {
                    acc += data[rowOff + c + k] * kernel[k + radius]
                }
                tmp[rowOff + c] = acc
            }
        }
        // Vertical pass: tmp -> data
        for (r in 0 until roiRows) {
            val kStart = max(-radius, -r)
            val kEnd = min(radius, roiRows - 1 - r)
            val rowOff = r * roiCols
            for (c in 0 until roiCols) {
                var acc = 0f
                for (k in kStart..kEnd) {
                    acc += tmp[(r + k) * roiCols + c] * kernel[k + radius]
                }
                data[rowOff + c] = acc
            }
        }
    }

    private fun rasterizeCircleAbs(xAbs: Double, yAbs: Double, radiusM: Double, targetMask: LongArray) {
        val cMin = (absXToRoiCol(xAbs - radiusM) - 1).coerceAtLeast(0)
        val cMax = (absXToRoiCol(xAbs + radiusM) + 1).coerceAtMost(roiCols - 1)
        val rMin = (absYToRoiRow(yAbs + radiusM) - 1).coerceAtLeast(0)
        val rMax = (absYToRoiRow(yAbs - radiusM) + 1).coerceAtMost(roiRows - 1)
        val rSq = (radiusM + 0.5 * grid.res) * (radiusM + 0.5 * grid.res)
        for (r in rMin..rMax) {
            val py = roiRowToAbsY(r)
            val dy = py - yAbs
            val dy2 = dy * dy
            val rowOff = r * roiCols
            for (c in cMin..cMax) {
                val px = roiColToAbsX(c)
                val dx = px - xAbs
                if (dx * dx + dy2 <= rSq) {
                    setBit(targetMask, rowOff + c)
                }
            }
        }
    }

    private fun rasterizePolygonAbs(polygonAbs: List<Point2D>, dilateCells: Int, targetMask: LongArray) {
        if (polygonAbs.size < 3) return
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in polygonAbs) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val padM = (dilateCells + 1) * grid.res
        val cMin = absXToRoiCol(minX - padM).coerceAtLeast(0)
        val cMax = absXToRoiCol(maxX + padM).coerceAtMost(roiCols - 1)
        val rMin = absYToRoiRow(maxY + padM).coerceAtLeast(0)
        val rMax = absYToRoiRow(minY - padM).coerceAtMost(roiRows - 1)

        val n = polygonAbs.size
        val dilateM = dilateCells * grid.res + 0.5 * grid.res
        val dilateSq = dilateM * dilateM

        for (r in rMin..rMax) {
            val py = roiRowToAbsY(r)
            val rowOff = r * roiCols
            for (c in cMin..cMax) {
                val px = roiColToAbsX(c)
                if (pointInPolygon(px, py, polygonAbs) ||
                    (dilateCells > 0 && pointToPolygonBoundaryDistSq(px, py, polygonAbs, n) <= dilateSq)
                ) {
                    setBit(targetMask, rowOff + c)
                }
            }
        }
    }

    companion object {
        /**
         * Loads a [WalkableGridMap] directly from raw binary `nav2.u16` bytes + `meta.json`
         * (+ optional `places.json`, `event-map.json`, and initial Admin Closures / Masked Zones).
         */
        fun load(
            navU16Bytes: ByteArray,
            metaJson: String,
            placesJson: String? = null,
            eventMapJson: String? = null,
            floorNumber: Int = 2,
            adminClosures: List<AdminClosure> = emptyList(),
            maskedZones: List<MaskedZone> = emptyList(),
            roiPadCells: Int = 8,
        ): WalkableGridMap {
            val metaRoot = MiniJson.parseObject(metaJson)
                ?: throw IllegalArgumentException("Invalid meta.json root object")

            val title = metaRoot.string("title") ?: "Indoor Map"
            val centerArr = metaRoot.array("center")
            val centerX = centerArr?.doubleAt(0) ?: 0.0
            val centerY = centerArr?.doubleAt(1) ?: 0.0

            val gridObj = metaRoot.obj("grid")
                ?: throw IllegalArgumentException("meta.json missing 'grid' object")
            val grid = GridSpec(
                x0 = gridObj.double("x0") ?: throw IllegalArgumentException("grid.x0 missing"),
                y1 = gridObj.double("y1") ?: throw IllegalArgumentException("grid.y1 missing"),
                res = gridObj.double("res") ?: throw IllegalArgumentException("grid.res missing"),
                cols = gridObj.int("cols") ?: throw IllegalArgumentException("grid.cols missing"),
                rows = gridObj.int("rows") ?: throw IllegalArgumentException("grid.rows missing"),
            )

            val expectedBytes = grid.cols * grid.rows * 2
            require(navU16Bytes.size == expectedBytes) {
                "nav.u16 size mismatch: got ${navU16Bytes.size} bytes, expected $expectedBytes (${grid.cols}x${grid.rows}x2)"
            }

            var floorElev = 0.0
            val floorsArr = metaRoot.array("floors")
            if (floorsArr != null) {
                for (i in 0 until floorsArr.size) {
                    val fObj = floorsArr.objAt(i) ?: continue
                    if (fObj.int("n") == floorNumber) {
                        floorElev = fObj.double("elev") ?: 0.0
                        break
                    }
                }
            }

            val geo = parseGeoAffine(metaRoot.obj("geo"))

            // Pass 1: find tight bounding box of non-zero walkable cells in nav.u16
            var minCol = grid.cols
            var maxCol = -1
            var minRow = grid.rows
            var maxRow = -1
            var walkableCount = 0

            val cols = grid.cols
            val rows = grid.rows
            for (r in 0 until rows) {
                val rowByteBase = r * cols * 2
                for (c in 0 until cols) {
                    val off = rowByteBase + (c shl 1)
                    val lo = navU16Bytes[off].toInt() and 0xFF
                    val hi = navU16Bytes[off + 1].toInt() and 0xFF
                    val cell = lo or (hi shl 8)
                    if (cell != 0) {
                        walkableCount++
                        if (c < minCol) minCol = c
                        if (c > maxCol) maxCol = c
                        if (r < minRow) minRow = r
                        if (r > maxRow) maxRow = r
                    }
                }
            }

            require(walkableCount > 0) { "nav.u16 contains zero walkable cells" }

            val pad = roiPadCells.coerceAtLeast(1)
            val roiColMin = (minCol - pad).coerceAtLeast(0)
            val roiColMax = (maxCol + pad).coerceAtMost(cols - 1)
            val roiRowMin = (minRow - pad).coerceAtLeast(0)
            val roiRowMax = (maxRow + pad).coerceAtMost(rows - 1)
            val roiCols = roiColMax - roiColMin + 1
            val roiRows = roiRowMax - roiRowMin + 1

            // Pass 2: copy only cropped ROI into compact IntArray
            val staticRooms = IntArray(roiCols * roiRows)
            for (rr in 0 until roiRows) {
                val srcRow = roiRowMin + rr
                val srcRowBase = srcRow * cols * 2
                val dstRowBase = rr * roiCols
                for (rc in 0 until roiCols) {
                    val srcCol = roiColMin + rc
                    val off = srcRowBase + (srcCol shl 1)
                    val lo = navU16Bytes[off].toInt() and 0xFF
                    val hi = navU16Bytes[off + 1].toInt() and 0xFF
                    staticRooms[dstRowBase + rc] = lo or (hi shl 8)
                }
            }

            // Parse doorways and escalators (prefer places.json when supplied, fall back to meta.json conns).
            val doorways = ArrayList<DoorwayAnchor>()
            val escalators = ArrayList<EscalatorAnchor>()

            if (placesJson != null) {
                val placesRoot = MiniJson.parseObject(placesJson)
                if (placesRoot != null) {
                    val doorsArr = placesRoot.array("doors")
                    if (doorsArr != null) {
                        for (i in 0 until doorsArr.size) {
                            val d = doorsArr.objAt(i) ?: continue
                            val fl = d.int("floor") ?: floorNumber
                            if (fl != floorNumber) continue
                            val x = d.double("x") ?: continue
                            val y = d.double("y") ?: continue
                            val id = d.int("id") ?: i
                            val width = d.double("size") ?: 1.5
                            val rArr = d.array("rooms")
                            val rIds = if (rArr != null) {
                                IntArray(rArr.size) { idx -> rArr.intAt(idx) ?: 0 }
                            } else {
                                IntArray(0)
                            }
                            doorways.add(DoorwayAnchor(id, fl, x, y, width, rIds))
                        }
                    }

                    val connArr = placesRoot.array("conn")
                    if (connArr != null) {
                        for (i in 0 until connArr.size) {
                            val cObj = connArr.objAt(i) ?: continue
                            val id = cObj.int("id") ?: i
                            val kind = cObj.string("kind") ?: "escalator"
                            val name = cObj.string("name") ?: "Connector $id"
                            val posMap = cObj.obj("pos") ?: continue
                            val posArr = posMap.array(floorNumber.toString()) ?: continue
                            val ax = posArr.doubleAt(0) ?: continue
                            val ay = posArr.doubleAt(1) ?: continue
                            val bboxArr = cObj.array("bbox")
                            val bMinX = bboxArr?.doubleAt(0) ?: (ax - 4.0)
                            val bMinY = bboxArr?.doubleAt(1) ?: (ay - 4.0)
                            val bMaxX = bboxArr?.doubleAt(2) ?: (ax + 4.0)
                            val bMaxY = bboxArr?.doubleAt(3) ?: (ay + 4.0)
                            escalators.add(EscalatorAnchor(id, name, kind, floorNumber, ax, ay, bMinX, bMinY, bMaxX, bMaxY))
                        }
                    }
                }
            }

            // Fallback escalators from meta.json `conns[]` (note: meta.json conns use center-local coords!)
            if (escalators.isEmpty()) {
                val connsArr = metaRoot.array("conns")
                if (connsArr != null) {
                    for (i in 0 until connsArr.size) {
                        val cObj = connsArr.objAt(i) ?: continue
                        val kind = cObj.string("kind") ?: "escalator"
                        val name = cObj.string("name") ?: "Connector $i"
                        val posMap = cObj.obj("pos") ?: continue
                        val posArr = posMap.array(floorNumber.toString()) ?: continue
                        val lx = posArr.doubleAt(0) ?: continue
                        val ly = posArr.doubleAt(1) ?: continue
                        val ax = lx + centerX
                        val ay = ly + centerY
                        escalators.add(EscalatorAnchor(20 + i, name, kind, floorNumber, ax, ay))
                    }
                }
            }

            // Optional soft exhibitor booth obstacles from event-map.json
            val booths = ArrayList<BoothObstacle>()
            if (eventMapJson != null) {
                val emRoot = MiniJson.parseObject(eventMapJson)
                val boothsArr = emRoot?.array("booths")
                if (boothsArr != null) {
                    for (i in 0 until boothsArr.size) {
                        val bObj = boothsArr.objAt(i) ?: continue
                        val id = bObj.string("id") ?: "booth_$i"
                        val name = bObj.string("name") ?: id
                        val roomId = bObj.int("roomId") ?: 0
                        val polyArr = bObj.array("polygonLocal") ?: continue
                        val pts = ArrayList<Point2D>(polyArr.size)
                        for (j in 0 until polyArr.size) {
                            val pt = polyArr.arrayAt(j) ?: continue
                            val lx = pt.doubleAt(0) ?: continue
                            val ly = pt.doubleAt(1) ?: continue
                            pts.add(Point2D(lx + centerX, ly + centerY))
                        }
                        if (pts.size >= 3) {
                            booths.add(BoothObstacle(id, name, roomId, pts))
                        }
                    }
                }
            }

            val map = WalkableGridMap(
                title = title,
                floorNumber = floorNumber,
                floorElevationM = floorElev,
                centerX = centerX,
                centerY = centerY,
                grid = grid,
                geo = geo,
                roiColMin = roiColMin,
                roiRowMin = roiRowMin,
                roiCols = roiCols,
                roiRows = roiRows,
                staticRoomIds = staticRooms,
                staticWalkableCellCount = walkableCount,
                doorways = doorways,
                escalators = escalators,
                booths = booths,
            )

            if (adminClosures.isNotEmpty() || maskedZones.isNotEmpty()) {
                map.applyAdminClosures(adminClosures, maskedZones)
            }
            return map
        }

        /**
         * Creates a synthetic [WalkableGridMap] directly from an in-memory room-ID array
         * (row-major `[rows × cols]`, `0` = wall, `>0` = room ID). Useful for unit tests
         * and custom venues without needing binary `nav2.u16` assets.
         */
        fun fromRoomGrid(
            roomIds: IntArray,
            grid: GridSpec,
            floorNumber: Int = 2,
            centerX: Double = 0.0,
            centerY: Double = 0.0,
            geo: GeoAffine? = null,
            doorways: List<DoorwayAnchor> = emptyList(),
            escalators: List<EscalatorAnchor> = emptyList(),
            booths: List<BoothObstacle> = emptyList(),
            adminClosures: List<AdminClosure> = emptyList(),
            maskedZones: List<MaskedZone> = emptyList(),
        ): WalkableGridMap {
            require(roomIds.size == grid.cols * grid.rows) {
                "roomIds size ${roomIds.size} != ${grid.cols * grid.rows}"
            }
            var walkable = 0
            for (v in roomIds) if (v != 0) walkable++
            val map = WalkableGridMap(
                title = "Synthetic Grid",
                floorNumber = floorNumber,
                floorElevationM = 5.25,
                centerX = centerX,
                centerY = centerY,
                grid = grid,
                geo = geo,
                roiColMin = 0,
                roiRowMin = 0,
                roiCols = grid.cols,
                roiRows = grid.rows,
                staticRoomIds = roomIds.copyOf(),
                staticWalkableCellCount = walkable,
                doorways = doorways,
                escalators = escalators,
                booths = booths,
            )
            if (adminClosures.isNotEmpty() || maskedZones.isNotEmpty()) {
                map.applyAdminClosures(adminClosures, maskedZones)
            }
            return map
        }

        private fun parseGeoAffine(geoObj: MiniJson.JsonObj?): GeoAffine? {
            val mat = geoObj?.array("plan_to_lonlat") ?: return null
            if (mat.size < 3) return null
            val r0 = mat.arrayAt(0) ?: return null
            val r1 = mat.arrayAt(1) ?: return null
            val r2 = mat.arrayAt(2) ?: return null
            val m00 = r0.doubleAt(0) ?: return null
            val m01 = r0.doubleAt(1) ?: return null
            val m10 = r1.doubleAt(0) ?: return null
            val m11 = r1.doubleAt(1) ?: return null
            val m20 = r2.doubleAt(0) ?: return null
            val m21 = r2.doubleAt(1) ?: return null
            return GeoAffine(m00, m01, m10, m11, m20, m21)
        }
    }
}

// ------------------------------------------------------------------ shared math & geometry helpers

internal fun wrapAngleRad(angle: Double): Double {
    var a = angle % (2.0 * PI)
    if (a <= -PI) a += 2.0 * PI
    if (a > PI) a -= 2.0 * PI
    return a
}

internal fun wrapHalfPiRad(angle: Double): Double {
    var a = angle % PI
    if (a <= -0.5 * PI) a += PI
    if (a > 0.5 * PI) a -= PI
    return a
}

private fun getBit(words: LongArray, bitIndex: Int): Boolean {
    return ((words[bitIndex ushr 6] ushr (bitIndex and 63)) and 1L) != 0L
}

private fun setBit(words: LongArray, bitIndex: Int) {
    val w = bitIndex ushr 6
    words[w] = words[w] or (1L shl (bitIndex and 63))
}

private fun packCellKey(gx: Int, gy: Int): Long =
    (gx.toLong() shl 32) or (gy.toLong() and 0xFFFF_FFFFL)

private fun pointInPolygon(px: Double, py: Double, poly: List<Point2D>): Boolean {
    var inside = false
    val n = poly.size
    var j = n - 1
    for (i in 0 until n) {
        val pi = poly[i]
        val pj = poly[j]
        val intersects = ((pi.y > py) != (pj.y > py)) &&
            (px < (pj.x - pi.x) * (py - pi.y) / ((pj.y - pi.y) + 1e-15) + pi.x)
        if (intersects) inside = !inside
        j = i
    }
    return inside
}

private fun pointToPolygonBoundaryDistSq(px: Double, py: Double, poly: List<Point2D>, n: Int): Double {
    var minD2 = Double.POSITIVE_INFINITY
    var j = n - 1
    for (i in 0 until n) {
        val a = poly[j]
        val b = poly[i]
        val abx = b.x - a.x
        val aby = b.y - a.y
        val lenSq = abx * abx + aby * aby
        val t = if (lenSq <= 1e-12) 0.0 else (((px - a.x) * abx + (py - a.y) * aby) / lenSq).coerceIn(0.0, 1.0)
        val cx = a.x + t * abx
        val cy = a.y + t * aby
        val d2 = (px - cx) * (px - cx) + (py - cy) * (py - cy)
        if (d2 < minD2) minD2 = d2
        j = i
    }
    return minD2
}

// ------------------------------------------------------------------ zero-dep KMP JSON reader

internal object MiniJson {
    class JsonObj(private val map: Map<String, Any?>) {
        fun obj(key: String): JsonObj? = map[key] as? JsonObj
        fun array(key: String): JsonArr? = map[key] as? JsonArr
        fun string(key: String): String? = map[key] as? String
        fun double(key: String): Double? = (map[key] as? Number)?.toDouble()
        fun int(key: String): Int? = (map[key] as? Number)?.toInt()
        fun bool(key: String): Boolean? = map[key] as? Boolean
    }

    class JsonArr(private val list: List<Any?>) {
        val size: Int get() = list.size
        fun objAt(i: Int): JsonObj? = list.getOrNull(i) as? JsonObj
        fun arrayAt(i: Int): JsonArr? = list.getOrNull(i) as? JsonArr
        fun stringAt(i: Int): String? = list.getOrNull(i) as? String
        fun doubleAt(i: Int): Double? = (list.getOrNull(i) as? Number)?.toDouble()
        fun intAt(i: Int): Int? = (list.getOrNull(i) as? Number)?.toInt()
    }

    fun parseObject(text: String): JsonObj? = Parser(text).parseValue() as? JsonObj

    private class Parser(private val s: String) {
        private var pos = 0
        private val len = s.length

        fun parseValue(): Any? {
            skipWs()
            if (pos >= len) return null
            return when (s[pos]) {
                '{' -> parseObj()
                '[' -> parseArr()
                '"' -> parseStr()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> parseNum()
            }
        }

        private fun parseObj(): JsonObj {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < len && s[pos] == '}') {
                pos++
                return JsonObj(map)
            }
            while (pos < len) {
                skipWs()
                val key = parseStr()
                skipWs()
                if (pos < len && s[pos] == ':') pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos < len && s[pos] == ',') {
                    pos++
                } else {
                    if (pos < len && s[pos] == '}') pos++
                    break
                }
            }
            return JsonObj(map)
        }

        private fun parseArr(): JsonArr {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < len && s[pos] == ']') {
                pos++
                return JsonArr(list)
            }
            while (pos < len) {
                list.add(parseValue())
                skipWs()
                if (pos < len && s[pos] == ',') {
                    pos++
                } else {
                    if (pos < len && s[pos] == ']') pos++
                    break
                }
            }
            return JsonArr(list)
        }

        private fun parseStr(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < len) {
                val ch = s[pos++]
                if (ch == '"') break
                if (ch == '\\' && pos < len) {
                    when (val esc = s[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 <= len) {
                                val code = s.substring(pos, pos + 4).toIntOrNull(16) ?: 0
                                sb.append(code.toChar())
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun parseNum(): Double {
            val start = pos
            while (pos < len) {
                val c = s[pos]
                if (c in '0'..'9' || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++
                } else {
                    break
                }
            }
            return s.substring(start, pos).toDoubleOrNull() ?: 0.0
        }

        private fun skipWs() {
            while (pos < len && s[pos] <= ' ') pos++
        }
    }
}
