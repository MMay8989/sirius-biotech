package ru.siriusbiotech.nav30.android

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import ru.siriusbiotech.nav30.MapConstrainedRBPF
import ru.siriusbiotech.nav30.Nav30Estimate
import ru.siriusbiotech.nav30.NeuralDeltaPrediction
import ru.siriusbiotech.nav30.NeuralOdometryContract
import ru.siriusbiotech.nav30.NeuralOdometryModelRunner
import ru.siriusbiotech.nav30.PositioningMode
import ru.siriusbiotech.nav30.RttRangeObservation
import ru.siriusbiotech.nav30.WifiFixObservation
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Physical-radio deduplicated Wi-Fi reading (collapses virtual multi-SSID BSSIDs sharing
 * the same physical AP radio + band via median RSSI to eliminate 2.5–3.9× enterprise AP inflation).
 */
data class PhysicalRadioReading(
    val radioKey: String,
    val bandMhz: Int,
    val medianRssiDbm: Double,
    val representativeBssid: String,
    val bssidCount: Int,
    val is80211mcResponder: Boolean,
)

/**
 * Freshness-filtered (`age < 6 s`), NUL-sanitized, physical-radio deduplicated Android Wi-Fi scan.
 */
data class SanitizedWifiScan(
    val timestampNs: Long,
    val rawBssidCount: Int,
    val radios: List<PhysicalRadioReading>,
    val rttRanges: List<RttRangeObservation>,
    val isFromPassiveSystemHarvest: Boolean,
    val isScanThrottleEnabled: Boolean,
)

/**
 * Pluggable Android Wi-Fi RSSI (+ optional 802.11mc RTT) localizer producing a calibrated
 * [WifiFixObservation] with 2×2 covariance `(covXX, covYY, covXY)` for [MapConstrainedRBPF].
 */
interface WifiRadioLocalizer {
    fun localize(scan: SanitizedWifiScan): WifiFixObservation?
}

/**
 * Optional survey lookup providing known `(xAbs, yAbs, heightM)` coordinates for IEEE 802.11mc/az
 * FTM responder APs (used to convert [RangingResult] into [RttRangeObservation]).
 */
interface RttResponderCatalog {
    data class ApLocation(val xAbs: Double, val yAbs: Double, val heightM: Double = 3.2)
    fun lookupResponder(bssidLower: String): ApLocation?
}

/**
 * Pluggable ONNX Runtime / TFLite-NNAPI hook implementing [NeuralOdometryModelRunner] for
 * `< 1 MB` RoNIN / TLIO / Tiny-TCN 1D-ResNet inference on Snapdragon Hexagon NPU / CPU.
 *
 * Canonical ONNX contract (matching `train_neural_inertial_tcn.py` & `CoreMLInertialOdometryRunner`):
 * - Input: `[inputTensorName]` (`"imu_window"`), float32 `[1, 6, 200]` (`2.0 s @ 100 Hz`, `+X` right, `+Y` forward, `+Z` up)
 * - Outputs: `[outputDisplacementName]` (`"displacement"`, float32 `[1, 2]` over `2.0 s`),
 *            `[outputLogCovarianceName]` (`"log_covariance"`, float32 `[1, 3]` = `[log_var_x, log_var_y, rho]`)
 */
interface AndroidNeuralOdometryHook : NeuralOdometryModelRunner {
    val inputTensorName: String get() = NeuralOdometryContract.INPUT_TENSOR_NAME
    val outputDisplacementName: String get() = NeuralOdometryContract.OUTPUT_DISPLACEMENT_NAME
    val outputLogCovarianceName: String get() = NeuralOdometryContract.OUTPUT_LOG_COVARIANCE_NAME
    val expectedSampleCount: Int get() = NeuralOdometryContract.WINDOW_SAMPLES

    fun warmUp() {}

    /** Decodes raw ONNX `displacement` and `log_covariance` outputs into a valid SPD [NeuralDeltaPrediction]. */
    fun decodeLogCovarianceOutputs(
        dx: Double,
        dy: Double,
        logVarX: Double,
        logVarY: Double,
        rho: Double = 0.0,
    ): NeuralDeltaPrediction? = NeuralOdometryContract.decodeLogCovariancePrediction(dx, dy, logVarX, logVarY, rho)
}

/**
 * Configuration for [AndroidSensorAdapter].
 */
data class AndroidSensorConfig(
    val imuSamplingPeriodUs: Int = 5_000,            // 200 Hz (auto-capped to 200 Hz w/o HIGH_SAMPLING_RATE_SENSORS)
    val gameRotationPeriodUs: Int = 10_000,          // 100 Hz 6-axis GameRotationVector
    val magnetometerPeriodUs: Int = 20_000,          // 50 Hz AK09918 uncalibrated mag
    val pressurePeriodUs: Int = 40_000,              // 25 Hz LPS22DF barometer
    val enableWifiInHybridMode: Boolean = true,
    val enablePassiveSystemWifiHarvest: Boolean = true,
    val enableWifiRttIfAvailable: Boolean = true,
    val rttBurstIntervalMs: Long = 500L,
    val wifiMaxResultAgeNs: Long = 6_000_000_000L,   // 6 s freshness window
)

/**
 * Live sensor & Wi-Fi throttling telemetry emitted by [AndroidSensorAdapter].
 */
data class AndroidAdapterDiagnostics(
    val isScanThrottleEnabled: Boolean,
    val hasWifiRtt: Boolean,
    val isRttAvailableNow: Boolean,
    val batteryTempRiseCPerMin: Double,
    val ownWifiScansInWindow: Int,
    val passiveHarvestCount: Int,
    val lastFreshRadioCount: Int,
)

/**
 * Exact Android platform sensor glue verified against Samsung Galaxy S24 Ultra (`SM-S928B`:
 * `LSM6DSV` accel/gyro, `AK09918` mag, `LPS22DF` baro, `QTI Game Rotation Vector`, `WCN7851` Wi-Fi/RTT).
 *
 * Key engineering invariants enforced:
 * 1. **NEVER uses `Sensor.TYPE_ROTATION_VECTOR (11)` for indoor yaw** — strictly subscribes to
 *    `Sensor.TYPE_GAME_ROTATION_VECTOR (15)` (6-axis Accel+Gyro, immune to indoor rebar magnetic spikes!).
 * 2. **Raw uncalibrated IMU (`TYPE_ACCELEROMETER_UNCALIBRATED (35)` + `TYPE_GYROSCOPE_UNCALIBRATED (16)`)**
 *    keeps gyro bias continuous for [MapConstrainedRBPF]'s Rao-Blackwellized `bgHat` + ZARU filter.
 * 3. **IP68 Barometer Thermal/Grip Guard:** tracks `BatteryManager.EXTRA_TEMPERATURE` heating rate
 *    (`°C/min`) and screen touch timestamps (`notifyScreenTouch()`) to suppress S24 Ultra chassis
 *    pressure spikes (`+4.3..+15.8 hPa` in `mv`).
 * 4. **Android 9+ 4/2-min Wi-Fi Throttling Mitigation (`OPTIMAL_HYBRID` / `DEV_WIFI_ONLY`):**
 *    - Reads `wifiManager.isScanThrottleEnabled` (API 30+) every 10 s (never trips on transient refusals!).
 *    - Runs sliding-window 4/120 s scan budgeting PLUS `NETWORK_PROVIDER` + `1 s` unthrottled
 *      `pollResults()` passive system scan harvesting (`~5 scans/min` without Developer Options!).
 *    - Deduplicates virtual multi-SSID BSSIDs into physical radios via median RSSI.
 *    - Runs unthrottled IEEE `802.11mc/az` `WifiRttManager` bursts whenever hardware & APs support FTM.
 * 5. **Strict Mode Isolation:** In [PositioningMode.DEV_WIFI_ONLY], IMU/Mag/Baro events are never
 *    forwarded into [engine]; in [PositioningMode.IOS_IMU_MAP_ONLY], Wi-Fi/RTT scanners stay off.
 */
class AndroidSensorAdapter(
    private val context: Context,
    private val engine: MapConstrainedRBPF,
    private val wifiLocalizer: WifiRadioLocalizer? = null,
    private val rttCatalog: RttResponderCatalog? = null,
    private val config: AndroidSensorConfig = AndroidSensorConfig(),
    private val onEstimate: (Nav30Estimate) -> Unit = {},
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val rttManager: WifiRttManager? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        appContext.getSystemService(Context.WIFI_RTT_RANGING_SERVICE) as? WifiRttManager
    } else {
        null
    }

    private var workerThread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile
    private var running: Boolean = false

    // Latest sensor states (accessed exclusively on workerThread; primitive fields avoid per-event heap allocations)
    private var hasAccel = false
    private var lastAx = 0.0; private var lastAy = 0.0; private var lastAz = 9.80665
    private var hasGyro = false
    private var lastWx = 0.0; private var lastWy = 0.0; private var lastWz = 0.0
    private var hasAttitude = false
    private var lastQw = 1.0; private var lastQx = 0.0; private var lastQy = 0.0; private var lastQz = 0.0

    // Thermal & screen-touch guard state
    @Volatile
    private var lastTouchElapsedNs: Long = -1L
    private var lastBatteryTempC: Double = Double.NaN
    private var lastBatteryTempNs: Long = -1L
    @Volatile
    private var batteryTempRiseCPerMin: Double = 0.0

    // Wi-Fi scan throttling, 4/2min sliding budget, and passive pollResults() harvesting state
    private val ownScanTimestampsNs = ArrayDeque<Long>()
    private var lastSeenScanResultUs: Long = 0L
    private var lastWifiScanRequestNs: Long = -1L
    private var passiveHarvestCount: Int = 0
    private var lastFreshRadioCount: Int = 0
    @Volatile
    private var isScanThrottleEnabled: Boolean = true
    private var lastThrottlePollNs: Long = -1L
    private var wifiReceiverRegistered: Boolean = false
    private var batteryReceiverRegistered: Boolean = false
    private var passiveLocListenerRegistered: Boolean = false

    // Latest RTT burst results cached for co-fusion with Wi-Fi RSSI scans
    private val latestRttLock = Any()
    private var latestRttRanges: List<RttRangeObservation> = emptyList()
    private var latestRttTimestampNs: Long = -1L
    private var latestRttResponders: List<ScanResult> = emptyList()

    private val wifiScanReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (!running) return
            val updated = intent?.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false) ?: false
            handler?.post {
                if (!running) return@post
                if (updated) {
                    processWifiScanResults(isPassiveHarvest = false)
                    // Unthrottled dev phone: schedule immediate next sweep
                    if (!isScanThrottleEnabled) {
                        requestWifiScanIfAllowed(forceNow = false)
                    }
                } else if (!isScanThrottleEnabled) {
                    // Driver abort (roaming/association): fast 100 ms retry instead of 6 s watchdog stall
                    handler?.postDelayed({ requestWifiScanIfAllowed(forceNow = false) }, 100L)
                }
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val tenthsC = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: return
            if (tenthsC == Int.MIN_VALUE) return
            val tempC = tenthsC / 10.0
            val nowNs = SystemClock.elapsedRealtimeNanos()
            if (lastBatteryTempC.isFinite() && lastBatteryTempNs > 0L) {
                val dtMin = (nowNs - lastBatteryTempNs) * 1e-9 / 60.0
                if (dtMin >= 0.25) {
                    val rate = (tempC - lastBatteryTempC) / dtMin
                    batteryTempRiseCPerMin = 0.4 * rate + 0.6 * batteryTempRiseCPerMin
                    lastBatteryTempC = tempC
                    lastBatteryTempNs = nowNs
                }
            } else {
                lastBatteryTempC = tempC
                lastBatteryTempNs = nowNs
            }
        }
    }

    private val passiveNetworkLocationListener = LocationListener { _: Location ->
        // Callback exists purely to keep Android's system WifiScanner periodically refreshing scanResults
        // outside the app's 4/2min quota; results are harvested via 1 s pollResults() without GPS power.
    }

    private val periodicTickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val nowNs = SystemClock.elapsedRealtimeNanos()
            pollScanThrottleStatus(nowNs)

            if (shouldUseWifi()) {
                // 1 s unthrottled passive system scan harvesting (mv 03.11 breakthrough!)
                if (config.enablePassiveSystemWifiHarvest) {
                    processWifiScanResults(isPassiveHarvest = true)
                }
                // Budgeted own startScan() or 6 s unthrottled watchdog
                requestWifiScanIfAllowed(forceNow = false)
            }
            handler?.postDelayed(this, 1_000L)
        }
    }

    private val rttBurstRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (shouldUseWifi() && config.enableWifiRttIfAvailable) {
                triggerWifiRttBurst()
            }
            handler?.postDelayed(this, config.rttBurstIntervalMs.coerceAtLeast(250L))
        }
    }

    /**
     * Call from Activity/Compose touch dispatchers (`dispatchTouchEvent`) to inform the barometer
     * thermal/grip guard that the user is actively squeezing/touching the chassis.
     */
    fun notifyScreenTouch() {
        lastTouchElapsedNs = SystemClock.elapsedRealtimeNanos()
    }

    /** Returns live hardware/throttling diagnostics for Dev HUD / QA banners. */
    fun diagnostics(): AndroidAdapterDiagnostics {
        val hasRtt = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)
        val rttAvail = hasRtt && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && (rttManager?.isAvailable == true)
        return AndroidAdapterDiagnostics(
            isScanThrottleEnabled = isScanThrottleEnabled,
            hasWifiRtt = hasRtt,
            isRttAvailableNow = rttAvail,
            batteryTempRiseCPerMin = batteryTempRiseCPerMin,
            ownWifiScansInWindow = ownScanTimestampsNs.size,
            passiveHarvestCount = passiveHarvestCount,
            lastFreshRadioCount = lastFreshRadioCount,
        )
    }

    /**
     * Starts IMU, Magnetometer, Barometer, Battery-Thermal monitor, and (when enabled for the
     * active [PositioningMode]) Wi-Fi RSSI + passive harvesting + IEEE 802.11mc RTT.
     */
    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true

        val thread = HandlerThread("nav30-sensor-loop").apply { start() }
        workerThread = thread
        val h = Handler(thread.looper)
        handler = h

        h.post {
            registerImuSensors(h)
            registerBatteryMonitor(h)
            if (shouldUseWifi()) {
                startWifiAndRtt(h)
            }
            h.postDelayed(periodicTickRunnable, 1_000L)
            if (config.enableWifiRttIfAvailable) {
                h.postDelayed(rttBurstRunnable, config.rttBurstIntervalMs)
            }
        }
    }

    /** Cleanly unregisters all sensors, broadcast receivers, location listeners, and worker thread. */
    fun stop() {
        if (!running) return
        running = false
        val h = handler
        val t = workerThread
        h?.removeCallbacksAndMessages(null)
        sensorManager.unregisterListener(this)

        if (wifiReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(wifiScanReceiver) }
            wifiReceiverRegistered = false
        }
        if (batteryReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(batteryReceiver) }
            batteryReceiverRegistered = false
        }
        if (passiveLocListenerRegistered) {
            runCatching { locationManager?.removeUpdates(passiveNetworkLocationListener) }
            passiveLocListenerRegistered = false
        }
        t?.quitSafely()
        workerThread = null
        handler = null
    }

    // ------------------------------------------------------------------ SensorEventListener

    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        // Strict isolation: in DEV_WIFI_ONLY, zero IMU/Mag/Baro events ever enter the engine!
        if (engine.mode == PositioningMode.DEV_WIFI_ONLY) return

        val tsNs = event.timestamp
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                // Android GAME_ROTATION_VECTOR values = [x, y, z, (optional) w]
                val qx = event.values[0].toDouble()
                val qy = event.values[1].toDouble()
                val qz = event.values[2].toDouble()
                val qw = if (event.values.size >= 4) {
                    event.values[3].toDouble()
                } else {
                    sqrt(max(0.0, 1.0 - (qx * qx + qy * qy + qz * qz)))
                }
                val qn = sqrt(qw * qw + qx * qx + qy * qy + qz * qz)
                if (qn > 1e-12) {
                    val inv = 1.0 / qn
                    lastQw = qw * inv
                    lastQx = qx * inv
                    lastQy = qy * inv
                    lastQz = qz * inv
                } else {
                    lastQw = 1.0; lastQx = 0.0; lastQy = 0.0; lastQz = 0.0
                }
                hasAttitude = true
            }

            Sensor.TYPE_ACCELEROMETER_UNCALIBRATED,
            Sensor.TYPE_ACCELEROMETER -> {
                lastAx = event.values[0].toDouble()
                lastAy = event.values[1].toDouble()
                lastAz = event.values[2].toDouble()
                hasAccel = true
                if (hasGyro && hasAttitude) {
                    pushMergedImuSample(tsNs)
                }
            }

            Sensor.TYPE_GYROSCOPE_UNCALIBRATED,
            Sensor.TYPE_GYROSCOPE -> {
                // Use raw uncalibrated angular velocity (indices 0..2) so OS recalibration jumps
                // never introduce step discontinuities into RBPF's continuous bgHat KF.
                lastWx = event.values[0].toDouble()
                lastWy = event.values[1].toDouble()
                lastWz = event.values[2].toDouble()
                hasGyro = true
                if (hasAccel && hasAttitude) {
                    pushMergedImuSample(tsNs)
                }
            }

            Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED,
            Sensor.TYPE_MAGNETIC_FIELD -> {
                if (!hasAttitude) return
                val bx = event.values[0].toDouble()
                val by = event.values[1].toDouble()
                val bz = event.values[2].toDouble()
                engine.updateMagnetometer(
                    timestampNs = tsNs,
                    bxBodyUt = bx,
                    byBodyUt = by,
                    bzBodyUt = bz,
                    qw = lastQw,
                    qx = lastQx,
                    qy = lastQy,
                    qz = lastQz,
                )
            }

            Sensor.TYPE_PRESSURE -> {
                val pressureHpa = event.values[0].toDouble()
                val snapEvent = engine.updateBarometer(
                    timestampNs = tsNs,
                    pressureHpa = pressureHpa,
                    lastTouchTimestampNs = lastTouchElapsedNs,
                    batteryTempRiseCPerMin = batteryTempRiseCPerMin,
                )
                if (snapEvent != null) {
                    engine.lastEstimate?.let(onEstimate)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Accuracy changes handled natively via magnetic norm & Huber outlier gating inside RBPF.
    }

    private fun pushMergedImuSample(timestampNs: Long) {
        val est = engine.updateImuRaw(
            timestampNs = timestampNs,
            ax = lastAx,
            ay = lastAy,
            az = lastAz,
            wx = lastWx,
            wy = lastWy,
            wz = lastWz,
            qw = lastQw,
            qx = lastQx,
            qy = lastQy,
            qz = lastQz,
        )
        if (est != null) {
            onEstimate(est)
        }
    }

    // ------------------------------------------------------------------ Sensor & Battery registration

    private fun registerImuSensors(h: Handler) {
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER_UNCALIBRATED)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        // STRICTLY TYPE_GAME_ROTATION_VECTOR (6-axis) — NEVER TYPE_ROTATION_VECTOR (9-axis mag-corrupted)!
        val gameRot = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val mag = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val baro = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)

        accel?.let { sensorManager.registerListener(this, it, config.imuSamplingPeriodUs, h) }
        gyro?.let { sensorManager.registerListener(this, it, config.imuSamplingPeriodUs, h) }
        gameRot?.let { sensorManager.registerListener(this, it, config.gameRotationPeriodUs, h) }
        mag?.let { sensorManager.registerListener(this, it, config.magnetometerPeriodUs, h) }
        baro?.let { sensorManager.registerListener(this, it, config.pressurePeriodUs, h) }
    }

    private fun registerBatteryMonitor(h: Handler) {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(batteryReceiver, filter, null, h, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(batteryReceiver, filter, null, h)
        }
        batteryReceiverRegistered = true
        sticky?.let { batteryReceiver.onReceive(appContext, it) }
    }

    // ------------------------------------------------------------------ Wi-Fi RSSI + Passive Harvest + 802.11mc RTT

    private fun shouldUseWifi(): Boolean {
        return when (engine.mode) {
            PositioningMode.IOS_IMU_MAP_ONLY -> false
            PositioningMode.DEV_WIFI_ONLY -> true
            PositioningMode.OPTIMAL_HYBRID -> config.enableWifiInHybridMode
        }
    }

    @SuppressLint("MissingPermission")
    private fun startWifiAndRtt(h: Handler) {
        pollScanThrottleStatus(SystemClock.elapsedRealtimeNanos())
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(wifiScanReceiver, filter, null, h, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(wifiScanReceiver, filter, null, h)
        }
        wifiReceiverRegistered = true

        // Passive system scan harvesting: request NETWORK_PROVIDER updates so Android's system
        // WifiScanner runs sweeps outside our app's 4/2min quota (~every 20 s), harvested via pollResults().
        if (config.enablePassiveSystemWifiHarvest && hasLocationPermission()) {
            val lm = locationManager
            if (lm != null && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                runCatching {
                    lm.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        1_000L,
                        0f,
                        passiveNetworkLocationListener,
                        h.looper,
                    )
                    passiveLocListenerRegistered = true
                }
            }
        }
        requestWifiScanIfAllowed(forceNow = true)
    }

    private fun pollScanThrottleStatus(nowNs: Long) {
        if (lastThrottlePollNs > 0L && (nowNs - lastThrottlePollNs) < 10_000_000_000L) return
        lastThrottlePollNs = nowNs
        val wm = wifiManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            isScanThrottleEnabled = runCatching { wm.isScanThrottleEnabled }.getOrDefault(true)
        }
    }

    @Suppress("DEPRECATION")
    private fun requestWifiScanIfAllowed(forceNow: Boolean) {
        val wm = wifiManager ?: return
        if (!hasWifiScanPermission()) return
        val nowNs = SystemClock.elapsedRealtimeNanos()

        // Evict timestamps older than 120 s sliding window
        val windowCut = nowNs - 120_000_000_000L
        while (ownScanTimestampsNs.isNotEmpty() && ownScanTimestampsNs.first() < windowCut) {
            ownScanTimestampsNs.removeFirst()
        }

        val minGapNs = if (!isScanThrottleEnabled) {
            // Unthrottled dev phone: continuous ~2 s scans + 6 s watchdog
            if (forceNow) 0L else 1_800_000_000L
        } else {
            // Throttled Android 9+ (4 scans / 120 s): reserve 1 slot, pace evenly at 30 s
            if (ownScanTimestampsNs.size >= 4) return
            when {
                forceNow && ownScanTimestampsNs.size < 2 -> 4_000_000_000L
                !engine.isInitialized -> 6_000_000_000L
                else -> 30_000_000_000L
            }
        }

        if (lastWifiScanRequestNs > 0L && (nowNs - lastWifiScanRequestNs) < minGapNs) return
        lastWifiScanRequestNs = nowNs
        val accepted = runCatching { wm.startScan() }.getOrDefault(false)
        if (accepted) {
            ownScanTimestampsNs.addLast(nowNs)
        }
    }

    @SuppressLint("MissingPermission")
    private fun processWifiScanResults(isPassiveHarvest: Boolean) {
        val wm = wifiManager ?: return
        if (!hasWifiScanPermission()) return
        val rawResults = runCatching { wm.scanResults }.getOrNull() ?: return
        if (rawResults.isEmpty()) return

        val nowNs = SystemClock.elapsedRealtimeNanos()
        var maxResultTsUs = 0L
        val fresh = ArrayList<ScanResult>(rawResults.size)
        for (r in rawResults) {
            val ageNs = nowNs - r.timestamp * 1_000L
            if (ageNs in 0L..config.wifiMaxResultAgeNs) {
                fresh.add(r)
                if (r.timestamp > maxResultTsUs) maxResultTsUs = r.timestamp
            }
        }
        if (fresh.isEmpty()) return

        // Avoid reprocessing the exact same cached scan buffer on 1 s passive polls
        if (isPassiveHarvest && maxResultTsUs <= lastSeenScanResultUs + 500_000L) {
            return
        }
        lastSeenScanResultUs = max(lastSeenScanResultUs, maxResultTsUs)
        if (isPassiveHarvest) passiveHarvestCount++

        // Track 802.11mc responder APs for independent unthrottled RTT bursts
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val responders = fresh.filter { it.is80211mcResponder }
            if (responders.isNotEmpty()) {
                latestRttResponders = responders.take(RangingRequest.getMaxPeers())
            }
        }

        // Physical-radio deduplication: collapse virtual BSSIDs sharing bytes 2..5 + hi-nibble 6 + band
        val grouped = LinkedHashMap<String, MutableList<ScanResult>>()
        for (r in fresh) {
            val bssid = sanitizeBssid(r.BSSID ?: continue)
            if (bssid.length < 17) continue
            val band = frequencyToBandMhz(r.frequency)
            val radioKey = buildPhysicalRadioKey(bssid, band)
            grouped.getOrPut(radioKey) { ArrayList(2) }.add(r)
        }

        val radios = ArrayList<PhysicalRadioReading>(grouped.size)
        for ((radioKey, list) in grouped) {
            val rssis = DoubleArray(list.size) { list[it].level.toDouble() }.apply { sort() }
            val medianRssi = if (rssis.size % 2 == 1) {
                rssis[rssis.size / 2]
            } else {
                0.5 * (rssis[rssis.size / 2 - 1] + rssis[rssis.size / 2])
            }
            val rep = list[0]
            val isMc = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && list.any { it.is80211mcResponder }
            radios.add(
                PhysicalRadioReading(
                    radioKey = radioKey,
                    bandMhz = frequencyToBandMhz(rep.frequency),
                    medianRssiDbm = medianRssi,
                    representativeBssid = sanitizeBssid(rep.BSSID ?: ""),
                    bssidCount = list.size,
                    is80211mcResponder = isMc,
                ),
            )
        }
        lastFreshRadioCount = radios.size

        // Attach recent RTT ranges (< 1.5 s old)
        val rttSnapshot = synchronized(latestRttLock) {
            if (latestRttTimestampNs > 0L && (nowNs - latestRttTimestampNs) <= 1_500_000_000L) {
                latestRttRanges
            } else {
                emptyList()
            }
        }

        val sanitizedScan = SanitizedWifiScan(
            timestampNs = nowNs,
            rawBssidCount = fresh.size,
            radios = radios,
            rttRanges = rttSnapshot,
            isFromPassiveSystemHarvest = isPassiveHarvest,
            isScanThrottleEnabled = isScanThrottleEnabled,
        )

        val fix = wifiLocalizer?.localize(sanitizedScan) ?: return
        val accepted = engine.updateWifiFix(fix)
        if (accepted) {
            engine.lastEstimate?.let(onEstimate)
        }
    }

    @SuppressLint("MissingPermission")
    private fun triggerWifiRttBurst() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val rtt = rttManager ?: return
        if (!appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)) return
        if (!rtt.isAvailable || !hasWifiScanPermission()) return
        val responders = latestRttResponders
        if (responders.isEmpty()) return

        val req = RangingRequest.Builder().addAccessPoints(responders).build()
        val executor = java.util.concurrent.Executor { cmd -> handler?.post(cmd) }
        runCatching {
            rtt.startRanging(
                req,
                executor,
                object : RangingResultCallback() {
                    override fun onRangingFailure(code: Int) {
                        // Graceful degradation: RSSI + RBPF continues unaffected
                    }

                    override fun onRangingResults(results: MutableList<RangingResult>) {
                        val catalog = rttCatalog ?: return
                        val nowNs = SystemClock.elapsedRealtimeNanos()
                        val parsed = ArrayList<RttRangeObservation>(results.size)
                        for (res in results) {
                            if (res.status != RangingResult.STATUS_SUCCESS) continue
                            if (res.numSuccessfulMeasurements < 2) continue
                            if (res.distanceMm !in 100..150_000) continue
                            val mac = sanitizeBssid(res.macAddress?.toString() ?: continue)
                            val apLoc = catalog.lookupResponder(mac) ?: continue
                            parsed.add(
                                RttRangeObservation(
                                    bssid = mac,
                                    apXAbs = apLoc.xAbs,
                                    apYAbs = apLoc.yAbs,
                                    apHeightM = apLoc.heightM,
                                    distanceM = res.distanceMm / 1000.0,
                                    stdM = max(1.2, res.distanceStdDevMm / 1000.0),
                                ),
                            )
                        }
                        synchronized(latestRttLock) {
                            latestRttRanges = parsed
                            latestRttTimestampNs = nowNs
                        }
                    }
                },
            )
        }
    }

    // ------------------------------------------------------------------ Permissions & BSSID helpers

    private fun hasLocationPermission(): Boolean {
        return appContext.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun hasWifiScanPermission(): Boolean {
        val fineOk = hasLocationPermission()
        val nearbyOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.checkSelfPermission(android.Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return fineOk && nearbyOk
    }

    companion object {
        internal fun sanitizeBssid(raw: String): String =
            raw.replace("\u0000", "").trim().lowercase()

        internal fun frequencyToBandMhz(freqMhz: Int): Int = when {
            freqMhz >= 5925 -> 6000
            freqMhz >= 4900 -> 5000
            else -> 2400
        }

        /** Groups virtual multi-SSID BSSIDs belonging to the same physical AP radio + frequency band. */
        internal fun buildPhysicalRadioKey(sanitizedBssid: String, bandMhz: Int): String {
            // Bytes 2..5 + high nibble of byte 6 (`aa:BB:CC:DD:EE:Fx` -> `bb:cc:dd:ee:f`)
            val core = if (sanitizedBssid.length >= 16) sanitizedBssid.substring(3, 16) else sanitizedBssid
            return "$core:$bandMhz"
        }
    }
}
