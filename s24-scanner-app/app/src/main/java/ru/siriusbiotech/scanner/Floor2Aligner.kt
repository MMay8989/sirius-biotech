package ru.siriusbiotech.scanner

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interactive Sim(3) / SE(2) Gravity-Aligned Floor-2 Coordinate Aligner.
 *
 * Maps ARCore world coordinates (ax, ay, az) [right-handed Y-up] into Floor-2 local metric
 * coordinates (lx, ly, lz) [right-handed Z-up, floor plane lz = 0.0 m]:
 *
 *   [lx]       [cos(psi)  -sin(psi)  0] [ ax]   [tx]
 *   [ly] = s * [sin(psi)   cos(psi)  0] [-az] + [ty]
 *   [lz]       [   0          0      1] [ ay]   [tz]
 *
 * Because ARCore aligns +Y tightly with gravity via 200 Hz IMU VIO, solving planar rotation psi,
 * translation (tx, ty, tz), and optional uniform scale s (Sim(3)) from >= 2 known Floor-2 anchors
 * (e.g., «Вход № 1», «Зал «Атом»», «Библиотека», «Стенд 9») avoids roll/pitch overfitting and
 * gives deterministic live RMS alignment error in centimetres.
 */
class Floor2Aligner(
    private var floor2CenterX: Double = 200.0,
    private var floor2CenterY: Double = 110.0,
    private var floor2ElevM: Double = 5.25,
) {
    private val lock = Any()
    private val correspondences = ArrayList<AnchorCorrespondence>()

    fun updateFloor2Metadata(centerX: Double, centerY: Double, elevM: Double) = synchronized(lock) {
        floor2CenterX = centerX
        floor2CenterY = centerY
        floor2ElevM = elevM
    }

    @Volatile
    var mode: AlignmentMode = AlignmentMode.SE2_RIGID
        private set

    @Volatile
    var transform: AlignmentTransform = AlignmentTransform.IDENTITY
        private set

    fun setAlignmentMode(newMode: AlignmentMode): AlignmentTransform = synchronized(lock) {
        mode = newMode
        recomputeLocked()
    }

    /**
     * Records a Floor-2 anchor tap at the operator's current ARCore camera position.
     * [cameraHeightM] is the estimated height of the phone above the Floor-2 plane (default 1.45 m)
     * so `lz = 0.0` aligns cleanly with the floor surface.
     */
    fun addAnchor(
        anchor: Floor2AnchorPoint,
        arPose: Pose6DoF,
        timestampNs: Long,
        cameraHeightM: Double = 1.45,
    ): AlignmentTransform = synchronized(lock) {
        // Replace existing correspondence if user re-taps the exact same anchor label
        correspondences.removeAll { it.anchor.label == anchor.label }
        correspondences.add(
            AnchorCorrespondence(
                id = "corr_${correspondences.size + 1}_${anchor.id}",
                anchor = anchor,
                arX = arPose.tx,
                arY = arPose.ty,
                arZ = arPose.tz,
                cameraHeightM = cameraHeightM,
                timestampNs = timestampNs,
            )
        )
        recomputeLocked()
    }

    fun removeLastAnchor(): AlignmentTransform = synchronized(lock) {
        if (correspondences.isNotEmpty()) {
            correspondences.removeAt(correspondences.lastIndex)
        }
        recomputeLocked()
    }

    fun clearAnchors(): AlignmentTransform = synchronized(lock) {
        correspondences.clear()
        recomputeLocked()
    }

    fun getCorrespondences(): List<AnchorCorrespondence> = synchronized(lock) {
        correspondences.toList()
    }

    private fun recomputeLocked(): AlignmentTransform {
        val n = correspondences.size
        if (n == 0) {
            transform = AlignmentTransform.IDENTITY.copy(mode = mode)
            return transform
        }

        if (n == 1) {
            val c = correspondences[0]
            val u = c.arX
            val v = -c.arZ
            val h = c.arY
            val targetZ = c.anchor.lz + c.cameraHeightM
            transform = AlignmentTransform(
                mode = mode,
                isAligned = false,
                anchorCount = 1,
                scale = 1.0,
                yawRad = 0.0,
                tx = c.anchor.lx - u,
                ty = c.anchor.ly - v,
                tz = targetZ - h,
                rmsErrorCm = 0.0,
                maxErrorCm = 0.0,
            )
            correspondences[0] = c.copy(residualCm = 0.0)
            return transform
        }

        // Compute centroids in AR-horizontal (u = ax, v = -az, h = ay) and Floor-2 (lx, ly, lz + camH)
        var meanU = 0.0
        var meanV = 0.0
        var meanH = 0.0
        var meanLx = 0.0
        var meanLy = 0.0
        var meanLz = 0.0
        for (c in correspondences) {
            meanU += c.arX
            meanV += -c.arZ
            meanH += c.arY
            meanLx += c.anchor.lx
            meanLy += c.anchor.ly
            meanLz += (c.anchor.lz + c.cameraHeightM)
        }
        meanU /= n
        meanV /= n
        meanH /= n
        meanLx /= n
        meanLy /= n
        meanLz /= n

        // Closed-form 2D Kabsch / Umeyama planar rotation & optional Sim(3) scale
        var sumC = 0.0
        var sumS = 0.0
        var sumArSq = 0.0
        for (c in correspondences) {
            val pu = c.arX - meanU
            val pv = (-c.arZ) - meanV
            val qx = c.anchor.lx - meanLx
            val qy = c.anchor.ly - meanLy
            sumC += pu * qx + pv * qy
            sumS += pu * qy - pv * qx
            sumArSq += pu * pu + pv * pv
        }

        if (sumArSq < 1e-4) {
            // Anchors were tapped at nearly identical ARCore position — cannot solve yaw reliably
            val c0 = correspondences.last()
            transform = AlignmentTransform(
                mode = mode,
                isAligned = false,
                anchorCount = n,
                scale = 1.0,
                yawRad = 0.0,
                tx = meanLx - meanU,
                ty = meanLy - meanV,
                tz = meanLz - meanH,
                rmsErrorCm = 0.0,
                maxErrorCm = 0.0,
                scaleWarning = "Пройдите >= 3 м между опорными точками для определения курса",
            )
            return transform
        }

        val yawRad = atan2(sumS, sumC)
        val rawScale = hypot(sumC, sumS) / sumArSq
        var scaleWarning: String? = null
        val scale = if (mode == AlignmentMode.SIM3_SCALE) {
            if (rawScale < 0.85 || rawScale > 1.15) {
                scaleWarning = "Высокое расхождение масштаба (${String.format("%.3f", rawScale)}x) — проверьте опорные точки"
            }
            rawScale.coerceIn(0.5, 2.0)
        } else {
            if (rawScale < 0.94 || rawScale > 1.06) {
                scaleWarning = "Обнаружен дрейф масштаба VIO (${String.format("%.3f", rawScale)}x) — можно включить Sim(3)"
            }
            1.0
        }

        val cosPsi = cos(yawRad)
        val sinPsi = sin(yawRad)
        val tx = meanLx - scale * (cosPsi * meanU - sinPsi * meanV)
        val ty = meanLy - scale * (sinPsi * meanU + cosPsi * meanV)
        val tz = meanLz - scale * meanH

        val candidate = AlignmentTransform(
            mode = mode,
            isAligned = true,
            anchorCount = n,
            scale = scale,
            yawRad = yawRad,
            tx = tx,
            ty = ty,
            tz = tz,
            rmsErrorCm = 0.0,
            maxErrorCm = 0.0,
            scaleWarning = scaleWarning,
        )

        // Compute per-anchor planar + vertical residuals and overall RMS error in centimetres
        var sqErrSum = 0.0
        var maxErrM = 0.0
        for (i in correspondences.indices) {
            val c = correspondences[i]
            val mapped = candidate.transformPoint(c.arX, c.arY, c.arZ)
            val dx = mapped[0] - c.anchor.lx
            val dy = mapped[1] - c.anchor.ly
            val dz = mapped[2] - (c.anchor.lz + c.cameraHeightM)
            val errM = sqrt(dx * dx + dy * dy + dz * dz)
            sqErrSum += errM * errM
            if (errM > maxErrM) maxErrM = errM
            correspondences[i] = c.copy(residualCm = errM * 100.0)
        }
        val rmsCm = sqrt(sqErrSum / n) * 100.0
        val maxCm = maxErrM * 100.0

        transform = candidate.copy(
            rmsErrorCm = rmsCm,
            maxErrorCm = maxCm,
        )
        return transform
    }

    /** Serializes the current Floor-2 alignment state to `floor2_align.json`. */
    fun toJson(): JSONObject = synchronized(lock) {
        val t = transform
        val mat = t.toMatrix4x4RowMajor()
        val matArr = JSONArray()
        for (r in 0 until 4) {
            val row = JSONArray()
            for (c in 0 until 4) row.put(mat[r * 4 + c])
            matArr.put(row)
        }

        val anchorsArr = JSONArray()
        for (c in correspondences) {
            anchorsArr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("label", c.anchor.label)
                    put("subtitle", c.anchor.subtitle)
                    put("room_id", c.anchor.roomId ?: JSONObject.NULL)
                    put("timestamp_ns", c.timestampNs)
                    put("camera_height_m", c.cameraHeightM)
                    put("arcore_xyz", JSONArray(listOf(c.arX, c.arY, c.arZ)))
                    put("floor2_local_xyz", JSONArray(listOf(c.anchor.lx, c.anchor.ly, c.anchor.lz)))
                    put("floor2_plan_xy", JSONArray(listOf(c.anchor.lx + floor2CenterX, c.anchor.ly + floor2CenterY)))
                    put("residual_cm", c.residualCm)
                }
            )
        }

        JSONObject().apply {
            put("schema", "sirius_biotech_floor2_align_v1")
            put("mode", t.mode.name)
            put("aligned", t.isAligned)
            put("anchor_count", t.anchorCount)
            put("scale", t.scale)
            put("yaw_rad", t.yawRad)
            put("yaw_deg", Math.toDegrees(t.yawRad))
            put("translation_m", JSONArray(listOf(t.tx, t.ty, t.tz)))
            put("rms_error_cm", t.rmsErrorCm)
            put("max_error_cm", t.maxErrorCm)
            put("scale_warning", t.scaleWarning ?: JSONObject.NULL)
            put("floor2_center_plan_m", JSONArray(listOf(floor2CenterX, floor2CenterY)))
            put("floor2_elevation_m", floor2ElevM)
            put("arcore_frame", "right_handed_y_up")
            put("floor2_frame", "right_handed_z_up_local_metric")
            put("matrix_4x4_row_major", matArr)
            put("anchors", anchorsArr)
        }
    }
}
