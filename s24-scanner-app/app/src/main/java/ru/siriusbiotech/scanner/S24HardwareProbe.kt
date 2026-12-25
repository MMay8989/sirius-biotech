package ru.siriusbiotech.scanner

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.net.wifi.WifiManager
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class CameraLensRole(val labelRu: String) {
    ULTRA_WIDE("Ultra-Wide ~13mm (120°)"),
    WIDE("Main Wide ~23mm"),
    TELE_3X("Tele 3x ~68mm"),
    TELE_5X("Periscope 5x ~115mm"),
    LOGICAL_MULTI("Logical Multi-Cam"),
    FRONT("Front"),
    OTHER("Rear Aux"),
}

data class ProbedCameraInfo(
    val cameraId: String,
    val parentLogicalId: String?,
    val isLogical: Boolean,
    val physicalSubIds: List<String>,
    val facingBack: Boolean,
    val role: CameraLensRole,
    val focalLengthMm: Float,
    val eq35mmFocal: Float,
    val diagFovDeg: Float,
    val sensorWidthMm: Float,
    val sensorHeightMm: Float,
    val activeArrayW: Int,
    val activeArrayH: Int,
    val maxJpegW: Int,
    val maxJpegH: Int,
    val maxYuvW: Int,
    val maxYuvH: Int,
    val maxRawW: Int,
    val maxRawH: Int,
    val aperture: Float,
    val minFocusDistanceDiopters: Float,
    val supportsOis: Boolean,
    val supportsEis: Boolean,
    val supportsRaw: Boolean,
    val supportsManualSensor: Boolean,
    val supportsDepthOutput: Boolean,
    val hardwareLevel: String,
)

data class ProbedSensorInfo(
    val androidType: Int,
    val roleLabel: String,
    val present: Boolean,
    val name: String,
    val vendor: String,
    val version: Int,
    val minDelayUs: Int,
    val maxRateHz: Float,
    val fifoReserved: Int,
    val fifoMax: Int,
    val matchedS24Silicon: Boolean,
)

data class HardwareProbeReport(
    val model: String,
    val device: String,
    val product: String,
    val socModel: String,
    val androidRelease: String,
    val sdkInt: Int,
    val totalRamGb: Float,
    val isS24Ultra: Boolean,
    val rearCameras: List<ProbedCameraInfo>,
    val concurrentCameraGroups: List<List<String>>,
    val hasHardwareToFDepth: Boolean,
    val arCoreAvailability: String,
    val arCoreVersionName: String?,
    val arCoreDepthAutomaticSupported: Boolean?,
    val arCoreRawDepthSupported: Boolean?,
    val hasWifiRttFeature: Boolean,
    val isWifiRttAvailableNow: Boolean,
    val isWifiScanThrottleEnabled: Boolean,
    val supports5Ghz: Boolean,
    val supports6Ghz: Boolean,
    val sensors: List<ProbedSensorInfo>,
    val warnings: List<String>,
    val readinessPercent: Int,
) {
    /** Best rear Ultra-Wide camera (~13mm, no OIS) discovered dynamically by 35mm-eq focal length. */
    fun bestUltraWideCamera(): ProbedCameraInfo? {
        val candidates = rearCameras.filter { it.role == CameraLensRole.ULTRA_WIDE }
        // Prefer directly openable public Ultra-Wide (parentLogicalId == null) without OIS, else physical sub-cam
        return candidates.sortedWith(
            compareBy<ProbedCameraInfo> { it.parentLogicalId != null }
                .thenBy { it.supportsOis }
                .thenBy { it.eq35mmFocal }
        ).firstOrNull()
    }

    /** Best rear Main Wide camera (~23mm) discovered dynamically. */
    fun bestWideCamera(): ProbedCameraInfo? {
        val candidates = rearCameras.filter { it.role == CameraLensRole.WIDE }
        return candidates.sortedWith(
            compareBy<ProbedCameraInfo> { it.parentLogicalId != null }
                .thenByDescending { it.maxJpegW * it.maxJpegH }
        ).firstOrNull() ?: rearCameras.firstOrNull { it.parentLogicalId == null }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("schema", "s24_hardware_probe_v1")
        put("model", model)
        put("device", device)
        put("product", product)
        put("soc_model", socModel)
        put("android_release", androidRelease)
        put("sdk_int", sdkInt)
        put("total_ram_gb", totalRamGb)
        put("is_s24_ultra", isS24Ultra)
        put("has_hardware_tof_depth", hasHardwareToFDepth)
        put("arcore_availability", arCoreAvailability)
        put("arcore_version_name", arCoreVersionName ?: JSONObject.NULL)
        put("arcore_depth_automatic_supported", arCoreDepthAutomaticSupported ?: JSONObject.NULL)
        put("arcore_raw_depth_supported", arCoreRawDepthSupported ?: JSONObject.NULL)
        put("wifi_rtt_feature", hasWifiRttFeature)
        put("wifi_rtt_available_now", isWifiRttAvailableNow)
        put("wifi_scan_throttle_enabled", isWifiScanThrottleEnabled)
        put("wifi_5ghz_supported", supports5Ghz)
        put("wifi_6ghz_supported", supports6Ghz)
        put("readiness_percent", readinessPercent)
        put("warnings", JSONArray(warnings))

        put("concurrent_camera_groups", JSONArray().apply {
            concurrentCameraGroups.forEach { grp -> put(JSONArray(grp)) }
        })

        put("rear_cameras", JSONArray().apply {
            rearCameras.forEach { c ->
                put(JSONObject().apply {
                    put("camera_id", c.cameraId)
                    put("parent_logical_id", c.parentLogicalId ?: JSONObject.NULL)
                    put("is_logical", c.isLogical)
                    put("physical_sub_ids", JSONArray(c.physicalSubIds))
                    put("role", c.role.name)
                    put("focal_length_mm", c.focalLengthMm)
                    put("eq_35mm_focal", c.eq35mmFocal)
                    put("diag_fov_deg", c.diagFovDeg)
                    put("sensor_size_mm", JSONArray(listOf(c.sensorWidthMm, c.sensorHeightMm)))
                    put("active_array_px", JSONArray(listOf(c.activeArrayW, c.activeArrayH)))
                    put("max_jpeg_px", JSONArray(listOf(c.maxJpegW, c.maxJpegH)))
                    put("max_yuv_px", JSONArray(listOf(c.maxYuvW, c.maxYuvH)))
                    put("max_raw_px", JSONArray(listOf(c.maxRawW, c.maxRawH)))
                    put("aperture", c.aperture)
                    put("min_focus_distance_diopters", c.minFocusDistanceDiopters)
                    put("supports_ois", c.supportsOis)
                    put("supports_eis", c.supportsEis)
                    put("supports_raw", c.supportsRaw)
                    put("supports_manual_sensor", c.supportsManualSensor)
                    put("supports_depth_output", c.supportsDepthOutput)
                    put("hardware_level", c.hardwareLevel)
                })
            }
        })

        put("sensors", JSONArray().apply {
            sensors.forEach { s ->
                put(JSONObject().apply {
                    put("android_type", s.androidType)
                    put("role", s.roleLabel)
                    put("present", s.present)
                    put("name", s.name)
                    put("vendor", s.vendor)
                    put("version", s.version)
                    put("min_delay_us", s.minDelayUs)
                    put("max_rate_hz", s.maxRateHz)
                    put("fifo_reserved", s.fifoReserved)
                    put("fifo_max", s.fifoMax)
                    put("matched_s24_silicon", s.matchedS24Silicon)
                })
            }
        })
    }
}

/**
 * Queries real Samsung Galaxy S24 Ultra (`SM-S928B`) Camera2 logical/physical cameras,
 * ARCore Computational Depth / Raw Depth 16-bit support, IEEE 802.11mc Wi-Fi RTT & scan throttle,
 * and STMicro LSM6DSV / LSM6DSO / AKM AK09918 / STMicro LPS22DF sensor capabilities at runtime.
 */
object S24HardwareProbe {

    fun probe(
        context: Context,
        activeArSession: Session? = null,
        allowTempArProbe: Boolean = false,
    ): HardwareProbeReport {
        val model = Build.MODEL ?: "UNKNOWN"
        val device = Build.DEVICE ?: "UNKNOWN"
        val product = Build.PRODUCT ?: "UNKNOWN"
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL ?: "UNKNOWN"
        } else {
            Build.HARDWARE ?: "UNKNOWN"
        }
        val isS24Ultra = model.startsWith("SM-S928", ignoreCase = true) ||
            device.equals("e3q", ignoreCase = true)

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamGb = (memInfo.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)).toFloat()

        // 1. Camera2 Logical & Physical Camera Discovery (never hardcode numeric IDs!)
        val rearCameras = ArrayList<ProbedCameraInfo>()
        val concurrentGroups = ArrayList<List<String>>()
        var hasHardwareToF = false

        val camMgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        if (camMgr != null) {
            runCatching {
                camMgr.concurrentCameraIds.forEach { set ->
                    concurrentGroups.add(set.sorted())
                }
            }
            val seenKeys = HashSet<String>()
            val publicIds = runCatching { camMgr.cameraIdList.toList() }.getOrDefault(emptyList())
            for (id in publicIds) {
                val chars = runCatching { camMgr.getCameraCharacteristics(id) }.getOrNull() ?: continue
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing != CameraCharacteristics.LENS_FACING_BACK) continue

                val info = inspectCamera(id, parentLogicalId = null, chars = chars)
                if (info.supportsDepthOutput) hasHardwareToF = true
                if (seenKeys.add("pub:$id")) rearCameras.add(info)

                // Enumerate physical sub-cameras under logical multi-camera (e.g., IDs 5, 6, 7 on SM-S928B)
                val physIds = runCatching { chars.physicalCameraIds }.getOrDefault(emptySet())
                for (physId in physIds.sorted()) {
                    val pChars = runCatching { camMgr.getCameraCharacteristics(physId) }.getOrNull() ?: continue
                    val pFacing = pChars.get(CameraCharacteristics.LENS_FACING)
                    if (pFacing != CameraCharacteristics.LENS_FACING_BACK) continue
                    val pInfo = inspectCamera(physId, parentLogicalId = id, chars = pChars)
                    if (pInfo.supportsDepthOutput) hasHardwareToF = true
                    if (seenKeys.add("phys:$id:$physId")) rearCameras.add(pInfo)
                }
            }
        }

        // 2. ARCore Availability & Computational Depth / Raw Depth 16-bit Support
        val arAvail = runCatching {
            ArCoreApk.getInstance().checkAvailability(context).name
        }.getOrDefault("UNKNOWN")

        val arVersion = runCatching {
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo("com.google.ar.core", PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo("com.google.ar.core", 0)
            }
            pkgInfo.versionName
        }.getOrNull()

        var depthAutoSupported: Boolean? = null
        var rawDepthSupported: Boolean? = null
        if (activeArSession != null) {
            depthAutoSupported = runCatching {
                activeArSession.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
            }.getOrNull()
            rawDepthSupported = runCatching {
                activeArSession.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)
            }.getOrNull()
        } else if (allowTempArProbe && arAvail.startsWith("SUPPORTED")) {
            val hasCamPerm = context.checkSelfPermission(android.Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (hasCamPerm) {
                runCatching {
                    val tmpSession = Session(context)
                    try {
                        depthAutoSupported = tmpSession.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                        rawDepthSupported = tmpSession.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)
                    } finally {
                        tmpSession.close()
                    }
                }
            }
        }

        // 3. Wi-Fi & IEEE 802.11mc RTT Support + Android Scan Throttle Check
        val pm = context.packageManager
        val hasWifiRttFeature = pm.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)
        val rttMgr = context.getSystemService(WifiRttManager::class.java)
        val isRttAvailableNow = hasWifiRttFeature && runCatching { rttMgr?.isAvailable == true }.getOrDefault(false)
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val isThrottleEnabled = runCatching { wifiMgr?.isScanThrottleEnabled == true }.getOrDefault(true)
        val supports5Ghz = runCatching { wifiMgr?.is5GHzBandSupported == true }.getOrDefault(false)
        val supports6Ghz = runCatching { wifiMgr?.is6GHzBandSupported == true }.getOrDefault(false)

        // 4. IMU / Magnetometer / Barometer Sensor Rates & Silicon Verification
        val sensorMgr = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensorSpecs = listOf(
            Triple(Sensor.TYPE_ACCELEROMETER, "Accel (Cal)", listOf("lsm6dsv", "lsm6dso", "icm")),
            Triple(Sensor.TYPE_ACCELEROMETER_UNCALIBRATED, "Accel (Uncal)", listOf("lsm6dsv", "lsm6dso", "icm")),
            Triple(Sensor.TYPE_GYROSCOPE, "Gyro (Cal)", listOf("lsm6dso", "lsm6dsv", "icm")),
            Triple(Sensor.TYPE_GYROSCOPE_UNCALIBRATED, "Gyro (Uncal)", listOf("lsm6dso", "lsm6dsv", "icm")),
            Triple(Sensor.TYPE_MAGNETIC_FIELD, "Mag (Cal)", listOf("ak09918", "akm", "mmc")),
            Triple(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, "Mag (Uncal · iOS Map)", listOf("ak09918", "akm", "mmc")),
            Triple(Sensor.TYPE_PRESSURE, "Barometer", listOf("lps22df", "lps22", "bmp")),
            Triple(Sensor.TYPE_GAME_ROTATION_VECTOR, "Game RotVec (6-axis)", listOf("game", "rotation")),
        )
        val probedSensors = sensorSpecs.map { (type, label, siliconHints) ->
            val s = sensorMgr?.getDefaultSensor(type)
            if (s == null) {
                ProbedSensorInfo(type, label, false, "Not found", "-", 0, 0, 0f, 0, 0, false)
            } else {
                val maxHz = if (s.minDelay > 0) 1_000_000f / s.minDelay.toFloat() else 0f
                val lower = "${s.name} ${s.vendor}".lowercase()
                val matched = siliconHints.any { lower.contains(it) }
                ProbedSensorInfo(
                    androidType = type,
                    roleLabel = label,
                    present = true,
                    name = s.name,
                    vendor = s.vendor,
                    version = s.version,
                    minDelayUs = s.minDelay,
                    maxRateHz = maxHz,
                    fifoReserved = s.fifoReservedEventCount,
                    fifoMax = s.fifoMaxEventCount,
                    matchedS24Silicon = matched,
                )
            }
        }

        // 5. Warnings & Readiness Calculation
        val warnings = ArrayList<String>()
        if (!arAvail.startsWith("SUPPORTED")) {
            warnings.add("ARCore status: $arAvail — установите/обновите Google Play Services for AR")
        }
        if (depthAutoSupported == false && rawDepthSupported == false) {
            warnings.add("ARCore Depth API не поддерживается на этом устройстве")
        }
        if (!hasHardwareToF) {
            warnings.add("Аппаратный ToF DEPTH_OUTPUT отсутствует (норма для S24 Ultra) — используется ARCore Raw Depth 16-bit")
        }
        if (isThrottleEnabled) {
            warnings.add("Включен Wi-Fi scan throttling (лимит 4 скана / 2 мин) — отключите в «Для разработчиков» перед обходом 2 этажа!")
        }
        if (!isRttAvailableNow) {
            warnings.add("802.11mc Wi-Fi RTT сейчас недоступен — логгер автоматически работает в режиме RSSI + проверка 802.11mc AP")
        }

        var score = 0
        if (rearCameras.any { it.role == CameraLensRole.WIDE }) score += 20
        if (rearCameras.any { it.role == CameraLensRole.ULTRA_WIDE }) score += 15
        if (arAvail.startsWith("SUPPORTED")) score += 20
        if (depthAutoSupported == true || rawDepthSupported == true) score += 15
        if (probedSensors.count { it.present && it.androidType in setOf(
                Sensor.TYPE_ACCELEROMETER_UNCALIBRATED,
                Sensor.TYPE_GYROSCOPE_UNCALIBRATED,
                Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED,
                Sensor.TYPE_PRESSURE,
            ) } == 4
        ) score += 20
        if (!isThrottleEnabled || isRttAvailableNow) score += 10
        score = score.coerceIn(0, 100)

        return HardwareProbeReport(
            model = model,
            device = device,
            product = product,
            socModel = socModel,
            androidRelease = Build.VERSION.RELEASE ?: "?",
            sdkInt = Build.VERSION.SDK_INT,
            totalRamGb = totalRamGb,
            isS24Ultra = isS24Ultra,
            rearCameras = rearCameras,
            concurrentCameraGroups = concurrentGroups,
            hasHardwareToFDepth = hasHardwareToF,
            arCoreAvailability = arAvail,
            arCoreVersionName = arVersion,
            arCoreDepthAutomaticSupported = depthAutoSupported,
            arCoreRawDepthSupported = rawDepthSupported,
            hasWifiRttFeature = hasWifiRttFeature,
            isWifiRttAvailableNow = isRttAvailableNow,
            isWifiScanThrottleEnabled = isThrottleEnabled,
            supports5Ghz = supports5Ghz,
            supports6Ghz = supports6Ghz,
            sensors = probedSensors,
            warnings = warnings,
            readinessPercent = score,
        )
    }

    private fun inspectCamera(
        cameraId: String,
        parentLogicalId: String?,
        chars: CameraCharacteristics,
    ): ProbedCameraInfo {
        val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet() ?: emptySet()
        val isLogical = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in caps
        val supportsRaw = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps
        val supportsManual = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps
        val supportsDepth = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT in caps

        val physIds = if (parentLogicalId == null) {
            runCatching { chars.physicalCameraIds.sorted() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focalMm = focals?.firstOrNull() ?: 0f
        val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val sw = sensorSize?.width ?: 0f
        val sh = sensorSize?.height ?: 0f
        val diagMm = hypot(sw.toDouble(), sh.toDouble()).toFloat()
        val eq35 = if (focalMm > 0.1f && diagMm > 0.1f) {
            focalMm * (43.2666f / diagMm)
        } else {
            0f
        }
        val diagFovDeg = if (focalMm > 0.1f && diagMm > 0.1f) {
            Math.toDegrees(2.0 * atan((diagMm / (2.0 * focalMm)))).toFloat()
        } else {
            0f
        }

        val active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val maxJpeg = streamMap?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width * it.height }
        val maxYuv = streamMap?.getOutputSizes(ImageFormat.YUV_420_888)?.maxByOrNull { it.width * it.height }
        val maxRaw = streamMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width * it.height }

        val aperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 0f
        val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val supportsOis = oisModes.any { it == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON }
        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val supportsEis = eisModes.any { it != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF }

        val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "LEGACY"
        }

        val role = when {
            eq35 in 5f..18.5f -> CameraLensRole.ULTRA_WIDE
            eq35 in 18.5f..38f -> CameraLensRole.WIDE
            eq35 in 45f..92f -> CameraLensRole.TELE_3X
            eq35 > 92f -> CameraLensRole.TELE_5X
            isLogical -> CameraLensRole.LOGICAL_MULTI
            else -> CameraLensRole.OTHER
        }

        return ProbedCameraInfo(
            cameraId = cameraId,
            parentLogicalId = parentLogicalId,
            isLogical = isLogical,
            physicalSubIds = physIds,
            facingBack = true,
            role = role,
            focalLengthMm = focalMm,
            eq35mmFocal = (eq35 * 10f).roundToInt() / 10f,
            diagFovDeg = (diagFovDeg * 10f).roundToInt() / 10f,
            sensorWidthMm = sw,
            sensorHeightMm = sh,
            activeArrayW = active?.width() ?: 0,
            activeArrayH = active?.height() ?: 0,
            maxJpegW = maxJpeg?.width ?: 0,
            maxJpegH = maxJpeg?.height ?: 0,
            maxYuvW = maxYuv?.width ?: 0,
            maxYuvH = maxYuv?.height ?: 0,
            maxRawW = maxRaw?.width ?: 0,
            maxRawH = maxRaw?.height ?: 0,
            aperture = aperture,
            minFocusDistanceDiopters = minFocus,
            supportsOis = supportsOis,
            supportsEis = supportsEis,
            supportsRaw = supportsRaw,
            supportsManualSensor = supportsManual,
            supportsDepthOutput = supportsDepth,
            hardwareLevel = hwLevel,
        )
    }
}
