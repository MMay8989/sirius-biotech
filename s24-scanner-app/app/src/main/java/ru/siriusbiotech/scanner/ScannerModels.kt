package ru.siriusbiotech.scanner

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 6DoF metric pose (translation in meters, unit Hamilton quaternion x,y,z,w).
 * In ARCore world frame: right-handed Y-up, camera-to-world (OpenGL camera: +X right, +Y up, -Z forward).
 * In Floor-2 local metric frame: right-handed Z-up (lx, ly, lz), camera-to-world (OpenGL camera axes).
 */
data class Pose6DoF(
    val tx: Double,
    val ty: Double,
    val tz: Double,
    val qx: Double,
    val qy: Double,
    val qz: Double,
    val qw: Double,
) {
    /** Converts unit quaternion + translation into 4x4 row-major matrix (length 16). */
    fun toMatrix4x4RowMajor(): DoubleArray {
        val norm = sqrt(qx * qx + qy * qy + qz * qz + qw * qw).coerceAtLeast(1e-12)
        val x = qx / norm
        val y = qy / norm
        val z = qz / norm
        val w = qw / norm

        val xx = x * x
        val yy = y * y
        val zz = z * z
        val xy = x * y
        val xz = x * z
        val yz = y * z
        val wx = w * x
        val wy = w * y
        val wz = w * z

        return doubleArrayOf(
            1.0 - 2.0 * (yy + zz), 2.0 * (xy - wz), 2.0 * (xz + wy), tx,
            2.0 * (xy + wz), 1.0 - 2.0 * (xx + zz), 2.0 * (yz - wx), ty,
            2.0 * (xz - wy), 2.0 * (yz + wx), 1.0 - 2.0 * (xx + yy), tz,
            0.0, 0.0, 0.0, 1.0,
        )
    }

    /** Euclidean translation distance in meters to [other]. */
    fun translationDistanceTo(other: Pose6DoF): Double {
        val dx = tx - other.tx
        val dy = ty - other.ty
        val dz = tz - other.tz
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** Geodesic rotation angle in degrees between unit quaternions. */
    fun rotationAngleDegTo(other: Pose6DoF): Double {
        val dot = abs(qx * other.qx + qy * other.qy + qz * other.qz + qw * other.qw).coerceIn(0.0, 1.0)
        return Math.toDegrees(2.0 * acos(dot))
    }

    companion object {
        val IDENTITY = Pose6DoF(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0)

        /** Converts a proper 3x3 rotation matrix (row-major length 9) to a unit quaternion (qx, qy, qz, qw) with qw >= 0. */
        fun rotationMatrixToQuaternion(r: DoubleArray): DoubleArray {
            val trace = r[0] + r[4] + r[8]
            var qw: Double
            var qx: Double
            var qy: Double
            var qz: Double
            if (trace > 0.0) {
                val s = sqrt(trace + 1.0) * 2.0
                qw = 0.25 * s
                qx = (r[7] - r[5]) / s
                qy = (r[2] - r[6]) / s
                qz = (r[3] - r[1]) / s
            } else if (r[0] > r[4] && r[0] > r[8]) {
                val s = sqrt(1.0 + r[0] - r[4] - r[8]) * 2.0
                qw = (r[7] - r[5]) / s
                qx = 0.25 * s
                qy = (r[1] + r[3]) / s
                qz = (r[2] + r[6]) / s
            } else if (r[4] > r[8]) {
                val s = sqrt(1.0 + r[4] - r[0] - r[8]) * 2.0
                qw = (r[2] - r[6]) / s
                qx = (r[1] + r[3]) / s
                qy = 0.25 * s
                qz = (r[5] + r[7]) / s
            } else {
                val s = sqrt(1.0 + r[8] - r[0] - r[4]) * 2.0
                qw = (r[3] - r[1]) / s
                qx = (r[2] + r[6]) / s
                qy = (r[5] + r[7]) / s
                qz = 0.25 * s
            }
            val n = sqrt(qx * qx + qy * qy + qz * qz + qw * qw).coerceAtLeast(1e-12)
            qx /= n; qy /= n; qz /= n; qw /= n
            if (qw < 0.0) {
                qx = -qx; qy = -qy; qz = -qz; qw = -qw
            }
            return doubleArrayOf(qx, qy, qz, qw)
        }

        /** Multiplies two 3x3 row-major matrices A * B. */
        fun mul3x3(a: DoubleArray, b: DoubleArray): DoubleArray {
            val out = DoubleArray(9)
            for (r in 0 until 3) {
                for (c in 0 until 3) {
                    out[r * 3 + c] =
                        a[r * 3 + 0] * b[0 * 3 + c] +
                        a[r * 3 + 1] * b[1 * 3 + c] +
                        a[r * 3 + 2] * b[2 * 3 + c]
                }
            }
            return out
        }

        /** Rotation matrix (3x3 row-major) from unit quaternion. */
        fun quaternionToRotationMatrix(qx: Double, qy: Double, qz: Double, qw: Double): DoubleArray {
            val n = sqrt(qx * qx + qy * qy + qz * qz + qw * qw).coerceAtLeast(1e-12)
            val x = qx / n; val y = qy / n; val z = qz / n; val w = qw / n
            val xx = x * x; val yy = y * y; val zz = z * z
            val xy = x * y; val xz = x * z; val yz = y * z
            val wx = w * x; val wy = w * y; val wz = w * z
            return doubleArrayOf(
                1.0 - 2.0 * (yy + zz), 2.0 * (xy - wz), 2.0 * (xz + wy),
                2.0 * (xy + wz), 1.0 - 2.0 * (xx + zz), 2.0 * (yz - wx),
                2.0 * (xz - wy), 2.0 * (yz + wx), 1.0 - 2.0 * (xx + yy),
            )
        }

        /** Yaw rotation matrix around +Z by angle [yawRad] (3x3 row-major). */
        fun rotZ(yawRad: Double): DoubleArray {
            val c = cos(yawRad)
            val s = sin(yawRad)
            return doubleArrayOf(
                c, -s, 0.0,
                s, c, 0.0,
                0.0, 0.0, 1.0,
            )
        }
    }
}

data class CameraIntrinsicsData(
    val fx: Double,
    val fy: Double,
    val cx: Double,
    val cy: Double,
    val width: Int,
    val height: Int,
)

data class KeyframeRecord(
    val index: Int,
    val timestampNs: Long,
    val rgbRelPath: String,
    val depthRelPath: String?,
    val confRelPath: String?,
    val depthSource: String,
    val depthWidth: Int,
    val depthHeight: Int,
    val arPose: Pose6DoF,
    val intrinsics: CameraIntrinsicsData,
    val gyroNormRadS: Float,
    val sharpnessScore: Double,
    val validDepthRatio: Float,
    val trackingState: String,
)

data class SparsePoint3D(
    val id: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val confidence: Float,
)

data class Floor2AnchorPoint(
    val id: String,
    val label: String,
    val subtitle: String,
    val lx: Double,
    val ly: Double,
    val lz: Double = 0.0,
    val priority: Int = 1,
    val roomId: Int? = null,
)

data class AnchorCorrespondence(
    val id: String,
    val anchor: Floor2AnchorPoint,
    val arX: Double,
    val arY: Double,
    val arZ: Double,
    val cameraHeightM: Double,
    val timestampNs: Long,
    val residualCm: Double = 0.0,
)

enum class AlignmentMode {
    SE2_RIGID,
    SIM3_SCALE,
}

data class AlignmentTransform(
    val mode: AlignmentMode,
    val isAligned: Boolean,
    val anchorCount: Int,
    val scale: Double,
    val yawRad: Double,
    val tx: Double,
    val ty: Double,
    val tz: Double,
    val rmsErrorCm: Double,
    val maxErrorCm: Double,
    val scaleWarning: String? = null,
) {
    /** Maps an ARCore world point (ax, ay, az) [right-handed Y-up] -> Floor-2 local metric (lx, ly, lz) [right-handed Z-up]. */
    fun transformPoint(ax: Double, ay: Double, az: Double): DoubleArray {
        val u = ax
        val v = -az
        val h = ay
        val c = cos(yawRad)
        val s = sin(yawRad)
        val lx = scale * (c * u - s * v) + tx
        val ly = scale * (s * u + c * v) + ty
        val lz = scale * h + tz
        return doubleArrayOf(lx, ly, lz)
    }

    /**
     * Exact 4x4 row-major matrix T_floor2_from_arcore such that:
     * [lx, ly, lz, 1]^T = T * [ax, ay, az, 1]^T
     * Uses proper rotation R_f2_ar = R_z(yaw) * P_yup_to_zup where P = [[1,0,0],[0,0,-1],[0,1,0]], det(P) = +1.
     */
    fun toMatrix4x4RowMajor(): DoubleArray {
        val c = cos(yawRad)
        val s = sin(yawRad)
        return doubleArrayOf(
            scale * c, 0.0, scale * s, tx,
            scale * s, 0.0, -scale * c, ty,
            0.0, scale, 0.0, tz,
            0.0, 0.0, 0.0, 1.0,
        )
    }

    /** Proper 3x3 rotation matrix R_floor2_from_arcore (det = +1) without scale. */
    fun rotationMatrix3x3(): DoubleArray {
        val c = cos(yawRad)
        val s = sin(yawRad)
        return doubleArrayOf(
            c, 0.0, s,
            s, 0.0, -c,
            0.0, 1.0, 0.0,
        )
    }

    /** Transforms an ARCore c2w 6DoF pose into Floor-2 local metric frame (keeping OpenGL camera local axes). */
    fun transformPose(arPose: Pose6DoF): Pose6DoF {
        val p = transformPoint(arPose.tx, arPose.ty, arPose.tz)
        val rAlign = rotationMatrix3x3()
        val rAr = Pose6DoF.quaternionToRotationMatrix(arPose.qx, arPose.qy, arPose.qz, arPose.qw)
        val rF2 = Pose6DoF.mul3x3(rAlign, rAr)
        val q = Pose6DoF.rotationMatrixToQuaternion(rF2)
        return Pose6DoF(p[0], p[1], p[2], q[0], q[1], q[2], q[3])
    }

    /** Computes camera forward heading angle in Floor-2 XY plane (radians, 0 = +X, pi/2 = +Y). */
    fun cameraHeadingRad(arPose: Pose6DoF): Double {
        val f2Pose = transformPose(arPose)
        val r = Pose6DoF.quaternionToRotationMatrix(f2Pose.qx, f2Pose.qy, f2Pose.qz, f2Pose.qw)
        // OpenGL camera forward axis is -Z (third column negated)
        val fx = -r[2]
        val fy = -r[5]
        return kotlin.math.atan2(fy, fx)
    }

    companion object {
        val IDENTITY = AlignmentTransform(
            mode = AlignmentMode.SE2_RIGID,
            isAligned = false,
            anchorCount = 0,
            scale = 1.0,
            yawRad = 0.0,
            tx = 0.0,
            ty = 0.0,
            tz = 0.0,
            rmsErrorCm = 0.0,
            maxErrorCm = 0.0,
        )
    }
}

data class CoverageCell(val gx: Int, val gy: Int)

enum class HeroZone(val id: String, val labelRu: String) {
    ATRIUM("atrium", "Атриум"),
    ATOM("atom", "Зал «Атом»"),
    PLENARY("plenary", "Пленарный"),
    BOOTH_ROWS("booth_rows", "Ряды стендов"),
}

enum class HeroLensChoice(val id: String, val labelRu: String) {
    ULTRA_WIDE_13MM("uw_13mm", "Ultra-Wide 13mm (120°)"),
    WIDE_23MM("wide_23mm", "Wide 23mm (85°)"),
}

data class HeroBurstRecord(
    val index: Int,
    val timestampNs: Long,
    val zone: HeroZone,
    val lens: HeroLensChoice,
    val cameraId: String,
    val physicalCameraId: String?,
    val relPath: String,
    val width: Int,
    val height: Int,
    val focalLengthMm: Float?,
    val focusDistanceDiopters: Float?,
    val exposureTimeNs: Long?,
    val iso: Int?,
    val oisOff: Boolean,
    val eisOff: Boolean,
    val arPoseAtBurst: Pose6DoF?,
    val floor2PoseAtBurst: Pose6DoF?,
)

data class ExportSummary(
    val sessionId: String,
    val sessionDirPath: String,
    val keyframeCount: Int,
    val depthCount: Int,
    val sparsePointCount: Int,
    val heroBurstCount: Int,
    val imuSampleCount: Long,
    val wifiScanCount: Long,
    val rttRangeCount: Long,
    val alignedToFloor2: Boolean,
    val alignmentRmsCm: Double,
    val adbPullCommand: String,
    val exportedAtIso: String,
)
