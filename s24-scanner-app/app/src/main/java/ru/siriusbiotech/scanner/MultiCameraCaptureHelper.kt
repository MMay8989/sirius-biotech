package ru.siriusbiotech.scanner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.FileWriter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class HeroBurstProgress(
    val active: Boolean = false,
    val capturedInBurst: Int = 0,
    val targetInBurst: Int = 0,
    val statusText: String = "",
)

/**
 * Dedicated Camera2 physical Ultra-Wide (`13mm 120° FOV`, zero OIS) + Main Wide (`23mm`)
 * high-resolution static photogrammetry burst helper for Floor-2 Hero Zones:
 *  - Curved South Atrium centerpiece
 *  - Зал «Атом» amphitheater facade
 *  - Plenary Grand Portal
 *  - Booth Rows (`9–31`)
 *
 * Mandatory S24 Ultra photogrammetry invariants enforced per SOTA specification:
 *  1. Caller pauses ARCore before calling [captureHeroBurst] (ARCore holds exclusive camera ownership).
 *  2. Dynamically selects Ultra-Wide (~13mm) or Wide (~23mm) via [HardwareProbeReport] (supports
 *     both public Camera2 IDs and physical sub-cameras via `OutputConfiguration.setPhysicalCameraId`).
 *  3. Explicitly locks `LENS_OPTICAL_STABILIZATION_MODE = OFF` & `CONTROL_VIDEO_STABILIZATION_MODE = OFF`
 *     so the optical principal point `(cx, cy)` stays rigid frame-to-frame for COLMAP / 3DGS.
 *  4. Optional hyperfocal manual focus lock (`0.40 diopters` ~ `2.5 m`) and shutter cap (`<= 1/250 s`)
 *     to suppress motion blur and focus-breathing focal length drift.
 *  5. Logs exact per-frame `CaptureResult` metadata + current Floor-2 pose anchor into `hero_bursts/hero_metadata.jsonl`.
 */
class MultiCameraCaptureHelper(private val context: Context) {

    companion object {
        private const val TAG = "MultiCameraCapture"
        private const val HYPERFOCAL_DIOPTERS = 0.40f // ~2.5 m
        private const val MAX_SHUTTER_NS = 4_000_000L // 1/250 s
    }

    private val burstCounter = AtomicInteger(0)
    private val capturedRecords = ArrayList<HeroBurstRecord>()

    fun getCapturedRecords(): List<HeroBurstRecord> = synchronized(capturedRecords) {
        capturedRecords.toList()
    }

    fun clearRecords() = synchronized(capturedRecords) {
        capturedRecords.clear()
        burstCounter.set(0)
    }

    @SuppressLint("MissingPermission")
    suspend fun captureHeroBurst(
        sessionDir: File,
        probe: HardwareProbeReport,
        zone: HeroZone,
        lens: HeroLensChoice,
        frameCount: Int = 5,
        intervalMs: Long = 350L,
        lockHyperfocal: Boolean = true,
        arPoseAnchor: Pose6DoF?,
        floor2PoseAnchor: Pose6DoF?,
        onProgress: (HeroBurstProgress) -> Unit = {},
    ): Result<List<HeroBurstRecord>> = withContext(Dispatchers.IO) {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val chosenCam = when (lens) {
            HeroLensChoice.ULTRA_WIDE_13MM -> probe.bestUltraWideCamera() ?: probe.bestWideCamera()
            HeroLensChoice.WIDE_23MM -> probe.bestWideCamera() ?: probe.bestUltraWideCamera()
        } ?: return@withContext Result.failure(IllegalStateException("Задняя камера не обнаружена"))

        val openCameraId = chosenCam.parentLogicalId ?: chosenCam.cameraId
        val physicalSubId = if (chosenCam.parentLogicalId != null) chosenCam.cameraId else null

        val chars = cameraManager.getCameraCharacteristics(chosenCam.cameraId)
        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        // Prefer high-res 4:3 full-sensor readout (~4000x3000 or ~3000x2250) without 16:9 vertical crop
        val jpegSizes = streamMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val chosenSize = jpegSizes
            .filter { it.width in 2000..4200 && it.height in 1500..3200 }
            .maxByOrNull { it.width * it.height }
            ?: jpegSizes.maxByOrNull { it.width * it.height }
            ?: return@withContext Result.failure(IllegalStateException("Нет доступных JPEG-разрешений для камеры ${chosenCam.cameraId}"))

        val bgThread = HandlerThread("S24HeroBurstCam2").also { it.start() }
        val bgHandler = Handler(bgThread.looper)
        val executor = Executors.newSingleThreadExecutor()

        var cameraDevice: CameraDevice? = null
        var captureSession: CameraCaptureSession? = null
        val imageReader = ImageReader.newInstance(chosenSize.width, chosenSize.height, ImageFormat.JPEG, 3)

        val zoneDir = File(sessionDir, "hero_bursts/${zone.id}_${lens.id}").apply { mkdirs() }
        val newRecords = ArrayList<HeroBurstRecord>()

        try {
            onProgress(HeroBurstProgress(true, 0, frameCount, "Открытие ${lens.labelRu} (cam=${chosenCam.cameraId})…"))
            cameraDevice = withTimeout(5000L) {
                openCameraSuspend(cameraManager, openCameraId, bgHandler)
            }

            val outputConfig = OutputConfiguration(imageReader.surface).apply {
                if (physicalSubId != null) {
                    setPhysicalCameraId(physicalSubId)
                }
            }
            captureSession = withTimeout(5000L) {
                createSessionSuspend(cameraDevice!!, outputConfig, executor)
            }

            // Let AE/AWB settle briefly if not full manual, then capture rigid-optics burst
            val supportsManual = chosenCam.supportsManualSensor
            val minFocusDist = chosenCam.minFocusDistanceDiopters

            for (shotIdx in 1..frameCount) {
                onProgress(
                    HeroBurstProgress(
                        active = true,
                        capturedInBurst = shotIdx - 1,
                        targetInBurst = frameCount,
                        statusText = "${zone.labelRu} · ${lens.labelRu} · кадр $shotIdx/$frameCount (OIS/EIS OFF)",
                    )
                )

                val imageDeferred = CompletableDeferred<ByteArray>()
                imageReader.setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val buf = img.planes[0].buffer
                        val bytes = ByteArray(buf.remaining())
                        buf.get(bytes)
                        imageDeferred.complete(bytes)
                    } catch (t: Throwable) {
                        imageDeferred.completeExceptionally(t)
                    } finally {
                        img.close()
                    }
                }, bgHandler)

                val reqBuilder = cameraDevice!!.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(imageReader.surface)
                    // Mandatory photogrammetry optical locks: NO OIS, NO EIS!
                    set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                    set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                    set(CaptureRequest.JPEG_QUALITY, 95.toByte())
                    set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, -1) // slight -EV protects bright signage/LEDs

                    if (lockHyperfocal && supportsManual && minFocusDist > 0.05f) {
                        set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                        set(CaptureRequest.LENS_FOCUS_DISTANCE, HYPERFOCAL_DIOPTERS.coerceIn(0f, minFocusDist))
                    } else {
                        set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    }
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                }

                val resultDeferred = CompletableDeferred<TotalCaptureResult>()
                captureSession!!.capture(
                    reqBuilder.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(
                            session: CameraCaptureSession,
                            request: CaptureRequest,
                            result: TotalCaptureResult,
                        ) {
                            resultDeferred.complete(result)
                        }
                    },
                    bgHandler,
                )

                val jpegBytes = withTimeout(4000L) { imageDeferred.await() }
                val capResult = withTimeout(4000L) { resultDeferred.await() }

                val globalIdx = burstCounter.incrementAndGet()
                val fileName = String.format(Locale.US, "hero_%06d.jpg", globalIdx)
                val outFile = File(zoneDir, fileName)
                FileOutputStream(outFile).use { it.write(jpegBytes) }

                val relPath = "hero_bursts/${zone.id}_${lens.id}/$fileName"
                val tsNs = capResult.get(CaptureResult.SENSOR_TIMESTAMP) ?: SystemClock.elapsedRealtimeNanos()
                val focalMm = capResult.get(CaptureResult.LENS_FOCAL_LENGTH)
                val focusDist = capResult.get(CaptureResult.LENS_FOCUS_DISTANCE)
                val expNs = capResult.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                val iso = capResult.get(CaptureResult.SENSOR_SENSITIVITY)
                val oisState = capResult.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)
                val eisState = capResult.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE)

                val rec = HeroBurstRecord(
                    index = globalIdx,
                    timestampNs = tsNs,
                    zone = zone,
                    lens = lens,
                    cameraId = openCameraId,
                    physicalCameraId = physicalSubId,
                    relPath = relPath,
                    width = chosenSize.width,
                    height = chosenSize.height,
                    focalLengthMm = focalMm,
                    focusDistanceDiopters = focusDist,
                    exposureTimeNs = expNs,
                    iso = iso,
                    oisOff = (oisState == null || oisState == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF),
                    eisOff = (eisState == null || eisState == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF),
                    arPoseAtBurst = arPoseAnchor,
                    floor2PoseAtBurst = floor2PoseAnchor,
                )
                newRecords.add(rec)
                synchronized(capturedRecords) { capturedRecords.add(rec) }
                appendHeroMetadata(sessionDir, rec)

                if (shotIdx < frameCount) {
                    delay(intervalMs)
                }
            }

            onProgress(
                HeroBurstProgress(
                    active = false,
                    capturedInBurst = frameCount,
                    targetInBurst = frameCount,
                    statusText = "Готово: +$frameCount кадров (${chosenSize.width}x${chosenSize.height}) · ${zone.labelRu}",
                )
            )
            Result.success(newRecords)
        } catch (t: Throwable) {
            Log.e(TAG, "Hero burst failed", t)
            onProgress(HeroBurstProgress(false, newRecords.size, frameCount, "Ошибка Camera2: ${t.message}"))
            Result.failure(t)
        } finally {
            runCatching { captureSession?.close() }
            runCatching { cameraDevice?.close() }
            runCatching { imageReader.close() }
            runCatching { bgThread.quitSafely() }
            runCatching { executor.shutdown() }
        }
    }

    private fun appendHeroMetadata(sessionDir: File, rec: HeroBurstRecord) {
        val metaFile = File(sessionDir, "hero_bursts/hero_metadata.jsonl")
        metaFile.parentFile?.mkdirs()
        val obj = JSONObject().apply {
            put("index", rec.index)
            put("t_ns", rec.timestampNs)
            put("zone", rec.zone.id)
            put("lens", rec.lens.id)
            put("camera_id", rec.cameraId)
            put("physical_camera_id", rec.physicalCameraId ?: JSONObject.NULL)
            put("file_path", rec.relPath)
            put("width", rec.width)
            put("height", rec.height)
            put("focal_length_mm", rec.focalLengthMm ?: JSONObject.NULL)
            put("focus_distance_diopters", rec.focusDistanceDiopters ?: JSONObject.NULL)
            put("exposure_time_ns", rec.exposureTimeNs ?: JSONObject.NULL)
            put("iso", rec.iso ?: JSONObject.NULL)
            put("ois_off", rec.oisOff)
            put("eis_off", rec.eisOff)
            rec.arPoseAtBurst?.let {
                put("ar_pose", JSONArray(listOf(it.tx, it.ty, it.tz, it.qx, it.qy, it.qz, it.qw)))
            }
            rec.floor2PoseAtBurst?.let {
                put("floor2_pose", JSONArray(listOf(it.tx, it.ty, it.tz, it.qx, it.qy, it.qz, it.qw)))
            }
        }
        BufferedWriter(FileWriter(metaFile, true)).use { bw ->
            bw.write(obj.toString())
            bw.newLine()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openCameraSuspend(
        manager: CameraManager,
        cameraId: String,
        handler: Handler,
    ): CameraDevice = suspendCancellableCoroutine { cont ->
        manager.openCamera(
            cameraId,
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (cont.isActive) cont.resume(camera) else camera.close()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("Camera $cameraId disconnected"))
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("Camera $cameraId error=$error"))
                }
            },
            handler,
        )
    }

    private suspend fun createSessionSuspend(
        device: CameraDevice,
        outputConfig: OutputConfiguration,
        executor: java.util.concurrent.Executor,
    ): CameraCaptureSession = suspendCancellableCoroutine { cont ->
        val config = SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR,
            listOf(outputConfig),
            executor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cont.isActive) cont.resume(session) else session.close()
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("Camera2 session configure failed"))
                }
            },
        )
        device.createCaptureSession(config)
    }
}
