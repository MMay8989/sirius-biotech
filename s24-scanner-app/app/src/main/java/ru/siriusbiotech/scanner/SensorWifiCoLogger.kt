package ru.siriusbiotech.scanner

import android.Manifest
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
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

data class SensorWifiLiveStats(
    val isLogging: Boolean = false,
    val gyroNormRadS: Float = 0f,
    val accelNormMs2: Float = 9.81f,
    val magNormUt: Float = 0f,
    val pressureHpa: Float = 0f,
    val imuSamples: Long = 0L,
    val magSamples: Long = 0L,
    val baroSamples: Long = 0L,
    val imuHz: Float = 0f,
    val magHz: Float = 0f,
    val wifiScans: Long = 0L,
    val lastWifiApCount: Int = 0,
    val rttCapableApCount: Int = 0,
    val rttRangeCount: Long = 0L,
    val isScanThrottleEnabled: Boolean = false,
)

/**
 * Simultaneous high-rate IMU + Magnetometer + Barometer + Wi-Fi RSSI / IEEE 802.11mc RTT Co-Logger.
 *
 * Designed for Samsung Galaxy S24 Ultra (`SM-S928B`):
 *  - 200 Hz `LSM6DSV` Accel (cal + uncal) & `LSM6DSO` Gyro (cal + uncal)
 *  - 100 Hz `AK09918` Magnetometer (cal + uncal) -> builds iOS geomagnetic map on the exact same walk!
 *  -  25 Hz `LPS22DF` Barometer (`hPa`)
 *  - 100 Hz `Game Rotation Vector` (6-axis gravity + drift-clean yaw, NO mag distortion!)
 *  - Continuous Wi-Fi AP scans + conditional IEEE 802.11mc FTM RTT ranging (`wifi_scans.jsonl`)
 *
 * All sensor timestamps use Android's monotonic `CLOCK_BOOTTIME` nanoseconds matching ARCore `Frame.timestamp`.
 */
class SensorWifiCoLogger(
    private val context: Context,
    private val poseSnapshotProvider: () -> Pair<Pose6DoF?, Pose6DoF?>,
) : SensorEventListener {

    private val appCtx = context.applicationContext
    private val sensorManager = appCtx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val wifiManager = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val wifiRttManager = appCtx.getSystemService(WifiRttManager::class.java)

    private val running = AtomicBoolean(false)
    private val loggingToDisk = AtomicBoolean(false)

    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private val rttExecutor = Executors.newSingleThreadExecutor()

    private val imuQueue = ArrayBlockingQueue<String>(32768)
    private val wifiQueue = ArrayBlockingQueue<String>(1024)

    private var ioScope: CoroutineScope? = null
    private var imuWriterJob: Job? = null
    private var wifiWriterJob: Job? = null
    private var wifiScanLoopJob: Job? = null
    private var statsTickJob: Job? = null

    @Volatile private var imuFile: File? = null
    @Volatile private var wifiFile: File? = null
    @Volatile private var receiverRegistered = false

    // Atomic live telemetry for ARCore blur gate and Compose HUD
    @Volatile var latestGyroNormRadS: Float = 0f
        private set
    @Volatile private var latestAccelNormMs2: Float = 9.81f
    @Volatile private var latestMagNormUt: Float = 0f
    @Volatile private var latestPressureHpa: Float = 0f

    private val imuCount = AtomicLong(0L)
    private val magCount = AtomicLong(0L)
    private val baroCount = AtomicLong(0L)
    private val wifiScanCount = AtomicLong(0L)
    private val rttCount = AtomicLong(0L)
    @Volatile private var lastApCount = 0
    @Volatile private var lastRttApCount = 0

    // Window counters for live Hz measurement
    private val windowImuCount = AtomicLong(0L)
    private val windowMagCount = AtomicLong(0L)
    private var lastWindowTimeMs = 0L

    private val _stats = MutableStateFlow(SensorWifiLiveStats())
    val stats: StateFlow<SensorWifiLiveStats> = _stats.asStateFlow()

    private val wifiScanReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                handleWifiScanResults()
            }
        }
    }

    /**
     * Starts live sensor streaming (feeds live gyro blur gauge & magnetic magnitude immediately).
     * Call [startRecording] when a capture session starts writing `imu_mag_baro.jsonl` & `wifi_scans.jsonl`.
     */
    fun startMonitoring() {
        if (!running.compareAndSet(false, true)) return

        val thread = HandlerThread("S24SensorCoLogger", Process.THREAD_PRIORITY_MORE_FAVORABLE).also { it.start() }
        val handler = Handler(thread.looper)
        sensorThread = thread
        sensorHandler = handler

        registerSensor(Sensor.TYPE_ACCELEROMETER, 5_000, handler)                  // 200 Hz LSM6DSV
        registerSensor(Sensor.TYPE_ACCELEROMETER_UNCALIBRATED, 5_000, handler)     // 200 Hz LSM6DSV raw+bias
        registerSensor(Sensor.TYPE_GYROSCOPE, 5_000, handler)                      // 200 Hz LSM6DSO
        registerSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED, 5_000, handler)         // 200 Hz LSM6DSO raw+drift
        registerSensor(Sensor.TYPE_MAGNETIC_FIELD, 10_000, handler)                // 100 Hz AK09918
        registerSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, 10_000, handler)   // 100 Hz AK09918 raw+bias
        registerSensor(Sensor.TYPE_PRESSURE, 40_000, handler)                      //  25 Hz LPS22DF
        registerSensor(Sensor.TYPE_GAME_ROTATION_VECTOR, 10_000, handler)          // 100 Hz 6-axis attitude

        registerWifiReceiver()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        ioScope = scope
        lastWindowTimeMs = SystemClock.elapsedRealtime()

        statsTickJob = scope.launch {
            while (isActive && running.get()) {
                delay(500L)
                val now = SystemClock.elapsedRealtime()
                val dtS = ((now - lastWindowTimeMs).coerceAtLeast(100L)) / 1000f
                lastWindowTimeMs = now
                // Divide by 2 because both cal and uncal accel/gyro/mag are registered; report per-stream Hz
                val imuHz = (windowImuCount.getAndSet(0L) / dtS) / 4f
                val magHz = (windowMagCount.getAndSet(0L) / dtS) / 2f
                val throttle = runCatching { wifiManager?.isScanThrottleEnabled == true }.getOrDefault(false)
                _stats.value = SensorWifiLiveStats(
                    isLogging = loggingToDisk.get(),
                    gyroNormRadS = latestGyroNormRadS,
                    accelNormMs2 = latestAccelNormMs2,
                    magNormUt = latestMagNormUt,
                    pressureHpa = latestPressureHpa,
                    imuSamples = imuCount.get(),
                    magSamples = magCount.get(),
                    baroSamples = baroCount.get(),
                    imuHz = imuHz,
                    magHz = magHz,
                    wifiScans = wifiScanCount.get(),
                    lastWifiApCount = lastApCount,
                    rttCapableApCount = lastRttApCount,
                    rttRangeCount = rttCount.get(),
                    isScanThrottleEnabled = throttle,
                )
            }
        }
    }

    /** Begins disk logging into [sessionDir]/imu_mag_baro.jsonl and [sessionDir]/wifi_scans.jsonl. */
    fun startRecording(sessionDir: File) {
        if (!running.get()) startMonitoring()
        sessionDir.mkdirs()
        imuFile = File(sessionDir, "imu_mag_baro.jsonl")
        wifiFile = File(sessionDir, "wifi_scans.jsonl")
        imuCount.set(0L)
        magCount.set(0L)
        baroCount.set(0L)
        wifiScanCount.set(0L)
        rttCount.set(0L)
        imuQueue.clear()
        wifiQueue.clear()
        loggingToDisk.set(true)

        val scope = ioScope ?: return
        imuWriterJob?.cancel()
        wifiWriterJob?.cancel()
        wifiScanLoopJob?.cancel()

        imuWriterJob = scope.launch {
            val f = imuFile ?: return@launch
            BufferedWriter(FileWriter(f, true), 65536).use { bw ->
                var flushCounter = 0
                while (loggingToDisk.get() || imuQueue.isNotEmpty()) {
                    val line = imuQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                    bw.write(line)
                    bw.newLine()
                    if (++flushCounter >= 200) {
                        bw.flush()
                        flushCounter = 0
                    }
                }
                bw.flush()
            }
        }

        wifiWriterJob = scope.launch {
            val f = wifiFile ?: return@launch
            BufferedWriter(FileWriter(f, true), 32768).use { bw ->
                while (loggingToDisk.get() || wifiQueue.isNotEmpty()) {
                    val line = wifiQueue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    bw.write(line)
                    bw.newLine()
                    bw.flush()
                }
            }
        }

        // Periodic Wi-Fi scan trigger (every 3.0s when unthrottled, or 15s when Android throttling is on)
        wifiScanLoopJob = scope.launch {
            // Immediately log cached results at start of session
            handleWifiScanResults()
            while (isActive && loggingToDisk.get()) {
                triggerWifiScan()
                val throttle = runCatching { wifiManager?.isScanThrottleEnabled == true }.getOrDefault(true)
                delay(if (throttle) 15_000L else 3_200L)
            }
        }
    }

    fun pauseRecording() {
        loggingToDisk.set(false)
        wifiScanLoopJob?.cancel()
    }

    fun resumeRecording() {
        if (imuFile == null || wifiFile == null) return
        val dir = imuFile!!.parentFile ?: return
        if (loggingToDisk.compareAndSet(false, true)) {
            // Re-attach writer jobs in append mode without resetting counters
            val scope = ioScope ?: return
            imuWriterJob = scope.launch {
                val f = File(dir, "imu_mag_baro.jsonl")
                BufferedWriter(FileWriter(f, true), 65536).use { bw ->
                    var c = 0
                    while (loggingToDisk.get() || imuQueue.isNotEmpty()) {
                        val line = imuQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                        bw.write(line)
                        bw.newLine()
                        if (++c >= 200) { bw.flush(); c = 0 }
                    }
                    bw.flush()
                }
            }
            wifiWriterJob = scope.launch {
                val f = File(dir, "wifi_scans.jsonl")
                BufferedWriter(FileWriter(f, true), 32768).use { bw ->
                    while (loggingToDisk.get() || wifiQueue.isNotEmpty()) {
                        val line = wifiQueue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                        bw.write(line)
                        bw.newLine()
                        bw.flush()
                    }
                }
            }
            wifiScanLoopJob = scope.launch {
                while (isActive && loggingToDisk.get()) {
                    triggerWifiScan()
                    val throttle = runCatching { wifiManager?.isScanThrottleEnabled == true }.getOrDefault(true)
                    delay(if (throttle) 15_000L else 3_200L)
                }
            }
        }
    }

    fun stopAll() {
        loggingToDisk.set(false)
        if (!running.compareAndSet(true, false)) return
        runCatching { sensorManager.unregisterListener(this) }
        unregisterWifiReceiver()
        wifiScanLoopJob?.cancel()
        statsTickJob?.cancel()
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
        ioScope?.cancel()
        ioScope = null
    }

    private fun registerSensor(type: Int, samplingUs: Int, handler: Handler) {
        val sensor = sensorManager.getDefaultSensor(type) ?: return
        val effectiveUs = maxOf(samplingUs, sensor.minDelay.coerceAtLeast(1000))
        sensorManager.registerListener(this, sensor, effectiveUs, 0, handler)
    }

    private fun registerWifiReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(wifiScanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appCtx.registerReceiver(wifiScanReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    private fun unregisterWifiReceiver() {
        if (!receiverRegistered) return
        runCatching { appCtx.unregisterReceiver(wifiScanReceiver) }
        receiverRegistered = false
    }

    @Suppress("DEPRECATION")
    private fun triggerWifiScan() {
        if (!hasWifiPermissions()) return
        runCatching { wifiManager?.startScan() }
    }

    private fun hasWifiPermissions(): Boolean {
        val fine = appCtx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val nearby = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appCtx.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return fine || nearby
    }

    @SuppressLint("MissingPermission")
    private fun handleWifiScanResults() {
        if (!hasWifiPermissions()) return
        val results: List<ScanResult> = runCatching { wifiManager?.scanResults }.getOrNull() ?: return
        val tNs = SystemClock.elapsedRealtimeNanos()
        val responders = results.filter { it.is80211mcResponder }
        lastApCount = results.size
        lastRttApCount = responders.size

        if (loggingToDisk.get()) {
            wifiScanCount.incrementAndGet()
            val (arPose, f2Pose) = poseSnapshotProvider()
            val apsJson = JSONArray()
            for (sr in results) {
                val ssidStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    sr.wifiSsid?.toString()?.trim('"') ?: ""
                } else {
                    @Suppress("DEPRECATION")
                    sr.SSID ?: ""
                }
                apsJson.put(JSONObject().apply {
                    put("bssid", sr.BSSID ?: "")
                    put("ssid", ssidStr)
                    put("rssi", sr.level)
                    put("freq_mhz", sr.frequency)
                    put("channel_width", sr.channelWidth)
                    put("center_freq0", sr.centerFreq0)
                    put("is_80211mc", sr.is80211mcResponder)
                    put("ts_us", sr.timestamp)
                })
            }
            val line = JSONObject().apply {
                put("type", "wifi_scan")
                put("t_ns", tNs)
                put("ap_count", results.size)
                put("rtt_responder_count", responders.size)
                if (arPose != null) put("ar_xyz", JSONArray(listOf(arPose.tx, arPose.ty, arPose.tz)))
                if (f2Pose != null) put("floor2_xyz", JSONArray(listOf(f2Pose.tx, f2Pose.ty, f2Pose.tz)))
                put("aps", apsJson)
            }.toString()
            wifiQueue.offer(line)

            // Perform IEEE 802.11mc RTT ranging if supported & venue APs advertise FTM responder
            if (responders.isNotEmpty() && wifiRttManager != null && runCatching { wifiRttManager.isAvailable }.getOrDefault(false)) {
                runCatching {
                    val maxPeers = RangingRequest.getMaxPeers()
                    val req = RangingRequest.Builder()
                        .addAccessPoints(responders.take(maxPeers))
                        .build()
                    wifiRttManager.startRanging(req, rttExecutor, object : RangingResultCallback() {
                        override fun onRangingFailure(code: Int) {
                            Log.d("SensorWifiCoLogger", "802.11mc RTT ranging failed: code=$code")
                        }

                        override fun onRangingResults(rttResults: List<RangingResult>) {
                            if (!loggingToDisk.get()) return
                            val rttTs = SystemClock.elapsedRealtimeNanos()
                            val (arP, f2P) = poseSnapshotProvider()
                            val arr = JSONArray()
                            var okCount = 0
                            for (rr in rttResults) {
                                if (rr.status == RangingResult.STATUS_SUCCESS) {
                                    okCount++
                                    arr.put(JSONObject().apply {
                                        put("bssid", rr.macAddress?.toString() ?: "")
                                        put("distance_mm", rr.distanceMm)
                                        put("distance_std_mm", rr.distanceStdDevMm)
                                        put("rssi", rr.rssi)
                                        put("num_attempted", rr.numAttemptedMeasurements)
                                        put("num_successful", rr.numSuccessfulMeasurements)
                                        put("ranging_ts_us", rr.rangingTimestampMillis * 1000L)
                                    })
                                }
                            }
                            if (okCount > 0) {
                                rttCount.addAndGet(okCount.toLong())
                                val rttLine = JSONObject().apply {
                                    put("type", "rtt_80211mc")
                                    put("t_ns", rttTs)
                                    if (arP != null) put("ar_xyz", JSONArray(listOf(arP.tx, arP.ty, arP.tz)))
                                    if (f2P != null) put("floor2_xyz", JSONArray(listOf(f2P.tx, f2P.ty, f2P.tz)))
                                    put("ranges", arr)
                                }.toString()
                                wifiQueue.offer(rttLine)
                            }
                        }
                    })
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val type = event.sensor.type
        val v = event.values
        when (type) {
            Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> {
                val wx = v[0]
                val wy = v[1]
                val wz = v[2]
                val norm = sqrt(wx * wx + wy * wy + wz * wz)
                if (type == Sensor.TYPE_GYROSCOPE) {
                    latestGyroNormRadS = norm
                } else if (latestGyroNormRadS == 0f) {
                    latestGyroNormRadS = norm
                }
                windowImuCount.incrementAndGet()
            }
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_ACCELEROMETER_UNCALIBRATED -> {
                if (type == Sensor.TYPE_ACCELEROMETER) {
                    latestAccelNormMs2 = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                }
                windowImuCount.incrementAndGet()
            }
            Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> {
                if (type == Sensor.TYPE_MAGNETIC_FIELD) {
                    latestMagNormUt = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                } else if (latestMagNormUt == 0f) {
                    latestMagNormUt = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                }
                windowMagCount.incrementAndGet()
            }
            Sensor.TYPE_PRESSURE -> {
                latestPressureHpa = v[0]
            }
        }

        if (!loggingToDisk.get()) return

        val tag = when (type) {
            Sensor.TYPE_ACCELEROMETER -> { imuCount.incrementAndGet(); "acc" }
            Sensor.TYPE_ACCELEROMETER_UNCALIBRATED -> { imuCount.incrementAndGet(); "acc_uncal" }
            Sensor.TYPE_GYROSCOPE -> { imuCount.incrementAndGet(); "gyro" }
            Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> { imuCount.incrementAndGet(); "gyro_uncal" }
            Sensor.TYPE_MAGNETIC_FIELD -> { magCount.incrementAndGet(); "mag" }
            Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> { magCount.incrementAndGet(); "mag_uncal" }
            Sensor.TYPE_PRESSURE -> { baroCount.incrementAndGet(); "baro" }
            Sensor.TYPE_GAME_ROTATION_VECTOR -> { imuCount.incrementAndGet(); "game_rotvec" }
            else -> return
        }

        // Fast zero-allocation StringBuilder JSONL formatting for 200+ Hz throughput
        val sb = StringBuilder(140)
        sb.append("{\"t_ns\":").append(event.timestamp)
        sb.append(",\"s\":\"").append(tag).append('"')
        sb.append(",\"acc\":").append(event.accuracy)
        sb.append(",\"v\":[")
        val nVal = when (type) {
            Sensor.TYPE_PRESSURE -> 1
            Sensor.TYPE_GAME_ROTATION_VECTOR -> minOf(v.size, 4)
            Sensor.TYPE_ACCELEROMETER_UNCALIBRATED,
            Sensor.TYPE_GYROSCOPE_UNCALIBRATED,
            Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> minOf(v.size, 6)
            else -> minOf(v.size, 3)
        }
        for (i in 0 until nVal) {
            if (i > 0) sb.append(',')
            sb.append(v[i])
        }
        sb.append("]}")
        imuQueue.offer(sb.toString())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Accuracy is logged per-sample in `acc` field.
    }
}
