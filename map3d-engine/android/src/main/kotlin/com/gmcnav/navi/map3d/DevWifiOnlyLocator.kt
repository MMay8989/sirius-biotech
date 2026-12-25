package com.gmcnav.navi.map3d

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.concurrent.Executor
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// =============================================================================
// 1. Clean PositioningMode Enum (Ready to plug straight into com.gmcnav.navi)
// =============================================================================

/**
 * Positioning engine operating modes ready to plug into `com.gmcnav.navi`.
 */
enum class PositioningMode(val displayNameRu: String) {
    /**
     * Exact Dev Mode Wi-Fi-Only positioning:
     * Physical-radio WKNN + Censored Huber-Gaussian RSSI log-likelihood + optional AP log-distance
     * + optional 802.11mc/az RTT + wall-aware 1.2 m `nav2.u16` HMM + same-room walkable snap.
     * STRICT INVARIANT: ZERO accelerometer, gyroscope, step, or barometer input EVER enters position!
     */
    DEV_WIFI_ONLY("Dev: Только Wi-Fi (Exact)"),

    /**
     * Cadence-adaptive Optimal Hybrid positioning:
     *  - Regime A (Δt_radio <= 4 s): Exact Wi-Fi Walkable HMM is primary authority; PDR only
     *    micro-interpolates 0.2–2.0 s between scans and is strongly re-anchored (K >= 0.70).
     *  - Regime B (Δt_radio > 8 s, e.g. Android 4/2min throttled): Wall-sliding PDR +
     *    passive NETWORK_PROVIDER scan harvesting + unified walkable Wi-Fi likelihood.
     */
    OPTIMAL_HYBRID("Оптимальный гибрид (Wi-Fi + IMU)"),

    /**
     * Pure IMU + `nav2.u16` map-constrained dead reckoning (no radio updates; useful for
     * Wi-Fi dead-zone testing & A/B benchmarking).
     */
    IMU_MAP_ONLY("Только IMU + карта"),
}

// =============================================================================
// 2. Pure-Kotlin Data Models (Zero Android Dependencies, 100% JVM-Testable)
// =============================================================================

/** Raw Wi-Fi scan entry (BSSID, RSSI dBm, optional frequency MHz for physical-radio band key). */
data class WifiApReading(
    val bssid: String,
    val rssiDbm: Float,
    val frequencyMhz: Int = 0,
    val timestampUs: Long = 0L,
)

/** Optional IEEE 802.11mc / 802.11az Wi-Fi RTT measurement to a surveyed FTM responder. */
data class RttMeasurement(
    val bssid: String,
    val distanceMm: Int,
    val stdDevMm: Int,
    val numAttempted: Int = 8,
    val numSuccessful: Int = 6,
    val status: Int = 0, // 0 == RangingResult.STATUS_SUCCESS
    val rssiDbm: Int = -65,
)

/** Surveyed or offline-localized physical AP (`assets/radio/aps.json` from `calib_process.py`). */
data class LocalizedAp(
    val radioKey: String,
    val floor: Int,
    val xAbs: Double,
    val yAbs: Double,
    val p0Dbm: Double = -38.0,
    val pathLossN: Double = 2.8,
    val rmseDb: Double = 4.9,
    val radiusM: Double = 4.5,
    val ambiguous: Boolean = false,
    val bssids: List<String> = emptyList(),
)

/** Single calibration fingerprint in Plan Absolute metres (matches `assets/radio/wifi.json`). */
data class RawWifiFingerprint(
    val floor: Int,
    val xAbs: Double,
    val yAbs: Double,
    val outdoor: Boolean,
    val nScans: Int,
    val apRssi: Map<String, Float>, // normalized lowercase bssid -> rssi dBm
)

/** Detailed Dev-Mode telemetry emitted alongside every fix for on-screen diagnostics HUD. */
data class DevWifiTelemetry(
    val rawBssidCount: Int,
    val physicalRadioCount: Int,
    val knownRadioCount: Int,
    val bestSimilarity: Float,
    val estimatedDeviceOffsetDb: Double,
    val appliedDeviceOffsetDb: Double,
    val rfStationary: Boolean,
    val stackedScans: Int,
    val rttUsedCount: Int,
    val activeCellsEvaluated: Int,
    val rawWknnXAbs: Double,
    val rawWknnYAbs: Double,
    val apGeomXAbs: Double,
    val apGeomYAbs: Double,
    val roomId: Int,
    val floorProb: Double,
    val scanGapSec: Double,
    val computeTimeMs: Double,
)

/** Output position fix (both Plan Absolute and Floor-2 Local metres, guaranteed walkable on nav2.u16!). */
data class DevWifiFix(
    val tNs: Long,
    val floor: Int,
    val xAbs: Double,
    val yAbs: Double,
    val lx: Float,
    val ly: Float,
    val accRadius68M: Double,
    val floorProb: Double,
    val roomId: Int,
    val mode: PositioningMode,
    val radioValid: Boolean,
    val headingRad: Double = Double.NaN, // Optional UI compass only; NEVER used for DEV_WIFI_ONLY position!
    val telemetry: DevWifiTelemetry,
)

// =============================================================================
// 3. Walkable Navigation Grid (`nav2.u16`) + 1.2 m Super-Cell Lattice & Raycast
// =============================================================================

/**
 * Loads `nav{floor}.u16` (0.3 m/cell uint16 room IDs, 0 = wall/impassable) and builds
 * a 4x4 downsampled 1.2 m walkable super-cell lattice for O(1) wall-aware HMM filtering
 * and fast Bresenham wall-crossing raycasts.
 */
class NavGrid2D(
    val floor: Int,
    val x0: Double,
    val y1: Double,
    val res: Double,
    val cols: Int,
    val rows: Int,
    val fineGrid: ShortArray,
    val centerX: Double = Floor2Coords.CENTER_X,
    val centerY: Double = Floor2Coords.CENTER_Y,
) {
    /** 1.2 m super-cell (4x4 fine cells) preserving same-room walkable center. */
    class SuperCell(
        val id: Int,
        val sr: Int,
        val sc: Int,
        val xAbs: Double,
        val yAbs: Double,
        val roomId: Int,
        val fineRow: Int,
        val fineCol: Int,
    )

    val coarseCols: Int = (cols + COARSE_FACTOR - 1) / COARSE_FACTOR
    val coarseRows: Int = (rows + COARSE_FACTOR - 1) / COARSE_FACTOR
    val coarseCellId: IntArray = IntArray(coarseCols * coarseRows) { -1 }
    val superCells: List<SuperCell>

    init {
        val list = ArrayList<SuperCell>(60_000)
        for (sr in 0 until coarseRows) {
            for (sc in 0 until coarseCols) {
                val rStart = sr * COARSE_FACTOR
                val cStart = sc * COARSE_FACTOR
                var bestR = -1; var bestC = -1; var bestRoom = 0
                var bestCenterDist = Int.MAX_VALUE
                // Pick the walkable fine cell closest to the 4x4 super-cell center
                for (dr in 0 until COARSE_FACTOR) {
                    val r = rStart + dr; if (r >= rows) continue
                    for (dc in 0 until COARSE_FACTOR) {
                        val c = cStart + dc; if (c >= cols) continue
                        val room = fineGrid[r * cols + c].toInt() and 0xFFFF
                        if (room == 0) continue
                        val d2 = (dr * 2 - 3) * (dr * 2 - 3) + (dc * 2 - 3) * (dc * 2 - 3)
                        if (d2 < bestCenterDist) {
                            bestCenterDist = d2; bestR = r; bestC = c; bestRoom = room
                        }
                    }
                }
                if (bestRoom != 0) {
                    val id = list.size
                    coarseCellId[sr * coarseCols + sc] = id
                    list.add(
                        SuperCell(
                            id = id, sr = sr, sc = sc,
                            xAbs = xOf(bestC), yAbs = yOf(bestR),
                            roomId = bestRoom, fineRow = bestR, fineCol = bestC,
                        ),
                    )
                }
            }
        }
        superCells = list
    }

    fun row(yAbs: Double): Int = floor((y1 - yAbs) / res).toInt()
    fun col(xAbs: Double): Int = floor((xAbs - x0) / res).toInt()
    fun xOf(c: Int): Double = x0 + (c + 0.5) * res
    fun yOf(r: Int): Double = y1 - (r + 0.5) * res
    fun inGrid(r: Int, c: Int): Boolean = r in 0 until rows && c in 0 until cols

    fun roomIdFine(r: Int, c: Int): Int = if (inGrid(r, c)) fineGrid[r * cols + c].toInt() and 0xFFFF else 0
    fun roomIdAt(xAbs: Double, yAbs: Double): Int = roomIdFine(row(yAbs), col(xAbs))
    fun isWalkable(xAbs: Double, yAbs: Double): Boolean = roomIdAt(xAbs, yAbs) != 0

    /** Finds the nearest walkable 0.3 m fine cell within [maxM] (optionally preferring [preferRoomId]). */
    fun snapWalkableFine(xAbs: Double, yAbs: Double, maxM: Double = 6.0, preferRoomId: Int = 0): Triple<Double, Double, Int>? {
        val r0 = row(yAbs); val c0 = col(xAbs)
        val cur = roomIdFine(r0, c0)
        if (cur != 0 && (preferRoomId == 0 || cur == preferRoomId)) return Triple(xAbs, yAbs, cur)

        val maxRad = (maxM / res).toInt().coerceAtLeast(1)
        fun search(reqRoom: Int): Triple<Double, Double, Int>? {
            for (d in 0..maxRad) {
                var bestR = -1; var bestC = -1; var bestRoom = 0; var bestD2 = Int.MAX_VALUE
                for (dr in -d..d) for (dc in -d..d) {
                    if (max(abs(dr), abs(dc)) != d) continue
                    val r = r0 + dr; val c = c0 + dc
                    val v = roomIdFine(r, c)
                    if (v != 0 && (reqRoom == 0 || v == reqRoom)) {
                        val d2 = dr * dr + dc * dc
                        if (d2 < bestD2) { bestD2 = d2; bestR = r; bestC = c; bestRoom = v }
                    }
                }
                if (bestR >= 0) return Triple(xOf(bestC), yOf(bestR), bestRoom)
            }
            return null
        }
        return (if (preferRoomId != 0) search(preferRoomId) else null) ?: search(0)
    }

    /** Looks up nearest walkable 1.2 m super-cell id (or -1 if none within [maxSuperRadius]). */
    fun nearestSuperCell(xAbs: Double, yAbs: Double, maxSuperRadius: Int = 5): Int {
        val sr0 = row(yAbs) / COARSE_FACTOR
        val sc0 = col(xAbs) / COARSE_FACTOR
        for (d in 0..maxSuperRadius) {
            var bestId = -1; var bestD2 = Int.MAX_VALUE
            for (dr in -d..d) for (dc in -d..d) {
                if (max(abs(dr), abs(dc)) != d) continue
                val sr = sr0 + dr; val sc = sc0 + dc
                if (sr !in 0 until coarseRows || sc !in 0 until coarseCols) continue
                val id = coarseCellId[sr * coarseCols + sc]
                if (id >= 0) {
                    val d2 = dr * dr + dc * dc
                    if (d2 < bestD2) { bestD2 = d2; bestId = id }
                }
            }
            if (bestId >= 0) return bestId
        }
        return -1
    }

    /**
     * Fast Bresenham wall-crossing count on the 1.2 m coarse walkable grid (`passable -> wall -> passable`).
     * Runs in ~10 integer ops per ray for AP log-distance and RTT NLOS attenuation.
     */
    fun countWallCrossings(xA: Double, yA: Double, xB: Double, yB: Double, maxWalls: Int = 4): Int {
        var c0 = (col(xA) / COARSE_FACTOR).coerceIn(0, coarseCols - 1)
        var r0 = (row(yA) / COARSE_FACTOR).coerceIn(0, coarseRows - 1)
        val c1 = (col(xB) / COARSE_FACTOR).coerceIn(0, coarseCols - 1)
        val r1 = (row(yB) / COARSE_FACTOR).coerceIn(0, coarseRows - 1)
        val dc = abs(c1 - c0); val dr = abs(r1 - r0)
        val sc = if (c0 < c1) 1 else -1
        val sr = if (r0 < r1) 1 else -1
        var err = dc - dr
        var inWall = coarseCellId[r0 * coarseCols + c0] < 0
        var walls = 0
        while (c0 != c1 || r0 != r1) {
            val e2 = err * 2
            if (e2 > -dr) { err -= dr; c0 += sc }
            if (e2 < dc) { err += dc; r0 += sr }
            val cellWall = coarseCellId[r0 * coarseCols + c0] < 0
            if (cellWall && !inWall) {
                walls++
                if (walls >= maxWalls) return maxWalls
            }
            inWall = cellWall
        }
        return walls
    }

    /**
     * Bounded 8-connected geodesic BFS on walkable 1.2 m super-cells (walls in `nav2.u16` are strict barriers!).
     * Returns map of `superCellId -> geodesicDistanceM` within [maxDistM].
     */
    fun geodesicNeighborhood(seedIds: Collection<Int>, maxDistM: Double, maxNodes: Int = 1500): HashMap<Int, Double> {
        val dist = HashMap<Int, Double>(min(maxNodes, 256))
        val q = ArrayDeque<Int>(min(maxNodes, 256))
        for (id in seedIds) {
            if (id in superCells.indices && !dist.containsKey(id)) {
                dist[id] = 0.0
                q.addLast(id)
            }
        }
        val stepOrtho = res * COARSE_FACTOR
        val stepDiag = stepOrtho * 1.41421356
        while (q.isNotEmpty() && dist.size < maxNodes) {
            val u = q.removeFirst()
            val du = dist[u] ?: continue
            val scU = superCells[u]
            for (dr in -1..1) for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val nr = scU.sr + dr; val nc = scU.sc + dc
                if (nr !in 0 until coarseRows || nc !in 0 until coarseCols) continue
                val v = coarseCellId[nr * coarseCols + nc]
                if (v < 0) continue
                // Prevent diagonal corner-cutting through solid walls!
                if (dr != 0 && dc != 0) {
                    if (coarseCellId[(scU.sr + dr) * coarseCols + scU.sc] < 0 ||
                        coarseCellId[scU.sr * coarseCols + (scU.sc + dc)] < 0
                    ) continue
                }
                val nd = du + if (dr != 0 && dc != 0) stepDiag else stepOrtho
                if (nd > maxDistM) continue
                val prev = dist[v]
                if (prev == null || nd < prev - 1e-6) {
                    dist[v] = nd
                    if (prev == null && dist.size < maxNodes) q.addLast(v)
                }
            }
        }
        return dist
    }

    companion object {
        const val COARSE_FACTOR = 4 // 4 * 0.3 m = 1.2 m super-cells

        /** Loads `nav2.u16` (raw or gzipped) using grid metadata from `places.json`. */
        fun fromAssets(floor: Int, navU16Bytes: ByteArray, placesJsonText: String): NavGrid2D {
            val root = JSONObject(placesJsonText)
            val g = root.getJSONObject("grid")
            val c = root.optJSONArray("center")
            val cols = g.getInt("cols")
            val rows = g.getInt("rows")
            val raw = if (navU16Bytes.size >= 2 && navU16Bytes[0] == 0x1F.toByte() && navU16Bytes[1] == 0x8B.toByte()) {
                GZIPInputStream(ByteArrayInputStream(navU16Bytes)).use { it.readBytes() }
            } else navU16Bytes
            val sa = ShortArray(cols * rows)
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(sa)
            return NavGrid2D(
                floor = floor,
                x0 = g.getDouble("x0"),
                y1 = g.getDouble("y1"),
                res = g.getDouble("res"),
                cols = cols,
                rows = rows,
                fineGrid = sa,
                centerX = c?.optDouble(0, Floor2Coords.CENTER_X) ?: Floor2Coords.CENTER_X,
                centerY = c?.optDouble(1, Floor2Coords.CENTER_Y) ?: Floor2Coords.CENTER_Y,
            )
        }
    }
}

// =============================================================================
// 4. Exact Dev Mode Wi-Fi-Only Locator (Stages 1–4, ZERO IMU Corruption!)
// =============================================================================

/**
 * Exact **Dev Mode Wi-Fi-Only positioning engine** implementing all 4 stages from `mv_wifi_architecture.md`:
 *  1. Physical-radio virtual-BSSID collapsing + median RSSI aggregation + dual offset calibration
 *     (Day-0 zero-mean differential RSSI + online Huber-EWMA `Δ_dev`)
 *  2. Multi-component walkable observation log-likelihood:
 *     - Radio-deduplicated density-normalized WKNN (`top-24` physical radios)
 *     - Censored Huber-Gaussian fingerprint likelihood (calibrated DFS dropout `p_det(μ)`, band-specific `σ`)
 *     - Optional continuous AP log-distance + Bresenham wall-raycast geometry (`aps.json`)
 *     - Optional IEEE 802.11mc / 802.11az Wi-Fi RTT asymmetric NLOS range-ring factor
 *  3. Wall-aware 1.2 m walkable grid HMM on `nav{f}.u16` (geodesic BFS transition, RF-stationarity
 *     super-scan stacking, floor Bayes-factor hysteresis, ZERO IMU!)
 *  4. Same-room walkable medoid projection & fine 0.3 m `nav2.u16` snap + full dev telemetry.
 */
class DevWifiOnlyLocator(
    private val navGrids: Map<Int, NavGrid2D>,
    private val defaultFloor: Int = 2,
) {
    /** Same-room 1.5 m walkable spatial radio bin storing Huber-mean RSSI, empirical std & detection rate. */
    private class RadioBin(
        val id: Int,
        val floor: Int,
        val xAbs: Double,
        val yAbs: Double,
        val roomId: Int,
        val superCellId: Int,
        val nScans: Int,
        val radioIds: IntArray,     // sorted physical radio ids
        val muRssi: FloatArray,     // Huber mean RSSI dBm
        val sigmaEmp: FloatArray,   // empirical within-bin RSSI std dB
        val obsRate: FloatArray,    // empirical fraction seen in bin
        val topRadios: IntArray,    // top-24 strongest physical radios >= -88 dBm
    ) {
        fun indexOf(radioId: Int): Int = java.util.Arrays.binarySearch(radioIds, radioId)
    }

    private val radioDict = HashMap<String, Int>()
    private val radioBand = ArrayList<Int>() // 24, 5, 6, or 0
    private val bins = ArrayList<RadioBin>()
    private val binsByFloor = HashMap<Int, ArrayList<RadioBin>>()
    private val localizedAps = HashMap<Int, LocalizedAp>() // radioId -> LocalizedAp
    private val localizedApByBssid = HashMap<String, LocalizedAp>()

    // Filter state (100% pure Wi-Fi / RTT — ZERO IMU state!)
    private var prevPosteriorFloor: Int = defaultFloor
    private var prevSupport = HashMap<Int, Double>() // superCellId -> posterior prob on prevPosteriorFloor
    private var lastScanNs: Long = 0L
    private var displayFloor: Int = defaultFloor
    private var pendingFloor: Int = 0
    private var pendingFloorCount: Int = 0

    // Online persistent cross-device RSSI offset Δ_dev (dB)
    private var devOffsetDb: Double = 0.0
    private var devOffsetUpdates: Int = 0

    // Wi-Fi-only RF-stationarity super-scan stacking buffer (RF ZUPT — ZERO accelerometer!)
    private val recentRadioScans = ArrayDeque<Map<Int, Float>>()
    private var rfStationaryStreak: Int = 0

    @Volatile var lastFix: DevWifiFix? = null; private set

    // =========================================================================
    // Radio Map & AP Geometry Loading
    // =========================================================================

    /** Loads packed `assets/radio/wifi.json` produced by `mv/navigator/app/tools/build_assets.py`. */
    fun loadPackedWifiJson(wifiJsonText: String): Int {
        val root = JSONObject(wifiJsonText)
        val bssids = root.getJSONArray("bssids")
        val bssList = Array(bssids.length()) { normalizeBssid(bssids.getString(it)) }
        val fields = root.getJSONArray("fields")
        val fx = HashMap<String, Int>()
        for (i in 0 until fields.length()) fx[fields.getString(i)] = i

        val ptsArr = root.getJSONArray("points")
        val rawFps = ArrayList<RawWifiFingerprint>(ptsArr.length())
        for (i in 0 until ptsArr.length()) {
            val p = ptsArr.getJSONArray(i)
            val apIdx = p.getJSONArray(fx.getValue("ap_idx"))
            val rs = p.getJSONArray(fx.getValue("rssi"))
            val apMap = HashMap<String, Float>(apIdx.length() * 2)
            for (k in 0 until apIdx.length()) {
                apMap[bssList[apIdx.getInt(k)]] = rs.getDouble(k).toFloat()
            }
            rawFps.add(
                RawWifiFingerprint(
                    floor = p.getInt(fx.getValue("floor")),
                    xAbs = p.getDouble(fx.getValue("x")),
                    yAbs = p.getDouble(fx.getValue("y")),
                    outdoor = (fx["outdoor"]?.let { p.getInt(it) } ?: 0) == 1,
                    nScans = p.optInt(fx["nScans"] ?: -1, 1),
                    apRssi = apMap,
                ),
            )
        }
        return buildSameRoomRadioBins(rawFps)
    }

    /** Builds 1.5 m same-room walkable physical-radio bins from raw fingerprints (prevents cross-wall merging!). */
    fun buildSameRoomRadioBins(fingerprints: List<RawWifiFingerprint>): Int {
        bins.clear()
        binsByFloor.clear()
        radioDict.clear()
        radioBand.clear()

        // Group by (floor, roomId, floor(x/1.5), floor(y/1.5)) so fingerprints across a wall NEVER merge!
        data class BinKey(val floor: Int, val roomId: Int, val bx: Int, val by: Int)
        val grouped = LinkedHashMap<BinKey, ArrayList<RawWifiFingerprint>>()
        for (fp in fingerprints) {
            if (fp.outdoor || fp.apRssi.isEmpty()) continue
            val grid = navGrids[fp.floor]
            val roomId = grid?.roomIdAt(fp.xAbs, fp.yAbs) ?: 0
            val snappedRoom = if (roomId != 0) roomId else grid?.snapWalkableFine(fp.xAbs, fp.yAbs, 2.5)?.third ?: 0
            val key = BinKey(fp.floor, snappedRoom, floor(fp.xAbs / 1.5).toInt(), floor(fp.yAbs / 1.5).toInt())
            grouped.getOrPut(key) { ArrayList() }.add(fp)
        }

        for ((key, list) in grouped) {
            var sx = 0.0; var sy = 0.0
            val perRadioObs = HashMap<Int, ArrayList<Float>>()
            for (fp in list) {
                sx += fp.xAbs; sy += fp.yAbs
                val collapsed = collapseBssidsToPhysicalRadios(fp.apRssi)
                for ((rid, rssi) in collapsed) {
                    perRadioObs.getOrPut(rid) { ArrayList() }.add(rssi)
                }
            }
            if (perRadioObs.isEmpty()) continue
            val cx = sx / list.size
            val cy = sy / list.size
            val grid = navGrids[key.floor]
            val snapped = grid?.snapWalkableFine(cx, cy, 4.0, key.roomId)
            val bx = snapped?.first ?: cx
            val by = snapped?.second ?: cy
            val finalRoom = snapped?.third ?: key.roomId
            val superId = grid?.nearestSuperCell(bx, by, 5) ?: -1

            val sortedIds = perRadioObs.keys.sorted().toIntArray()
            val mus = FloatArray(sortedIds.size)
            val sigs = FloatArray(sortedIds.size)
            val rates = FloatArray(sortedIds.size)
            val nFps = list.size
            for (i in sortedIds.indices) {
                val vals = perRadioObs.getValue(sortedIds[i])
                val mu = huberMean(vals)
                mus[i] = mu
                rates[i] = (vals.size.toFloat() / nFps).coerceIn(0.05f, 1.0f)
                sigs[i] = if (vals.size >= 3) {
                    var s2 = 0.0
                    for (v in vals) { val d = v - mu; s2 += d * d }
                    sqrt(s2 / (vals.size - 1)).toFloat().coerceIn(0.5f, 8.0f)
                } else 0f
            }
            val top24 = sortedIds.indices
                .filter { mus[it] >= -88f }
                .sortedByDescending { mus[it] }
                .take(24)
                .map { sortedIds[it] }
                .toIntArray()

            val bin = RadioBin(
                id = bins.size,
                floor = key.floor,
                xAbs = bx,
                yAbs = by,
                roomId = finalRoom,
                superCellId = superId,
                nScans = nFps,
                radioIds = sortedIds,
                muRssi = mus,
                sigmaEmp = sigs,
                obsRate = rates,
                topRadios = top24,
            )
            bins.add(bin)
            binsByFloor.getOrPut(key.floor) { ArrayList() }.add(bin)
        }
        return bins.size
    }

    /** Registers optional offline-localized AP coordinates (`aps.json`) for open-hall & uncalibrated-room geometry + RTT. */
    fun setLocalizedAps(aps: List<LocalizedAp>) {
        localizedAps.clear()
        localizedApByBssid.clear()
        for (ap in aps) {
            val rid = internRadioKey(ap.radioKey, bandFromKey(ap.radioKey))
            localizedAps[rid] = ap
            for (b in ap.bssids) localizedApByBssid[normalizeBssid(b)] = ap
            localizedApByBssid[ap.radioKey.lowercase()] = ap
        }
    }

    /** Parses `aps.json` exported by `calib_process.py`. */
    fun loadLocalizedApsJson(jsonText: String): Int {
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("aps") ?: return 0
        val out = ArrayList<LocalizedAp>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (!o.optBoolean("reliable", true)) continue
            val bss = ArrayList<String>()
            val ba = o.optJSONArray("bssids")
            if (ba != null) for (k in 0 until ba.length()) bss.add(normalizeBssid(ba.getString(k)))
            val rk = o.optString("radioKey", o.optString("key", bss.firstOrNull() ?: continue))
            out.add(
                LocalizedAp(
                    radioKey = rk,
                    floor = o.optInt("floor", defaultFloor),
                    xAbs = o.getDouble("x"),
                    yAbs = o.getDouble("y"),
                    p0Dbm = o.optDouble("p0", -38.0),
                    pathLossN = o.optDouble("n", 2.8),
                    rmseDb = o.optDouble("rmse", 4.9),
                    radiusM = o.optDouble("radius", 4.5),
                    ambiguous = o.optBoolean("ambiguous", false),
                    bssids = bss,
                ),
            )
        }
        setLocalizedAps(out)
        return out.size
    }

    fun reset() {
        prevSupport.clear()
        lastScanNs = 0L
        displayFloor = defaultFloor
        prevPosteriorFloor = defaultFloor
        pendingFloor = 0
        pendingFloorCount = 0
        devOffsetDb = 0.0
        devOffsetUpdates = 0
        recentRadioScans.clear()
        rfStationaryStreak = 0
        lastFix = null
    }

    // =========================================================================
    // Core Update: Pure Wi-Fi + Optional 802.11mc RTT (ZERO IMU!)
    // =========================================================================

    /**
     * Processes one fresh Wi-Fi scan (+ optional 802.11mc/az RTT ranging burst) and returns an exact
     * walkable position fix on `nav{f}.u16`.
     *
     * Guaranteed ZERO IMU / PDR / barometer contamination.
     */
    fun onWifiScan(
        tNs: Long,
        readings: List<WifiApReading>,
        rttMeasurements: List<RttMeasurement> = emptyList(),
        optionalCompassHeadingRad: Double = Double.NaN,
    ): DevWifiFix? {
        val tStart = System.nanoTime()
        if (readings.isEmpty() && rttMeasurements.isEmpty()) return lastFix

        val dtSec = if (lastScanNs > 0L) ((tNs - lastScanNs) / 1e9).coerceIn(0.25, 60.0) else 2.0

        // --- Stage 1: Physical-Radio Aggregation & Sanitization ---
        val groupedRssi = HashMap<Int, ArrayList<Float>>(readings.size)
        var knownRadioCount = 0
        val seenKnown = HashSet<Int>()
        for (r in readings) {
            if (r.rssiDbm < -100f || r.rssiDbm > -10f) continue
            val norm = normalizeBssid(r.bssid)
            val band = freqToBand(r.frequencyMhz)
            // Lookup using band-specific key first, then band-agnostic key (for legacy wifi.json without freq)
            val keyWithBand = toPhysicalRadioKey(norm, band)
            val keyNoBand = toPhysicalRadioKey(norm, 0)
            val rid = radioDict[keyWithBand] ?: radioDict[keyNoBand] ?: continue
            groupedRssi.getOrPut(rid) { ArrayList(4) }.add(r.rssiDbm)
            if (seenKnown.add(rid)) knownRadioCount++
        }

        // Collapse virtual BSSIDs of each physical radio via median RSSI
        val currentScan = HashMap<Int, Float>(groupedRssi.size * 2)
        for ((rid, list) in groupedRssi) {
            currentScan[rid] = medianFloat(list)
        }

        // Wi-Fi-only RF-stationarity detection (RF ZUPT) + super-scan stacking (ZERO IMU!)
        var rfStationary = false
        val prevScan = recentRadioScans.peekLast()
        if (prevScan != null && currentScan.size >= 4) {
            val rfDrift = interScanRadioDriftDb(currentScan, prevScan)
            if (rfDrift < 3.0) {
                rfStationaryStreak++
                rfStationary = rfStationaryStreak >= 2
            } else {
                rfStationaryStreak = 0
                recentRadioScans.clear()
            }
        }
        recentRadioScans.addLast(currentScan)
        while (recentRadioScans.size > 5) recentRadioScans.removeFirst()

        val effectiveScan: Map<Int, Float> = if (rfStationary && recentRadioScans.size >= 2) {
            stackRadioScans(recentRadioScans)
        } else {
            currentScan
        }

        val scanTop24 = effectiveScan.entries
            .filter { it.value >= -88f }
            .sortedByDescending { it.value }
            .take(24)
            .map { it.key }
            .toIntArray()

        // Validated IEEE 802.11mc/az RTT measurements (strict quality gate)
        val validRtt = rttMeasurements.mapNotNull { m ->
            if (m.status != 0 || m.numSuccessful < 2 || m.distanceMm !in 100..150_000) return@mapNotNull null
            val norm = normalizeBssid(m.bssid)
            val ap = localizedApByBssid[norm]
                ?: localizedApByBssid[toPhysicalRadioKey(norm, 0)]
                ?: return@mapNotNull null
            if (ap.radiusM > 3.5) return@mapNotNull null
            m to ap
        }

        if (effectiveScan.isEmpty() && validRtt.isEmpty()) return lastFix

        // Applied device gain offset (only when |Δ_dev| >= 3.5 dB)
        val appliedOffset = if (abs(devOffsetDb) >= 3.5) devOffsetDb else 0.0

        // --- Stage 2A: Radio-Deduplicated WKNN Global Shortlist ---
        data class ScoredBin(val bin: RadioBin, val rawSim: Float, val logLGauss: Double, val logLWknn: Double)
        val scored = ArrayList<ScoredBin>(bins.size)
        var bestRawSim = 0f
        for (bin in bins) {
            val raw = radioDeduplicatedSim(effectiveScan, scanTop24, bin, appliedOffset)
            if (raw > bestRawSim) bestRawSim = raw
            if (raw >= 0.08f) {
                val logG = censoredHuberGaussianLogLik(effectiveScan, scanTop24, bin, appliedOffset)
                val logW = 4.0 * ln(max(0.05, raw.toDouble()))
                scored.add(ScoredBin(bin, raw, logG, logW))
            }
        }
        scored.sortByDescending { it.rawSim }

        // Update online persistent device offset Δ_dev on high-confidence matches
        val topMatch = scored.firstOrNull()
        if (topMatch != null && topMatch.rawSim >= 0.40f) {
            updateDeviceOffset(effectiveScan, topMatch.bin)
        }

        // Compute raw single-scan WKNN centroid (for dev diagnostics HUD)
        var wknnX = Double.NaN; var wknnY = Double.NaN; var wknnFloor = displayFloor
        if (scored.isNotEmpty()) {
            wknnFloor = scored[0].bin.floor
            val topK = scored.asSequence().filter { it.bin.floor == wknnFloor }.take(5).toList()
            var ws = 0.0; var sx = 0.0; var sy = 0.0
            for (sb in topK) {
                val w = sb.rawSim.toDouble().pow(4)
                ws += w; sx += w * sb.bin.xAbs; sy += w * sb.bin.yAbs
            }
            if (ws > 0.0) { wknnX = sx / ws; wknnY = sy / ws }
        }

        // Check radio validity (or uncalibrated AP-geometry / RTT fallback)
        val maxRssi = effectiveScan.values.maxOrNull() ?: -100f
        val calibratedZone = bestRawSim >= 0.20f && (knownRadioCount >= 3 || bestRawSim >= 0.40f)
        val uncalibratedFallback = !calibratedZone && ((knownRadioCount >= 5 && maxRssi >= -75f && localizedAps.isNotEmpty()) || validRtt.isNotEmpty())
        if (!calibratedZone && !uncalibratedFallback) {
            lastScanNs = tNs
            return lastFix
        }

        // --- Stage 2B/C/D + Stage 3: Wall-Aware Walkable 1.2 m Grid HMM (ZERO IMU!) ---
        // Floor likelihood votes across all candidate floors
        val floorVotes = HashMap<Int, Double>()
        for (sb in scored.take(15)) {
            val w = sb.rawSim.toDouble().pow(4)
            floorVotes[sb.bin.floor] = (floorVotes[sb.bin.floor] ?: 0.0) + w
        }
        if (floorVotes.isEmpty()) floorVotes[displayFloor] = 1.0
        val totalFloorVote = floorVotes.values.sum().coerceAtLeast(1e-9)
        val bestFloorEntry = floorVotes.maxByOrNull { it.value }!!
        val candFloor = bestFloorEntry.key
        val candFloorProb = bestFloorEntry.value / totalFloorVote

        // Floor Bayes-factor hysteresis (P > 0.70 x 2 scans OR P > 0.92 x 1 confident scan)
        if (candFloor != displayFloor) {
            if (candFloorProb > 0.92 && bestRawSim >= 0.35f) {
                displayFloor = candFloor; pendingFloor = 0; pendingFloorCount = 0
                prevSupport.clear()
            } else if (candFloorProb > 0.70) {
                if (pendingFloor == candFloor) {
                    pendingFloorCount++
                    if (pendingFloorCount >= 2) {
                        displayFloor = candFloor; pendingFloor = 0; pendingFloorCount = 0
                        prevSupport.clear()
                    }
                } else {
                    pendingFloor = candFloor; pendingFloorCount = 1
                }
            } else {
                pendingFloor = 0; pendingFloorCount = 0
            }
        } else {
            pendingFloor = 0; pendingFloorCount = 0
        }

        val grid = navGrids[displayFloor] ?: navGrids.values.first()

        // Sparse Active Set A_t (<= 1,500 walkable super-cells):
        // Geodesic ROI around previous posterior support UNION 6 m walkable neighborhoods around top-10 peaks
        val peakSeeds = ArrayList<Int>(16)
        for (sb in scored.asSequence().filter { it.bin.floor == displayFloor }.take(10)) {
            if (sb.bin.superCellId >= 0) peakSeeds.add(sb.bin.superCellId)
        }
        if (peakSeeds.isEmpty() && validRtt.isNotEmpty()) {
            val ap0 = validRtt.first().second
            val sc = grid.nearestSuperCell(ap0.xAbs, ap0.yAbs, 10)
            if (sc >= 0) peakSeeds.add(sc)
        }
        if (peakSeeds.isEmpty() && localizedAps.isNotEmpty()) {
            // Seed around strongest observed reliable AP
            val bestAp = effectiveScan.entries.sortedByDescending { it.value }
                .firstNotNullOfOrNull { localizedAps[it.key] }
            if (bestAp != null) {
                val sc = grid.nearestSuperCell(bestAp.xAbs, bestAp.yAbs, 10)
                if (sc >= 0) peakSeeds.add(sc)
            }
        }

        val activeSet = LinkedHashSet<Int>(1600)
        // 1) Geodesic transition prediction from previous posterior support (ZERO wall crossing!)
        val predProb = HashMap<Int, Double>(1600)
        val sigmaMove = if (rfStationary) 0.7 else sqrt(1.5 * 1.5 + (1.4 * dtSec) * (1.4 * dtSec))
        val maxWalkDist = if (rfStationary) 4.0 else min(32.0, 2.0 * dtSec + 4.0)
        val epsGlobal = 0.02

        if (prevSupport.isNotEmpty() && prevPosteriorFloor == displayFloor) {
            val topPrev = prevSupport.entries.sortedByDescending { it.value }.take(40)
            val prevSeeds = topPrev.map { it.key }
            val roiDist = grid.geodesicNeighborhood(prevSeeds, maxDistM = max(18.0, maxWalkDist + 4.0), maxNodes = 1100)
            activeSet.addAll(roiDist.keys)

            // Propagate probability mass along walkable geodesic distances
            val twoSigma2 = 2.0 * sigmaMove * sigmaMove
            for ((srcId, srcProb) in topPrev) {
                if (srcProb < 1e-4) continue
                val localDists = grid.geodesicNeighborhood(listOf(srcId), maxDistM = maxWalkDist, maxNodes = 160)
                var zNorm = 0.0
                for ((_, d) in localDists) zNorm += exp(-(d * d) / twoSigma2)
                if (zNorm <= 1e-12) continue
                val scaleW = (1.0 - epsGlobal) * srcProb / zNorm
                for ((dstId, d) in localDists) {
                    predProb[dstId] = (predProb[dstId] ?: 0.0) + scaleW * exp(-(d * d) / twoSigma2)
                }
            }
        }

        // 2) Union with 6 m walkable neighborhoods around global top-10 peaks (instant kidnapped-robot recovery)
        val peakCells = grid.geodesicNeighborhood(peakSeeds, maxDistM = if (calibratedZone) 6.0 else 18.0, maxNodes = 450)
        activeSet.addAll(peakCells.keys)
        if (activeSet.isEmpty()) {
            lastScanNs = tNs
            return lastFix
        }
        val peakUniform = (if (predProb.isEmpty()) 1.0 else epsGlobal) / max(1, peakCells.size)
        for (cid in peakCells.keys) {
            predProb[cid] = (predProb[cid] ?: 0.0) + peakUniform
        }

        // Index scored bins on this floor for fast spatial interpolation to super-cells
        val floorBins = scored.filter { it.bin.floor == displayFloor }.take(40)
        val obsReliableAps = effectiveScan.entries.mapNotNull { (rid, rssi) ->
            localizedAps[rid]?.let { ap -> Triple(rid, rssi, ap) }
        }

        val wFp = if (calibratedZone) 0.65 else 0.0
        val wWknn = if (calibratedZone) 0.15 else 0.0
        val wAp = if (calibratedZone) (if (obsReliableAps.isNotEmpty()) 0.20 else 0.0) else 1.0
        val wRtt = if (validRtt.isNotEmpty()) 1.0 else 0.0

        // Evaluate Stage-2 composite log-likelihood on every walkable cell in active set A_t
        val logPost = HashMap<Int, Double>(activeSet.size * 2)
        var maxLogPost = Double.NEGATIVE_INFINITY
        var bestApGeomX = Double.NaN; var bestApGeomY = Double.NaN; var bestApLogL = Double.NEGATIVE_INFINITY

        for (cid in activeSet) {
            val sc = grid.superCells[cid]
            val prior = (predProb[cid] ?: (1e-6 / activeSet.size)).coerceAtLeast(1e-9)

            // Interpolate nearest same-room radio bin log-likelihoods (Gaussian kernel sigma = 2.2 m)
            var logFp = -18.0
            var logWk = -12.0
            if (floorBins.isNotEmpty() && calibratedZone) {
                var wSum = 0.0; var fpSum = 0.0; var wkSum = 0.0
                for (sb in floorBins) {
                    val d = hypot(sc.xAbs - sb.bin.xAbs, sc.yAbs - sb.bin.yAbs)
                    if (d > 8.0) continue
                    val roomPenalty = if (sb.bin.roomId != 0 && sc.roomId != 0 && sb.bin.roomId != sc.roomId) 0.25 else 1.0
                    val k = exp(-(d * d) / (2.0 * 2.2 * 2.2)) * roomPenalty
                    wSum += k
                    fpSum += k * sb.logLGauss
                    wkSum += k * sb.logLWknn
                }
                if (wSum > 1e-6) {
                    logFp = fpSum / wSum
                    logWk = wkSum / wSum
                }
            }

            // Continuous AP Log-Distance + Wall-Raycast Geometry
            val logAp = if (wAp > 0.0 && obsReliableAps.isNotEmpty()) {
                val v = apLogDistanceLogLik(sc, displayFloor, grid, obsReliableAps, appliedOffset)
                if (v > bestApLogL) { bestApLogL = v; bestApGeomX = sc.xAbs; bestApGeomY = sc.yAbs }
                v
            } else 0.0

            // Optional IEEE 802.11mc/az Wi-Fi RTT Range-Ring Factor (asymmetric NLOS Huber)
            val logRtt = if (wRtt > 0.0 && validRtt.isNotEmpty()) {
                rttRangeRingLogLik(sc, displayFloor, grid, validRtt)
            } else 0.0

            val lp = ln(prior) + wFp * logFp + wWknn * logWk + wAp * logAp + wRtt * logRtt
            logPost[cid] = lp
            if (lp > maxLogPost) maxLogPost = lp
        }

        // Normalize posterior on active walkable set
        val post = HashMap<Int, Double>(logPost.size * 2)
        var sumExp = 0.0
        for ((cid, lp) in logPost) {
            val e = exp((lp - maxLogPost).coerceAtLeast(-50.0))
            post[cid] = e
            sumExp += e
        }
        val invSum = 1.0 / sumExp.coerceAtLeast(1e-12)
        var mapCellId = -1; var mapProb = -1.0
        for (entry in post.entries) {
            val p = entry.value * invSum
            entry.setValue(p)
            if (p > mapProb) { mapProb = p; mapCellId = entry.key }
        }

        // Save sparse support for next Wi-Fi scan
        prevSupport.clear()
        for ((cid, p) in post) if (p >= 1e-4) prevSupport[cid] = p
        prevPosteriorFloor = displayFloor
        lastScanNs = tNs

        // --- Stage 4: Same-Room Walkable Medoid Projection & Fine 0.3 m nav2.u16 Snap ---
        val modeNeighborhood = grid.geodesicNeighborhood(listOf(mapCellId), maxDistM = 6.0, maxNodes = 250)
        var mw = 0.0; var mx = 0.0; var my = 0.0
        for (cid in modeNeighborhood.keys) {
            val p = post[cid] ?: continue
            val sc = grid.superCells[cid]
            mw += p; mx += p * sc.xAbs; my += p * sc.yAbs
        }
        val rawMeanX = if (mw > 1e-9) mx / mw else grid.superCells[mapCellId].xAbs
        val rawMeanY = if (mw > 1e-9) my / mw else grid.superCells[mapCellId].yAbs
        val modeRoomId = grid.superCells[mapCellId].roomId

        // Verify fine 0.3 m nav2.u16: if weighted mean lands on a pillar/wall corner, snap to walkable medoid inside same room!
        val finalX: Double
        val finalY: Double
        val finalRoomId: Int
        if (grid.isWalkable(rawMeanX, rawMeanY)) {
            finalX = rawMeanX
            finalY = rawMeanY
            finalRoomId = grid.roomIdAt(rawMeanX, rawMeanY)
        } else {
            val medoidId = modeNeighborhood.keys.minByOrNull { cid ->
                val sc = grid.superCells[cid]
                hypot(sc.xAbs - rawMeanX, sc.yAbs - rawMeanY) + if (sc.roomId == modeRoomId) 0.0 else 4.0
            } ?: mapCellId
            val mSc = grid.superCells[medoidId]
            val snapped = grid.snapWalkableFine(rawMeanX, rawMeanY, 3.0, modeRoomId)
            if (snapped != null && hypot(snapped.first - rawMeanX, snapped.second - rawMeanY) < hypot(mSc.xAbs - rawMeanX, mSc.yAbs - rawMeanY)) {
                finalX = snapped.first; finalY = snapped.second; finalRoomId = snapped.third
            } else {
                finalX = mSc.xAbs; finalY = mSc.yAbs; finalRoomId = mSc.roomId
            }
        }

        // Honest 68% credible radius R_68 across full floor posterior
        val distProbs = post.entries.map { (cid, p) ->
            val sc = grid.superCells[cid]
            hypot(sc.xAbs - finalX, sc.yAbs - finalY) to p
        }.sortedBy { it.first }
        var cumP = 0.0
        var r68 = 1.5
        for ((d, p) in distProbs) {
            cumP += p
            if (cumP >= 0.68) { r68 = d; break }
        }
        val accRadius = r68.coerceIn(1.2, 28.0)

        val computeMs = (System.nanoTime() - tStart) / 1e6
        val telemetry = DevWifiTelemetry(
            rawBssidCount = readings.size,
            physicalRadioCount = currentScan.size,
            knownRadioCount = knownRadioCount,
            bestSimilarity = bestRawSim,
            estimatedDeviceOffsetDb = devOffsetDb,
            appliedDeviceOffsetDb = appliedOffset,
            rfStationary = rfStationary,
            stackedScans = recentRadioScans.size,
            rttUsedCount = validRtt.size,
            activeCellsEvaluated = activeSet.size,
            rawWknnXAbs = wknnX,
            rawWknnYAbs = wknnY,
            apGeomXAbs = bestApGeomX,
            apGeomYAbs = bestApGeomY,
            roomId = finalRoomId,
            floorProb = if (candFloor == displayFloor) candFloorProb else 1.0 - candFloorProb,
            scanGapSec = dtSec,
            computeTimeMs = computeMs,
        )

        val fix = DevWifiFix(
            tNs = tNs,
            floor = displayFloor,
            xAbs = finalX,
            yAbs = finalY,
            lx = Floor2Coords.absToLocalX(finalX, grid.centerX),
            ly = Floor2Coords.absToLocalY(finalY, grid.centerY),
            accRadius68M = accRadius,
            floorProb = telemetry.floorProb,
            roomId = finalRoomId,
            mode = PositioningMode.DEV_WIFI_ONLY,
            radioValid = calibratedZone || uncalibratedFallback,
            headingRad = optionalCompassHeadingRad,
            telemetry = telemetry,
        )
        lastFix = fix
        return fix
    }

    // =========================================================================
    // Stage 2 Mathematical Likelihood Models (Exact Spec Equations)
    // =========================================================================

    private fun radioDeduplicatedSim(scan: Map<Int, Float>, scanTop24: IntArray, bin: RadioBin, offsetDb: Double): Float {
        var sumAbs = 0.0; var nAbs = 0
        var sumScanI = 0.0; var sumBinI = 0.0; var nInter = 0
        val interScan = FloatArray(24); val interBin = FloatArray(24)

        for (rid in scanTop24) {
            val sv = (scan[rid] ?: continue) - offsetDb.toFloat()
            val idx = bin.indexOf(rid)
            if (idx >= 0) {
                val bv = bin.muRssi[idx]
                sumAbs += min(25.0, abs((sv - bv).toDouble()))
                if (nInter < 24) {
                    interScan[nInter] = sv; interBin[nInter] = bv
                    sumScanI += sv; sumBinI += bv; nInter++
                }
            } else {
                sumAbs += (sv + 95.0).coerceIn(3.0, 25.0)
            }
            nAbs++
        }
        for (rid in bin.topRadios) {
            if (scan.containsKey(rid)) continue
            val idx = bin.indexOf(rid)
            if (idx >= 0) {
                sumAbs += (bin.muRssi[idx] + 95.0).coerceIn(3.0, 25.0)
                nAbs++
            }
        }
        val dRad = if (nAbs == 0) 25.0 else sumAbs / nAbs

        // Day-0 zero-mean differential RSSI distance (strictly invariant to additive phone gain shifts!)
        val dDiff = if (nInter >= 3) {
            val mS = sumScanI / nInter; val mB = sumBinI / nInter
            var sd = 0.0
            for (k in 0 until nInter) sd += min(25.0, abs((interScan[k] - mS) - (interBin[k] - mB)))
            sd / nInter
        } else dRad

        return exp(-(0.80 * dRad + 0.20 * dDiff) / 8.5).toFloat()
    }

    /**
     * Censored Huber-Gaussian fingerprint log-likelihood calibrated to empirical 5 GHz DFS dropout
     * (`p_det(mu) <= 0.90`, `sigma_2.4G = 4.5 dB`, `sigma_5G = 5.0 dB`, Huber `delta = 2.5`,
     * effective-DOF tempering `min(1, 12 / |U|)`).
     */
    private fun censoredHuberGaussianLogLik(scan: Map<Int, Float>, scanTop24: IntArray, bin: RadioBin, offsetDb: Double): Double {
        val union = HashSet<Int>(48)
        for (id in scanTop24) union.add(id)
        for (id in bin.topRadios) union.add(id)
        if (union.isEmpty()) return -18.0

        var sumL = 0.0
        for (rid in union) {
            val band = radioBand.getOrElse(rid) { 5 }
            val sigmaBase = if (band == 24) 4.5 else 5.0
            val sValRaw = scan[rid]
            val bIdx = bin.indexOf(rid)

            if (sValRaw != null && bIdx >= 0) {
                val rPrime = sValRaw.toDouble() - offsetDb
                val mu = bin.muRssi[bIdx].toDouble()
                val sEmp = bin.sigmaEmp[bIdx].toDouble()
                val sigmaEff = sqrt(sigmaBase * sigmaBase + sEmp * sEmp)
                val pDet = calibratedPDet(mu, bin.obsRate[bIdx].toDouble(), bin.nScans)
                sumL += ln(pDet) - huberLoss((rPrime - mu) / sigmaEff, 2.5) - ln(sigmaEff)
            } else if (bIdx >= 0) {
                // Expected AP missed in this ~2 s sweep (capped nicely by pDet <= 0.92 -> >= -2.53 nats!)
                val mu = bin.muRssi[bIdx].toDouble()
                val pDet = calibratedPDet(mu, bin.obsRate[bIdx].toDouble(), bin.nScans)
                sumL += ln(max(0.08, 1.0 - pDet))
            } else if (sValRaw != null) {
                // Unmapped AP seen strongly in scan
                val rPrime = sValRaw.toDouble() - offsetDb
                val excess = max(0.0, rPrime + 93.0) / sigmaBase
                sumL += ln(0.05 + exp(-huberLoss(excess, 2.5)))
            }
        }
        val temper = min(1.0, 12.0 / union.size)
        return temper * sumL
    }

    private fun calibratedPDet(muDbm: Double, empRate: Double, nScans: Int): Double {
        val prior = (0.90 / (1.0 + exp(-0.14 * (muDbm + 82.0)))).coerceIn(0.05, 0.90)
        return if (nScans >= 5) {
            ((empRate * nScans + 2.0 * prior) / (nScans + 2.0)).coerceIn(0.05, 0.92)
        } else prior
    }

    private fun apLogDistanceLogLik(
        cell: NavGrid2D.SuperCell,
        floor: Int,
        grid: NavGrid2D,
        obsAps: List<Triple<Int, Float, LocalizedAp>>,
        offsetDb: Double,
    ): Double {
        if (obsAps.isEmpty()) return 0.0
        var sum = 0.0
        for ((_, rssi, ap) in obsAps) {
            val dHoriz = hypot(cell.xAbs - ap.xAbs, cell.yAbs - ap.yAbs)
            val d3 = sqrt(dHoriz * dHoriz + 2.5 * 2.5) // 2.5 m ceiling height
            val df = abs(floor - ap.floor)
            val walls = if (df == 0) grid.countWallCrossings(cell.xAbs, cell.yAbs, ap.xAbs, ap.yAbs, 4) else 0
            val predicted = ap.p0Dbm - 10.0 * ap.pathLossN * log10(d3) - 20.0 * df - 3.5 * walls
            val sigma = sqrt(ap.rmseDb * ap.rmseDb + 2.5 * 2.5)
            val w = (1.0 / (1.0 + ap.radiusM / 5.0)) * if (ap.ambiguous) 0.5 else 1.0
            sum += w * huberLoss((rssi.toDouble() - offsetDb - predicted) / sigma, 2.5)
        }
        return -(min(10.0, obsAps.size.toDouble()) / obsAps.size) * sum
    }

    private fun rttRangeRingLogLik(
        cell: NavGrid2D.SuperCell,
        floor: Int,
        grid: NavGrid2D,
        validRtt: List<Pair<RttMeasurement, LocalizedAp>>,
    ): Double {
        var sum = 0.0
        for ((m, ap) in validRtt) {
            val dMeas = m.distanceMm / 1000.0
            val dz = (floor - ap.floor) * 5.25 + 1.2
            val dPred = sqrt((cell.xAbs - ap.xAbs).pow(2) + (cell.yAbs - ap.yAbs).pow(2) + dz * dz)
            val e = dMeas - dPred
            val sigma = max(1.2, m.stdDevMm / 1000.0)
            sum -= if (e < 0.0) {
                // Physically impossible shorter-than-LOS range -> strict quadratic penalty
                (e * e) / (2.0 * sigma * sigma)
            } else {
                // Positive NLOS multipath tail -> wall-inflated forgiving Huber loss
                val walls = if (floor == ap.floor) grid.countWallCrossings(cell.xAbs, cell.yAbs, ap.xAbs, ap.yAbs, 4) else 2
                huberLoss(e / (sigma * (1.0 + 0.4 * walls)), 2.0)
            }
        }
        return sum
    }

    private fun updateDeviceOffset(scan: Map<Int, Float>, bestBin: RadioBin) {
        val residuals = ArrayList<Float>(24)
        for ((rid, rssi) in scan) {
            if (rssi < -80f) continue
            val idx = bestBin.indexOf(rid)
            if (idx >= 0 && bestBin.muRssi[idx] >= -80f) {
                residuals.add(rssi - bestBin.muRssi[idx])
            }
        }
        if (residuals.size < 15) return
        val medRes = medianFloat(residuals).toDouble()
        val alpha = if (devOffsetUpdates < 20) 0.15 else 0.05
        devOffsetDb = (devOffsetDb + alpha * (medRes - devOffsetDb)).coerceIn(-15.0, 15.0)
        devOffsetUpdates++
    }

    // =========================================================================
    // Radio Key & Robust Statistics Utilities
    // =========================================================================

    private fun collapseBssidsToPhysicalRadios(apRssi: Map<String, Float>): Map<Int, Float> {
        val grouped = HashMap<Int, ArrayList<Float>>(apRssi.size)
        for ((rawBssid, rssi) in apRssi) {
            val rk = toPhysicalRadioKey(normalizeBssid(rawBssid), 0)
            val rid = internRadioKey(rk, 0)
            grouped.getOrPut(rid) { ArrayList(3) }.add(rssi)
        }
        val out = HashMap<Int, Float>(grouped.size * 2)
        for ((rid, vals) in grouped) out[rid] = medianFloat(vals)
        return out
    }

    private fun internRadioKey(radioKey: String, band: Int): Int =
        radioDict.getOrPut(radioKey) {
            radioBand.add(band)
            radioBand.size - 1
        }

    private fun interScanRadioDriftDb(a: Map<Int, Float>, b: Map<Int, Float>): Double {
        var sum = 0.0; var n = 0
        for ((k, v) in a) {
            val w = b[k] ?: continue
            sum += abs((v - w).toDouble()); n++
        }
        return if (n < 3) 99.0 else sum / n
    }

    private fun stackRadioScans(scans: ArrayDeque<Map<Int, Float>>): Map<Int, Float> {
        val acc = HashMap<Int, ArrayList<Float>>(64)
        for (s in scans) for ((k, v) in s) acc.getOrPut(k) { ArrayList(scans.size) }.add(v)
        val out = HashMap<Int, Float>(acc.size * 2)
        for ((k, list) in acc) if (list.size * 2 >= scans.size) out[k] = huberMean(list)
        return out
    }

    companion object {
        fun normalizeBssid(raw: String): String = raw.replace("\u0000", "").trim().lowercase()

        fun freqToBand(freqMhz: Int): Int = when {
            freqMhz in 2400..2500 -> 24
            freqMhz in 4900..5900 -> 5
            freqMhz in 5925..7125 -> 6
            else -> 0
        }

        private fun bandFromKey(key: String): Int = when {
            key.endsWith(":24") -> 24
            key.endsWith(":5") -> 5
            key.endsWith(":6") -> 6
            else -> 0
        }

        /**
         * Collapses enterprise virtual BSSIDs (2.55–3.92x inflation) to their shared physical radio key:
         * bytes 2..5 + high nibble of byte 6 (+ optional RF band).
         */
        fun toPhysicalRadioKey(normBssid: String, band: Int = 0): String {
            val base = if (normBssid.length >= 16 && normBssid[2] == ':') {
                normBssid.substring(3, 16) + "x"
            } else normBssid
            return if (band > 0) "$base:$band" else base
        }

        fun huberLoss(z: Double, delta: Double): Double {
            val az = abs(z)
            return if (az <= delta) 0.5 * az * az else delta * (az - 0.5 * delta)
        }

        fun medianFloat(list: List<Float>): Float {
            if (list.size == 1) return list[0]
            val arr = list.toFloatArray()
            arr.sort()
            val mid = arr.size / 2
            return if (arr.size % 2 == 1) arr[mid] else 0.5f * (arr[mid - 1] + arr[mid])
        }

        fun huberMean(list: List<Float>, delta: Float = 4.0f): Float {
            if (list.size <= 2) return medianFloat(list)
            var mu = medianFloat(list)
            repeat(3) {
                var num = 0.0; var den = 0.0
                for (v in list) {
                    val r = abs(v - mu)
                    val w = if (r <= delta) 1.0 else (delta / r).toDouble()
                    num += w * v; den += w
                }
                if (den > 1e-6) mu = (num / den).toFloat()
            }
            return mu
        }
    }
}

// =============================================================================
// 5. Mode-Aware Router (Guarantees ZERO IMU Leakage in DEV_WIFI_ONLY!)
// =============================================================================

/**
 * Clean plug-in positioning mode router ready to drop into `com.gmcnav.navi.Positioning`.
 * Enforces strict zero-IMU isolation whenever `mode == PositioningMode.DEV_WIFI_ONLY`.
 */
class PositioningModeRouter(
    val wifiLocator: DevWifiOnlyLocator,
    private val navGrids: Map<Int, NavGrid2D>,
    @Volatile var mode: PositioningMode = PositioningMode.DEV_WIFI_ONLY,
) {
    private var pdrFloor: Int = 2
    private var pdrXAbs: Double = Double.NaN
    private var pdrYAbs: Double = Double.NaN
    private var pdrHeadingRad: Double = Double.NaN
    private var emaScanGapSec: Double = 2.0
    private var lastWifiNs: Long = 0L

    @Volatile var latestFix: DevWifiFix? = null; private set

    fun switchMode(newMode: PositioningMode) {
        mode = newMode
        if (newMode == PositioningMode.DEV_WIFI_ONLY) {
            // Wipe any accumulated PDR drift immediately!
            wifiLocator.lastFix?.let {
                pdrFloor = it.floor; pdrXAbs = it.xAbs; pdrYAbs = it.yAbs
                latestFix = it
            }
        }
    }

    /** Seeds starting point (used by IMU_MAP_ONLY or manual "Я здесь"). */
    fun seedAt(floor: Int, xAbs: Double, yAbs: Double, headingRad: Double = 0.0) {
        pdrFloor = floor; pdrXAbs = xAbs; pdrYAbs = yAbs; pdrHeadingRad = headingRad
    }

    /**
     * Handles an IMU step event (length in metres, map heading in radians).
     * Strictly NO-OP in `PositioningMode.DEV_WIFI_ONLY` (ZERO IMU corruption!).
     */
    fun onImuStep(tNs: Long, stepLengthM: Double, mapHeadingRad: Double): DevWifiFix? {
        if (mode == PositioningMode.DEV_WIFI_ONLY) {
            // HARD INVARIANT: IMU NEVER touches position in DEV_WIFI_ONLY mode!
            return latestFix
        }
        pdrHeadingRad = mapHeadingRad
        if (pdrXAbs.isNaN() || pdrYAbs.isNaN()) return latestFix
        val grid = navGrids[pdrFloor] ?: return latestFix

        // Wall-sliding step integration on nav2.u16 (zero wall crossing!)
        val slideOffsets = doubleArrayOf(0.0, 0.35, -0.35, 0.70, -0.70)
        var moved = false
        for (da in slideOffsets) {
            val h = mapHeadingRad + da
            val nx = pdrXAbs + stepLengthM * sin(h)
            val ny = pdrYAbs + stepLengthM * cos(h)
            if (grid.isWalkable(nx, ny)) {
                pdrXAbs = nx; pdrYAbs = ny; moved = true; break
            }
        }
        if (!moved) return latestFix

        val prev = latestFix
        val roomId = grid.roomIdAt(pdrXAbs, pdrYAbs)
        val fix = DevWifiFix(
            tNs = tNs,
            floor = pdrFloor,
            xAbs = pdrXAbs,
            yAbs = pdrYAbs,
            lx = Floor2Coords.absToLocalX(pdrXAbs, grid.centerX),
            ly = Floor2Coords.absToLocalY(pdrYAbs, grid.centerY),
            accRadius68M = ((prev?.accRadius68M ?: 2.5) + if (mode == PositioningMode.IMU_MAP_ONLY) 0.12 else 0.06).coerceAtMost(25.0),
            floorProb = prev?.floorProb ?: 1.0,
            roomId = roomId,
            mode = mode,
            radioValid = mode != PositioningMode.IMU_MAP_ONLY,
            headingRad = mapHeadingRad,
            telemetry = prev?.telemetry ?: emptyTelemetry(roomId),
        )
        latestFix = fix
        return fix
    }

    /** Handles a barometer floor delta event. Strictly NO-OP in `DEV_WIFI_ONLY`. */
    fun onBarometerDelta(tNs: Long, dir: Int) {
        if (mode == PositioningMode.DEV_WIFI_ONLY) return
        // Floor transitions in hybrid/IMU mode stay bounded to available floors
        val target = pdrFloor + dir
        if (navGrids.containsKey(target)) pdrFloor = target
    }

    /** Handles a fresh Wi-Fi + optional RTT scan according to active [mode]. */
    fun onWifiScan(
        tNs: Long,
        readings: List<WifiApReading>,
        rttMeasurements: List<RttMeasurement> = emptyList(),
        compassHeadingRad: Double = pdrHeadingRad,
    ): DevWifiFix? {
        if (mode == PositioningMode.IMU_MAP_ONLY) return latestFix

        if (lastWifiNs > 0L) {
            val dt = ((tNs - lastWifiNs) / 1e9).coerceIn(0.5, 60.0)
            emaScanGapSec = emaScanGapSec * 0.7 + dt * 0.3
        }
        lastWifiNs = tNs

        val wifiFix = wifiLocator.onWifiScan(tNs, readings, rttMeasurements, compassHeadingRad) ?: return latestFix
        if (mode == PositioningMode.DEV_WIFI_ONLY) {
            latestFix = wifiFix
            return wifiFix
        }

        // OPTIMAL_HYBRID: Cadence-adaptive authority (Regime A <= 4 s -> K = 0.78..0.85; Regime B >= 10 s -> K = 0.45)
        val grid = navGrids[wifiFix.floor] ?: navGrids.values.first()
        if (pdrXAbs.isNaN() || pdrFloor != wifiFix.floor) {
            pdrFloor = wifiFix.floor; pdrXAbs = wifiFix.xAbs; pdrYAbs = wifiFix.yAbs
        } else {
            val fastFrac = (1.0 - ((emaScanGapSec - 4.0) / 6.0).coerceIn(0.0, 1.0))
            val kAuth = 0.45 + 0.35 * fastFrac // 0.80 at 2 s cadence (zero PDR corruption!), 0.45 at 30 s throttled
            val bx = pdrXAbs + kAuth * (wifiFix.xAbs - pdrXAbs)
            val by = pdrYAbs + kAuth * (wifiFix.yAbs - pdrYAbs)
            val snapped = grid.snapWalkableFine(bx, by, 3.0, wifiFix.roomId)
            pdrXAbs = snapped?.first ?: wifiFix.xAbs
            pdrYAbs = snapped?.second ?: wifiFix.yAbs
        }
        val hybridFix = wifiFix.copy(
            xAbs = pdrXAbs,
            yAbs = pdrYAbs,
            lx = Floor2Coords.absToLocalX(pdrXAbs, grid.centerX),
            ly = Floor2Coords.absToLocalY(pdrYAbs, grid.centerY),
            mode = PositioningMode.OPTIMAL_HYBRID,
            headingRad = compassHeadingRad,
        )
        latestFix = hybridFix
        return hybridFix
    }

    private fun emptyTelemetry(roomId: Int) = DevWifiTelemetry(
        0, 0, 0, 0f, 0.0, 0.0, false, 0, 0, 0, Double.NaN, Double.NaN, Double.NaN, Double.NaN, roomId, 1.0, 0.0, 0.0,
    )
}

// =============================================================================
// 6. Android Wi-Fi + Passive Scan Harvest + Optional 802.11mc RTT Bridge
// =============================================================================

/**
 * Self-contained Android Wi-Fi & 802.11mc RTT acquisition helper for `DevWifiOnlyLocator`.
 *
 * Implements every field-tested S24 Ultra fix from `mv_wifi_architecture.md`:
 *  - Freshness filter (`age < 6 s` on `elapsedRealtimeNanos`)
 *  - 100 ms fast retry on driver abort (`EXTRA_RESULTS_UPDATED == false`) when unthrottled
 *  - API 30+ `wifi.isScanThrottleEnabled` live polling (never mis-triggers on busy driver!)
 *  - Throttled fallback: 30 s spaced `startScan()` + `NETWORK_PROVIDER` + 1 s `pollResults()` harvesting
 *  - Optional unthrottled `WifiRttManager.startRanging()` bursts on 802.11mc FTM-capable APs
 */
class AndroidDevWifiSource(
    private val ctx: Context,
    private val handler: Handler,
    private val onScan: (tNs: Long, aps: List<WifiApReading>, rtts: List<RttMeasurement>) -> Unit,
) {
    private val wifi: WifiManager = ctx.getSystemService(WifiManager::class.java)
    private val lm: LocationManager? = ctx.getSystemService(LocationManager::class.java)
    private val rttManager: WifiRttManager? =
        if (ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)) {
            ctx.getSystemService(WifiRttManager::class.java)
        } else null
    private val exec = Executor { handler.post(it) }

    @Volatile var isScanThrottled: Boolean = false; private set
    @Volatile var rttSupported: Boolean = rttManager != null; private set
    @Volatile var lastScanCount: Int = 0; private set

    private var running = false
    private var lastReqNs = 0L
    private var seenMaxTsUs = 0L
    private var latestRtt = emptyList<RttMeasurement>()
    private val netLocListener = LocationListener { }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (!running) return
            val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
            handler.post {
                if (!running) return@post
                if (updated) {
                    harvestResults(forceEmit = true)
                    if (!isScanThrottled) triggerScan()
                } else if (!isScanThrottled) {
                    // Critical 100 ms driver-abort retry (prevents 6 s watchdog halving S24 Ultra cadence!)
                    handler.postDelayed({ if (running && !isScanThrottled) triggerScan() }, 100L)
                }
            }
        }
    }

    private val pollTick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtimeNanos()
            if (Build.VERSION.SDK_INT >= 30) {
                val throttled = runCatching { wifi.isScanThrottleEnabled }.getOrDefault(false)
                if (throttled != isScanThrottled) {
                    isScanThrottled = throttled
                    if (throttled) startPassiveSysScans() else stopPassiveSysScans()
                }
            }
            // Unthrottled 1 s scanResults harvest catches system WifiScanner sweeps without broadcasts!
            harvestResults(forceEmit = false)
            val gap = now - lastReqNs
            if (!isScanThrottled && gap > 6_000_000_000L) triggerScan()
            else if (isScanThrottled && gap >= 30_000_000_000L) triggerScan()
            handler.postDelayed(this, 1000L)
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        if (Build.VERSION.SDK_INT >= 30) {
            isScanThrottled = runCatching { wifi.isScanThrottleEnabled }.getOrDefault(false)
        }
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ctx.registerReceiver(receiver, filter)
        }
        if (isScanThrottled) startPassiveSysScans()
        triggerScan()
        handler.postDelayed(pollTick, 1000L)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(pollTick)
        stopPassiveSysScans()
        runCatching { ctx.unregisterReceiver(receiver) }
    }

    @Suppress("DEPRECATION")
    private fun triggerScan() {
        lastReqNs = SystemClock.elapsedRealtimeNanos()
        val ok = runCatching { wifi.startScan() }.getOrDefault(false)
        if (!ok && !isScanThrottled) {
            handler.postDelayed({ if (running && !isScanThrottled) triggerScan() }, 1000L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startPassiveSysScans() {
        runCatching {
            lm?.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, netLocListener, handler.looper)
        }
    }

    private fun stopPassiveSysScans() {
        runCatching { lm?.removeUpdates(netLocListener) }
    }

    @SuppressLint("MissingPermission")
    private fun harvestResults(forceEmit: Boolean) {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val rawResults: List<ScanResult> = runCatching { wifi.scanResults }.getOrDefault(emptyList())
        if (rawResults.isEmpty()) return

        var maxTsUs = 0L
        val fresh = ArrayList<WifiApReading>(rawResults.size)
        val rttCandidates = ArrayList<ScanResult>(8)
        for (r in rawResults) {
            val ageNs = nowNs - r.timestamp * 1000L
            if (ageNs !in 0L..6_000_000_000L) continue
            if (r.timestamp > maxTsUs) maxTsUs = r.timestamp
            val bssid = r.BSSID ?: continue
            fresh.add(WifiApReading(bssid, r.level.toFloat(), r.frequency, r.timestamp))
            if (r.is80211mcResponder && rttCandidates.size < RangingRequest.getMaxPeers()) {
                rttCandidates.add(r)
            }
        }
        if (fresh.isEmpty()) return
        if (!forceEmit && maxTsUs <= seenMaxTsUs + 500_000L) return
        seenMaxTsUs = max(seenMaxTsUs, maxTsUs)
        lastScanCount++

        // Trigger unthrottled 802.11mc RTT burst asynchronously if responders are visible
        val rtt = rttManager
        if (rtt != null && rtt.isAvailable && rttCandidates.isNotEmpty()) {
            val req = RangingRequest.Builder().addAccessPoints(rttCandidates).build()
            runCatching {
                rtt.startRanging(req, exec, object : RangingResultCallback() {
                    override fun onRangingFailure(code: Int) {}
                    override fun onRangingResults(results: List<RangingResult>) {
                        latestRtt = results.mapNotNull { rr ->
                            val mac = rr.macAddress?.toString() ?: return@mapNotNull null
                            if (rr.status != RangingResult.STATUS_SUCCESS) return@mapNotNull null
                            RttMeasurement(
                                bssid = mac,
                                distanceMm = rr.distanceMm,
                                stdDevMm = rr.distanceStdDevMm,
                                numAttempted = rr.numAttemptedMeasurements,
                                numSuccessful = rr.numSuccessfulMeasurements,
                                status = rr.status,
                                rssiDbm = rr.rssi,
                            )
                        }
                    }
                })
            }
        }

        onScan(nowNs, fresh, latestRtt)
    }
}
