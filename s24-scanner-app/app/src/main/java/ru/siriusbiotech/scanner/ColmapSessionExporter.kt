package ru.siriusbiotech.scanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Exports every S24 Ultra Floor-2 capture session directly into standard 3D reconstruction formats:
 *  - Standard COLMAP sparse model (`colmap/sparse/0/cameras.txt`, `images.txt`, `points3D.txt`)
 *    with exact OpenGL -> OpenCV World-to-Camera (w2c) pose conversion
 *  - Standard Nerfstudio / gsplat `transforms.json` (OpenGL Camera-to-World 4x4 matrices + depth/conf paths)
 *  - Metric Floor-2 alignment (`floor2_align.json`)
 *  - Hardware probe snapshot (`device_hardware_probe.json`)
 *  - Session manifest (`session_manifest.json`) alongside `imu_mag_baro.jsonl`, `wifi_scans.jsonl`, `planes.jsonl`
 *
 * Stored in app external storage:
 *   `/sdcard/Android/data/ru.siriusbiotech.scanner/files/sessions/<session_id>/`
 * ready for immediate `adb pull` or upload to Colab A100!
 */
object ColmapSessionExporter {

    fun createSessionDir(context: Context, sessionId: String): File {
        val base = context.getExternalFilesDir("sessions") ?: File(context.filesDir, "sessions")
        val dir = File(base, sessionId)
        File(dir, "frames").mkdirs()
        File(dir, "depth").mkdirs()
        File(dir, "conf").mkdirs()
        File(dir, "hero_bursts").mkdirs()
        File(dir, "colmap/sparse/0").mkdirs()
        return dir
    }

    fun newSessionId(): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        return "s24_floor2_${fmt.format(Date())}"
    }

    /**
     * Converts an OpenGL Camera-to-World [c2wGl] pose (+X right, +Y up, -Z forward) into exact
     * COLMAP OpenCV World-to-Camera pose `(qw, qx, qy, qz, tx, ty, tz)` (+X right, +Y down, +Z forward)
     * satisfying `p_cam_cv = R_w2c * p_world + t_w2c`.
     */
    fun glC2wToColmapW2c(c2wGl: Pose6DoF): DoubleArray {
        val rC2wGl = Pose6DoF.quaternionToRotationMatrix(c2wGl.qx, c2wGl.qy, c2wGl.qz, c2wGl.qw)
        // R_c2w_cv = R_c2w_gl * diag(1, -1, -1) -> negate columns 1 and 2
        val rC2wCv = doubleArrayOf(
            rC2wGl[0], -rC2wGl[1], -rC2wGl[2],
            rC2wGl[3], -rC2wGl[4], -rC2wGl[5],
            rC2wGl[6], -rC2wGl[7], -rC2wGl[8],
        )
        // R_w2c_cv = transpose(R_c2w_cv)
        val rW2c = doubleArrayOf(
            rC2wCv[0], rC2wCv[3], rC2wCv[6],
            rC2wCv[1], rC2wCv[4], rC2wCv[7],
            rC2wCv[2], rC2wCv[5], rC2wCv[8],
        )
        // t_w2c = -R_w2c * t_c2w
        val tx = -(rW2c[0] * c2wGl.tx + rW2c[1] * c2wGl.ty + rW2c[2] * c2wGl.tz)
        val ty = -(rW2c[3] * c2wGl.tx + rW2c[4] * c2wGl.ty + rW2c[5] * c2wGl.tz)
        val tz = -(rW2c[6] * c2wGl.tx + rW2c[7] * c2wGl.ty + rW2c[8] * c2wGl.tz)

        val q = Pose6DoF.rotationMatrixToQuaternion(rW2c) // [qx, qy, qz, qw]
        return doubleArrayOf(q[3], q[0], q[1], q[2], tx, ty, tz)
    }

    fun exportSession(
        sessionDir: File,
        sessionId: String,
        keyframes: List<KeyframeRecord>,
        sparsePoints: List<SparsePoint3D>,
        heroBursts: List<HeroBurstRecord>,
        aligner: Floor2Aligner,
        hardwareProbe: HardwareProbeReport?,
        sensorStats: SensorWifiLiveStats,
    ): ExportSummary {
        val colmapDir = File(sessionDir, "colmap/sparse/0").apply { mkdirs() }
        val alignment = aligner.transform
        val useFloor2Frame = alignment.isAligned

        // 1. Write floor2_align.json
        File(sessionDir, "floor2_align.json").writeText(aligner.toJson().toString(2))

        // 2. Write device_hardware_probe.json
        if (hardwareProbe != null) {
            File(sessionDir, "device_hardware_probe.json").writeText(hardwareProbe.toJson().toString(2))
        }

        // 3. Deduplicate camera models (usually 1 PINHOLE camera for ARCore CPU stream)
        val cameraKeys = LinkedHashMap<String, Pair<Int, CameraIntrinsicsData>>()
        fun cameraIdFor(intr: CameraIntrinsicsData): Int {
            val key = String.format(
                Locale.US, "%dx%d_%.2f_%.2f_%.2f_%.2f",
                intr.width, intr.height, intr.fx, intr.fy, intr.cx, intr.cy
            )
            return cameraKeys.getOrPut(key) { (cameraKeys.size + 1) to intr }.first
        }
        val frameCamIds = keyframes.map { cameraIdFor(it.intrinsics) }

        // 4. Write COLMAP cameras.txt
        BufferedWriter(FileWriter(File(colmapDir, "cameras.txt"))).use { w ->
            w.write("# Camera list with one line of data per camera:\n")
            w.write("#   CAMERA_ID, MODEL, WIDTH, HEIGHT, PARAMS[]\n")
            w.write("# Number of cameras: ${cameraKeys.size}\n")
            for ((camId, intr) in cameraKeys.values) {
                w.write(
                    String.format(
                        Locale.US,
                        "%d PINHOLE %d %d %.6f %.6f %.6f %.6f\n",
                        camId, intr.width, intr.height, intr.fx, intr.fy, intr.cx, intr.cy
                    )
                )
            }
        }

        // 5. Write COLMAP images.txt (strict 2-line-per-image format)
        BufferedWriter(FileWriter(File(colmapDir, "images.txt"))).use { w ->
            w.write("# Image list with two lines of data per image:\n")
            w.write("#   IMAGE_ID, QW, QX, QY, QZ, TX, TY, TZ, CAMERA_ID, NAME\n")
            w.write("#   POINTS2D[] as (X, Y, POINT3D_ID)\n")
            w.write("# Number of images: ${keyframes.size}, coordinate_frame: ${if (useFloor2Frame) "FLOOR2_LOCAL_METRIC_Z_UP" else "ARCORE_WORLD_Y_UP"}\n")
            keyframes.forEachIndexed { idx, kf ->
                val worldC2w = if (useFloor2Frame) alignment.transformPose(kf.arPose) else kf.arPose
                val w2c = glC2wToColmapW2c(worldC2w)
                val imageId = idx + 1
                val camId = frameCamIds[idx]
                w.write(
                    String.format(
                        Locale.US,
                        "%d %.9f %.9f %.9f %.9f %.9f %.9f %.9f %d %s\n",
                        imageId, w2c[0], w2c[1], w2c[2], w2c[3], w2c[4], w2c[5], w2c[6], camId, kf.rgbRelPath
                    )
                )
                w.write("\n") // Empty 2D keypoints line per COLMAP spec
            }
        }

        // 6. Write COLMAP points3D.txt
        BufferedWriter(FileWriter(File(colmapDir, "points3D.txt"))).use { w ->
            w.write("# 3D point list with one line of data per point:\n")
            w.write("#   POINT3D_ID, X, Y, Z, R, G, B, ERROR, TRACK[] as (IMAGE_ID, POINT2D_IDX)\n")
            w.write("# Number of points: ${sparsePoints.size}\n")
            sparsePoints.forEachIndexed { i, pt ->
                val p = if (useFloor2Frame) {
                    alignment.transformPoint(pt.x.toDouble(), pt.y.toDouble(), pt.z.toDouble())
                } else {
                    doubleArrayOf(pt.x.toDouble(), pt.y.toDouble(), pt.z.toDouble())
                }
                val gray = (pt.confidence.coerceIn(0f, 1f) * 255f).toInt()
                val err = (1.0 - pt.confidence.coerceIn(0f, 1f)).coerceAtLeast(0.01)
                w.write(
                    String.format(
                        Locale.US,
                        "%d %.6f %.6f %.6f %d %d %d %.4f\n",
                        i + 1, p[0], p[1], p[2], gray, 220, 200, err
                    )
                )
            }
        }

        // 7. Write Nerfstudio / gsplat transforms.json
        val firstIntr = keyframes.firstOrNull()?.intrinsics
        val framesJson = JSONArray()
        for (kf in keyframes) {
            val worldC2w = if (useFloor2Frame) alignment.transformPose(kf.arPose) else kf.arPose
            val m = worldC2w.toMatrix4x4RowMajor()
            val matJson = JSONArray()
            for (r in 0 until 4) {
                matJson.put(JSONArray(listOf(m[r * 4], m[r * 4 + 1], m[r * 4 + 2], m[r * 4 + 3])))
            }
            framesJson.put(JSONObject().apply {
                put("file_path", kf.rgbRelPath)
                if (kf.depthRelPath != null) put("depth_file_path", kf.depthRelPath)
                if (kf.confRelPath != null) put("confidence_file_path", kf.confRelPath)
                put("depth_source", kf.depthSource)
                put("depth_unit", "millimeters_uint16")
                put("depth_width", kf.depthWidth)
                put("depth_height", kf.depthHeight)
                put("timestamp_ns", kf.timestampNs)
                put("fl_x", kf.intrinsics.fx)
                put("fl_y", kf.intrinsics.fy)
                put("cx", kf.intrinsics.cx)
                put("cy", kf.intrinsics.cy)
                put("w", kf.intrinsics.width)
                put("h", kf.intrinsics.height)
                put("gyro_norm_rad_s", kf.gyroNormRadS)
                put("sharpness", kf.sharpnessScore)
                put("valid_depth_ratio", kf.validDepthRatio)
                put("transform_matrix", matJson)
                put("arcore_pose", JSONArray(listOf(
                    kf.arPose.tx, kf.arPose.ty, kf.arPose.tz,
                    kf.arPose.qx, kf.arPose.qy, kf.arPose.qz, kf.arPose.qw
                )))
            })
        }

        val transformsJson = JSONObject().apply {
            put("camera_model", "OPENCV")
            if (firstIntr != null) {
                put("fl_x", firstIntr.fx)
                put("fl_y", firstIntr.fy)
                put("cx", firstIntr.cx)
                put("cy", firstIntr.cy)
                put("w", firstIntr.width)
                put("h", firstIntr.height)
            }
            put("k1", 0.0)
            put("k2", 0.0)
            put("p1", 0.0)
            put("p2", 0.0)
            put("depth_scale", 1000.0) // 16-bit PNG pixels are in millimeters -> divide by 1000 for meters
            put("coordinate_frame", if (useFloor2Frame) "floor2_local_metric_z_up" else "arcore_world_y_up")
            put("aligned_to_floor2", useFloor2Frame)
            put("alignment_rms_cm", alignment.rmsErrorCm)
            put("applied_scale", alignment.scale)
            put("frames", framesJson)
        }
        File(sessionDir, "transforms.json").writeText(transformsJson.toString(2))

        // 8. Also write hero_bursts summary if captured
        if (heroBursts.isNotEmpty()) {
            val hbArr = JSONArray()
            for (hb in heroBursts) {
                hbArr.put(JSONObject().apply {
                    put("index", hb.index)
                    put("timestamp_ns", hb.timestampNs)
                    put("zone", hb.zone.id)
                    put("lens", hb.lens.id)
                    put("camera_id", hb.cameraId)
                    put("physical_camera_id", hb.physicalCameraId ?: JSONObject.NULL)
                    put("file_path", hb.relPath)
                    put("width", hb.width)
                    put("height", hb.height)
                    put("focal_length_mm", hb.focalLengthMm ?: JSONObject.NULL)
                    put("focus_distance_diopters", hb.focusDistanceDiopters ?: JSONObject.NULL)
                    put("exposure_time_ns", hb.exposureTimeNs ?: JSONObject.NULL)
                    put("iso", hb.iso ?: JSONObject.NULL)
                    put("ois_off", hb.oisOff)
                    put("eis_off", hb.eisOff)
                })
            }
            File(sessionDir, "hero_bursts/hero_manifest.json").writeText(hbArr.toString(2))
        }

        // 9. Write session_manifest.json
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val exportedAtIso = isoFmt.format(Date())
        val adbPath = "/sdcard/Android/data/ru.siriusbiotech.scanner/files/sessions/$sessionId"
        val adbPullCmd = "adb pull \"$adbPath\" ./"

        val depthCount = keyframes.count { it.depthRelPath != null }
        val manifest = JSONObject().apply {
            put("session_id", sessionId)
            put("exported_at_utc", exportedAtIso)
            put("device_model", hardwareProbe?.model ?: "unknown")
            put("keyframes", keyframes.size)
            put("depth16_frames", depthCount)
            put("sparse_points3d", sparsePoints.size)
            put("hero_burst_frames", heroBursts.size)
            put("imu_samples", sensorStats.imuSamples)
            put("mag_samples", sensorStats.magSamples)
            put("baro_samples", sensorStats.baroSamples)
            put("wifi_scans", sensorStats.wifiScans)
            put("rtt_80211mc_ranges", sensorStats.rttRangeCount)
            put("aligned_to_floor2", useFloor2Frame)
            put("alignment_rms_cm", alignment.rmsErrorCm)
            put("files", JSONArray(listOf(
                "colmap/sparse/0/cameras.txt",
                "colmap/sparse/0/images.txt",
                "colmap/sparse/0/points3D.txt",
                "transforms.json",
                "floor2_align.json",
                "imu_mag_baro.jsonl",
                "wifi_scans.jsonl",
                "planes.jsonl",
                "device_hardware_probe.json",
            )))
            put("adb_pull_command", adbPullCmd)
        }
        File(sessionDir, "session_manifest.json").writeText(manifest.toString(2))

        return ExportSummary(
            sessionId = sessionId,
            sessionDirPath = sessionDir.absolutePath,
            keyframeCount = keyframes.size,
            depthCount = depthCount,
            sparsePointCount = sparsePoints.size,
            heroBurstCount = heroBursts.size,
            imuSampleCount = sensorStats.imuSamples,
            wifiScanCount = sensorStats.wifiScans,
            rttRangeCount = sensorStats.rttRangeCount,
            alignedToFloor2 = useFloor2Frame,
            alignmentRmsCm = alignment.rmsErrorCm,
            adbPullCommand = adbPullCmd,
            exportedAtIso = exportedAtIso,
        )
    }
}
