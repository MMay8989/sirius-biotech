package ru.siriusbiotech.nav30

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
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Positioning strategy isolation modes.
 *
 * - [IOS_IMU_MAP_ONLY]: 100% Wi-Fi-free iOS production mode (zero Wi-Fi/Location permissions):
 *   RBPF + NIO/PDR + Supercover Wall Rejection + Corridor Axis + 47 Doorways + Barometer Escalator
 *   Snap + Gravity-Invariant Geomagnetic `(Bv, Bh)` + ZUPT/ZARU.
 * - [OPTIMAL_HYBRID]: Android production mode adding Mahalanobis-gated Wi-Fi RSSI + optional
 *   IEEE 802.11mc/az RTT fusion to the full RBPF.
 * - [DEV_WIFI_ONLY]: Android developer / calibration QA mode: strictly ZERO IMU, Mag, or Baro
 *   contamination — emits pure walkable-snapped radio fixes only.
 */
enum class PositioningMode {
    IOS_IMU_MAP_ONLY,
    OPTIMAL_HYBRID,
    DEV_WIFI_ONLY,
}

/**
 * Bilinear sample from `magnetic_field_map.bin` / `mag2.bin` in gravity-aligned components (`μT`).
 *
 * - [bvUt]: downward vertical geomagnetic component (`B_v = -(B_body · u_up)`).
 * - [bhUt]: horizontal geomagnetic magnitude (`B_h = ||B_body + B_v * u_up||`), or `NaN` for 1-channel `|B|` maps.
 * - [normUt]: total geomagnetic magnitude `hypot(bvUt, bhUt)` (or channel 0 in 1-channel mode).
 */
data class MagneticFieldSample(
    val bvUt: Double,
    val bhUt: Double,
    val normUt: Double,
    val isTwoChannel: Boolean,
)

/**
 * Compact `magnetic_field_map.bin` / `mag2.bin` geomagnetic anomaly raster (100% available on iOS
 * with zero Wi-Fi/Location permissions!).
 *
 * Binary format (`MAG2` little-endian):
 * - bytes `0..3`: ASCII magic `"MAG2"` (`0x4D, 0x41, 0x47, 0x32`)
 * - bytes `4..5`: uint16 `version` (`1`)
 * - bytes `6..7`: uint16 `channels` (`2` = `(Bv, Bh)`, `1` = `|B|`)
 * - bytes `8..9`: uint16 `dtype` (`1` = float32, `2` = IEEE-754 float16)
 * - bytes `10..11`: uint16 `floorNumber`
 * - bytes `12..15`: int32 `cols`
 * - bytes `16..19`: int32 `rows`
 * - bytes `20..27`: float64 `x0` (absolute plan West edge, metres)
 * - bytes `28..35`: float64 `y1` (absolute plan North edge, metres)
 * - bytes `36..43`: float64 `res` (metres/cell, e.g. `0.60 m`)
 * - bytes `44..`: interleaved `[rows × cols × channels]` payload (`NaN` = unmapped cell)
 */
class GeomagneticFieldMap(
    val floorNumber: Int,
    val x0: Double,
    val y1: Double,
    val res: Double,
    val cols: Int,
    val rows: Int,
    val channels: Int,
    private val data: FloatArray,
) {
    private val invRes = 1.0 / res

    init {
        require(channels == 1 || channels == 2) { "channels must be 1 or 2, got $channels" }
        require(data.size == cols * rows * channels) {
            "GeomagneticFieldMap payload size ${data.size} != ${cols * rows * channels}"
        }
    }

    /** O(1) bilinear lookup in absolute plan metres; returns `null` if out-of-bounds or unmapped. */
    fun sample(xAbs: Double, yAbs: Double): MagneticFieldSample? {
        val buf = DoubleArray(3)
        if (!sampleInto(xAbs, yAbs, buf)) return null
        return MagneticFieldSample(
            bvUt = buf[0],
            bhUt = buf[1],
            normUt = buf[2],
            isTwoChannel = channels == 2,
        )
    }

    /**
     * Zero-allocation O(1) bilinear lookup writing `[bvUt, bhUt, normUt]` into [out] (length >= 3).
     * Returns `false` if out-of-bounds or unmapped.
     */
    fun sampleInto(xAbs: Double, yAbs: Double, out: DoubleArray): Boolean {
        val fx = (xAbs - x0) * invRes - 0.5
        val fy = (y1 - yAbs) * invRes - 0.5
        val c0 = floor(fx).toInt()
        val r0 = floor(fy).toInt()
        if (c0 < 0 || r0 < 0 || c0 >= cols - 1 || r0 >= rows - 1) return false

        val tx = (fx - c0).coerceIn(0.0, 1.0)
        val ty = (fy - r0).coerceIn(0.0, 1.0)
        val w00 = (1.0 - tx) * (1.0 - ty)
        val w10 = tx * (1.0 - ty)
        val w01 = (1.0 - tx) * ty
        val w11 = tx * ty

        val i00 = (r0 * cols + c0) * channels
        val i10 = (r0 * cols + c0 + 1) * channels
        val i01 = ((r0 + 1) * cols + c0) * channels
        val i11 = ((r0 + 1) * cols + c0 + 1) * channels

        val v00 = data[i00].toDouble()
        val v10 = data[i10].toDouble()
        val v01 = data[i01].toDouble()
        val v11 = data[i11].toDouble()
        if (!v00.isFinite() || !v10.isFinite() || !v01.isFinite() || !v11.isFinite()) return false
        val ch0 = w00 * v00 + w10 * v10 + w01 * v01 + w11 * v11

        if (channels == 2) {
            val h00 = data[i00 + 1].toDouble()
            val h10 = data[i10 + 1].toDouble()
            val h01 = data[i01 + 1].toDouble()
            val h11 = data[i11 + 1].toDouble()
            if (!h00.isFinite() || !h10.isFinite() || !h01.isFinite() || !h11.isFinite()) return false
            val ch1 = w00 * h00 + w10 * h10 + w01 * h01 + w11 * h11
            out[0] = ch0
            out[1] = ch1
            out[2] = hypot(ch0, ch1)
        } else {
            out[0] = ch0
            out[1] = Double.NaN
            out[2] = ch0
        }
        return true
    }

    /** Encodes this map to compact `MAG2` binary format (float32 or float16). */
    fun toBinaryBytes(useFloat16: Boolean = false): ByteArray {
        val headerSize = 44
        val elemBytes = if (useFloat16) 2 else 4
        val out = ByteArray(headerSize + data.size * elemBytes)
        out[0] = 'M'.code.toByte(); out[1] = 'A'.code.toByte(); out[2] = 'G'.code.toByte(); out[3] = '2'.code.toByte()
        writeU16LE(out, 4, 1)
        writeU16LE(out, 6, channels)
        writeU16LE(out, 8, if (useFloat16) 2 else 1)
        writeU16LE(out, 10, floorNumber)
        writeI32LE(out, 12, cols)
        writeI32LE(out, 16, rows)
        writeF64LE(out, 20, x0)
        writeF64LE(out, 28, y1)
        writeF64LE(out, 36, res)
        var off = headerSize
        if (useFloat16) {
            for (v in data) {
                writeU16LE(out, off, floatToHalfBits(v))
                off += 2
            }
        } else {
            for (v in data) {
                writeI32LE(out, off, v.toRawBits())
                off += 4
            }
        }
        return out
    }

    companion object {
        /** Parses `magnetic_field_map.bin` / `mag2.bin` (`MAG2` format). */
        fun fromBinaryBytes(bytes: ByteArray): GeomagneticFieldMap {
            require(bytes.size >= 44) { "magnetic_field_map.bin too short: ${bytes.size} bytes" }
            require(
                bytes[0] == 'M'.code.toByte() &&
                    bytes[1] == 'A'.code.toByte() &&
                    bytes[2] == 'G'.code.toByte() &&
                    bytes[3] == '2'.code.toByte()
            ) { "Invalid magnetic_field_map.bin magic header (expected 'MAG2')" }

            val version = readU16LE(bytes, 4)
            require(version == 1) { "Unsupported MAG2 version $version" }
            val channels = readU16LE(bytes, 6)
            val dtype = readU16LE(bytes, 8)
            val floor = readU16LE(bytes, 10)
            val cols = readI32LE(bytes, 12)
            val rows = readI32LE(bytes, 16)
            val x0 = readF64LE(bytes, 20)
            val y1 = readF64LE(bytes, 28)
            val res = readF64LE(bytes, 36)

            val total = cols * rows * channels
            val elemBytes = when (dtype) {
                1 -> 4
                2 -> 2
                else -> throw IllegalArgumentException("Unsupported MAG2 dtype=$dtype")
            }
            require(bytes.size >= 44 + total * elemBytes) {
                "Truncated MAG2 payload: got ${bytes.size}, need ${44 + total * elemBytes}"
            }
            val payload = FloatArray(total)
            var off = 44
            if (dtype == 1) {
                for (i in 0 until total) {
                    payload[i] = Float.fromBits(readI32LE(bytes, off))
                    off += 4
                }
            } else {
                for (i in 0 until total) {
                    payload[i] = halfBitsToFloat(readU16LE(bytes, off))
                    off += 2
                }
            }
            return GeomagneticFieldMap(floor, x0, y1, res, cols, rows, channels, payload)
        }
    }
}

/**
 * Escalator / stair vertical transition event emitted by [ThermalGuardedBaroEscalatorDetector].
 */
data class EscalatorSnapEvent(
    val timestampNs: Long,
    val direction: Int,          // +1 = ascending (pressure dropped), -1 = descending (pressure rose)
    val deltaPressureHpa: Double,
    val estimatedDeltaHeightM: Double,
    val durationSec: Double,
    val isEscalator: Boolean,    // true = constant-speed escalator ride (low step cadence); false = stairs
    val confidence: Double,
)

/**
 * Thermal- & IP68-grip-spike-guarded barometer escalator/stair detector.
 *
 * Directly fixes `mv`'s `69.1` false alarms/hour and Samsung S24 Ultra IP68 chassis pressure
 * spikes (`+4.3 to +15.8 hPa` = `-36 to -137.5 m` apparent altitude drop on flat floors!):
 * - Rejects rapid grip/thermal pressure transients (`|dp/dt| > 0.042 hPa/s`).
 * - Rejects pressure ramps within `3.0 s` of active screen touch or battery warming `> 0.3 °C/min`.
 * - Requires a sustained, constant-speed monotonic pressure ramp (`0.45–1.60 hPa` over `10–30 s`,
 *   average slope `0.015–0.042 hPa/s`) followed by a plateau (`|dp/dt| < 0.005 hPa/s`) to fire
 *   an escalator/stair landing snap onto `Вход № 1`, `Вход № 2`, or `Mini-escalator (Постерная сессия)`!
 */
class ThermalGuardedBaroEscalatorDetector {
    private var lpPressureHpa = Double.NaN
    private var lastSampleNs = -1L

    private val cap = 80 // 40 s at 2 Hz
    private val tsBuf = LongArray(cap)
    private val pBuf = DoubleArray(cap)
    private val stepRateBuf = DoubleArray(cap)
    private var head = 0
    private var count = 0

    private var activeRideDirection = 0
    private var rideStartNs = -1L
    private var rideStartPressure = 0.0
    private var ridePeakDeltaHpa = 0.0
    private var rideStepRateSum = 0.0
    private var rideStepRateCount = 0
    private var lastEmitNs = -1L

    /**
     * Feeds a barometric pressure reading (`hPa`).
     *
     * @param timestampNs monotonic nanoseconds
     * @param pressureHpa pressure in hectopascals (note: iOS `CMAltitudeData.pressure` is in `kPa` -> multiply by `10.0`!)
     * @param stepCadenceHz recent walking cadence (`0.0` while riding escalator motionless)
     * @param lastTouchTimestampNs last screen touch monotonic timestamp (`-1L` if unavailable)
     * @param batteryTempRiseCPerMin battery heating rate in `°C/min` (`0.0` if unavailable)
     */
    fun update(
        timestampNs: Long,
        pressureHpa: Double,
        stepCadenceHz: Double = 0.0,
        lastTouchTimestampNs: Long = -1L,
        batteryTempRiseCPerMin: Double = 0.0,
    ): EscalatorSnapEvent? {
        if (!pressureHpa.isFinite() || pressureHpa < 700.0 || pressureHpa > 1100.0) return null

        if (lastSampleNs < 0L) {
            lpPressureHpa = pressureHpa
            lastSampleNs = timestampNs
            pushHistory(timestampNs, lpPressureHpa, stepCadenceHz)
            return null
        }

        val dt = (timestampNs - lastSampleNs) * 1e-9
        if (dt <= 0.0) return null

        // 1 s low-pass filter on pressure
        val prevLp = lpPressureHpa
        val alpha = (dt / (dt + 1.0)).coerceIn(0.02, 0.8)
        lpPressureHpa += alpha * (pressureHpa - lpPressureHpa)
        lastSampleNs = timestampNs

        val instSlope = (lpPressureHpa - prevLp) / dt

        // Thermal & IP68 chassis squeeze rejection!
        val touchActive = lastTouchTimestampNs > 0L && (timestampNs - lastTouchTimestampNs) < 3_000_000_000L
        val batteryHeating = batteryTempRiseCPerMin > 0.30
        val spikeDetected = abs(instSlope) > 0.055 // > ~0.46 m/s exceeds escalator & normal stairs (grip spike!)
        if (touchActive || batteryHeating || spikeDetected) {
            if (spikeDetected) {
                // Abort any corrupted ramp immediately
                resetActiveRide()
            }
            return null
        }

        // Subsample history ring to ~2 Hz (every >= 0.45 s)
        val lastHistNs = if (count > 0) tsBuf[(head + count - 1) % cap] else -1L
        if (lastHistNs > 0L && (timestampNs - lastHistNs) < 450_000_000L) return null
        pushHistory(timestampNs, lpPressureHpa, stepCadenceHz)

        if (count < 8) return null // need >= 4 s history

        // Estimate 3-second rolling slope
        val slope3s = estimateSlopeOverSec(timestampNs, 3.0) ?: return null
        val absSlope = abs(slope3s)

        if (activeRideDirection == 0) {
            // Look for start of steady escalator/stair ramp: 0.015 .. 0.042 hPa/s (~0.13 .. 0.35 m/s)
            if (absSlope in 0.015..0.042) {
                val dir = if (slope3s < 0.0) +1 else -1 // pressure drops when ascending!
                if (isMonotonicOverSec(timestampNs, 3.0, dir)) {
                    activeRideDirection = dir
                    rideStartNs = timestampNs - 3_000_000_000L
                    rideStartPressure = pressureAtSecAgo(timestampNs, 3.0) ?: lpPressureHpa
                    ridePeakDeltaHpa = abs(lpPressureHpa - rideStartPressure)
                    rideStepRateSum = stepCadenceHz
                    rideStepRateCount = 1
                }
            }
            return null
        }

        // Currently tracking an active ride
        val rideDur = (timestampNs - rideStartNs) * 1e-9
        val signedDeltaP = lpPressureHpa - rideStartPressure
        val expectedSignDelta = if (activeRideDirection > 0) -signedDeltaP else signedDeltaP
        if (expectedSignDelta > ridePeakDeltaHpa) {
            ridePeakDeltaHpa = expectedSignDelta
        }
        rideStepRateSum += stepCadenceHz
        rideStepRateCount++

        // Abort if ride exceeds 35 s or reverses significantly (weather/HVAC drift)
        if (rideDur > 35.0 || expectedSignDelta < ridePeakDeltaHpa - 0.15) {
            resetActiveRide()
            return null
        }

        // Detect ride completion plateau: |dp/dt| < 0.006 hPa/s after >= 9 s and 0.45..1.60 hPa change
        val avgSlope = if (rideDur > 1e-3) ridePeakDeltaHpa / rideDur else 0.0
        val plateauReached = absSlope < 0.006 && rideDur >= 9.0
        if (plateauReached) {
            val cooldownOk = lastEmitNs < 0L || (timestampNs - lastEmitNs) > 15_000_000_000L
            val validMagnitude = ridePeakDeltaHpa in 0.45..1.60 && avgSlope in 0.015..0.045
            val avgCadence = rideStepRateSum / rideStepRateCount.coerceAtLeast(1)
            val isEsc = avgCadence < 0.45
            val dir = activeRideDirection
            val deltaP = signedDeltaP
            val deltaH = -8.43 * deltaP
            resetActiveRide()

            if (cooldownOk && validMagnitude) {
                lastEmitNs = timestampNs
                val conf = if (isEsc) 0.90 else 0.72
                return EscalatorSnapEvent(
                    timestampNs = timestampNs,
                    direction = dir,
                    deltaPressureHpa = deltaP,
                    estimatedDeltaHeightM = deltaH,
                    durationSec = rideDur,
                    isEscalator = isEsc,
                    confidence = conf,
                )
            }
        }
        return null
    }

    private fun pushHistory(ts: Long, p: Double, cadence: Double) {
        val idx = (head + count) % cap
        if (count < cap) count++ else head = (head + 1) % cap
        tsBuf[idx] = ts
        pBuf[idx] = p
        stepRateBuf[idx] = cadence
    }

    private fun pressureAtSecAgo(nowNs: Long, secAgo: Double): Double? {
        val targetNs = nowNs - (secAgo * 1e9).toLong()
        var bestIdx = -1
        var bestDiff = Long.MAX_VALUE
        for (i in 0 until count) {
            val pos = (head + i) % cap
            val diff = abs(tsBuf[pos] - targetNs)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIdx = pos
            }
        }
        return if (bestIdx >= 0 && bestDiff < 1_500_000_000L) pBuf[bestIdx] else null
    }

    private fun estimateSlopeOverSec(nowNs: Long, windowSec: Double): Double? {
        val cutoff = nowNs - (windowSec * 1e9).toLong()
        var firstPos = -1
        for (i in 0 until count) {
            val pos = (head + i) % cap
            if (tsBuf[pos] >= cutoff) {
                firstPos = pos
                break
            }
        }
        if (firstPos < 0) return null
        val lastPos = (head + count - 1) % cap
        val dt = (tsBuf[lastPos] - tsBuf[firstPos]) * 1e-9
        if (dt < windowSec * 0.6) return null
        return (pBuf[lastPos] - pBuf[firstPos]) / dt
    }

    private fun isMonotonicOverSec(nowNs: Long, windowSec: Double, direction: Int): Boolean {
        val cutoff = nowNs - (windowSec * 1e9).toLong()
        var prevP = Double.NaN
        var goodSteps = 0
        var totalSteps = 0
        for (i in 0 until count) {
            val pos = (head + i) % cap
            if (tsBuf[pos] < cutoff) continue
            val p = pBuf[pos]
            if (prevP.isFinite()) {
                totalSteps++
                val dp = p - prevP
                // direction +1 (ascending) => pressure drops (dp <= 0.003)
                if ((direction > 0 && dp <= 0.003) || (direction < 0 && dp >= -0.003)) {
                    goodSteps++
                }
            }
            prevP = p
        }
        return totalSteps >= 3 && goodSteps >= totalSteps - 1
    }

    private fun resetActiveRide() {
        activeRideDirection = 0
        rideStartNs = -1L
        ridePeakDeltaHpa = 0.0
        rideStepRateSum = 0.0
        rideStepRateCount = 0
    }

    fun reset() {
        lpPressureHpa = Double.NaN
        lastSampleNs = -1L
        head = 0
        count = 0
        lastEmitNs = -1L
        resetActiveRide()
    }
}

/**
 * Single IEEE 802.11mc/az Wi-Fi RTT range observation to a surveyed responder AP.
 */
data class RttRangeObservation(
    val bssid: String,
    val apXAbs: Double,
    val apYAbs: Double,
    val apHeightM: Double = 3.2,
    val distanceM: Double,
    val stdM: Double = 1.2,
)

/**
 * Android Wi-Fi RSSI (+ optional 802.11mc/az RTT) fix fed into [MapConstrainedRBPF.updateWifiFix].
 *
 * In [PositioningMode.OPTIMAL_HYBRID], fused strictly through 2D Mahalanobis outlier gating
 * (`d_M² <= chi2_2(0.99) = 9.2103`) so noisy multipath jumps are rejected instead of dragging
 * the user across walls!
 */
data class WifiFixObservation(
    val timestampNs: Long,
    val floor: Int,
    val xAbs: Double,
    val yAbs: Double,
    val covXX: Double,
    val covYY: Double,
    val covXY: Double = 0.0,
    val bestSimilarity: Double = 0.40,
    val knownRadios: Int = 10,
    val isAmbiguous: Boolean = false,
    val rttRanges: List<RttRangeObservation> = emptyList(),
)

/**
 * Tunable configuration for [MapConstrainedRBPF].
 *
 * Defaults target `N = 400..800` particles (`< 1.5 ms` per update on phone CPU) with
 * KLD-adaptive scaling, ESS systematic resampling, and Liu-West calibration shrinkage.
 */
data class RbpfConfig(
    val minParticles: Int = 400,
    val steadyParticles: Int = 600,
    val maxParticles: Int = 800,
    val essThresholdRatio: Double = 0.45,
    val kldEpsilon: Double = 0.05,
    val kldZQuantile: Double = 2.05, // ~98% confidence
    val kldBinMeters: Double = 0.90,
    val kldBinHeadingRad: Double = 15.0 * PI / 180.0,
    val wallKillLogWeight: Double = -18.0,
    val boothSoftPenaltyLogWeight: Double = -1.9,
    val enableBoothSoftObstacles: Boolean = true,
    val corridorWeightAcquisition: Double = 0.25,
    val corridorWeightSteady: Double = 0.16,
    val magSigmaUt: Double = 2.8,
    val magTempering: Double = 0.22,
    val magHuberThreshold: Double = 3.5,
    val magUpdateMinIntervalSec: Double = 0.90,
    val wifiMahalanobisGateChi2: Double = 9.2103, // chi²(df=2, p=0.99)
    val liuWestBandwidthH: Double = 0.12,
    val maxGyroBiasDegPerMin: Double = 8.0,
    val minStrideScale: Double = 0.75,
    val maxStrideScale: Double = 1.30,
    val maxMagBiasUt: Double = 20.0,
    val randomSeed: Long? = null,
)

/**
 * Zero-GC Structure-of-Arrays (SoA) particle cloud for [MapConstrainedRBPF].
 *
 * Joint state per particle `i`:
 * - Nonlinear pose (SMC): `(x, y, headingTheta)`
 * - Rao-Blackwellized conditionally linear calibration (exact 1D KF sufficient statistics):
 *   `(gyroBiasRadPerSec, pBg)`, `(strideScale, pSk)`, `(magBiasV, pBmv)`, `(magBiasH, pBmh)`
 */
class RbpfCloud(val maxN: Int = 800) {
    var activeN: Int = maxN
    val x = DoubleArray(maxN)
    val y = DoubleArray(maxN)
    val headingTheta = DoubleArray(maxN)
    val gyroBiasRadPerSec = DoubleArray(maxN)
    val pBg = DoubleArray(maxN)
    val strideScale = DoubleArray(maxN)
    val pSk = DoubleArray(maxN)
    val magBiasV = DoubleArray(maxN)
    val pBmv = DoubleArray(maxN)
    val magBiasH = DoubleArray(maxN)
    val pBmh = DoubleArray(maxN)
    val logW = DoubleArray(maxN)
    val w = DoubleArray(maxN)
    val prevRoom = IntArray(maxN)

    // Scratch arrays reused across resamples (zero allocation per step)
    internal val ancIdx = IntArray(maxN)
    internal val cdf = DoubleArray(maxN)
    internal val tmpX = DoubleArray(maxN)
    internal val tmpY = DoubleArray(maxN)
    internal val tmpTheta = DoubleArray(maxN)
    internal val tmpBg = DoubleArray(maxN)
    internal val tmpPBg = DoubleArray(maxN)
    internal val tmpSk = DoubleArray(maxN)
    internal val tmpPSk = DoubleArray(maxN)
    internal val tmpBmv = DoubleArray(maxN)
    internal val tmpPBmv = DoubleArray(maxN)
    internal val tmpBmh = DoubleArray(maxN)
    internal val tmpPBmh = DoubleArray(maxN)
    internal val tmpRoom = IntArray(maxN)
}

/**
 * Display-safe localization estimate emitted by [MapConstrainedRBPF].
 */
data class Nav30Estimate(
    val timestampNs: Long,
    val floor: Int,
    val xAbs: Double,
    val yAbs: Double,
    val xLocal: Double,
    val yLocal: Double,
    val headingRad: Double,
    val headingConfidence: Double, // circular resultant length R_theta in [0, 1]
    val uncertaintyRadiusM: Double,
    val roomId: Int,
    val estimatedGyroBiasDegPerMin: Double,
    val estimatedStrideScale: Double,
    val estimatedMagBiasVUt: Double,
    val activeParticles: Int,
    val effectiveSampleSize: Double,
    val isStationary: Boolean,
    val mode: PositioningMode,
    val wifiGateAcceptedCount: Int,
    val wifiGateRejectedCount: Int,
    val wallKillRatio: Double,
)

/**
 * Map-Constrained Rao-Blackwellized Particle Filter (`N = 400..800`, `< 1.5 ms`/step) for
 * continuous 30–60+ minute indoor navigation on iOS (100% Wi-Fi-free) and Android (Optimal Hybrid).
 *
 * Implements the complete specification from `nav30min_engine_spec.md` while eliminating all 9
 * root causes documented in `mv_imu_failure_postmortem.md`:
 * - Joint state per particle: `(x, y, headingTheta, gyroBiasRadPerSec, strideScale, magBiasV, magBiasH)`
 *   with exact Schön–Gustafsson–Nordlund MPF analytic Kalman updates on calibration states.
 * - Single initial map tap `(x0, y0)` with wide compass-assisted + 20% stratified 360° safety ring
 *   (or 100% stratified 360° ring when compass is distorted/absent) that self-locks within 8–15 m.
 * - Hard supercover wall-crossing rejection (`map.crossesWall`) with stall-escape guard (zero
 *   room-trapping freeze!) and live Admin Closure perimeter projection.
 * - Corridor-axis soft alignment + 47-doorway passage likelihood + anti-bias scale regularizer.
 * - Optional gravity-invariant geomagnetic `(Bv, Bh)` likelihood + per-particle hard-iron bias KF.
 * - Optional thermal-guarded barometer escalator/stair snap (`Вход № 1`, `Вход № 2`, `Mini-escalator`).
 * - Optional 2D Mahalanobis-gated Wi-Fi RSSI + IEEE 802.11mc RTT fusion with non-deadlocking
 *   kidnapped-user recovery.
 * - ESS systematic resampling + Liu-West shrinkage + KLD-adaptive particle count + strictly-walkable
 *   anti-impoverishment jitter.
 */
class MapConstrainedRBPF(
    val map: WalkableGridMap,
    var odometryBackend: InertialOdometryBackend = GravityAlignedPdrWithZupt(),
    var magneticMap: GeomagneticFieldMap? = null,
    val config: RbpfConfig = RbpfConfig(),
    initialMode: PositioningMode = PositioningMode.IOS_IMU_MAP_ONLY,
) {
    var mode: PositioningMode = initialMode
        private set

    val cloud: RbpfCloud = RbpfCloud(maxN = config.maxParticles)
    val baroDetector: ThermalGuardedBaroEscalatorDetector = ThermalGuardedBaroEscalatorDetector()

    private val rng: Random = config.randomSeed?.let { Random(it) } ?: Random.Default
    private var initialized: Boolean = false
    private var floorNumber: Int = map.floorNumber

    // Telemetry & timing state
    private var lastUpdateNs: Long = -1L
    private var lastMagUpdateNs: Long = -1L
    private var lastAnchorNs: Long = -1L
    private var lastScaleRegNs: Long = -1L
    private var lastWallKillRatio: Double = 0.0
    private var lastEss: Double = config.maxParticles.toDouble()
    private var lastIsStationary: Boolean = false
    private var latestStepCadenceHz: Double = 0.0

    // Acquisition tracking (downshift from maxParticles -> steadyParticles once heading locks)
    private var lockedDurationSec: Double = 0.0

    // Mahalanobis Wi-Fi outlier gate & non-deadlocking kidnapped-user tracker
    private var wifiAcceptedCount: Int = 0
    private var wifiRejectedCount: Int = 0
    private val recentRejectedWifi = ArrayList<WifiFixObservation>(4)

    // Display-safe smoothing state (wall-guarded speed clamp)
    private var hasDisplayPos: Boolean = false
    private var dispX: Double = 0.0
    private var dispY: Double = 0.0
    private var dispHeading: Double = 0.0
    private var dispGapStartNs: Long = -1L

    // Scratch Gauss pair for Box-Muller (zero allocation)
    private var hasSpareGauss: Boolean = false
    private var spareGauss: Double = 0.0

    // Reusable KLD occupied-bin set and zero-allocation sensor scratch buffers
    private val kldBins = HashSet<Long>(512)
    private val magUpScratch = DoubleArray(3)
    private val magSampleScratch = DoubleArray(3)
    private val corrScratch = DoubleArray(2)

    /** Total Wi-Fi fixes accepted through the Mahalanobis gate (or in DEV_WIFI_ONLY). */
    val wifiGateAcceptedCount: Int get() = wifiAcceptedCount

    /** Total noisy Wi-Fi outlier fixes rejected by the 2D Mahalanobis gate. */
    val wifiGateRejectedCount: Int get() = wifiRejectedCount

    /** Latest emitted estimate, or null before initialization. */
    var lastEstimate: Nav30Estimate? = null
        private set

    val isInitialized: Boolean get() = initialized

    /**
     * Switches [PositioningMode] cleanly with strict strategy isolation.
     * Switching into [PositioningMode.DEV_WIFI_ONLY] clears IMU/RBPF filter coupling so
     * zero IMU state can ever leak into pure-Wi-Fi calibration QA fixes.
     */
    fun setMode(newMode: PositioningMode) {
        if (mode == newMode) return
        mode = newMode
        recentRejectedWifi.clear()
        if (newMode == PositioningMode.DEV_WIFI_ONLY) {
            odometryBackend.reset()
            baroDetector.reset()
            hasDisplayPos = false
            dispGapStartNs = -1L
        }
    }

    /**
     * Initializes the particle cloud from a single user map tap at `(xAbs, yAbs)`.
     *
     * Heading initialization strategy (fixes `mv`'s single-instant compass corruption!):
     * - When [compassHeadingRad] is provided AND [compassQualityOk] is `true` AND indoor
     *   [magneticNormUt] is within `±15 μT` of nominal Earth field (`49 μT`):
     *   `80%` wide wrapped Gaussian (`σ = 55°`) + `20%` stratified uniform `360°` safety ring.
     * - Otherwise (no compass, uncalibrated compass, or steel distortion near escalators/rebar):
     *   `100%` stratified uniform `360°` ring across all directions!
     *
     * Corridor wall-crossing rejection self-locks heading within `< 10°` over the first `8–15 m`.
     */
    fun initializeFromMapTap(
        xAbs: Double,
        yAbs: Double,
        floor: Int = map.floorNumber,
        compassHeadingRad: Double? = null,
        compassQualityOk: Boolean = false,
        magneticNormUt: Double? = null,
        initialRadiusM: Double? = null,
        timestampNs: Long = 0L,
    ): Nav30Estimate {
        floorNumber = floor
        val snapped = map.nearestWalkable(xAbs, yAbs, maxRadiusM = 6.0) ?: Point2D(xAbs, yAbs)
        val wallClearance = map.distanceToWall(snapped.x, snapped.y)
        val sigmaPos = initialRadiusM ?: if (wallClearance < 2.0) 1.2 else 1.8

        val n = config.maxParticles.coerceAtLeast(config.minParticles)
        cloud.activeN = n
        val invN = 1.0 / n
        val logUniform = -ln(n.toDouble())

        val magHealthy = magneticNormUt == null || abs(magneticNormUt - EARTH_FIELD_NOMINAL_UT) < 15.0
        val useCompassMixture = compassHeadingRad != null && compassQualityOk && magHealthy
        val compassCount = if (useCompassMixture) (n * 0.80).toInt() else 0
        val ringCount = n - compassCount

        val initBgStd = 2.5 * DEG_PER_MIN_TO_RAD_PER_SEC
        val initBgVar = (1.5 * DEG_PER_MIN_TO_RAD_PER_SEC).let { it * it }
        val maxBg = config.maxGyroBiasDegPerMin * DEG_PER_MIN_TO_RAD_PER_SEC

        for (i in 0 until n) {
            // Passable rejection sampling around snapped tap point
            var px = snapped.x
            var py = snapped.y
            for (trial in 0 until 30) {
                val candX = snapped.x + nextGaussian() * sigmaPos
                val candY = snapped.y + nextGaussian() * sigmaPos
                if (map.isWalkable(candX, candY)) {
                    px = candX
                    py = candY
                    break
                }
            }
            cloud.x[i] = px
            cloud.y[i] = py

            // Dual-mode heading prior
            val theta = if (i < compassCount && compassHeadingRad != null) {
                wrapAngleRad(compassHeadingRad + nextGaussian() * (55.0 * PI / 180.0))
            } else {
                val j = i - compassCount
                val binWidth = (2.0 * PI) / ringCount.coerceAtLeast(1)
                wrapAngleRad(-PI + (j + rng.nextDouble()) * binWidth)
            }
            cloud.headingTheta[i] = theta

            // Initial calibration cloud
            cloud.gyroBiasRadPerSec[i] = (nextGaussian() * initBgStd).coerceIn(-maxBg, maxBg)
            cloud.pBg[i] = initBgVar
            cloud.strideScale[i] = (1.0 + nextGaussian() * 0.10)
                .coerceIn(config.minStrideScale, config.maxStrideScale)
            cloud.pSk[i] = 0.04 * 0.04
            cloud.magBiasV[i] = 0.0
            cloud.pBmv[i] = 8.0 * 8.0
            cloud.magBiasH[i] = 0.0
            cloud.pBmh[i] = 8.0 * 8.0

            cloud.logW[i] = logUniform
            cloud.w[i] = invN
            cloud.prevRoom[i] = map.roomIdAt(px, py)
        }

        initialized = true
        lastUpdateNs = timestampNs
        lastMagUpdateNs = -1L
        lastAnchorNs = timestampNs
        lastScaleRegNs = timestampNs
        lockedDurationSec = 0.0
        lastEss = n.toDouble()
        lastWallKillRatio = 0.0
        recentRejectedWifi.clear()

        dispX = snapped.x
        dispY = snapped.y
        dispHeading = compassHeadingRad?.let { wrapAngleRad(it) } ?: 0.0
        hasDisplayPos = true
        dispGapStartNs = -1L

        odometryBackend.reset()
        baroDetector.reset()

        val est = buildEstimate(timestampNs, dtSec = 0.0)
        lastEstimate = est
        return est
    }

    /**
     * Convenience initializer using center-local coordinates (matching `meta.json` / `event-map.json`).
     */
    fun initializeFromLocalMapTap(
        xLocal: Double,
        yLocal: Double,
        floor: Int = map.floorNumber,
        compassHeadingRad: Double? = null,
        compassQualityOk: Boolean = false,
        magneticNormUt: Double? = null,
        timestampNs: Long = 0L,
    ): Nav30Estimate {
        val absPt = map.localToAbs(xLocal, yLocal)
        return initializeFromMapTap(
            xAbs = absPt.x,
            yAbs = absPt.y,
            floor = floor,
            compassHeadingRad = compassHeadingRad,
            compassQualityOk = compassQualityOk,
            magneticNormUt = magneticNormUt,
            timestampNs = timestampNs,
        )
    }

    /**
     * Tight initialization from a stand/hall QR placard (`< 0.5 m` spatial anchor).
     */
    fun initializeFromQrAnchor(
        xAbs: Double,
        yAbs: Double,
        headingRad: Double? = null,
        floor: Int = map.floorNumber,
        timestampNs: Long = 0L,
    ): Nav30Estimate {
        return initializeFromMapTap(
            xAbs = xAbs,
            yAbs = yAbs,
            floor = floor,
            compassHeadingRad = headingRad,
            compassQualityOk = headingRad != null,
            magneticNormUt = null,
            initialRadiusM = 0.45,
            timestampNs = timestampNs,
        )
    }

    /**
     * Feeds a `100–200 Hz` gravity-aligned [ImuSample] into [odometryBackend].
     * Returns a new [Nav30Estimate] every `0.5–1.0 s` when the odometry backend emits a delta,
     * or `null` between epochs (and always `null` in [PositioningMode.DEV_WIFI_ONLY]).
     */
    fun updateImu(sample: ImuSample): Nav30Estimate? {
        if (mode == PositioningMode.DEV_WIFI_ONLY || !initialized) return null
        val delta = odometryBackend.pushImuSample(sample) ?: return null
        return stepWithOdometry(delta)
    }

    /**
     * Zero-allocation primitive IMU ingestion path for 100–400 Hz Android/iOS sensor callbacks.
     */
    fun updateImuRaw(
        timestampNs: Long,
        ax: Double,
        ay: Double,
        az: Double,
        wx: Double,
        wy: Double,
        wz: Double,
        qw: Double,
        qx: Double,
        qy: Double,
        qz: Double,
    ): Nav30Estimate? {
        if (mode == PositioningMode.DEV_WIFI_ONLY || !initialized) return null
        val delta = odometryBackend.pushImuRaw(timestampNs, ax, ay, az, wx, wy, wz, qw, qx, qy, qz) ?: return null
        return stepWithOdometry(delta)
    }

    /**
     * Executes one full Rao-Blackwellized Map-Constrained Particle Filter step given a
     * gravity-aligned [InertialOdometryOutput] epoch (`0.5–1.0 s`).
     *
     * Exposed publicly for deterministic JVM replay tests, 30-minute benchmarks, and custom
     * native NIO runners.
     */
    fun stepWithOdometry(delta: InertialOdometryOutput): Nav30Estimate {
        check(initialized) { "Call initializeFromMapTap() or initializeFromQrAnchor() before stepping" }
        if (mode == PositioningMode.DEV_WIFI_ONLY) {
            return lastEstimate ?: buildEstimate(delta.timestampNs, 0.0)
        }

        val dt = delta.dtSec.coerceIn(0.05, 5.0)
        lastIsStationary = delta.isStationary
        latestStepCadenceHz = if (delta.stepCount > 0) delta.stepCount / dt else 0.0

        val n = cloud.activeN
        val maxBg = config.maxGyroBiasDegPerMin * DEG_PER_MIN_TO_RAD_PER_SEC
        val dFwdRaw = delta.deltaY
        val dRightRaw = delta.deltaX
        val rawMotionNorm = hypot(dFwdRaw, dRightRaw)

        // Decompose 2x2 displacement covariance (covXX = right, covYY = forward, covXY) via Cholesky
        val cRight = delta.covXX.coerceAtLeast(1e-5)
        val cFwd = delta.covYY.coerceAtLeast(1e-5)
        val maxCov = 0.92 * sqrt(cRight * cFwd)
        val cXY = delta.covXY.coerceIn(-maxCov, maxCov)
        val l00 = sqrt(cFwd)
        val l10 = cXY / l00
        val l11 = sqrt(max(1e-6, cRight - l10 * l10))

        val regripExtra = if (delta.isRegrip) (9.0 * PI / 180.0) else 0.0
        val sigmaThetaBase = max(delta.headingStdRad, 0.004) + regripExtra
        val varThetaBase = sigmaThetaBase * sigmaThetaBase

        // Linear calibration diffusion constants (nav30min_engine_spec §2.2)
        val tauG = 7200.0
        val decayG = exp(-dt / tauG)
        val decayG2 = decayG * decayG
        val qG = (0.10 * DEG_PER_MIN_TO_RAD_PER_SEC).let { it * it } / 60.0
        val pBgMax = (3.5 * DEG_PER_MIN_TO_RAD_PER_SEC).let { it * it }
        val qS = (0.002 * 0.002) / 60.0
        val pSkMax = 0.12 * 0.12
        val qM = (0.12 * 0.12) / 60.0
        val pMmMax = 10.0 * 10.0

        // Current heading concentration decides acquisition vs steady corridor weighting
        val prevHeadingConf = computeHeadingConcentration()
        val kCorr = if (prevHeadingConf < 0.75) config.corridorWeightAcquisition else config.corridorWeightSteady

        var survivedCount = 0
        var wallKilledCount = 0

        // --- STEP 1: Marginalized Pose Propagation + Hard Wall-Crossing Rejection + Schön MPF KF ---
        for (i in 0 until n) {
            val prevX = cloud.x[i]
            val prevY = cloud.y[i]
            val prevTheta = cloud.headingTheta[i]
            val bg = cloud.gyroBiasRadPerSec[i]
            val pBgPrev = cloud.pBg[i]
            val sk = cloud.strideScale[i]
            val pSkPrev = cloud.pSk[i]

            // Marginalized heading transition
            val varThetaTotal = varThetaBase + pBgPrev * dt * dt
            val dTheta = if (delta.isStationary) {
                // Stationary: ZUPT locks pose; allow only tiny angular jitter
                nextGaussian() * 0.002
            } else {
                (delta.rawHeadingDeltaRad - bg * dt) + nextGaussian() * sqrt(varThetaTotal)
            }
            val midTheta = prevTheta + 0.5 * dTheta
            val newTheta = wrapAngleRad(prevTheta + dTheta)

            var newX = prevX
            var newY = prevY
            var dFwdRealized = 0.0
            var wallHit = false

            if (!delta.isStationary && rawMotionNorm > 1e-4) {
                val z0 = nextGaussian()
                val z1 = nextGaussian()
                val scaleExtraStd = sqrt(pSkPrev) * abs(dFwdRaw)
                val epsFwd = l00 * z0 + nextGaussian() * scaleExtraStd
                val epsRight = l10 * z0 + l11 * z1

                dFwdRealized = sk * dFwdRaw + epsFwd
                val dRightRealized = sk * dRightRaw + epsRight

                val sinM = sin(midTheta)
                val cosM = cos(midTheta)
                val candX = prevX + dFwdRealized * sinM + dRightRealized * cosM
                val candY = prevY + dFwdRealized * cosM - dRightRealized * sinM

                if (map.crossesWall(prevX, prevY, candX, candY)) {
                    wallHit = true
                    wallKilledCount++
                    cloud.logW[i] += config.wallKillLogWeight
                } else {
                    newX = candX
                    newY = candY
                    survivedCount++
                    if (config.enableBoothSoftObstacles && map.hasBoothLayer &&
                        map.crossesBooth(prevX, prevY, newX, newY)
                    ) {
                        cloud.logW[i] += config.boothSoftPenaltyLogWeight
                    }
                }
            } else {
                survivedCount++
            }

            // Accept surviving particle pose
            if (!wallHit) {
                cloud.x[i] = newX
                cloud.y[i] = newY
                cloud.headingTheta[i] = newTheta

                // Step 1b: Exact Schön-Gustafsson-Nordlund MPF conditional KF cross-updates
                var bgPost = bg
                var pBgPost = pBgPrev
                if (!delta.isStationary && !delta.isRegrip) {
                    val sG = pBgPrev * dt * dt + varThetaBase
                    val kG = (pBgPrev * dt) / sG
                    val innovG = (delta.rawHeadingDeltaRad - dTheta) - bg * dt
                    bgPost = (bg + kG * innovG).coerceIn(-maxBg, maxBg)
                    pBgPost = max(1e-12, (1.0 - kG * dt) * pBgPrev)
                }

                var skPost = sk
                var pSkPost = pSkPrev
                if (!delta.isStationary && abs(dFwdRaw) > 0.20) {
                    val sS = pSkPrev * dFwdRaw * dFwdRaw + cFwd
                    val kS = (pSkPrev * dFwdRaw) / sS
                    val innovS = dFwdRealized - sk * dFwdRaw
                    skPost = (sk + kS * innovS).coerceIn(config.minStrideScale, config.maxStrideScale)
                    pSkPost = max(1e-6, (1.0 - kS * dFwdRaw) * pSkPrev)
                }

                // Step 1c: Linear calibration time prediction
                cloud.gyroBiasRadPerSec[i] = decayG * bgPost
                cloud.pBg[i] = min(pBgMax, decayG2 * pBgPost + qG * dt)
                cloud.strideScale[i] = skPost
                cloud.pSk[i] = min(pSkMax, pSkPost + qS * dt)
                cloud.pBmv[i] = min(pMmMax, cloud.pBmv[i] + qM * dt)
                cloud.pBmh[i] = min(pMmMax, cloud.pBmh[i] + qM * dt)

                // Step 1d: Corridor-axis soft alignment + 47-doorway passage likelihood (only while moving)
                if (!delta.isStationary && rawMotionNorm > 0.12) {
                    if (map.corridorFieldInto(newX, newY, corrScratch) && corrScratch[1] > 0.05) {
                        val dAlpha = abs(wrapHalfPiRad(newTheta - corrScratch[0]))
                        cloud.logW[i] += kCorr * corrScratch[1] * cos(2.0 * dAlpha)
                    }

                    val newRoom = map.roomIdAt(newX, newY)
                    val oldRoom = cloud.prevRoom[i]
                    if (newRoom != 0 && oldRoom != 0 && newRoom != oldRoom) {
                        val doorMatch = map.nearestDoorway(newX, newY, oldRoom, newRoom, maxRadiusM = 6.0)
                        if (doorMatch != null) {
                            val halfW = max(0.75, 0.5 * doorMatch.door.widthM)
                            val rDoor = doorMatch.distanceM
                            val bonus = 0.35 * exp(-(rDoor * rDoor) / (2.0 * (halfW + 0.6) * (halfW + 0.6)))
                            val excess = max(0.0, rDoor - (halfW + 0.3))
                            val penalty = (excess * excess) / (2.0 * 1.5 * 1.5)
                            cloud.logW[i] += bonus - penalty
                        }
                    }
                    if (newRoom != 0) cloud.prevRoom[i] = newRoom
                }
            }

            // Step 1e: Exact ZARU linear Kalman update on gyroBiasRadPerSec whenever user pauses >= 0.4 s
            val zaruObs = delta.zaruGyroZRadPerSec
            if (delta.isStationary && zaruObs != null) {
                val rZaru = delta.zaruStdRadPerSec * delta.zaruStdRadPerSec
                val pCur = cloud.pBg[i]
                val sZ = pCur + rZaru
                val innovZ = zaruObs - cloud.gyroBiasRadPerSec[i]
                // Tempered log-likelihood so ZARU weights favor particles with true gyro bias without collapse
                cloud.logW[i] -= 0.35 * (0.5 * ((innovZ * innovZ) / sZ + ln(sZ)))
                val kZ = pCur / sZ
                cloud.gyroBiasRadPerSec[i] = (cloud.gyroBiasRadPerSec[i] + kZ * innovZ).coerceIn(-maxBg, maxBg)
                cloud.pBg[i] = max(1e-12, (1.0 - kZ) * pCur)
            }
        }

        lastWallKillRatio = if (n > 0) wallKilledCount.toDouble() / n else 0.0

        // --- STEP 2: Deadlock / Stall-Escape Guard (fixes mv's 69% frozen-step room trapping!) ---
        val minSurvivors = max(20, (0.03 * n).toInt())
        if (!delta.isStationary && rawMotionNorm > 0.10 && survivedCount < minSurvivors) {
            attemptWallSlideEscape(dFwdRaw, dRightRaw, delta.rawHeadingDeltaRad, dt)
        }

        // --- STEP 3: Anti-Bias Scale-Shrinkage Regularizer in Degraded No-Mag/No-WiFi Open Halls ---
        if (delta.timestampNs > 0L && lastAnchorNs > 0L &&
            (delta.timestampNs - lastAnchorNs) > 30_000_000_000L &&
            (delta.timestampNs - lastScaleRegNs) >= 10_000_000_000L
        ) {
            lastScaleRegNs = delta.timestampNs
            for (i in 0 until n) {
                val ds = cloud.strideScale[i] - 1.0
                cloud.logW[i] -= 0.05 * (ds * ds) / (2.0 * 0.15 * 0.15)
            }
        }

        // --- STEP 4: Weight Normalization, ESS Check & KLD-Adaptive Systematic Resampling ---
        val ess = normalizeWeightsAndComputeEss()
        lastEss = ess
        updateAcquisitionState(dt)

        if (ess < config.essThresholdRatio * n) {
            val targetN = computeAdaptiveParticleCount()
            resampleSystematicWithLiuWestAndWalkableJitter(targetN, isStationary = delta.isStationary)
        }

        lastUpdateNs = delta.timestampNs
        val est = buildEstimate(delta.timestampNs, dt)
        lastEstimate = est
        return est
    }

    private fun canProcessMagnetometer(timestampNs: Long): Boolean {
        if (mode == PositioningMode.DEV_WIFI_ONLY || !initialized) return false
        if (magneticMap == null) return false
        if (lastMagUpdateNs > 0L &&
            (timestampNs - lastMagUpdateNs) < (config.magUpdateMinIntervalSec * 1e9).toLong()
        ) {
            return false
        }
        return true
    }

    /**
     * Gravity-invariant Geomagnetic Field Likelihood (`1 Hz`), reading from [magneticMap]
     * (`magnetic_field_map.bin` / `mag2.bin` — 100% available on iOS with ZERO permissions!).
     *
     * Projects body magnetometer `(bxBodyUt, byBodyUt, bzBodyUt)` onto [upVectorInBody]
     * (`u_up = R(q)^T * [0, 0, 1]`) to obtain strictly carry-pose-invariant `(Bv, Bh)`, then
     * performs Huber-gated marginal RBPF weighting + exact per-particle 1D hard-iron bias KF updates.
     */
    fun updateMagnetometer(
        timestampNs: Long,
        bxBodyUt: Double,
        byBodyUt: Double,
        bzBodyUt: Double,
        upVectorInBody: DoubleArray,
    ): Boolean {
        if (!canProcessMagnetometer(timestampNs)) return false
        val magMap = magneticMap ?: return false

        val ux = upVectorInBody[0]
        val uy = upVectorInBody[1]
        val uz = upVectorInBody[2]
        val bDotUp = bxBodyUt * ux + byBodyUt * uy + bzBodyUt * uz
        val bvObs = -bDotUp // downward vertical component (positive ~+43 uT in Sirius)
        val hx = bxBodyUt - bDotUp * ux
        val hy = byBodyUt - bDotUp * uy
        val hz = bzBodyUt - bDotUp * uz
        val bhObs = sqrt(hx * hx + hy * hy + hz * hz)
        val normObs = sqrt(bxBodyUt * bxBodyUt + byBodyUt * byBodyUt + bzBodyUt * bzBodyUt)
        if (!bvObs.isFinite() || !bhObs.isFinite() || normObs < 5.0 || normObs > 300.0) return false

        val n = cloud.activeN
        val sigma2 = config.magSigmaUt * config.magSigmaUt
        val gamma = config.magTempering
        val huberK = config.magHuberThreshold
        val maxBias = config.maxMagBiasUt
        val isTwoChannel = magMap.channels == 2

        var mappedCount = 0
        for (i in 0 until n) {
            if (!magMap.sampleInto(cloud.x[i], cloud.y[i], magSampleScratch)) continue
            mappedCount++

            if (isTwoChannel) {
                val refBv = magSampleScratch[0]
                val refBh = magSampleScratch[1]
                val sV = cloud.pBmv[i] + sigma2
                val sH = cloud.pBmh[i] + sigma2
                val innovV = bvObs - refBv - cloud.magBiasV[i]
                val innovH = bhObs - refBh - cloud.magBiasH[i]
                val uV = innovV / sqrt(sV)
                val uH = innovH / sqrt(sH)

                cloud.logW[i] -= 0.5 * gamma * (huberSq(uV, huberK) + huberSq(uH, huberK) + ln(sV * sH))

                // Per-particle 1D hard-iron bias Kalman update (gated against MagSafe/steel spikes)
                if (abs(uV) <= huberK) {
                    val kV = cloud.pBmv[i] / sV
                    cloud.magBiasV[i] = (cloud.magBiasV[i] + kV * innovV).coerceIn(-maxBias, maxBias)
                    cloud.pBmv[i] = max(0.25, (1.0 - kV) * cloud.pBmv[i])
                }
                if (abs(uH) <= huberK) {
                    val kH = cloud.pBmh[i] / sH
                    cloud.magBiasH[i] = (cloud.magBiasH[i] + kH * innovH).coerceIn(-maxBias, maxBias)
                    cloud.pBmh[i] = max(0.25, (1.0 - kH) * cloud.pBmh[i])
                }
            } else {
                val refNorm = magSampleScratch[2]
                val sV = cloud.pBmv[i] + sigma2
                val innov = normObs - refNorm - cloud.magBiasV[i]
                val u = innov / sqrt(sV)
                cloud.logW[i] -= 0.5 * gamma * (huberSq(u, huberK) + ln(sV))
                if (abs(u) <= huberK) {
                    val kV = cloud.pBmv[i] / sV
                    cloud.magBiasV[i] = (cloud.magBiasV[i] + kV * innov).coerceIn(-maxBias, maxBias)
                    cloud.pBmv[i] = max(0.25, (1.0 - kV) * cloud.pBmv[i])
                }
            }
        }

        if (mappedCount < (0.15 * n).toInt()) return false

        lastMagUpdateNs = timestampNs
        lastAnchorNs = timestampNs
        val ess = normalizeWeightsAndComputeEss()
        lastEss = ess
        if (ess < config.essThresholdRatio * n) {
            resampleSystematicWithLiuWestAndWalkableJitter(computeAdaptiveParticleCount(), isStationary = lastIsStationary)
        }
        return true
    }

    /**
     * Zero-allocation primitive overload accepting body magnetometer `(bx, by, bz)` and
     * gravity-up unit vector `(upBodyX, upBodyY, upBodyZ)` (ideal for iOS CoreMotion bridge).
     * Checks `0.90 s` throttle BEFORE any computation or allocation.
     */
    fun updateMagnetometer(
        timestampNs: Long,
        bxBodyUt: Double,
        byBodyUt: Double,
        bzBodyUt: Double,
        upBodyX: Double,
        upBodyY: Double,
        upBodyZ: Double,
    ): Boolean {
        if (!canProcessMagnetometer(timestampNs)) return false
        magUpScratch[0] = upBodyX
        magUpScratch[1] = upBodyY
        magUpScratch[2] = upBodyZ
        return updateMagnetometer(timestampNs, bxBodyUt, byBodyUt, bzBodyUt, magUpScratch)
    }

    /**
     * Zero-allocation primitive overload accepting body magnetometer `(bx, by, bz)` and raw
     * 6-axis quaternion `(qw, qx, qy, qz)` (ideal for Android 50 Hz sensor callbacks).
     * Checks `0.90 s` throttle BEFORE normalizing or computing `upVectorInBody`.
     */
    fun updateMagnetometer(
        timestampNs: Long,
        bxBodyUt: Double,
        byBodyUt: Double,
        bzBodyUt: Double,
        qw: Double,
        qx: Double,
        qy: Double,
        qz: Double,
    ): Boolean {
        if (!canProcessMagnetometer(timestampNs)) return false
        upVectorFromQuatInto(qw, qx, qy, qz, magUpScratch)
        return updateMagnetometer(timestampNs, bxBodyUt, byBodyUt, bzBodyUt, magUpScratch)
    }

    /**
     * Convenience overload accepting body magnetometer `(bx, by, bz)` and 6-axis [Quaternion] attitude.
     * Checks `0.90 s` throttle BEFORE any computation and reuses internal scratch buffers.
     */
    fun updateMagnetometer(
        timestampNs: Long,
        bxBodyUt: Double,
        byBodyUt: Double,
        bzBodyUt: Double,
        attitude: Quaternion,
    ): Boolean {
        return updateMagnetometer(
            timestampNs = timestampNs,
            bxBodyUt = bxBodyUt,
            byBodyUt = byBodyUt,
            bzBodyUt = bzBodyUt,
            qw = attitude.w,
            qx = attitude.x,
            qy = attitude.y,
            qz = attitude.z,
        )
    }

    /**
     * Feeds thermal-guarded barometer readings (`hPa`).
     *
     * When a constant-speed escalator/stair pressure ramp completes, scores and snaps the cloud
     * toward Floor-2 escalators (`Вход № 1`, `Вход № 2`, `Mini-escalator / Постерная сессия`).
     */
    fun updateBarometer(
        timestampNs: Long,
        pressureHpa: Double,
        lastTouchTimestampNs: Long = -1L,
        batteryTempRiseCPerMin: Double = 0.0,
    ): EscalatorSnapEvent? {
        if (mode == PositioningMode.DEV_WIFI_ONLY || !initialized) return null
        val event = baroDetector.update(
            timestampNs = timestampNs,
            pressureHpa = pressureHpa,
            stepCadenceHz = latestStepCadenceHz,
            lastTouchTimestampNs = lastTouchTimestampNs,
            batteryTempRiseCPerMin = batteryTempRiseCPerMin,
        ) ?: return null

        applyEscalatorLandingSnap(event)
        return event
    }

    /**
     * Explicitly applies an escalator/stair landing snap (also callable directly by tests or
     * external vertical classifiers) snapping/weighting toward mapped escalators
     * (`Вход № 1`, `Вход № 2`, `Mini-escalator / Постерная сессия`).
     */
    fun applyEscalatorLandingSnap(event: EscalatorSnapEvent) {
        if (!initialized || mode == PositioningMode.DEV_WIFI_ONLY) return
        val escalators = map.escalators
        if (escalators.isEmpty()) return

        val n = cloud.activeN
        val sigmaEsc = if (event.isEscalator) 3.5 else 5.0
        val invTwoSigma2 = 1.0 / (2.0 * sigmaEsc * sigmaEsc)
        var maxNearProb = 0.0

        for (i in 0 until n) {
            var bestExp = 0.0
            for (esc in escalators) {
                val dx = cloud.x[i] - esc.xAbs
                val dy = cloud.y[i] - esc.yAbs
                val e = exp(-(dx * dx + dy * dy) * invTwoSigma2)
                if (e > bestExp) bestExp = e
            }
            if (bestExp > maxNearProb) maxNearProb = bestExp
            cloud.logW[i] += ln(0.05 + 0.95 * bestExp) * event.confidence
        }

        // If particle cloud had drifted far from all escalators, inject 25% recovery particles around
        // the nearest escalator to the current mode so arrival snap always locks cleanly.
        if (maxNearProb < 0.08 && event.isEscalator) {
            val meanX = weightedMeanX()
            val meanY = weightedMeanY()
            val nearest = escalators.minByOrNull { hypot(it.xAbs - meanX, it.yAbs - meanY) }
            if (nearest != null) {
                reseedFractionAround(nearest.xAbs, nearest.yAbs, fraction = 0.25, sigmaM = 2.5)
            }
        }

        lastAnchorNs = event.timestampNs
        val ess = normalizeWeightsAndComputeEss()
        lastEss = ess
        if (ess < config.essThresholdRatio * n) {
            resampleSystematicWithLiuWestAndWalkableJitter(computeAdaptiveParticleCount(), isStationary = false)
        }
        lastEstimate = buildEstimate(event.timestampNs, 0.0)
    }

    /**
     * Fuses an Android Wi-Fi RSSI (+ optional 802.11mc RTT) fix:
     * - [PositioningMode.IOS_IMU_MAP_ONLY]: strict no-op (returns `false`).
     * - [PositioningMode.DEV_WIFI_ONLY]: snaps directly to `nav2.u16` walkable cell and updates
     *   [lastEstimate] with ZERO IMU/RBPF interaction (returns `true`).
     * - [PositioningMode.OPTIMAL_HYBRID]: 2D Mahalanobis outlier gate (`d_M² <= 9.2103`) rejects
     *   multipath outliers while applying tempered Gaussian + optional NLOS RTT likelihood to inliers,
     *   with non-deadlocking 3-scan consistent kidnapped-user recovery (fixes `mv` GMC part 15!).
     */
    fun updateWifiFix(fix: WifiFixObservation): Boolean {
        when (mode) {
            PositioningMode.IOS_IMU_MAP_ONLY -> return false

            PositioningMode.DEV_WIFI_ONLY -> {
                val snapped = map.nearestWalkable(fix.xAbs, fix.yAbs, maxRadiusM = 6.0)
                    ?: Point2D(fix.xAbs, fix.yAbs)
                val local = map.absToLocal(snapped.x, snapped.y)
                val sigmaM = sqrt(0.5 * (fix.covXX.coerceAtLeast(1.0) + fix.covYY.coerceAtLeast(1.0)))
                wifiAcceptedCount++
                lastEstimate = Nav30Estimate(
                    timestampNs = fix.timestampNs,
                    floor = fix.floor,
                    xAbs = snapped.x,
                    yAbs = snapped.y,
                    xLocal = local.x,
                    yLocal = local.y,
                    headingRad = 0.0,
                    headingConfidence = 0.0,
                    uncertaintyRadiusM = sigmaM,
                    roomId = map.roomIdAt(snapped.x, snapped.y),
                    estimatedGyroBiasDegPerMin = 0.0,
                    estimatedStrideScale = 1.0,
                    estimatedMagBiasVUt = 0.0,
                    activeParticles = 0,
                    effectiveSampleSize = 0.0,
                    isStationary = false,
                    mode = PositioningMode.DEV_WIFI_ONLY,
                    wifiGateAcceptedCount = wifiAcceptedCount,
                    wifiGateRejectedCount = wifiRejectedCount,
                    wallKillRatio = 0.0,
                )
                return true
            }

            PositioningMode.OPTIMAL_HYBRID -> {
                if (!initialized) {
                    initializeFromMapTap(
                        xAbs = fix.xAbs,
                        yAbs = fix.yAbs,
                        floor = fix.floor,
                        initialRadiusM = sqrt(max(fix.covXX, fix.covYY)).coerceIn(2.0, 6.0),
                        timestampNs = fix.timestampNs,
                    )
                    wifiAcceptedCount++
                    return true
                }
                if (fix.floor != floorNumber) return false

                // 1. Compute weighted particle cloud mean & 2x2 covariance Σ_p
                val n = cloud.activeN
                var muX = 0.0; var muY = 0.0
                for (i in 0 until n) {
                    muX += cloud.w[i] * cloud.x[i]
                    muY += cloud.w[i] * cloud.y[i]
                }
                var pXX = 0.25; var pXY = 0.0; var pYY = 0.25 // + 0.5^2 I_2 floor
                for (i in 0 until n) {
                    val dx = cloud.x[i] - muX
                    val dy = cloud.y[i] - muY
                    val wi = cloud.w[i]
                    pXX += wi * dx * dx
                    pXY += wi * dx * dy
                    pYY += wi * dy * dy
                }

                // 2. Innovation covariance S = Σ_p + R_radio and exact 2D Mahalanobis distance d_M²
                val rXX = fix.covXX.coerceAtLeast(1.0)
                val rYY = fix.covYY.coerceAtLeast(1.0)
                val maxRxy = 0.90 * sqrt(rXX * rYY)
                val rXY = fix.covXY.coerceIn(-maxRxy, maxRxy)

                val sXX = pXX + rXX
                val sXY = pXY + rXY
                val sYY = pYY + rYY
                val detS = sXX * sYY - sXY * sXY
                if (detS <= 1e-9) return false

                val vx = fix.xAbs - muX
                val vy = fix.yAbs - muY
                val dMahalanobisSq = (sYY * vx * vx - 2.0 * sXY * vx * vy + sXX * vy * vy) / detS

                if (dMahalanobisSq > config.wifiMahalanobisGateChi2) {
                    // Reject outlier scan!
                    wifiRejectedCount++
                    lastEstimate = lastEstimate?.copy(wifiGateRejectedCount = wifiRejectedCount)

                    // Non-deadlocking kidnapped-user check: if 3 consecutive high-confidence scans
                    // agree within 10 m of each other, trigger 30% sensor resetting!
                    if (fix.bestSimilarity >= 0.30 && fix.knownRadios >= 8 && !fix.isAmbiguous) {
                        recentRejectedWifi.add(fix)
                        if (recentRejectedWifi.size > 3) recentRejectedWifi.removeAt(0)
                        if (recentRejectedWifi.size == 3) {
                            val a = recentRejectedWifi[0]
                            val b = recentRejectedWifi[1]
                            val c = recentRejectedWifi[2]
                            if (hypot(a.xAbs - b.xAbs, a.yAbs - b.yAbs) <= 10.0 &&
                                hypot(b.xAbs - c.xAbs, b.yAbs - c.yAbs) <= 10.0 &&
                                hypot(a.xAbs - c.xAbs, a.yAbs - c.yAbs) <= 10.0
                            ) {
                                val cx = (a.xAbs + b.xAbs + c.xAbs) / 3.0
                                val cy = (a.yAbs + b.yAbs + c.yAbs) / 3.0
                                reseedFractionAround(cx, cy, fraction = 0.30, sigmaM = 4.0)
                                recentRejectedWifi.clear()
                                lastAnchorNs = fix.timestampNs
                                lastEstimate = buildEstimate(fix.timestampNs, 0.0)
                            }
                        }
                    }
                    return false
                }

                // Inlier accepted! Reset kidnapped counter and apply tempered 2D Gaussian + optional RTT
                recentRejectedWifi.clear()
                wifiAcceptedCount++

                val detR = rXX * rYY - rXY * rXY
                val invRxx = rYY / detR
                val invRxy = -rXY / detR
                val invRyy = rXX / detR
                val temper = if (lastIsStationary) 0.35 else 0.55

                for (i in 0 until n) {
                    val dx = cloud.x[i] - fix.xAbs
                    val dy = cloud.y[i] - fix.yAbs
                    val qForm = invRxx * dx * dx + 2.0 * invRxy * dx * dy + invRyy * dy * dy
                    cloud.logW[i] -= 0.5 * temper * qForm
                }

                // Optional asymmetric NLOS-aware IEEE 802.11mc/az Wi-Fi RTT per-particle scoring
                if (fix.rttRanges.size >= 2) {
                    val validRtt = fix.rttRanges.filter { rtt ->
                        val dPred = hypot(muX - rtt.apXAbs, muY - rtt.apYAbs)
                        abs(rtt.distanceM - dPred) <= 6.0 && rtt.distanceM in 0.1..150.0
                    }
                    if (validRtt.size >= 2) {
                        val nu = 4.0
                        for (i in 0 until n) {
                            val px = cloud.x[i]
                            val py = cloud.y[i]
                            var llRtt = 0.0
                            for (rtt in validRtt) {
                                val dz = rtt.apHeightM - 1.2
                                val dLos = sqrt(
                                    (px - rtt.apXAbs) * (px - rtt.apXAbs) +
                                        (py - rtt.apYAbs) * (py - rtt.apYAbs) + dz * dz
                                )
                                val err = rtt.distanceM - dLos
                                val sig = max(1.2, rtt.stdM)
                                llRtt -= if (err < 0.0) {
                                    // Physically impossible shorter-than-LOS range: strict Gaussian
                                    (err * err) / (2.0 * sig * sig)
                                } else {
                                    // Positive NLOS multipath tail: heavy-tailed Student-t (nu = 4)
                                    val walls = map.countWallCrossings(px, py, rtt.apXAbs, rtt.apYAbs)
                                    val sigNlos = sig * (1.0 + 0.4 * walls)
                                    0.5 * (nu + 1.0) * ln(1.0 + (err * err) / (nu * sigNlos * sigNlos))
                                }
                            }
                            cloud.logW[i] += 0.5 * llRtt
                        }
                    }
                }

                lastAnchorNs = fix.timestampNs
                val ess = normalizeWeightsAndComputeEss()
                lastEss = ess
                if (ess < config.essThresholdRatio * n) {
                    resampleSystematicWithLiuWestAndWalkableJitter(computeAdaptiveParticleCount(), isStationary = lastIsStationary)
                }
                lastEstimate = buildEstimate(fix.timestampNs, 0.0)
                return true
            }
        }
    }

    /**
     * Live Admin Closure update handler (`/api/v1/map/config`).
     *
     * Atomically updates [WalkableGridMap] AND projects any particles caught inside newly closed
     * polygons/circles out to the nearest walkable perimeter with `2.0 m` dispersion so navigation
     * immediately reroutes around detours.
     */
    fun onAdminClosuresUpdated(
        closures: List<AdminClosure>,
        maskedZones: List<MaskedZone> = emptyList(),
    ) {
        map.applyAdminClosures(closures, maskedZones)
        if (!initialized) return

        val n = cloud.activeN
        for (i in 0 until n) {
            if (!map.isWalkable(cloud.x[i], cloud.y[i])) {
                val escaped = map.nearestWalkable(cloud.x[i], cloud.y[i], maxRadiusM = 12.0)
                if (escaped != null) {
                    var px = escaped.x
                    var py = escaped.y
                    for (t in 0 until 8) {
                        val cx = escaped.x + nextGaussian() * 1.5
                        val cy = escaped.y + nextGaussian() * 1.5
                        if (map.isWalkable(cx, cy)) {
                            px = cx; py = cy; break
                        }
                    }
                    cloud.x[i] = px
                    cloud.y[i] = py
                    cloud.prevRoom[i] = map.roomIdAt(px, py)
                }
            }
        }
        if (hasDisplayPos && !map.isWalkable(dispX, dispY)) {
            val escaped = map.nearestWalkable(dispX, dispY, maxRadiusM = 12.0)
            if (escaped != null) {
                dispX = escaped.x
                dispY = escaped.y
            }
        }
    }

    // ------------------------------------------------------------------ private RBPF internals

    /**
     * Deadlock-prevention slide escape when > 97% of particles struck a wall in the same step
     * (e.g., sudden severe re-grip or sharp doorway misalignment).
     */
    private fun attemptWallSlideEscape(dFwdRaw: Double, dRightRaw: Double, rawYawDelta: Double, dt: Double) {
        val n = cloud.activeN
        for (i in 0 until n) {
            val prevX = cloud.x[i]
            val prevY = cloud.y[i]
            val baseTheta = wrapAngleRad(cloud.headingTheta[i] + rawYawDelta - cloud.gyroBiasRadPerSec[i] * dt)
            val sk = cloud.strideScale[i]
            val dF = sk * dFwdRaw
            val dR = sk * dRightRaw
            for (ang in SLIDE_ANGLES) {
                val tryTheta = wrapAngleRad(baseTheta + ang)
                val sinT = sin(tryTheta)
                val cosT = cos(tryTheta)
                val cx = prevX + dF * sinT + dR * cosT
                val cy = prevY + dF * cosT - dR * sinT
                if (!map.crossesWall(prevX, prevY, cx, cy)) {
                    cloud.x[i] = cx
                    cloud.y[i] = cy
                    cloud.headingTheta[i] = tryTheta
                    // Recover wall kill penalty partially (-3.5 instead of -18.0)
                    cloud.logW[i] += (-3.5 - config.wallKillLogWeight)
                    cloud.prevRoom[i] = map.roomIdAt(cx, cy)
                    break
                }
            }
        }
    }

    private fun reseedFractionAround(centerX: Double, centerY: Double, fraction: Double, sigmaM: Double) {
        val snapped = map.nearestWalkable(centerX, centerY, maxRadiusM = 6.0) ?: Point2D(centerX, centerY)
        val n = cloud.activeN
        val countToReseed = (n * fraction).toInt().coerceIn(1, n)
        // Sort indices by weight ascending and replace the lowest-weight fraction
        val order = Array(n) { it }
        order.sortBy { cloud.w[it] }
        val maxBg = config.maxGyroBiasDegPerMin * DEG_PER_MIN_TO_RAD_PER_SEC
        val meanLogW = cloud.logW.take(n).maxOrNull() ?: 0.0

        for (k in 0 until countToReseed) {
            val idx = order[k]
            var px = snapped.x
            var py = snapped.y
            for (trial in 0 until 25) {
                val cx = snapped.x + nextGaussian() * sigmaM
                val cy = snapped.y + nextGaussian() * sigmaM
                if (map.isWalkable(cx, cy)) {
                    px = cx; py = cy; break
                }
            }
            cloud.x[idx] = px
            cloud.y[idx] = py
            cloud.headingTheta[idx] = wrapAngleRad(cloud.headingTheta[idx] + nextGaussian() * (35.0 * PI / 180.0))
            cloud.gyroBiasRadPerSec[idx] = cloud.gyroBiasRadPerSec[idx].coerceIn(-maxBg, maxBg)
            cloud.logW[idx] = meanLogW - 0.5
            cloud.prevRoom[idx] = map.roomIdAt(px, py)
        }
        normalizeWeightsAndComputeEss()
    }

    private fun normalizeWeightsAndComputeEss(): Double {
        val n = cloud.activeN
        var maxLogW = Double.NEGATIVE_INFINITY
        for (i in 0 until n) {
            val lw = cloud.logW[i]
            if (lw > maxLogW) maxLogW = lw
        }
        if (!maxLogW.isFinite()) {
            val invN = 1.0 / n
            val logU = -ln(n.toDouble())
            for (i in 0 until n) {
                cloud.logW[i] = logU
                cloud.w[i] = invN
            }
            return n.toDouble()
        }

        var sumExp = 0.0
        for (i in 0 until n) {
            val e = exp((cloud.logW[i] - maxLogW).coerceAtLeast(-500.0))
            cloud.w[i] = e
            sumExp += e
        }
        if (sumExp <= 1e-300) {
            val invN = 1.0 / n
            val logU = -ln(n.toDouble())
            for (i in 0 until n) {
                cloud.logW[i] = logU
                cloud.w[i] = invN
            }
            return n.toDouble()
        }

        val logNorm = maxLogW + ln(sumExp)
        val invSum = 1.0 / sumExp
        var sumW2 = 0.0
        for (i in 0 until n) {
            val wi = cloud.w[i] * invSum
            cloud.w[i] = wi
            cloud.logW[i] = cloud.logW[i] - logNorm
            sumW2 += wi * wi
        }
        return if (sumW2 > 1e-18) 1.0 / sumW2 else n.toDouble()
    }

    private fun updateAcquisitionState(dtSec: Double) {
        val rTheta = computeHeadingConcentration()
        val spread = computeSpatialStd()
        if (rTheta > 0.80 && spread < 3.5) {
            lockedDurationSec += dtSec
        } else if (rTheta < 0.60 || spread > 6.0) {
            lockedDurationSec = 0.0
        }
    }

    /**
     * Fox (2003) KLD-Sampling target particle count clamped strictly within `[minParticles, maxParticles]`.
     * Automatically keeps high diversity (`maxParticles = 800`) during heading acquisition and
     * scales down smoothly to `minParticles..steadyParticles` (`400..600`) once locked!
     */
    private fun computeAdaptiveParticleCount(): Int {
        val n = cloud.activeN
        kldBins.clear()
        val invXy = 1.0 / config.kldBinMeters
        val invTh = 1.0 / config.kldBinHeadingRad

        for (i in 0 until n) {
            if (cloud.w[i] < 1e-4) continue
            val bx = floor(cloud.x[i] * invXy).toLong()
            val by = floor(cloud.y[i] * invXy).toLong()
            val bt = floor((cloud.headingTheta[i] + PI) * invTh).toLong()
            val key = ((bx and 0x1FFFFFL) shl 42) or ((by and 0x1FFFFFL) shl 21) or (bt and 0x1FFFFFL)
            kldBins.add(key)
        }

        val k = kldBins.size.coerceAtLeast(2)
        val km1 = (k - 1).toDouble()
        val z = config.kldZQuantile
        val term = 1.0 - 2.0 / (9.0 * km1) + sqrt(2.0 / (9.0 * km1)) * z
        val nKld = ((km1 / (2.0 * config.kldEpsilon)) * term * term * term).toInt()

        val upperBound = if (lockedDurationSec >= 5.0) config.steadyParticles else config.maxParticles
        return nKld.coerceIn(config.minParticles, upperBound.coerceAtMost(cloud.maxN))
    }

    /**
     * Low-variance systematic resampling + Liu-West kernel shrinkage on `(gyroBias, strideScale)`
     * + anti-impoverishment pose jitter strictly inside walkable space!
     */
    private fun resampleSystematicWithLiuWestAndWalkableJitter(targetN: Int, isStationary: Boolean) {
        val oldN = cloud.activeN
        val newN = targetN.coerceIn(config.minParticles, cloud.maxN)

        // Compute weighted mean & variance of calibration states for Liu-West shrinkage
        var meanBg = 0.0; var meanSk = 0.0
        for (i in 0 until oldN) {
            val wi = cloud.w[i]
            meanBg += wi * cloud.gyroBiasRadPerSec[i]
            meanSk += wi * cloud.strideScale[i]
        }
        var varBg = 0.0; var varSk = 0.0
        for (i in 0 until oldN) {
            val wi = cloud.w[i]
            val dbg = cloud.gyroBiasRadPerSec[i] - meanBg
            val dsk = cloud.strideScale[i] - meanSk
            varBg += wi * dbg * dbg
            varSk += wi * dsk * dsk
        }

        val hLw = config.liuWestBandwidthH
        val aLw = sqrt(max(0.0, 1.0 - hLw * hLw))
        val stdBgLw = hLw * sqrt(max(varBg, (0.05 * DEG_PER_MIN_TO_RAD_PER_SEC).let { it * it }))
        val stdSkLw = hLw * sqrt(max(varSk, 0.005 * 0.005))
        val maxBg = config.maxGyroBiasDegPerMin * DEG_PER_MIN_TO_RAD_PER_SEC

        // Build cumulative weight distribution
        var acc = 0.0
        for (i in 0 until oldN) {
            acc += cloud.w[i]
            cloud.cdf[i] = acc
        }
        cloud.cdf[oldN - 1] = 1.0

        // Systematic low-variance pointer sweep
        val step = 1.0 / newN
        var u = rng.nextDouble() * step
        var j = 0
        for (i in 0 until newN) {
            while (j < oldN - 1 && u > cloud.cdf[j]) {
                j++
            }
            cloud.ancIdx[i] = j
            u += step
        }

        // Anti-impoverishment roughening jitter strictly inside walkable space
        val xyJitterStd = if (isStationary) 0.02 else 0.08
        val thetaJitterStd = if (isStationary) (0.2 * PI / 180.0) else (0.8 * PI / 180.0)

        for (i in 0 until newN) {
            val a = cloud.ancIdx[i]
            val baseX = cloud.x[a]
            val baseY = cloud.y[a]
            var jx = baseX
            var jy = baseY
            val candX = baseX + nextGaussian() * xyJitterStd
            val candY = baseY + nextGaussian() * xyJitterStd
            // Strictly reject jitter that lands in a wall or crosses a thin wall!
            if (!map.crossesWall(baseX, baseY, candX, candY)) {
                jx = candX
                jy = candY
            }

            cloud.tmpX[i] = jx
            cloud.tmpY[i] = jy
            cloud.tmpTheta[i] = wrapAngleRad(cloud.headingTheta[a] + nextGaussian() * thetaJitterStd)

            // Liu-West shrinkage preserves calibration diversity over 30-60+ min with zero variance blowup
            val bgShrunk = aLw * cloud.gyroBiasRadPerSec[a] + (1.0 - aLw) * meanBg + nextGaussian() * stdBgLw
            val skShrunk = aLw * cloud.strideScale[a] + (1.0 - aLw) * meanSk + nextGaussian() * stdSkLw
            cloud.tmpBg[i] = bgShrunk.coerceIn(-maxBg, maxBg)
            cloud.tmpPBg[i] = cloud.pBg[a]
            cloud.tmpSk[i] = skShrunk.coerceIn(config.minStrideScale, config.maxStrideScale)
            cloud.tmpPSk[i] = cloud.pSk[a]
            cloud.tmpBmv[i] = cloud.magBiasV[a]
            cloud.tmpPBmv[i] = cloud.pBmv[a]
            cloud.tmpBmh[i] = cloud.magBiasH[a]
            cloud.tmpPBmh[i] = cloud.pBmh[a]
            cloud.tmpRoom[i] = map.roomIdAt(jx, jy).takeIf { it != 0 } ?: cloud.prevRoom[a]
        }

        val invN = 1.0 / newN
        val logU = -ln(newN.toDouble())
        for (i in 0 until newN) {
            cloud.x[i] = cloud.tmpX[i]
            cloud.y[i] = cloud.tmpY[i]
            cloud.headingTheta[i] = cloud.tmpTheta[i]
            cloud.gyroBiasRadPerSec[i] = cloud.tmpBg[i]
            cloud.pBg[i] = cloud.tmpPBg[i]
            cloud.strideScale[i] = cloud.tmpSk[i]
            cloud.pSk[i] = cloud.tmpPSk[i]
            cloud.magBiasV[i] = cloud.tmpBmv[i]
            cloud.pBmv[i] = cloud.tmpPBmv[i]
            cloud.magBiasH[i] = cloud.tmpBmh[i]
            cloud.pBmh[i] = cloud.tmpPBmh[i]
            cloud.prevRoom[i] = cloud.tmpRoom[i]
            cloud.w[i] = invN
            cloud.logW[i] = logU
        }
        cloud.activeN = newN
        lastEss = newN.toDouble()
    }

    /**
     * Display-safe Gaussian mean-shift mode estimator + wall-guarded speed clamp.
     */
    private fun buildEstimate(timestampNs: Long, dtSec: Double): Nav30Estimate {
        val n = cloud.activeN
        var meanX = 0.0; var meanY = 0.0
        var sumSin = 0.0; var sumCos = 0.0
        var meanBg = 0.0; var meanSk = 0.0; var meanBmv = 0.0

        for (i in 0 until n) {
            val wi = cloud.w[i]
            meanX += wi * cloud.x[i]
            meanY += wi * cloud.y[i]
            sumSin += wi * sin(cloud.headingTheta[i])
            sumCos += wi * cos(cloud.headingTheta[i])
            meanBg += wi * cloud.gyroBiasRadPerSec[i]
            meanSk += wi * cloud.strideScale[i]
            meanBmv += wi * cloud.magBiasV[i]
        }

        // 3 iterations of Gaussian mean-shift (bandwidth = 4.5 m) to lock dominant corridor mode
        var modeX = meanX
        var modeY = meanY
        val invTwoBw2 = 1.0 / (2.0 * 4.5 * 4.5)
        for (iter in 0 until 3) {
            var numX = 0.0; var numY = 0.0; var den = 0.0
            for (i in 0 until n) {
                val dx = cloud.x[i] - modeX
                val dy = cloud.y[i] - modeY
                val k = cloud.w[i] * exp(-(dx * dx + dy * dy) * invTwoBw2)
                numX += k * cloud.x[i]
                numY += k * cloud.y[i]
                den += k
            }
            if (den > 1e-12) {
                modeX = numX / den
                modeY = numY / den
            }
        }

        // Snap mode strictly into walkable space if mean-shift fell on an L-corner wall
        if (!map.isWalkable(modeX, modeY)) {
            val snapped = map.nearestWalkable(modeX, modeY, maxRadiusM = 4.0)
            if (snapped != null) {
                modeX = snapped.x
                modeY = snapped.y
            }
        }

        // Wall-guarded, corner-gliding speed-clamped display update:
        // Never cuts across inside L-corners and never freezes at corridor turns!
        if (!hasDisplayPos || dtSec <= 0.0) {
            dispX = modeX
            dispY = modeY
            hasDisplayPos = true
        } else {
            val gap = hypot(modeX - dispX, modeY - dispY)
            if (gap > 12.0) {
                if (dispGapStartNs < 0L) dispGapStartNs = timestampNs
            } else {
                dispGapStartNs = -1L
            }
            val persistentReloc = dispGapStartNs > 0L && (timestampNs - dispGapStartNs) > 5_000_000_000L
            val vMax = when {
                persistentReloc -> 10.0
                lastIsStationary -> 0.5
                else -> 2.6
            }
            val maxMove = vMax * dtSec
            val candX: Double
            val candY: Double
            if (gap <= maxMove || gap < 1e-6) {
                candX = modeX
                candY = modeY
            } else {
                val s = maxMove / gap
                candX = dispX + (modeX - dispX) * s
                candY = dispY + (modeY - dispY) * s
            }
            if (!map.crossesWall(dispX, dispY, candX, candY)) {
                dispX = candX
                dispY = candY
            } else {
                // Exact walkable corner/pillar gliding FIRST (prevents entering dead-end sides of
                // concave escalator islands or walls; only runs on the rare step where disp->mode clips a wall!).
                val around = map.stepAroundObstacle(dispX, dispY, modeX, modeY, maxStepM = max(maxMove, 0.45))
                if (around != null && !map.crossesWall(dispX, dispY, around.x, around.y)) {
                    dispX = around.x
                    dispY = around.y
                    dispGapStartNs = -1L
                } else {
                    // Fallback orthogonal & angled slides if goal is outside bounded local BFS box
                    val baseAngle = atan2(modeX - dispX, modeY - dispY)
                    val stepDist = min(gap, maxMove)
                    var bestGx = dispX
                    var bestGy = dispY
                    var bestRem = gap
                    var glided = false

                    val stepX = (modeX - dispX).coerceIn(-maxMove, maxMove)
                    if (abs(stepX) > 0.05 && !map.crossesWall(dispX, dispY, dispX + stepX, dispY)) {
                        val rem = hypot(modeX - (dispX + stepX), modeY - dispY)
                        if (rem < bestRem - 0.02) {
                            bestRem = rem; bestGx = dispX + stepX; bestGy = dispY; glided = true
                        }
                    }
                    val stepY = (modeY - dispY).coerceIn(-maxMove, maxMove)
                    if (abs(stepY) > 0.05 && !map.crossesWall(dispX, dispY, dispX, dispY + stepY)) {
                        val rem = hypot(modeX - dispX, modeY - (dispY + stepY))
                        if (rem < bestRem - 0.02) {
                            bestRem = rem; bestGx = dispX; bestGy = dispY + stepY; glided = true
                        }
                    }
                    for (angOff in GLIDE_OFFSETS) {
                        val a = baseAngle + angOff
                        val gx = dispX + stepDist * sin(a)
                        val gy = dispY + stepDist * cos(a)
                        if (!map.crossesWall(dispX, dispY, gx, gy)) {
                            val rem = hypot(modeX - gx, modeY - gy)
                            if (rem < bestRem - 0.02) {
                                bestRem = rem; bestGx = gx; bestGy = gy; glided = true
                            }
                        }
                    }

                    if (glided) {
                        dispX = bestGx
                        dispY = bestGy
                    } else if (persistentReloc && map.isWalkable(modeX, modeY)) {
                        dispX = modeX
                        dispY = modeY
                        dispGapStartNs = -1L
                    }
                }
            }
        }

        // Uncertainty radius (RMS distance around mode)
        var varPos = 0.0
        for (i in 0 until n) {
            val dx = cloud.x[i] - modeX
            val dy = cloud.y[i] - modeY
            varPos += cloud.w[i] * (dx * dx + dy * dy)
        }
        val uncRadius = sqrt(max(0.25, varPos))

        val headingConf = hypot(sumSin, sumCos).coerceIn(0.0, 1.0)
        val rawHeading = atan2(sumSin, sumCos)
        dispHeading = if (headingConf > 0.15) rawHeading else dispHeading

        val local = map.absToLocal(dispX, dispY)
        return Nav30Estimate(
            timestampNs = timestampNs,
            floor = floorNumber,
            xAbs = dispX,
            yAbs = dispY,
            xLocal = local.x,
            yLocal = local.y,
            headingRad = dispHeading,
            headingConfidence = headingConf,
            uncertaintyRadiusM = uncRadius,
            roomId = map.roomIdAt(dispX, dispY),
            estimatedGyroBiasDegPerMin = meanBg / DEG_PER_MIN_TO_RAD_PER_SEC,
            estimatedStrideScale = meanSk,
            estimatedMagBiasVUt = meanBmv,
            activeParticles = n,
            effectiveSampleSize = lastEss,
            isStationary = lastIsStationary,
            mode = mode,
            wifiGateAcceptedCount = wifiAcceptedCount,
            wifiGateRejectedCount = wifiRejectedCount,
            wallKillRatio = lastWallKillRatio,
        )
    }

    private fun weightedMeanX(): Double {
        var s = 0.0
        for (i in 0 until cloud.activeN) s += cloud.w[i] * cloud.x[i]
        return s
    }

    private fun weightedMeanY(): Double {
        var s = 0.0
        for (i in 0 until cloud.activeN) s += cloud.w[i] * cloud.y[i]
        return s
    }

    private fun computeHeadingConcentration(): Double {
        var s = 0.0; var c = 0.0
        for (i in 0 until cloud.activeN) {
            val wi = cloud.w[i]
            s += wi * sin(cloud.headingTheta[i])
            c += wi * cos(cloud.headingTheta[i])
        }
        return hypot(s, c).coerceIn(0.0, 1.0)
    }

    private fun computeSpatialStd(): Double {
        val mx = weightedMeanX()
        val my = weightedMeanY()
        var v = 0.0
        for (i in 0 until cloud.activeN) {
            val dx = cloud.x[i] - mx
            val dy = cloud.y[i] - my
            v += cloud.w[i] * (dx * dx + dy * dy)
        }
        return sqrt(max(0.0, v))
    }

    private fun huberSq(u: Double, k: Double): Double {
        val a = abs(u)
        return if (a <= k) u * u else k * (2.0 * a - k)
    }

    private fun nextGaussian(): Double {
        if (hasSpareGauss) {
            hasSpareGauss = false
            return spareGauss
        }
        var u1 = rng.nextDouble()
        while (u1 <= 1e-12) u1 = rng.nextDouble()
        val u2 = rng.nextDouble()
        val r = sqrt(-2.0 * ln(u1))
        val th = 2.0 * PI * u2
        spareGauss = r * sin(th)
        hasSpareGauss = true
        return r * cos(th)
    }

    companion object {
        const val EARTH_FIELD_NOMINAL_UT = 49.0
        const val DEG_PER_MIN_TO_RAD_PER_SEC = PI / 180.0 / 60.0
        private val SLIDE_ANGLES = doubleArrayOf(
            15.0 * PI / 180.0,
            -15.0 * PI / 180.0,
            32.0 * PI / 180.0,
            -32.0 * PI / 180.0,
        )
        private val GLIDE_OFFSETS = doubleArrayOf(
            0.35, -0.35, 0.70, -0.70, 1.05, -1.05, 1.40, -1.40,
        )
    }
}

// ------------------------------------------------------------------ binary LE & IEEE-754 float16 helpers

private fun readU16LE(b: ByteArray, off: Int): Int =
    (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

private fun writeU16LE(b: ByteArray, off: Int, v: Int) {
    b[off] = (v and 0xFF).toByte()
    b[off + 1] = ((v ushr 8) and 0xFF).toByte()
}

private fun readI32LE(b: ByteArray, off: Int): Int =
    (b[off].toInt() and 0xFF) or
        ((b[off + 1].toInt() and 0xFF) shl 8) or
        ((b[off + 2].toInt() and 0xFF) shl 16) or
        ((b[off + 3].toInt() and 0xFF) shl 24)

private fun writeI32LE(b: ByteArray, off: Int, v: Int) {
    b[off] = (v and 0xFF).toByte()
    b[off + 1] = ((v ushr 8) and 0xFF).toByte()
    b[off + 2] = ((v ushr 16) and 0xFF).toByte()
    b[off + 3] = ((v ushr 24) and 0xFF).toByte()
}

private fun readF64LE(b: ByteArray, off: Int): Double {
    val lo = readI32LE(b, off).toLong() and 0xFFFF_FFFFL
    val hi = readI32LE(b, off + 4).toLong() and 0xFFFF_FFFFL
    return Double.fromBits((hi shl 32) or lo)
}

private fun writeF64LE(b: ByteArray, off: Int, v: Double) {
    val bits = v.toRawBits()
    writeI32LE(b, off, (bits and 0xFFFF_FFFFL).toInt())
    writeI32LE(b, off + 4, ((bits ushr 32) and 0xFFFF_FFFFL).toInt())
}

private fun halfBitsToFloat(h: Int): Float {
    val sign = (h ushr 15) and 1
    val exp = (h ushr 10) and 0x1F
    val frac = h and 0x3FF
    val bits = when (exp) {
        0 -> if (frac == 0) {
            sign shl 31
        } else {
            var f = frac
            var e = -14
            while ((f and 0x400) == 0) {
                f = f shl 1
                e--
            }
            f = f and 0x3FF
            (sign shl 31) or ((e + 127) shl 23) or (f shl 13)
        }
        31 -> (sign shl 31) or (0xFF shl 23) or (frac shl 13)
        else -> (sign shl 31) or ((exp - 15 + 127) shl 23) or (frac shl 13)
    }
    return Float.fromBits(bits)
}

private fun floatToHalfBits(value: Float): Int {
    val bits = value.toRawBits()
    val sign = (bits ushr 16) and 0x8000
    val exp = ((bits ushr 23) and 0xFF) - 127 + 15
    val frac = bits and 0x7FFFFF
    if (exp <= 0) {
        if (exp < -10) return sign
        val m = (frac or 0x800000) ushr (1 - exp + 13)
        return sign or m
    }
    if (exp >= 31) {
        return sign or 0x7C00 or if (frac != 0) 0x0200 else 0
    }
    return sign or (exp shl 10) or (frac ushr 13)
}
