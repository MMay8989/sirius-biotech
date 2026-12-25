package ru.siriusbiotech.scanner

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.Inflater
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class ScannerCoreUnitTest {

    @Test
    fun floor2Aligner_sim3_recoversExactYawScaleAndTranslation() {
        val trueYaw = Math.toRadians(37.5)
        val trueScale = 1.018
        val trueTx = -42.3
        val trueTy = 19.7
        val trueTz = 1.45

        val aligner = Floor2Aligner()
        aligner.setAlignmentMode(AlignmentMode.SIM3_SCALE)

        val anchors = listOf(
            Floor2AnchorPoint("a1", "Вход № 1", "", -51.95, 2.65, 0.0),
            Floor2AnchorPoint("a2", "Зал «Атом»", "", 123.55, 98.05, 0.0),
            Floor2AnchorPoint("a3", "Библиотека", "", 82.45, 98.05, 0.0),
            Floor2AnchorPoint("a4", "Стенд 9", "", -71.45, 93.25, 0.0),
        )

        // Invert ground truth to synthesize ARCore Y-up camera poses
        val c = cos(-trueYaw)
        val s = sin(-trueYaw)
        for ((idx, a) in anchors.withIndex()) {
            val dx = (a.lx - trueTx) / trueScale
            val dy = (a.ly - trueTy) / trueScale
            val u = c * dx - s * dy
            val v = s * dx + c * dy
            val arX = u
            val arZ = -v
            val arY = ((a.lz + 1.45) - trueTz) / trueScale
            aligner.addAnchor(
                anchor = a,
                arPose = Pose6DoF(arX, arY, arZ, 0.0, 0.0, 0.0, 1.0),
                timestampNs = 1_000_000L * (idx + 1),
                cameraHeightM = 1.45,
            )
        }

        val t = aligner.transform
        assertTrue("Expected aligned=true", t.isAligned)
        assertEquals(4, t.anchorCount)
        assertEquals(trueScale, t.scale, 1e-6)
        assertEquals(trueYaw, t.yawRad, 1e-6)
        assertEquals(trueTx, t.tx, 1e-5)
        assertEquals(trueTy, t.ty, 1e-5)
        assertEquals(trueTz, t.tz, 1e-5)
        assertTrue("Expected RMS < 0.01 cm, got ${t.rmsErrorCm}", t.rmsErrorCm < 0.01)

        // Check proper rotation determinant = +1
        val r = t.rotationMatrix3x3()
        val det = r[0] * (r[4] * r[8] - r[5] * r[7]) -
            r[1] * (r[3] * r[8] - r[5] * r[6]) +
            r[2] * (r[3] * r[7] - r[4] * r[6])
        assertEquals(1.0, det, 1e-9)
    }

    @Test
    fun colmapExporter_glC2wToColmapW2c_mapsFrontPointToPositiveZ() {
        // Camera at (10, -5, 1.5) rotated 45 deg around Z
        val yaw = Math.toRadians(45.0)
        val rGl = Pose6DoF.rotZ(yaw)
        val qGl = Pose6DoF.rotationMatrixToQuaternion(rGl)
        val c2w = Pose6DoF(10.0, -5.0, 1.5, qGl[0], qGl[1], qGl[2], qGl[3])

        // Point 2.0 m straight ahead of OpenGL camera (-Z local axis) and 0.5 m to the right (+X local axis)
        val fwdX = -rGl[2]; val fwdY = -rGl[5]; val fwdZ = -rGl[8]
        val rightX = rGl[0]; val rightY = rGl[3]; val rightZ = rGl[6]
        val upX = rGl[1]; val upY = rGl[4]; val upZ = rGl[7]

        val px = c2w.tx + 2.0 * fwdX + 0.5 * rightX + 0.3 * upX
        val py = c2w.ty + 2.0 * fwdY + 0.5 * rightY + 0.3 * upY
        val pz = c2w.tz + 2.0 * fwdZ + 0.5 * rightZ + 0.3 * upZ

        val w2c = ColmapSessionExporter.glC2wToColmapW2c(c2w) // [qw, qx, qy, qz, tx, ty, tz]
        val rW2c = Pose6DoF.quaternionToRotationMatrix(w2c[1], w2c[2], w2c[3], w2c[0])
        val cx = rW2c[0] * px + rW2c[1] * py + rW2c[2] * pz + w2c[4]
        val cy = rW2c[3] * px + rW2c[4] * py + rW2c[5] * pz + w2c[5]
        val cz = rW2c[6] * px + rW2c[7] * py + rW2c[8] * pz + w2c[6]

        // In COLMAP OpenCV convention: +X right (+0.5), +Y down (-0.3), +Z forward (+2.0)
        assertEquals(0.5, cx, 1e-6)
        assertEquals(-0.3, cy, 1e-6)
        assertEquals(2.0, cz, 1e-6)
    }

    @Test
    fun png16Encoder_roundTripsExactMillimetersAndGray8() {
        val w = 8
        val h = 6
        val depthMm = ShortArray(w * h) { i -> (500 + i * 137).toShort() }
        val png16 = Png16Encoder.encodeGray16(depthMm, w, h)

        // Verify PNG signature & IHDR (bitDepth=16, colorType=0)
        assertEquals(0x89.toByte(), png16[0])
        assertEquals('P'.code.toByte(), png16[1])
        assertEquals('N'.code.toByte(), png16[2])
        assertEquals('G'.code.toByte(), png16[3])

        val bb = ByteBuffer.wrap(png16).order(ByteOrder.BIG_ENDIAN)
        assertEquals(13, bb.getInt(8)) // IHDR len
        assertEquals(w, bb.getInt(16))
        assertEquals(h, bb.getInt(20))
        assertEquals(16, png16[24].toInt())
        assertEquals(0, png16[25].toInt())

        // Locate IDAT and inflate back
        val idatLen = bb.getInt(33)
        val idatData = png16.copyOfRange(41, 41 + idatLen)
        val raw = inflate(idatData)
        assertEquals(h * (1 + w * 2), raw.size)
        for (y in 0 until h) {
            val rowOff = y * (1 + w * 2)
            assertEquals(0, raw[rowOff].toInt())
            for (x in 0 until w) {
                val hi = raw[rowOff + 1 + x * 2].toInt() and 0xFF
                val lo = raw[rowOff + 2 + x * 2].toInt() and 0xFF
                val decoded = (hi shl 8) or lo
                val expected = depthMm[y * w + x].toInt() and 0xFFFF
                assertEquals(expected, decoded)
            }
        }

        val conf = ByteArray(w * h) { (it * 5).toByte() }
        val png8 = Png16Encoder.encodeGray8(conf, w, h)
        assertEquals(8, png8[24].toInt())
        assertEquals(0, png8[25].toInt())
    }

    @Test
    fun colmapSessionExporter_writesValidColmapAndTransformsFiles() {
        val tmpDir = Files.createTempDirectory("s24_export_test").toFile()
        try {
            val aligner = Floor2Aligner()
            aligner.addAnchor(Floor2AnchorPoint("a1", "Вход № 1", "", -51.95, 2.65), Pose6DoF(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0), 100L)
            aligner.addAnchor(Floor2AnchorPoint("a2", "Стенд 9", "", -71.45, 93.25), Pose6DoF(0.0, 0.0, -92.67, 0.0, 0.0, 0.0, 1.0), 200L)

            val intr = CameraIntrinsicsData(1450.0, 1450.0, 960.0, 540.0, 1920, 1080)
            val kfs = listOf(
                KeyframeRecord(1, 1000L, "frames/frame_000001.jpg", "depth/depth_000001.png", "conf/conf_000001.png", "arcore_raw_depth_16bit", 160, 120, Pose6DoF.IDENTITY, intr, 0.12f, 45.2, 0.88f, "TRACKING"),
                KeyframeRecord(2, 2000L, "frames/frame_000002.jpg", "depth/depth_000002.png", "conf/conf_000002.png", "arcore_raw_depth_16bit", 160, 120, Pose6DoF(0.0, 0.0, -1.0, 0.0, 0.0, 0.0, 1.0), intr, 0.09f, 51.0, 0.91f, "TRACKING"),
            )
            val pts = listOf(SparsePoint3D(1, 1.0f, 0.2f, -3.0f, 0.85f))

            val summary = ColmapSessionExporter.exportSession(
                sessionDir = tmpDir,
                sessionId = "test_session",
                keyframes = kfs,
                sparsePoints = pts,
                heroBursts = emptyList(),
                aligner = aligner,
                hardwareProbe = null,
                sensorStats = SensorWifiLiveStats(imuSamples = 1000, wifiScans = 5),
            )

            assertEquals(2, summary.keyframeCount)
            assertEquals(2, summary.depthCount)
            assertTrue(summary.alignedToFloor2)

            assertTrue(File(tmpDir, "colmap/sparse/0/cameras.txt").exists())
            assertTrue(File(tmpDir, "colmap/sparse/0/images.txt").exists())
            assertTrue(File(tmpDir, "colmap/sparse/0/points3D.txt").exists())
            assertTrue(File(tmpDir, "transforms.json").exists())
            assertTrue(File(tmpDir, "floor2_align.json").exists())
            assertTrue(File(tmpDir, "session_manifest.json").exists())

            val tf = JSONObject(File(tmpDir, "transforms.json").readText())
            assertEquals("OPENCV", tf.getString("camera_model"))
            assertEquals(2, tf.getJSONArray("frames").length())
            assertEquals("depth/depth_000001.png", tf.getJSONArray("frames").getJSONObject(0).getString("depth_file_path"))

            // Verify COLMAP images.txt has 2 lines per image after 4 comment lines
            val imgLines = File(tmpDir, "colmap/sparse/0/images.txt").readLines().filterNot { it.startsWith("#") }
            assertEquals(4, imgLines.size)
            assertTrue(imgLines[0].endsWith("frames/frame_000001.jpg"))
            assertEquals("", imgLines[1])
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun sessionJsonlWriter_rapidPauseResumeAndAwaitFlush_preservesValidJsonl() = runBlocking {
        val tmpDir = Files.createTempDirectory("s24_jsonl_writer_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val writer = SessionJsonlWriter()
        try {
            writer.start(scope)
            val imuFile = File(tmpDir, "imu_mag_baro.jsonl")
            val wifiFile = File(tmpDir, "wifi_scans.jsonl")
            val epoch = writer.openSession(imuFile, wifiFile)

            var expectedImu = 0
            var expectedWifi = 0
            // Simulate 40 rapid pause/resume cycles (< 5ms apart) with heavy concurrent enqueueing
            for (cycle in 0 until 40) {
                for (i in 0 until 50) {
                    val seq = expectedImu
                    val line = """{"t_ns":${1_000_000L + seq},"s":"acc","acc":3,"v":[0.1,0.2,9.8],"seq":$seq}"""
                    assertTrue(writer.enqueueImu(epoch, line))
                    expectedImu++
                }
                val wifiSeq = expectedWifi
                assertTrue(writer.enqueueWifi(epoch, """{"type":"wifi_scan","seq":$wifiSeq,"aps":[]}"""))
                expectedWifi++

                assertTrue(writer.pause())
                val resumedEpoch = writer.resume()
                assertEquals(epoch, resumedEpoch)
            }

            writer.pause()
            writer.awaitFlush()

            val imuLines = imuFile.readLines().filter { it.isNotBlank() }
            val wifiLines = wifiFile.readLines().filter { it.isNotBlank() }
            assertEquals("All IMU lines must be flushed without drops", expectedImu, imuLines.size)
            assertEquals("All Wi-Fi lines must be flushed without drops", expectedWifi, wifiLines.size)

            imuLines.forEachIndexed { idx, ln ->
                val obj = JSONObject(ln)
                assertEquals(idx, obj.getInt("seq"))
            }
            wifiLines.forEachIndexed { idx, ln ->
                val obj = JSONObject(ln)
                assertEquals(idx, obj.getInt("seq"))
            }
        } finally {
            writer.stop()
            scope.cancel()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun floor2BinAsset_parsesExpectedWallAndRoomArrays() {
        val assetFile = File("src/main/assets/map/floor2.bin")
        assertTrue("Bundled floor2.bin must exist at ${assetFile.absolutePath}", assetFile.exists())
        val parsed = Floor2MapStore.parseFloor2Bin(assetFile.readBytes())
        assertEquals(34075 * 2 * 4, parsed.getValue("wall_xy").size)
        assertEquals(34281 * 4, parsed.getValue("wall_idx").size)
        assertEquals(813 * 2 * 4, parsed.getValue("room_xy").size)
        assertEquals(2007 * 4, parsed.getValue("room_idx").size)
    }

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
