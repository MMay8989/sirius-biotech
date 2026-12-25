package ru.siriusbiotech.nav30

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Unit quaternion `(w, x, y, z)` mapping vectors from device body frame to a gravity-aligned
 * local world frame (`+Z_world = UP`, opposite gravity).
 *
 * Source MUST be 6-axis magnetometer-free attitude:
 * - Android: `Sensor.TYPE_GAME_ROTATION_VECTOR (15)` (NEVER `TYPE_ROTATION_VECTOR (11)` indoors!)
 * - iOS: `CMDeviceMotion.attitude` with `.xArbitraryZVertical`
 */
data class Quaternion(
    val w: Double,
    val x: Double,
    val y: Double,
    val z: Double,
) {
    fun normalized(): Quaternion {
        val n = sqrt(w * w + x * x + y * y + z * z)
        return if (n > 1e-12) Quaternion(w / n, x / n, y / n, z / n) else IDENTITY
    }

    fun conjugate(): Quaternion = Quaternion(w, -x, -y, -z)

    operator fun times(o: Quaternion): Quaternion = Quaternion(
        w = w * o.w - x * o.x - y * o.y - z * o.z,
        x = w * o.x + x * o.w + y * o.z - z * o.y,
        y = w * o.y - x * o.z + y * o.w + z * o.x,
        z = w * o.z + x * o.y - y * o.x + z * o.w,
    )

    /**
     * Rotates vector `(vx, vy, vz)` from body frame into world frame (`q * (0, v) * q*`).
     * Writes into [out] (length >= 3) to avoid heap allocations in 100–200 Hz sensor loops.
     */
    fun rotateInto(vx: Double, vy: Double, vz: Double, out: DoubleArray) {
        val tx = 2.0 * (y * vz - z * vy)
        val ty = 2.0 * (z * vx - x * vz)
        val tz = 2.0 * (x * vy - y * vx)
        out[0] = vx + w * tx + (y * tz - z * ty)
        out[1] = vy + w * ty + (z * tx - x * tz)
        out[2] = vz + w * tz + (x * ty - y * tx)
    }

    /**
     * Unit upward vertical vector `+Z_world = (0, 0, 1)` expressed in device body frame (`R(q)^T * [0, 0, 1]`).
     *
     * Stationary flat face-up phone reads:
     * - `upInBody ≈ (0, 0, +1)`
     * - Android `TYPE_ACCELEROMETER ≈ +9.80665 * upInBody`
     * - iOS `-(CMDeviceMotion.gravity + userAcceleration) * 9.80665 ≈ +9.80665 * upInBody`
     * - Clockwise world heading rate `dTheta/dt = -(omegaBody · upInBody)`
     */
    fun upVectorInBodyInto(out: DoubleArray) {
        val ux = 2.0 * (x * z - w * y)
        val uy = 2.0 * (y * z + w * x)
        val uz = 1.0 - 2.0 * (x * x + y * y)
        val n = sqrt(ux * ux + uy * uy + uz * uz)
        if (n > 1e-12) {
            out[0] = ux / n
            out[1] = uy / n
            out[2] = uz / n
        } else {
            out[0] = 0.0; out[1] = 0.0; out[2] = 1.0
        }
    }

    /**
     * Singularity-free twist quaternion around world `+Z` from twist-swing decomposition
     * `q = q_yaw_z * q_tilt_xy`, guaranteeing smooth heading normalization for portrait,
     * landscape, tilted, and pocket carry poses.
     */
    fun yawTwistQuaternion(): Quaternion {
        val n = hypot(w, z)
        return if (n > 1e-6) Quaternion(w / n, 0.0, 0.0, z / n) else IDENTITY
    }

    /**
     * Clockwise yaw heading (radians, `(-pi, pi]`) derived from the gravity-aligned 6-axis attitude.
     * Matches `Positioning.kt` / `nav30min_engine_spec` CW convention (increasing when turning right).
     */
    fun cwYawRad(): Double {
        // Project device forward axis (+Y when flat, -Z when held upright) onto world horizontal plane:
        // Blend (+Y - +Z) in body frame -> immune to vertical-screen gimbal lock.
        val out = DoubleArray(3)
        rotateInto(0.0, 1.0, -1.0, out)
        val hx = out[0]
        val hy = out[1]
        if (hypot(hx, hy) > 1e-4) {
            return atan2(hx, hy)
        }
        val tw = yawTwistQuaternion()
        val ccwYaw = 2.0 * atan2(tw.z, tw.w)
        return wrapAngleRad(-ccwYaw)
    }

    /** Device tilt angle (radians in `[0, pi]`) between body `+Z` and world `+Z` (vertical). */
    fun tiltFromVerticalRad(): Double {
        val uz = (1.0 - 2.0 * (x * x + y * y)).coerceIn(-1.0, 1.0)
        return acos(uz)
    }

    /** Shortest-arc Spherical Linear Interpolation (SLERP) eliminating ZOH gravity-leakage spikes. */
    fun slerp(target: Quaternion, t: Double): Quaternion {
        val alpha = t.coerceIn(0.0, 1.0)
        var dot = w * target.w + x * target.x + y * target.y + z * target.z
        var tw = target.w; var tx = target.x; var ty = target.y; var tz = target.z
        if (dot < 0.0) {
            dot = -dot
            tw = -tw; tx = -tx; ty = -ty; tz = -tz
        }
        if (dot > 0.9995) {
            return Quaternion(
                w = w + alpha * (tw - w),
                x = x + alpha * (tx - x),
                y = y + alpha * (ty - y),
                z = z + alpha * (tz - z),
            ).normalized()
        }
        val theta0 = acos(dot.coerceIn(-1.0, 1.0))
        val sinTheta0 = sin(theta0)
        val s0 = sin((1.0 - alpha) * theta0) / sinTheta0
        val s1 = sin(alpha * theta0) / sinTheta0
        return Quaternion(
            w = s0 * w + s1 * tw,
            x = s0 * x + s1 * tx,
            y = s0 * y + s1 * ty,
            z = s0 * z + s1 * tz,
        ).normalized()
    }

    companion object {
        val IDENTITY = Quaternion(1.0, 0.0, 0.0, 0.0)

        /** Constructs a unit quaternion from a CW heading rotation around vertical (`-theta` CCW around +Z). */
        fun fromCwYaw(thetaCwRad: Double): Quaternion {
            val half = -0.5 * thetaCwRad
            return Quaternion(cos(half), 0.0, 0.0, sin(half))
        }
    }
}

/**
 * Single 100–200 Hz gravity-aligned 6-axis IMU sample pushed by platform adapters.
 *
 * Units (STRICT):
 * - [timestampNs]: monotonic boot-time nanoseconds (`CLOCK_BOOTTIME` / `CMDeviceMotion.timestamp * 1e9`).
 * - [ax], [ay], [az]: specific force in `m/s²` including gravity (flat face-up stationary = `(0, 0, +9.80665)`).
 *   On iOS CoreMotion, multiply `-(gravity + userAcceleration)` by `9.80665`.
 * - [wx], [wy], [wz]: angular velocity in `rad/s` around device `(+X right, +Y up, +Z out of screen)`.
 * - [attitude]: 6-axis magnetometer-free gravity-aligned quaternion (`GameRotationVector` / `.xArbitraryZVertical`).
 */
data class ImuSample(
    val timestampNs: Long,
    val ax: Double,
    val ay: Double,
    val az: Double,
    val wx: Double,
    val wy: Double,
    val wz: Double,
    val attitude: Quaternion,
)

/**
 * Gravity-aligned 2D inertial odometry increment emitted every `0.5–1.0 s` (or per step window).
 *
 * Displacement coordinate frame (epoch-start gravity-aligned heading frame):
 * - [deltaY]: forward displacement along the epoch-start walking heading (metres).
 * - [deltaX]: lateral-right displacement perpendicular to epoch-start heading (metres).
 * - [covXX], [covYY], [covXY]: 2×2 positive-definite displacement covariance (`m²`) in `(deltaX, deltaY)`.
 *
 * Heading & ZARU separation (prevents double-subtraction of gyro bias in [MapConstrainedRBPF]):
 * - [rawHeadingDeltaRad]: raw integrated world-vertical CW heading increment `∫ -(ω · u_up) dt`
 *   (consumed by [MapConstrainedRBPF], which subtracts each particle's Rao-Blackwellized `bgHat`).
 * - [headingDeltaRad]: online ZARU-bias-compensated CW heading increment (ready for standalone open-loop use).
 * - [zaruGyroZRadPerSec]: when [isStationary] is `true` for `>= 0.4 s`, raw stationary window mean of
 *   `-(ω · u_up)` in `rad/s`, providing an exact linear observation of vertical gyro bias `b_g`.
 */
data class InertialOdometryOutput(
    val timestampNs: Long,
    val dtSec: Double,
    val deltaX: Double,
    val deltaY: Double,
    val covXX: Double,
    val covYY: Double,
    val covXY: Double,
    val headingDeltaRad: Double,
    val rawHeadingDeltaRad: Double,
    val headingStdRad: Double,
    val isStationary: Boolean,
    val isRegrip: Boolean,
    val zaruGyroZRadPerSec: Double? = null,
    val zaruStdRadPerSec: Double = 0.000102, // ~0.35 deg/min
    val onlineGyroBiasRadPerSec: Double = 0.0,
    val stepCount: Int = 0,
    val estimatedSpeedMps: Double = 0.0,
    val sourceName: String = "unknown",
) {
    /** Alias for forward displacement (`deltaY`) along epoch-start heading. */
    val deltaForwardM: Double get() = deltaY

    /** Alias for lateral-right displacement (`deltaX`) perpendicular to epoch-start heading. */
    val deltaRightM: Double get() = deltaX
}

/**
 * Pluggable inertial odometry backend interface.
 *
 * Implementations:
 * - [NeuralInertialOdometryBackend]: wraps a platform CoreML (iOS) or ONNX Runtime / TFLite (Android)
 *   `<1 MB` RoNIN / TLIO / Tiny-TCN 1D-ResNet via [NeuralOdometryModelRunner], with automatic
 *   SLERP-resampled gravity-aligned window construction, ZUPT/ZARU stationary bias re-zeroing,
 *   pocket/hand re-grip detection, and transparent fallback to [GravityAlignedPdrWithZupt].
 * - [GravityAlignedPdrWithZupt]: pure-Kotlin high-precision fallback using 6-axis gravity-aligned
 *   attitude, dual-LPF Weinberg + cadence stride, PCA walking-axis estimation, and `>= 0.4 s` ZUPT/ZARU.
 */
interface InertialOdometryBackend {
    val name: String
    val isNeural: Boolean
    fun pushImuSample(sample: ImuSample): InertialOdometryOutput?
    fun reset()
}

/**
 * Raw prediction emitted by an on-device CoreML / ONNX Runtime / TFLite `<1 MB` neural inertial model
 * given a `[6 × N]` gravity-aligned IMU window (`ax, ay, az, wx, wy, wz` channel-first at 100 Hz).
 */
data class NeuralDeltaPrediction(
    val deltaX: Double,
    val deltaY: Double,
    val covXX: Double,
    val covYY: Double,
    val covXY: Double,
)

/**
 * Platform neural inference hook (implemented in Swift via CoreML FP16 or in Android Kotlin via
 * ONNX Runtime / TFLite-NNAPI).
 */
interface NeuralOdometryModelRunner {
    val modelName: String
    val isLoaded: Boolean

    /**
     * Runs inference on a channel-first `[6 × sampleCount]` float tensor (length `6 * sampleCount`):
     * channels `0..2` = gravity-aligned linear/specific accel `(ax, ay, az)` (`m/s²`),
     * channels `3..5` = gravity-aligned gyro `(wx, wy, wz)` (`rad/s`),
     * all rotated into the window-start heading-normalized horizontal frame.
     *
     * Returning `null` triggers transparent fallback to [GravityAlignedPdrWithZupt] for this window.
     */
    fun predict(gravityAlignedImu6xN: FloatArray, sampleCount: Int): NeuralDeltaPrediction?

    fun close() {}
}

/**
 * GLRT Zero-Velocity Update (ZUPT) & Zero-Angular-Rate Update (ZARU) stationary detector.
 *
 * Continuously detects natural pauses of **`>= 0.4 s`** (e.g., checking phone, booth dwell,
 * waiting at hallway corner), clamping horizontal creep to zero and re-zeroing world-vertical
 * gyro bias `b_g` online!
 */
class StationaryZuptZaruDetector(
    private val minPauseSec: Double = 0.40,
    private val maxWindowSec: Double = 1.20,
    private val glrtThreshold: Double = 1.50,
    private val accelNoiseSigma: Double = 0.25, // m/s²
    private val gyroNoiseSigma: Double = 0.05,  // rad/s
    private val maxGyroBiasRadPerSec: Double = 8.0 * PI / 180.0 / 60.0, // ±8 deg/min
) {
    private val capacity = 256
    private val tsBuf = LongArray(capacity)
    private val glrtBuf = DoubleArray(capacity)
    private val wzCwBuf = DoubleArray(capacity)
    private var head = 0
    private var count = 0

    /** Online running estimate of world-vertical CW gyro bias (rad/s), re-zeroed on every >= 0.4 s pause. */
    var onlineGyroBiasRadPerSec: Double = 0.0
        private set

    /** Posterior variance of [onlineGyroBiasRadPerSec] (rad²/s²). */
    var onlineGyroBiasVar: Double = (2.5 * PI / 180.0 / 60.0).let { it * it }
        private set

    /** True when the current trailing window satisfies ZUPT/ZARU stationarity for >= [minPauseSec]. */
    var isStationary: Boolean = false
        private set

    /** Duration (seconds) of the current continuous stationary pause. */
    var stationaryDurationSec: Double = 0.0
        private set

    /** Latest raw stationary window mean world-vertical CW angular rate (rad/s), or null if moving. */
    var latestZaruMeasurementRadPerSec: Double? = null
        private set

    /** Latest ZARU measurement std (rad/s), tightening with longer pause duration. */
    var latestZaruStdRadPerSec: Double = 0.00020
        private set

    private var stationaryStartNs: Long = -1L
    private var lastUpdateNs: Long = -1L

    fun push(
        timestampNs: Long,
        accelNorm: Double,
        gyroNorm: Double,
        worldCwGyroZ: Double,
        lastStepTimestampNs: Long,
    ) {
        if (lastUpdateNs > 0L && timestampNs > lastUpdateNs) {
            val dt = (timestampNs - lastUpdateNs) * 1e-9
            // Gentle random-walk variance growth while moving/pausing (~0.10 deg/min/sqrt(min))
            val qRate = (0.10 * PI / 180.0 / 60.0).let { it * it } / 60.0
            val pMax = (3.5 * PI / 180.0 / 60.0).let { it * it }
            onlineGyroBiasVar = min(pMax, onlineGyroBiasVar + qRate * dt)
        }
        lastUpdateNs = timestampNs

        val aErr = (accelNorm - GRAVITY_MPS2) / accelNoiseSigma
        val gErr = gyroNorm / gyroNoiseSigma
        val glrtSample = aErr * aErr + gErr * gErr

        val idx = (head + count) % capacity
        if (count < capacity) {
            count++
        } else {
            head = (head + 1) % capacity
        }
        tsBuf[idx] = timestampNs
        glrtBuf[idx] = glrtSample
        wzCwBuf[idx] = worldCwGyroZ

        // Evict samples older than maxWindowSec
        val cutoffNs = timestampNs - (maxWindowSec * 1e9).toLong()
        while (count > 1 && tsBuf[head] < cutoffNs) {
            head = (head + 1) % capacity
            count--
        }

        // Evaluate trailing minPauseSec window for fast >= 0.4 s ZUPT/ZARU trigger
        val minCutNs = timestampNs - (minPauseSec * 1e9).toLong()
        var fastSumGlrt = 0.0
        var fastSumWz = 0.0
        var fastCount = 0
        var fastOldestNs = timestampNs

        var fullSumGlrt = 0.0
        var fullSumWz = 0.0
        var fullCount = 0

        for (i in 0 until count) {
            val pos = (head + i) % capacity
            val t = tsBuf[pos]
            val g = glrtBuf[pos]
            val w = wzCwBuf[pos]
            fullSumGlrt += g
            fullSumWz += w
            fullCount++
            if (t >= minCutNs) {
                fastSumGlrt += g
                fastSumWz += w
                fastCount++
                if (t < fastOldestNs) fastOldestNs = t
            }
        }

        val fastSpanSec = (timestampNs - fastOldestNs) * 1e-9
        val sinceStepSec = if (lastStepTimestampNs > 0L) (timestampNs - lastStepTimestampNs) * 1e-9 else 10.0

        val fastStill = fastCount >= 10 &&
            fastSpanSec >= minPauseSec * 0.85 &&
            (fastSumGlrt / fastCount) < glrtThreshold &&
            sinceStepSec >= minPauseSec

        if (fastStill) {
            if (stationaryStartNs < 0L) {
                stationaryStartNs = fastOldestNs
            }
            isStationary = true
            stationaryDurationSec = (timestampNs - stationaryStartNs) * 1e-9

            // Use full window mean if full window is also quiet, else fast window mean
            val useFull = fullCount > fastCount && (fullSumGlrt / fullCount) < glrtThreshold
            val zaruMean = if (useFull) fullSumWz / fullCount else fastSumWz / fastCount
            val effectiveDur = if (useFull) min(maxWindowSec, stationaryDurationSec) else minPauseSec

            // Measurement std improves with sqrt(duration): ~0.35 deg/min at 1.2 s, ~0.60 deg/min at 0.4 s
            val stdDegPerMin = (0.35 * sqrt(1.2 / effectiveDur.coerceAtLeast(0.4))).coerceIn(0.25, 0.80)
            val stdRadPerSec = stdDegPerMin * PI / 180.0 / 60.0

            latestZaruMeasurementRadPerSec = zaruMean
            latestZaruStdRadPerSec = stdRadPerSec

            // Continuous scalar Kalman re-zeroing of online gyro bias
            // Gate measurement variance lightly so per-sample updates don't over-collapse variance
            val rEff = (stdRadPerSec * stdRadPerSec) * (fastCount.coerceAtLeast(10).toDouble() / 4.0)
            val s = onlineGyroBiasVar + rEff
            val k = onlineGyroBiasVar / s
            val innov = zaruMean - onlineGyroBiasRadPerSec
            if (abs(zaruMean) <= maxGyroBiasRadPerSec * 1.5) {
                onlineGyroBiasRadPerSec = (onlineGyroBiasRadPerSec + k * innov)
                    .coerceIn(-maxGyroBiasRadPerSec, maxGyroBiasRadPerSec)
                onlineGyroBiasVar = max(1e-11, (1.0 - k) * onlineGyroBiasVar)
            }
        } else {
            isStationary = false
            stationaryStartNs = -1L
            stationaryDurationSec = 0.0
            latestZaruMeasurementRadPerSec = null
        }
    }

    fun reset() {
        head = 0
        count = 0
        isStationary = false
        stationaryDurationSec = 0.0
        stationaryStartNs = -1L
        lastUpdateNs = -1L
        latestZaruMeasurementRadPerSec = null
        onlineGyroBiasRadPerSec = 0.0
        onlineGyroBiasVar = (2.5 * PI / 180.0 / 60.0).let { it * it }
    }

    companion object {
        const val GRAVITY_MPS2 = 9.80665
    }
}

/**
 * Detects sudden hand↔pocket / screen-flip / phone-twist re-grips so the RBPF widens
 * heading process noise and freezes gyro-bias KF updates during carry transitions.
 */
internal class RegripDetector {
    private val capacity = 128
    private val tsBuf = LongArray(capacity)
    private val tiltBuf = DoubleArray(capacity)
    private val yawBuf = DoubleArray(capacity)
    private var head = 0
    private var count = 0
    private var regripHoldEpochs = 0

    fun pushSample(
        timestampNs: Long,
        gyroNorm: Double,
        tiltRad: Double,
        deviceYawRad: Double,
        estimatedSpeedMps: Double,
    ): Boolean {
        val idx = (head + count) % capacity
        if (count < capacity) count++ else head = (head + 1) % capacity
        tsBuf[idx] = timestampNs
        tiltBuf[idx] = tiltRad
        yawBuf[idx] = deviceYawRad

        val cutoffNs = timestampNs - 700_000_000L // 0.7 s window
        while (count > 1 && tsBuf[head] < cutoffNs) {
            head = (head + 1) % capacity
            count--
        }

        var triggered = gyroNorm > 3.5 // > 200 deg/s rapid flick
        if (!triggered && count >= 4) {
            val dTilt = abs(tiltRad - tiltBuf[head])
            val dYaw = abs(wrapAngleRad(deviceYawRad - yawBuf[head]))
            if (dTilt > 40.0 * PI / 180.0) {
                triggered = true
            } else if (dYaw > 60.0 * PI / 180.0 && estimatedSpeedMps < 0.30) {
                triggered = true
            }
        }
        if (triggered) {
            regripHoldEpochs = 4 // Hold for ~2.0 s at 2 Hz
        }
        return triggered
    }

    fun consumeEpochFlag(): Boolean {
        if (regripHoldEpochs > 0) {
            regripHoldEpochs--
            return true
        }
        return false
    }

    fun reset() {
        head = 0
        count = 0
        regripHoldEpochs = 0
    }
}

/**
 * Gravity-aligned PCA Walking-Axis estimator (upgraded KMP version of `WalkAxis`).
 *
 * Estimates the angle offset between device heading and actual walking direction over
 * straight 2.5 s walking segments using horizontal acceleration PCA + vertical-jerk phase
 * disambiguation, enabling accurate PDR even when the phone is held sideways or in a pocket.
 */
internal class GravityAlignedWalkAxisEstimator {
    private var axLp1 = 0.0; private var axLp2 = 0.0
    private var ayLp1 = 0.0; private var ayLp2 = 0.0
    private var azLp1 = 0.0; private var azLp2 = 0.0
    private var lastTsNs = -1L

    private val cap = 300
    private val tsBuf = LongArray(cap)
    private val axBuf = DoubleArray(cap)
    private val ayBuf = DoubleArray(cap)
    private val azBuf = DoubleArray(cap)
    private val yawBuf = DoubleArray(cap)
    private var head = 0
    private var count = 0

    /** Estimated carry offset `walkHeading - deviceYaw` (radians, `(-pi, pi]`). */
    var carryOffsetRad: Double = 0.0
        private set

    var confidence: Double = 0.0
        private set

    fun push(timestampNs: Long, worldAx: Double, worldAy: Double, worldAz: Double, deviceCwYawRad: Double) {
        val dt = if (lastTsNs > 0L) ((timestampNs - lastTsNs) * 1e-9).coerceIn(0.002, 0.08) else 0.01
        lastTsNs = timestampNs

        // Double 1st-order 4 Hz low-pass filter
        val alpha = dt / (dt + 1.0 / (2.0 * PI * 4.0))
        axLp1 += alpha * (worldAx - axLp1); axLp2 += alpha * (axLp1 - axLp2)
        ayLp1 += alpha * (worldAy - ayLp1); ayLp2 += alpha * (ayLp1 - ayLp2)
        azLp1 += alpha * ((worldAz - StationaryZuptZaruDetector.GRAVITY_MPS2) - azLp1)
        azLp2 += alpha * (azLp1 - azLp2)

        val idx = (head + count) % cap
        if (count < cap) count++ else head = (head + 1) % cap
        tsBuf[idx] = timestampNs
        axBuf[idx] = axLp2
        ayBuf[idx] = ayLp2
        azBuf[idx] = azLp2
        yawBuf[idx] = deviceCwYawRad

        // Keep 2.5 s window
        val cutoff = timestampNs - 2_500_000_000L
        while (count > 1 && tsBuf[head] < cutoff) {
            head = (head + 1) % cap
            count--
        }

        // Update PCA every ~25 samples (~0.25 s at 100 Hz)
        if (count < 80 || (count % 25 != 0)) return
        val spanSec = (timestampNs - tsBuf[head]) * 1e-9
        if (spanSec < 1.8) return

        // Check straight walking (device yaw concentration >= 0.96) and vertical step energy >= 0.6 m/s²
        var meanAx = 0.0; var meanAy = 0.0; var meanAz = 0.0
        var sumSin = 0.0; var sumCos = 0.0
        for (i in 0 until count) {
            val p = (head + i) % cap
            meanAx += axBuf[p]; meanAy += ayBuf[p]; meanAz += azBuf[p]
            sumSin += sin(yawBuf[p]); sumCos += cos(yawBuf[p])
        }
        val invN = 1.0 / count
        meanAx *= invN; meanAy *= invN; meanAz *= invN
        val yawConc = hypot(sumSin, sumCos) * invN
        if (yawConc < 0.96) return

        var cxx = 0.0; var cxy = 0.0; var cyy = 0.0; var varAz = 0.0
        for (i in 0 until count) {
            val p = (head + i) % cap
            val dx = axBuf[p] - meanAx
            val dy = ayBuf[p] - meanAy
            val dz = azBuf[p] - meanAz
            cxx += dx * dx; cxy += dx * dy; cyy += dy * dy; varAz += dz * dz
        }
        cxx *= invN; cxy *= invN; cyy *= invN; varAz *= invN
        if (sqrt(varAz) < 0.60) return

        val trace = cxx + cyy
        val disc = hypot(cxx - cyy, 2.0 * cxy)
        val l1 = 0.5 * (trace + disc)
        val l2 = 0.5 * (trace - disc)
        if (l1 < 2.0 * l2 || l1 < 0.15) return

        // Principal horizontal eigenvector e1 = (ex, ey) in world ENU
        val phiMath = 0.5 * atan2(2.0 * cxy, cxx - cyy)
        var ex = cos(phiMath)
        var ey = sin(phiMath)

        // 180° forward/backward disambiguation via correlation between horizontal accel along e1 and vertical jerk
        var phaseCorr = 0.0
        for (i in 1 until count) {
            val p0 = (head + i - 1) % cap
            val p1 = (head + i) % cap
            val proj = (axBuf[p1] - meanAx) * ex + (ayBuf[p1] - meanAy) * ey
            val dAz = azBuf[p1] - azBuf[p0]
            phaseCorr += proj * dAz
        }
        if (phaseCorr < 0.0) {
            ex = -ex; ey = -ey
        }

        // Convert world vector (ex, ey) to CW heading from +Y_world: atan2(ex, ey)
        val walkCwYaw = atan2(ex, ey)
        val meanDevYaw = atan2(sumSin, sumCos)
        val rawOffset = wrapAngleRad(walkCwYaw - meanDevYaw)

        // 25° deadzone around forward-held phone to avoid jitter when user walks normally
        val targetOffset = if (abs(rawOffset) < 25.0 * PI / 180.0 && confidence < 0.4) 0.0 else rawOffset
        val diff = wrapAngleRad(targetOffset - carryOffsetRad)
        carryOffsetRad = wrapAngleRad(carryOffsetRad + 0.25 * diff)
        confidence = min(1.0, confidence + 0.15)
    }

    fun reset() {
        axLp1 = 0.0; axLp2 = 0.0; ayLp1 = 0.0; ayLp2 = 0.0; azLp1 = 0.0; azLp2 = 0.0
        lastTsNs = -1L; head = 0; count = 0; carryOffsetRad = 0.0; confidence = 0.0
    }
}

/**
 * Built-in high-precision fallback inertial odometry backend:
 * **Gravity-Aligned PDR with Weinberg Adaptive Stride, PCA Walking-Axis, and ZUPT/ZARU**.
 *
 * Directly fixes every IMU/PDR failure identified in the `mv` post-mortem:
 * 1. Uses 6-axis `GameRotationVector` / `CMDeviceMotion.attitude(.xArbitraryZVertical)` —
 *    NEVER magnetic `ROTATION_VECTOR` for indoor yaw!
 * 2. Integrates world-vertical angular rate `-(ω · u_up)` (strictly invariant to phone pitch/roll).
 * 3. Weinberg + cadence adaptive stride length (`0.43 * (aMax - aMin)^(1/4) + 0.08 * (fStep - 1.8)`)
 *    with stair-tread modulation to prevent `mv`'s 2× horizontal stair overshoot.
 * 4. Continuous **ZUPT & ZARU** (`>= 0.4 s` pause detector) clamping stationary creep to 0 and
 *    continuously re-zeroing gyro bias `b_g` whenever the user pauses!
 * 5. Emits regular updates every [emitIntervalSec] (`0.5 s` default) matching [NeuralInertialOdometryBackend].
 */
class GravityAlignedPdrWithZupt(
    private val emitIntervalSec: Double = 0.50,
    private val weinbergK: Double = 0.43,
    private val minStrideM: Double = 0.35,
    private val maxStrideM: Double = 0.95,
    private val minZuptPauseSec: Double = 0.40,
    private val enableWalkAxisPca: Boolean = true,
) : InertialOdometryBackend {

    override val name: String = "GravityAlignedPdrWithZupt"
    override val isNeural: Boolean = false

    val zuptZaru = StationaryZuptZaruDetector(minPauseSec = minZuptPauseSec)
    private val regripDetector = RegripDetector()
    private val walkAxis = GravityAlignedWalkAxisEstimator()

    // Reusable scratch vectors (zero per-sample allocation)
    private val upBody = DoubleArray(3)
    private val worldAccel = DoubleArray(3)

    // Dual 1st-order 3 Hz low-pass filter on |a| - g for robust step peak-valley detection
    private var lp1 = 0.0
    private var lp2 = 0.0
    private var prevLp2 = 0.0
    private var rising = false
    private var valleyVal = 0.0
    private var peakVal = 0.0
    private var stepWindowMinA = Double.POSITIVE_INFINITY
    private var stepWindowMaxA = Double.NEGATIVE_INFINITY
    private var lastStepNs = -1L

    // Epoch accumulators (emitted every emitIntervalSec)
    private var epochStartNs = -1L
    private var lastSampleNs = -1L
    private var epochRawYawDelta = 0.0
    private var epochCompYawDelta = 0.0
    private var epochSteps = 0
    private var epochDistForward = 0.0
    private var epochDistRight = 0.0
    private var epochStepCadenceHz = 0.0
    private var lastWalkAxisOffsetRad = 0.0

    /** Optional external hint when stairs are detected (reduces stride from ~0.62 m to ~0.32 m treads). */
    var onStairsHint: Boolean = false

    override fun pushImuSample(sample: ImuSample): InertialOdometryOutput? {
        val ts = sample.timestampNs
        if (lastSampleNs < 0L) {
            lastSampleNs = ts
            epochStartNs = ts
            return null
        }
        val dt = ((ts - lastSampleNs) * 1e-9).coerceIn(0.0, 0.25)
        lastSampleNs = ts
        if (dt <= 0.0) return null

        val q = sample.attitude.normalized()
        q.upVectorInBodyInto(upBody)
        q.rotateInto(sample.ax, sample.ay, sample.az, worldAccel)

        // World-vertical clockwise angular velocity: dTheta/dt = -(ω_body · u_up_body)
        val rawWzCw = -(sample.wx * upBody[0] + sample.wy * upBody[1] + sample.wz * upBody[2])
        val accelNorm = sqrt(sample.ax * sample.ax + sample.ay * sample.ay + sample.az * sample.az)
        val gyroNorm = sqrt(sample.wx * sample.wx + sample.wy * sample.wy + sample.wz * sample.wz)

        // 1. Update ZUPT/ZARU stationary detector (>= 0.4 s pauses continuously re-zero gyro bias)
        zuptZaru.push(
            timestampNs = ts,
            accelNorm = accelNorm,
            gyroNorm = gyroNorm,
            worldCwGyroZ = rawWzCw,
            lastStepTimestampNs = lastStepNs,
        )

        // 2. Integrate raw & online-bias-compensated heading increments
        epochRawYawDelta += rawWzCw * dt
        val compWzCw = if (zuptZaru.isStationary) 0.0 else (rawWzCw - zuptZaru.onlineGyroBiasRadPerSec)
        epochCompYawDelta += compWzCw * dt

        // 3. Re-grip & WalkAxis PCA
        val devYaw = q.cwYawRad()
        val estSpeed = if (epochSteps > 0) epochDistForward / max(0.2, (ts - epochStartNs) * 1e-9) else 0.0
        regripDetector.pushSample(ts, gyroNorm, q.tiltFromVerticalRad(), devYaw, estSpeed)
        if (enableWalkAxisPca && !zuptZaru.isStationary) {
            walkAxis.push(ts, worldAccel[0], worldAccel[1], worldAccel[2], devYaw)
        }

        // 4. Dual 3 Hz LPF peak-valley hysteresis step detector + Weinberg adaptive stride
        val dynA = accelNorm - StationaryZuptZaruDetector.GRAVITY_MPS2
        val alpha3Hz = dt / (dt + 1.0 / (2.0 * PI * 3.0))
        lp1 += alpha3Hz * (dynA - lp1)
        lp2 += alpha3Hz * (lp1 - lp2)

        if (accelNorm < stepWindowMinA) stepWindowMinA = accelNorm
        if (accelNorm > stepWindowMaxA) stepWindowMaxA = accelNorm

        if (lp2 > prevLp2) {
            if (!rising) {
                valleyVal = prevLp2
                rising = true
            }
            if (lp2 > peakVal) peakVal = lp2
        } else if (rising && (peakVal - lp2) >= STEP_HYST) {
            // Confirmed peak; check height, prominence, and minimum inter-step gap
            val prom = peakVal - valleyVal
            val gapSec = if (lastStepNs > 0L) (ts - lastStepNs) * 1e-9 else 1.0
            if (peakVal >= STEP_HEIGHT && prom >= STEP_PROM && gapSec >= STEP_MIN_GAP_SEC && !zuptZaru.isStationary) {
                val cadenceHz = if (lastStepNs > 0L) (1.0 / gapSec.coerceIn(0.33, 1.5)) else 1.8
                val aRange = (stepWindowMaxA - stepWindowMinA).coerceIn(0.4, 25.0)
                var strideM = (weinbergK * aRange.pow(0.25) + 0.08 * (cadenceHz - 1.8))
                    .coerceIn(minStrideM, maxStrideM)
                if (onStairsHint) {
                    // 0.29 m stair treads vs ~0.58 m flat stride: prevents mv's 2x horizontal overshoot
                    strideM = (strideM * 0.52).coerceIn(0.22, 0.42)
                }

                // Resolve carry offset change relative to epoch start
                val carryOffset = if (enableWalkAxisPca && walkAxis.confidence > 0.35) {
                    wrapAngleRad(walkAxis.carryOffsetRad - lastWalkAxisOffsetRad)
                } else {
                    0.0
                }
                val relHeading = epochCompYawDelta + carryOffset
                epochDistForward += strideM * cos(relHeading * 0.5)
                epochDistRight += strideM * sin(relHeading * 0.5)
                epochSteps++
                epochStepCadenceHz = cadenceHz
                lastStepNs = ts
                stepWindowMinA = accelNorm
                stepWindowMaxA = accelNorm
            }
            rising = false
            peakVal = lp2
        }
        prevLp2 = lp2

        // 5. Emit output every emitIntervalSec (default 0.50 s)
        val epochDt = (ts - epochStartNs) * 1e-9
        if (epochDt < emitIntervalSec) return null

        val isRegrip = regripDetector.consumeEpochFlag()
        val isStill = zuptZaru.isStationary && epochSteps == 0

        val dxOut: Double
        val dyOut: Double
        val covXX: Double
        val covYY: Double
        val headingStd: Double

        if (isStill) {
            // ZUPT: strict zero horizontal displacement while paused >= 0.4 s
            dxOut = 0.0
            dyOut = 0.0
            covXX = 0.0004 // (0.02 m)^2
            covYY = 0.0004
            headingStd = 0.003 // ~0.17 deg
        } else {
            dxOut = epochDistRight
            dyOut = epochDistForward
            val dist = hypot(dxOut, dyOut)
            // Heteroscedastic PDR covariance: scales with distance walked + re-grip uncertainty
            val sigmaFwd = max(0.04, 0.12 * dist + 0.03 * epochSteps)
            val sigmaLat = max(0.035, 0.08 * dist + if (isRegrip) 0.08 else 0.0)
            covXX = sigmaLat * sigmaLat
            covYY = sigmaFwd * sigmaFwd
            headingStd = (1.2 * PI / 180.0) * sqrt(epochDt / 0.5) + if (isRegrip) (9.0 * PI / 180.0) else 0.0
        }

        val speedMps = if (epochDt > 1e-6) hypot(dxOut, dyOut) / epochDt else 0.0
        val out = InertialOdometryOutput(
            timestampNs = ts,
            dtSec = epochDt,
            deltaX = dxOut,
            deltaY = dyOut,
            covXX = covXX,
            covYY = covYY,
            covXY = 0.0,
            headingDeltaRad = epochCompYawDelta,
            rawHeadingDeltaRad = epochRawYawDelta,
            headingStdRad = headingStd,
            isStationary = isStill,
            isRegrip = isRegrip,
            zaruGyroZRadPerSec = if (isStill) zuptZaru.latestZaruMeasurementRadPerSec else null,
            zaruStdRadPerSec = zuptZaru.latestZaruStdRadPerSec,
            onlineGyroBiasRadPerSec = zuptZaru.onlineGyroBiasRadPerSec,
            stepCount = epochSteps,
            estimatedSpeedMps = speedMps,
            sourceName = name,
        )

        // Reset epoch accumulators
        epochStartNs = ts
        epochRawYawDelta = 0.0
        epochCompYawDelta = 0.0
        epochSteps = 0
        epochDistForward = 0.0
        epochDistRight = 0.0
        lastWalkAxisOffsetRad = walkAxis.carryOffsetRad
        return out
    }

    override fun reset() {
        zuptZaru.reset()
        regripDetector.reset()
        walkAxis.reset()
        lp1 = 0.0; lp2 = 0.0; prevLp2 = 0.0; rising = false
        valleyVal = 0.0; peakVal = 0.0
        stepWindowMinA = Double.POSITIVE_INFINITY
        stepWindowMaxA = Double.NEGATIVE_INFINITY
        lastStepNs = -1L; epochStartNs = -1L; lastSampleNs = -1L
        epochRawYawDelta = 0.0; epochCompYawDelta = 0.0
        epochSteps = 0; epochDistForward = 0.0; epochDistRight = 0.0
        epochStepCadenceHz = 0.0; lastWalkAxisOffsetRad = 0.0
    }

    companion object {
        private const val STEP_HEIGHT = 0.50       // m/s² above g
        private const val STEP_PROM = 0.60         // m/s² peak-to-valley prominence
        private const val STEP_HYST = 0.20         // m/s² drop confirming peak
        private const val STEP_MIN_GAP_SEC = 0.33  // max ~3.0 Hz cadence
    }
}

/**
 * Pluggable Neural Inertial Odometry (NIO) backend for `< 1 MB` RoNIN / TLIO / Tiny-TCN 1D-ResNet
 * models running via CoreML (iOS) or ONNX Runtime / TFLite (Android).
 *
 * Key engineering fixes over `mv/research/no_wifi_2026-11-17`:
 * 1. **Linear interpolation + Quaternion SLERP resampling** to an exact uniform `100 Hz` grid
 *    (eliminates `mv`'s ZOH resampling that duplicated 76.8% of quaternions and leaked `1.56 m/s²`
 *    fake horizontal acceleration from rotated gravity!).
 * 2. **Heading-invariant gravity-aligned `[6 × N]` window construction:** rotates every IMU sample
 *    by `q_rel(t) = q_yaw(t_start)^(-1) * q(t)` so the neural network sees the same canonical
 *    vertical `+Z` and forward `+Y` regardless of hand, pocket, bag, or swinging-arm carry pose.
 * 3. **Joint ZUPT/ZARU stationary bias re-zeroing (`>= 0.4 s`)** and **re-grip detection** run
 *    continuously in parallel with the neural net.
 * 4. **Seamless automatic fallback** to [fallback] ([GravityAlignedPdrWithZupt]) whenever
 *    [modelRunner] is unloaded, unavailable, or returns `null`.
 */
class NeuralInertialOdometryBackend(
    private val modelRunner: NeuralOdometryModelRunner?,
    private val windowSec: Double = 1.0,
    private val strideSec: Double = 0.5,
    private val targetRateHz: Double = 100.0,
    private val fallback: GravityAlignedPdrWithZupt = GravityAlignedPdrWithZupt(emitIntervalSec = strideSec),
) : InertialOdometryBackend {

    override val name: String
        get() = if (modelRunner != null && modelRunner.isLoaded) "NIO(${modelRunner.modelName})" else fallback.name

    override val isNeural: Boolean
        get() = modelRunner != null && modelRunner.isLoaded

    private val windowSamples: Int = (windowSec * targetRateHz).toInt().coerceAtLeast(20)
    private val tensorBuf: FloatArray = FloatArray(6 * windowSamples)

    // Raw ring buffer holding ~1.5 s of asynchronous IMU samples for SLERP + linear resampling
    private val ringCap = 512
    private val ring = arrayOfNulls<ImuSample>(ringCap)
    private var ringHead = 0
    private var ringCount = 0

    private val rotVec = DoubleArray(3)
    private var lastEmitNs = -1L

    override fun pushImuSample(sample: ImuSample): InertialOdometryOutput? {
        // Keep fallback synchronized continuously so ZUPT/ZARU, re-grip, and fallback transitions are seamless
        val fallbackOut = fallback.pushImuSample(sample)

        // Append raw sample into resampling ring buffer
        val writeIdx = (ringHead + ringCount) % ringCap
        if (ringCount < ringCap) ringCount++ else ringHead = (ringHead + 1) % ringCap
        ring[writeIdx] = sample

        // Evict samples older than windowSec + 0.35 s margin
        val minKeepNs = sample.timestampNs - ((windowSec + 0.35) * 1e9).toLong()
        while (ringCount > 2) {
            val second = ring[(ringHead + 1) % ringCap]
            if (second != null && second.timestampNs < minKeepNs) {
                ringHead = (ringHead + 1) % ringCap
                ringCount--
            } else {
                break
            }
        }

        // Only emit on stride boundaries (matching fallbackOut cadence)
        if (fallbackOut == null) return null

        val runner = modelRunner
        if (runner == null || !runner.isLoaded) {
            lastEmitNs = sample.timestampNs
            return fallbackOut
        }

        // If ZUPT says user is strictly stationary (>= 0.4 s), bypass neural jitter completely!
        if (fallbackOut.isStationary) {
            lastEmitNs = sample.timestampNs
            return fallbackOut.copy(sourceName = "$name+ZUPT")
        }

        // Build SLERP + linearly interpolated gravity-aligned [6 x windowSamples] tensor
        val endNs = sample.timestampNs
        val startNs = endNs - (windowSec * 1e9).toLong()
        if (!buildGravityAlignedWindow(startNs, endNs)) {
            lastEmitNs = endNs
            return fallbackOut
        }

        val pred = runner.predict(tensorBuf, windowSamples)
        lastEmitNs = endNs
        if (pred == null || !pred.deltaX.isFinite() || !pred.deltaY.isFinite()) {
            return fallbackOut
        }

        // Sanitize 2x2 covariance matrix to guarantee strict positive-definiteness
        val cXX = pred.covXX.takeIf { it.isFinite() }?.coerceIn(1e-4, 4.0) ?: 0.0025
        val cYY = pred.covYY.takeIf { it.isFinite() }?.coerceIn(1e-4, 4.0) ?: 0.0025
        val maxOffDiag = 0.92 * sqrt(cXX * cYY)
        val cXY = pred.covXY.takeIf { it.isFinite() }?.coerceIn(-maxOffDiag, maxOffDiag) ?: 0.0

        val speedMps = if (fallbackOut.dtSec > 1e-6) hypot(pred.deltaX, pred.deltaY) / fallbackOut.dtSec else 0.0
        val headingStd = (1.0 * PI / 180.0) * sqrt(fallbackOut.dtSec / 0.5) +
            if (fallbackOut.isRegrip) (9.0 * PI / 180.0) else 0.0

        return fallbackOut.copy(
            deltaX = pred.deltaX,
            deltaY = pred.deltaY,
            covXX = cXX,
            covYY = cYY,
            covXY = cXY,
            headingStdRad = headingStd,
            estimatedSpeedMps = speedMps,
            sourceName = name,
        )
    }

    /**
     * Resamples `[startNs, endNs]` onto `windowSamples` uniformly spaced timestamps using
     * linear interpolation for `(a, ω)` and shortest-arc SLERP for `attitude`, rotating all
     * samples into the window-start heading-normalized gravity-aligned frame (`q_rel`).
     */
    internal fun buildGravityAlignedWindow(startNs: Long, endNs: Long): Boolean {
        if (ringCount < 4) return false
        val oldest = ring[ringHead] ?: return false
        val newest = ring[(ringHead + ringCount - 1) % ringCap] ?: return false
        if (oldest.timestampNs > startNs + 80_000_000L || newest.timestampNs < endNs - 20_000_000L) {
            return false
        }

        val stepNs = (endNs - startNs).toDouble() / (windowSamples - 1).coerceAtLeast(1)
        var cursor = 0

        // Compute window-start heading twist inverse q_yaw(t0)^(-1)
        val qStart = sampleQuaternionAt(startNs, 0).normalized()
        val qYawStartInv = qStart.yawTwistQuaternion().conjugate()

        for (i in 0 until windowSamples) {
            val tQuery = startNs + (i * stepNs).toLong()
            while (cursor + 1 < ringCount) {
                val nextS = ring[(ringHead + cursor + 1) % ringCap]!!
                if (nextS.timestampNs <= tQuery) cursor++ else break
            }
            val s0 = ring[(ringHead + cursor) % ringCap]!!
            val s1 = ring[(ringHead + min(cursor + 1, ringCount - 1)) % ringCap]!!

            val denom = (s1.timestampNs - s0.timestampNs).toDouble()
            val alpha = if (denom > 1.0) ((tQuery - s0.timestampNs) / denom).coerceIn(0.0, 1.0) else 0.0

            val ax = s0.ax + alpha * (s1.ax - s0.ax)
            val ay = s0.ay + alpha * (s1.ay - s0.ay)
            val az = s0.az + alpha * (s1.az - s0.az)
            val wx = s0.wx + alpha * (s1.wx - s0.wx)
            val wy = s0.wy + alpha * (s1.wy - s0.wy)
            val wz = s0.wz + alpha * (s1.wz - s0.wz)
            val qInterp = s0.attitude.slerp(s1.attitude, alpha)

            // Relative gravity-aligned rotation removing window-start yaw while keeping gravity vertical (+Z)
            val qRel = (qYawStartInv * qInterp).normalized()

            qRel.rotateInto(ax, ay, az, rotVec)
            tensorBuf[0 * windowSamples + i] = rotVec[0].toFloat()
            tensorBuf[1 * windowSamples + i] = rotVec[1].toFloat()
            tensorBuf[2 * windowSamples + i] = rotVec[2].toFloat()

            qRel.rotateInto(wx, wy, wz, rotVec)
            tensorBuf[3 * windowSamples + i] = rotVec[0].toFloat()
            tensorBuf[4 * windowSamples + i] = rotVec[1].toFloat()
            tensorBuf[5 * windowSamples + i] = rotVec[2].toFloat()
        }
        return true
    }

    private fun sampleQuaternionAt(tQuery: Long, startCursor: Int): Quaternion {
        var c = startCursor
        while (c + 1 < ringCount) {
            val nextS = ring[(ringHead + c + 1) % ringCap]!!
            if (nextS.timestampNs <= tQuery) c++ else break
        }
        val s0 = ring[(ringHead + c) % ringCap]!!
        val s1 = ring[(ringHead + min(c + 1, ringCount - 1)) % ringCap]!!
        val denom = (s1.timestampNs - s0.timestampNs).toDouble()
        val alpha = if (denom > 1.0) ((tQuery - s0.timestampNs) / denom).coerceIn(0.0, 1.0) else 0.0
        return s0.attitude.slerp(s1.attitude, alpha)
    }

    override fun reset() {
        fallback.reset()
        ringHead = 0
        ringCount = 0
        lastEmitNs = -1L
        for (i in ring.indices) ring[i] = null
    }
}
