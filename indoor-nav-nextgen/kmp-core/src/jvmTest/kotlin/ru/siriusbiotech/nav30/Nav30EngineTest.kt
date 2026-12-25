package ru.siriusbiotech.nav30

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Nav30EngineTest {

    private fun assetsDir(): File {
        val candidates = listOf(
            File("/Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/composeApp/src/androidMain/assets/map"),
            File("../../composeApp/src/androidMain/assets/map"),
        )
        return candidates.firstOrNull { it.isDirectory && File(it, "nav2.u16").isFile }
            ?: error("Could not locate Floor-2 map assets directory")
    }

    private fun loadRealFloor2Map(): WalkableGridMap {
        val dir = assetsDir()
        return WalkableGridMap.load(
            navU16Bytes = File(dir, "nav2.u16").readBytes(),
            metaJson = File(dir, "meta.json").readText(),
            placesJson = File(dir, "places.json").readText(),
            eventMapJson = File(dir, "event-map.json").readText(),
            floorNumber = 2,
        )
    }

    @Test
    fun testWalkableGridMapRealFloor2AndSupercoverRaycast() {
        val map = loadRealFloor2Map()
        assertEquals(2, map.floorNumber)
        assertEquals(200.0, map.centerX, 1e-6)
        assertEquals(110.0, map.centerY, 1e-6)
        assertEquals(280_585, map.staticWalkableCellCount)
        assertEquals(1010, map.roiCols)
        assertEquals(926, map.roiRows)
        assertEquals(47, map.doorways.size)
        assertEquals(3, map.escalators.size)
        assertEquals(23, map.booths.size)

        // Exact geo azimuth check (+90.78 deg CW from True North -> magToPlan ≈ -83.28 deg)
        val azimuthDeg = map.planNorthAzimuthRad * 180.0 / PI
        assertTrue(azimuthDeg in 90.0..91.5, "Expected Plan +y azimuth ~90.78 deg, got $azimuthDeg")
        val magOffDeg = map.magToPlanOffsetRad(7.5) * 180.0 / PI
        assertTrue(magOffDeg in -84.0..-82.5, "Expected magToPlan offset ~-83.28 deg, got $magOffDeg")

        // Verify verified walkable landmarks from nav30min_engine_spec / places.json
        assertTrue(map.isWalkable(111.0, 248.0), "Corridor 1031 south must be walkable")
        assertEquals(1031, map.roomIdAt(111.0, 248.0))
        assertTrue(map.isWalkable(114.0, 295.0), "Corridor 1031 north must be walkable")
        assertEquals(1031, map.roomIdAt(114.0, 295.0))
        assertTrue(map.isWalkable(148.05, 112.65), "Entrance 1 escalator must be walkable")
        assertTrue(map.isWalkable(271.95, 144.75), "Entrance 2 escalator must be walkable")
        assertTrue(map.isWalkable(124.05, 231.75), "Poster escalator must be walkable")
        assertFalse(map.isWalkable(0.0, 0.0), "Out-of-building void must not be walkable")

        // EDT and Corridor Structure Tensor verification
        val corrEdt = map.distanceToWall(114.0, 295.0)
        val plenaryEdt = map.distanceToWall(204.15, 283.95)
        assertTrue(corrEdt in 0.5..3.5, "Corridor 1031 EDT should be ~1-2.5 m, got $corrEdt")
        assertTrue(plenaryEdt > 5.0, "Plenary center EDT should be > 5 m, got $plenaryEdt")

        val corrField = map.corridorFieldAt(114.0, 295.0)
        val plenaryField = map.corridorFieldAt(204.15, 283.95)
        assertTrue(corrField.coherence > 0.35, "Corridor 1031 coherence should be strong, got ${corrField.coherence}")
        assertTrue(plenaryField.coherence < 0.25, "Plenary open-hall coherence should decay, got ${plenaryField.coherence}")

        // Dynamic Admin Closure test (local coordinates automatically shifted by +[200, 110])
        val locPt = map.absToLocal(114.0, 295.0)
        assertFalse(map.crossesWall(114.0, 293.0, 114.0, 297.0), "Open corridor segment must pass before closure")
        map.applyAdminClosures(
            listOf(
                AdminClosure(
                    id = "cl_1",
                    title = "Test Closure",
                    floor = 2,
                    kind = "circle",
                    x = locPt.x,
                    y = locPt.y,
                    radiusM = 1.5,
                    active = true,
                    coordinatesAreLocal = true,
                ),
            ),
        )
        assertEquals(1, map.activeClosureCount)
        assertFalse(map.isWalkable(114.0, 295.0), "Admin closure center must become impassable")
        assertTrue(map.isBlockedByAdminClosure(114.0, 295.0))
        assertTrue(map.crossesWall(114.0, 292.5, 114.0, 297.5), "Raycast must reject crossing Admin Closure")

        // Clear closures -> restored
        map.applyAdminClosures(emptyList())
        assertTrue(map.isWalkable(114.0, 295.0))
    }

    @Test
    fun testSupercoverBlocksThinWallsAndCornerPinches() {
        // 5x5 grid (res=0.3 m): diagonal corner pinch at (1,1) <-> (2,2) where (1,2)=0 and (2,1)=0,
        // and a single-cell vertical wall at col=3 separating col=2 from col=4.
        val rooms = intArrayOf(
            1, 1, 1, 0, 1,
            1, 1, 0, 0, 1,
            1, 0, 1, 0, 1,
            1, 1, 1, 0, 1,
            1, 1, 1, 0, 1,
        )
        val grid = GridSpec(x0 = 0.0, y1 = 1.5, res = 0.3, cols = 5, rows = 5)
        val map = WalkableGridMap.fromRoomGrid(rooms, grid)

        // Single-cell 0.3 m wall at col 3 (x in [0.9, 1.2]) MUST be detected even on a 0.6 m jump!
        assertTrue(map.crossesWall(0.75, 0.45, 1.35, 0.45), "Must not tunnel through 0.30 m wall")
        // Diagonal corner pinch: (col=1, row=1) -> (col=2, row=2) has walls at (2,1) and (1,2)!
        val xA = 0.0 + 1.5 * 0.3; val yA = 1.5 - 1.5 * 0.3
        val xB = 0.0 + 2.5 * 0.3; val yB = 1.5 - 2.5 * 0.3
        assertTrue(map.isWalkable(xA, yA) && map.isWalkable(xB, yB))
        assertTrue(map.crossesWall(xA, yA, xB, yB), "Supercover must block diagonal corner pinch!")
        // Clear open segment along col=0
        assertFalse(map.crossesWall(0.15, 0.15, 0.15, 1.35))
    }

    @Test
    fun testPdrWithZuptZaruAndNeuralSlerpWindow() {
        val pdr = GravityAlignedPdrWithZupt(emitIntervalSec = 0.50, minZuptPauseSec = 0.40)
        val trueBiasDegPerMin = 3.0
        val trueBiasRadPerSec = trueBiasDegPerMin * PI / 180.0 / 60.0

        // Simulate 2.0 s stationary pause at 100 Hz with tilted phone (35 deg pitch) and +3.0 deg/min gyro bias
        val pitchRad = 35.0 * PI / 180.0
        val qTilted = Quaternion(cos(pitchRad * 0.5), sin(pitchRad * 0.5), 0.0, 0.0).normalized()
        val upBody = DoubleArray(3)
        qTilted.upVectorInBodyInto(upBody)
        // Specific force when stationary = +g * upBody; CW gyro bias around vertical => omega = -bias * upBody
        val ax = StationaryZuptZaruDetector.GRAVITY_MPS2 * upBody[0]
        val ay = StationaryZuptZaruDetector.GRAVITY_MPS2 * upBody[1]
        val az = StationaryZuptZaruDetector.GRAVITY_MPS2 * upBody[2]
        val wx = -trueBiasRadPerSec * upBody[0]
        val wy = -trueBiasRadPerSec * upBody[1]
        val wz = -trueBiasRadPerSec * upBody[2]

        var lastOut: InertialOdometryOutput? = null
        val dtNs = 10_000_000L // 100 Hz
        for (i in 0..200) {
            val out = pdr.pushImuSample(
                ImuSample(
                    timestampNs = i * dtNs,
                    ax = ax, ay = ay, az = az,
                    wx = wx, wy = wy, wz = wz,
                    attitude = qTilted,
                ),
            )
            if (out != null) lastOut = out
        }

        assertNotNull(lastOut)
        assertTrue(lastOut.isStationary, "ZUPT must trigger on >= 0.4 s stationary pause")
        assertEquals(0.0, lastOut.deltaX, 1e-9)
        assertEquals(0.0, lastOut.deltaY, 1e-9)
        assertNotNull(lastOut.zaruGyroZRadPerSec, "ZARU measurement must be emitted during pause")
        val measuredDegMin = lastOut.zaruGyroZRadPerSec!! * 180.0 / PI * 60.0
        assertEquals(trueBiasDegPerMin, measuredDegMin, 0.05)

        // Verify online gyro bias re-zeroed accurately
        val onlineBiasDegMin = pdr.zuptZaru.onlineGyroBiasRadPerSec * 180.0 / PI * 60.0
        assertTrue(abs(onlineBiasDegMin - trueBiasDegPerMin) < 0.25, "Online ZARU bias=$onlineBiasDegMin")

        // Verify NeuralInertialOdometryBackend defaults to 200-sample (2.0 s @ 100 Hz) contract,
        // aligns gravity onto +Z even when phone is tilted 35 deg, and scales 2.0 s displacement/cov
        // by dtSec / windowSec (0.5 / 2.0 = 0.25) so 0.5 s emissions never overshoot 4x!
        var inspectedGravityZ = 0.0
        var inspectedSampleCount = -1
        var neuralCalls = 0
        val mockRunner = object : NeuralOdometryModelRunner {
            override val modelName = "MockTinyTCN"
            override val isLoaded = true
            override fun predict(gravityAlignedImu6xN: FloatArray, sampleCount: Int): NeuralDeltaPrediction {
                neuralCalls++
                inspectedSampleCount = sampleCount
                // Channel 2 is gravity-aligned az across sampleCount frames
                var sumZ = 0.0
                for (k in 0 until sampleCount) sumZ += gravityAlignedImu6xN[2 * sampleCount + k]
                inspectedGravityZ = sumZ / sampleCount
                // Return a canonical 2.0 s window displacement (~2.48 m) + 2.0 s covariance
                return NeuralOdometryContract.decodeLogCovariancePrediction(
                    dx = 0.08,
                    dy = 2.48,
                    logVarX = 0.0,   // variance = exp(0) = 1.0 m^2 -> scaled to 0.25 m^2 per 0.5 s step
                    logVarY = -2.0,  // variance = exp(-2) ~= 0.1353 -> scaled to 0.0338 m^2 per 0.5 s step
                    rho = 0.5,
                )!!
            }
        }
        val nio = NeuralInertialOdometryBackend(modelRunner = mockRunner)
        var lastNioOut: InertialOdometryOutput? = null
        // Simulate 3.2 s walking at 400 Hz (1,280 samples > old 512 ring cap) via zero-alloc pushImuRaw
        val dt400Ns = 2_500_000L // 400 Hz
        for (i in 0..1280) {
            val t = i * 0.0025
            val bounce = 2.4 * sin(2.0 * PI * 1.9 * t)
            val o = nio.pushImuRaw(
                timestampNs = i * dt400Ns,
                ax = (StationaryZuptZaruDetector.GRAVITY_MPS2 + bounce) * upBody[0],
                ay = (StationaryZuptZaruDetector.GRAVITY_MPS2 + bounce) * upBody[1],
                az = (StationaryZuptZaruDetector.GRAVITY_MPS2 + bounce) * upBody[2],
                wx = 0.0, wy = 0.0, wz = 0.0,
                qw = qTilted.w, qx = qTilted.x, qy = qTilted.y, qz = qTilted.z,
            )
            if (o != null) lastNioOut = o
        }
        assertTrue(neuralCalls >= 2, "Neural runner should execute after 2.0 s window fills (400 Hz ring safe)")
        assertEquals(NeuralOdometryContract.WINDOW_SAMPLES, inspectedSampleCount)
        assertNotNull(lastNioOut)
        assertEquals(0.02, lastNioOut.deltaX, 1e-3)
        assertEquals(0.62, lastNioOut.deltaY, 1e-3)
        assertEquals(0.25, lastNioOut.covXX, 1e-3)
        assertEquals(kotlin.math.exp(-2.0) * 0.25, lastNioOut.covYY, 1e-3)
        assertEquals(0.5 * sqrt(lastNioOut.covXX * lastNioOut.covYY), lastNioOut.covXY, 1e-3)
        assertTrue(abs(inspectedGravityZ - 9.80665) < 0.6, "Gravity-aligned az mean should be ~9.81, got $inspectedGravityZ")

        // Verify decodeLogCovariancePrediction handles logVar = 0.0 -> 1.0 (NOT 1e-4) and clamping
        val dec = NeuralOdometryContract.decodeLogCovariancePrediction(
            dx = 1.0, dy = 2.0, logVarX = 0.0, logVarY = 10.0, rho = 2.0,
        )!!
        assertEquals(1.0, dec.covXX, 1e-9)
        assertEquals(kotlin.math.exp(4.0), dec.covYY, 1e-9)
        assertEquals(0.95 * sqrt(dec.covXX * dec.covYY), dec.covXY, 1e-9)

        // Verify zero-alloc cwYawRad matches canonical CW yaw from +Y
        val qEast = Quaternion.fromCwYaw(PI / 2.0)
        assertEquals(PI / 2.0, qEast.cwYawRad(), 1e-6)

        // Verify NeuralInertialOdometryBackend rotates window-start prediction into epoch-start frame on 90 deg turn
        val turnRunner = object : NeuralOdometryModelRunner {
            override val modelName = "TurnCheckTCN"
            override val isLoaded = true
            override fun predict(gravityAlignedImu6xN: FloatArray, sampleCount: Int): NeuralDeltaPrediction =
                // In window-start frame (North = +Y, East = +X), user moved 2.0 m East (+X) over 2.0 s
                NeuralDeltaPrediction(deltaX = 2.0, deltaY = 0.0, covXX = 0.04, covYY = 0.01, covXY = 0.0)
        }
        val turnNio = NeuralInertialOdometryBackend(modelRunner = turnRunner, windowSec = 2.0, strideSec = 0.5)
        var turnOut: InertialOdometryOutput? = null
        val qNorth = Quaternion.fromCwYaw(0.0)
        // First 0.5 s facing North, then facing East for 2.0 s (so at t=2.5s, window start=0.5s was North, epoch start=2.0s was East)
        for (i in 0..250) {
            val t = i * 0.01
            val bounce = 2.2 * sin(2.0 * PI * 1.9 * t)
            val qCur = if (t < 0.6) qNorth else qEast
            val out = turnNio.pushImuRaw(
                timestampNs = i * dtNs,
                ax = 0.0, ay = 0.0, az = StationaryZuptZaruDetector.GRAVITY_MPS2 + bounce,
                wx = 0.0, wy = 0.0, wz = 0.0,
                qw = qCur.w, qx = qCur.x, qy = qCur.y, qz = qCur.z,
            )
            if (out != null && i >= 245) turnOut = out
        }
        assertNotNull(turnOut)
        // Rotating (+2.0 East, 0.0 North) from North frame into East frame (+90 deg CW) -> (+0.5 forward +Y, 0.0 right +X) after /4
        assertEquals(0.0, turnOut.deltaX, 0.05)
        assertEquals(0.5, turnOut.deltaY, 0.05)
    }

    @Test
    fun testBarometerThermalSpikeRejectionAndEscalatorSnap() {
        val map = loadRealFloor2Map()
        val rbpf = MapConstrainedRBPF(map = map, config = RbpfConfig(randomSeed = 42L))
        // Initialize slightly displaced from Entrance 1 escalator (148.05, 112.65)
        rbpf.initializeFromMapTap(xAbs = 144.0, yAbs = 115.0, timestampNs = 0L)

        // 1. Inject Samsung S24 Ultra IP68 thermal/grip spike (+10 hPa in 12 s = 0.83 hPa/s!) -> MUST BE REJECTED!
        var falseAlarms = 0
        for (i in 0..300) {
            val tSec = i * 0.04 // 25 Hz
            val p = 1010.0 + if (tSec in 2.0..14.0) (tSec - 2.0) * 0.83 else if (tSec > 14.0) 9.96 else 0.0
            val ev = rbpf.updateBarometer(
                timestampNs = (tSec * 1e9).toLong(),
                pressureHpa = p,
                lastTouchTimestampNs = -1L,
                batteryTempRiseCPerMin = 0.0,
            )
            if (ev != null) falseAlarms++
        }
        assertEquals(0, falseAlarms, "IP68 rapid grip/thermal pressure spikes must yield 0 false alarms!")

        // 2. Inject genuine Floor-1 -> Floor-2 escalator ride: -0.62 hPa over 20 s (0.031 hPa/s) -> 4 s plateau
        rbpf.baroDetector.reset()
        var detected: EscalatorSnapEvent? = null
        val tBase = 30_000_000_000L
        for (i in 0..800) {
            val tSec = i * 0.04
            val p = when {
                tSec < 5.0 -> 1010.62
                tSec <= 25.0 -> 1010.62 - (tSec - 5.0) * 0.031 // -0.62 hPa total (5.23 m climb)
                else -> 1010.00
            }
            val ev = rbpf.updateBarometer(
                timestampNs = tBase + (tSec * 1e9).toLong(),
                pressureHpa = p,
                lastTouchTimestampNs = -1L,
                batteryTempRiseCPerMin = 0.0,
            )
            if (ev != null) detected = ev
        }
        assertNotNull(detected, "Genuine 20 s escalator climb (-0.62 hPa) must fire EscalatorSnapEvent")
        assertEquals(+1, detected.direction)
        assertTrue(detected.isEscalator)

        val est = rbpf.lastEstimate!!
        val distToEnt1 = hypot(est.xAbs - 148.05, est.yAbs - 112.65)
        assertTrue(distToEnt1 < 4.5, "Escalator snap should pull estimate near Вход № 1, got dist=$distToEnt1 m")
    }

    @Test
    fun testWifiMahalanobisOutlierGateAndDevWifiZeroImuIsolation() {
        val map = loadRealFloor2Map()

        // A. OPTIMAL_HYBRID rejects 45 m Wi-Fi multipath outliers 100% while accepting valid fixes
        val hybrid = MapConstrainedRBPF(
            map = map,
            config = RbpfConfig(randomSeed = 7L),
            initialMode = PositioningMode.OPTIMAL_HYBRID,
        )
        hybrid.initializeFromMapTap(xAbs = 148.05, yAbs = 112.65, compassHeadingRad = 0.0, compassQualityOk = true, timestampNs = 0L)

        // Inject 10 severe 45 m multipath jumps
        for (k in 1..10) {
            val accepted = hybrid.updateWifiFix(
                WifiFixObservation(
                    timestampNs = k * 2_000_000_000L,
                    floor = 2,
                    xAbs = 148.05 + 45.0,
                    yAbs = 112.65 + 20.0,
                    covXX = 16.0,
                    covYY = 16.0,
                    bestSimilarity = 0.22,
                    knownRadios = 6,
                    isAmbiguous = true,
                ),
            )
            assertFalse(accepted, "45 m Wi-Fi multipath outlier #$k must be rejected by Mahalanobis gate")
        }
        assertEquals(10, hybrid.lastEstimate!!.wifiGateRejectedCount)
        assertTrue(hypot(hybrid.lastEstimate!!.xAbs - 148.05, hybrid.lastEstimate!!.yAbs - 112.65) < 2.5)

        // Valid nearby Wi-Fi fix must be accepted
        val validAccepted = hybrid.updateWifiFix(
            WifiFixObservation(
                timestampNs = 25_000_000_000L,
                floor = 2,
                xAbs = 149.2,
                yAbs = 113.1,
                covXX = 9.0,
                covYY = 9.0,
                bestSimilarity = 0.52,
                knownRadios = 24,
            ),
        )
        assertTrue(validAccepted, "Consistent nearby Wi-Fi fix must pass Mahalanobis gate")

        // B. DEV_WIFI_ONLY zero-IMU isolation: injecting garbage/NaN IMU + Mag + Baro gives bit-identical output
        val devClean = MapConstrainedRBPF(map = map, initialMode = PositioningMode.DEV_WIFI_ONLY)
        val devPolluted = MapConstrainedRBPF(map = map, initialMode = PositioningMode.DEV_WIFI_ONLY)

        val wifiFix = WifiFixObservation(
            timestampNs = 1_000_000_000L,
            floor = 2,
            xAbs = 114.0,
            yAbs = 248.0,
            covXX = 9.0,
            covYY = 9.0,
        )
        devClean.updateWifiFix(wifiFix)
        // Flood devPolluted with garbage IMU/Mag/Baro before and after Wi-Fi
        devPolluted.updateImu(ImuSample(500_000_000L, Double.NaN, 999.0, -500.0, 50.0, -50.0, 99.0, Quaternion.IDENTITY))
        devPolluted.updateMagnetometer(600_000_000L, 999.0, -999.0, 500.0, Quaternion.IDENTITY)
        devPolluted.updateBarometer(700_000_000L, 800.0)
        devPolluted.updateWifiFix(wifiFix)
        devPolluted.updateImu(ImuSample(1_500_000_000L, 100.0, 200.0, 300.0, 10.0, 20.0, 30.0, Quaternion.IDENTITY))

        assertEquals(devClean.lastEstimate!!.xAbs, devPolluted.lastEstimate!!.xAbs)
        assertEquals(devClean.lastEstimate!!.yAbs, devPolluted.lastEstimate!!.yAbs)
        assertEquals(devClean.lastEstimate!!.roomId, devPolluted.lastEstimate!!.roomId)
    }

    @Test
    fun testThirtyMinuteWalkBenchmarkOnRealFloor2Nav2U16ZeroWifi() {
        val map = loadRealFloor2Map()

        // Build deterministic multi-scale synthetic geomagnetic anomaly map covering Floor-2 ROI
        // and verify MAG2 float16 binary serialization round-trip!
        val magX0 = map.grid.x0 + map.roiColMin * map.grid.res
        val magY1 = map.grid.y1 - map.roiRowMin * map.grid.res
        val magRes = 0.60
        val magCols = (map.roiCols + 1) / 2
        val magRows = (map.roiRows + 1) / 2
        val magData = FloatArray(magCols * magRows * 2)

        fun trueMagField(x: Double, y: Double): Pair<Double, Double> {
            val bv = 43.1 +
                4.8 * sin(x * 0.29 + 0.4) * cos(y * 0.23 - 0.2) +
                3.6 * cos(x * 0.67 - y * 0.51 + 1.1) +
                2.5 * sin((x + y) * 0.14)
            val bh = 23.4 +
                4.2 * cos(x * 0.31 - 0.7) * sin(y * 0.27 + 0.9) +
                3.1 * sin(x * 0.59 + y * 0.63 - 0.5) +
                2.2 * cos((x - y) * 0.17)
            return bv to bh
        }

        for (r in 0 until magRows) {
            val py = magY1 - (r + 0.5) * magRes
            for (c in 0 until magCols) {
                val px = magX0 + (c + 0.5) * magRes
                val (bv, bh) = trueMagField(px, py)
                val base = (r * magCols + c) * 2
                magData[base] = bv.toFloat()
                magData[base + 1] = bh.toFloat()
            }
        }
        val magBytes = GeomagneticFieldMap(2, magX0, magY1, magRes, magCols, magRows, 2, magData)
            .toBinaryBytes(useFloat16 = true)
        val magMap = GeomagneticFieldMap.fromBinaryBytes(magBytes)
        assertEquals(2, magMap.channels)
        assertNotNull(magMap.sample(114.0, 248.0))

        // Generate a continuous, wall-clearance-aware (~1.0 m from walls, avoiding booth interiors)
        // 30-minute (~2,100 m) Floor-2 corridor/hall circuit
        val waypoints = listOf(
            Point2D(111.0, 248.0), // Corridor 1031 South
            Point2D(114.0, 295.0), // Corridor 1031 North
            Point2D(111.0, 248.0), // Return down Corridor 1031
            Point2D(124.05, 231.75), // Poster Escalator 22
            Point2D(124.0, 200.0), // Booth aisle north (outside booths)
            Point2D(124.0, 140.0), // Booth aisle mid
            Point2D(148.05, 112.65), // Entrance 1 Escalator 20
            Point2D(153.75, 150.15), // Curved Arc Photozone
            Point2D(164.0, 198.0), // Curved Arc North
            Point2D(223.95, 235.05), // Partnering
            Point2D(271.95, 144.75), // Entrance 2 Escalator 21
            Point2D(148.05, 112.65), // Back across gallery to Entrance 1
            Point2D(124.05, 231.75), // Back to Poster Escalator
            Point2D(111.0, 248.0), // Close loop at Corridor 1031
        )

        // Find guaranteed walkable 0.60 m step trajectory via grid BFS between consecutive waypoints
        val gtPath = buildWalkablePath(map, waypoints, targetLengthM = 2050.0, stepM = 0.60)
        assertTrue(gtPath.size >= 3400, "30-min walk must be >= 3400 steps (~2040 m), got ${gtPath.size}")

        val simRng = Random(12345L)
        val trueGyroBiasDegMin = 2.5
        val trueGyroBiasRadSec = trueGyroBiasDegMin * PI / 180.0 / 60.0
        val trueScale = 1.10
        val trueHardIronV = 5.2
        val trueHardIronH = -3.8

        val rbpf = MapConstrainedRBPF(
            map = map,
            magneticMap = magMap,
            config = RbpfConfig(
                minParticles = 400,
                steadyParticles = 600,
                maxParticles = 800,
                randomSeed = 99L,
            ),
            initialMode = PositioningMode.IOS_IMU_MAP_ONLY,
        )

        // Single map tap with +45 deg compass heading error!
        val initHeadingTrue = atan2(gtPath[1].x - gtPath[0].x, gtPath[1].y - gtPath[0].y)
        rbpf.initializeFromMapTap(
            xAbs = gtPath[0].x + 0.8,
            yAbs = gtPath[0].y - 0.6,
            compassHeadingRad = wrapAngleRad(initHeadingTrue + 45.0 * PI / 180.0),
            compassQualityOk = true,
            magneticNormUt = 49.0,
            timestampNs = 0L,
        )

        val errors = ArrayList<Double>(gtPath.size)
        var wallViolations = 0
        var prevEst: Nav30Estimate? = null
        var headingLockedStep = -1
        var totalStepTimeNs = 0L
        var stepCount = 0

        val dt = 0.50
        var prevTrueHeading = initHeadingTrue

        // Every 300 steps (~2.5 min), simulate a brief 1.0 s booth dwell pause (ZUPT + ZARU)
        // WITHOUT skipping ground-truth motion!
        var timeEpoch = 0
        for (k in 1 until gtPath.size) {
            if (k % 300 == 150) {
                // Insert 2 genuine stationary 0.5 s pause epochs at p0 before walking to p1
                val pStill = gtPath[k - 1]
                for (pauseIdx in 0 until 2) {
                    timeEpoch++
                    val tPauseNs = (timeEpoch * dt * 1e9).toLong()
                    val zaruObs = trueGyroBiasRadSec + nextStdGauss(simRng) * 0.0001
                    val pauseDelta = InertialOdometryOutput(
                        timestampNs = tPauseNs,
                        dtSec = dt,
                        deltaX = 0.0,
                        deltaY = 0.0,
                        covXX = 0.0004,
                        covYY = 0.0004,
                        covXY = 0.0,
                        headingDeltaRad = 0.0,
                        rawHeadingDeltaRad = zaruObs * dt,
                        headingStdRad = 0.003,
                        isStationary = true,
                        isRegrip = false,
                        zaruGyroZRadPerSec = zaruObs,
                        zaruStdRadPerSec = 0.000102,
                        stepCount = 0,
                        estimatedSpeedMps = 0.0,
                        sourceName = "SimNIO+ZUPT",
                    )
                    val pauseEst = rbpf.stepWithOdometry(pauseDelta)
                    if (prevEst != null && map.crossesWall(prevEst.xAbs, prevEst.yAbs, pauseEst.xAbs, pauseEst.yAbs)) {
                        wallViolations++
                    }
                    prevEst = pauseEst
                }
            }
            timeEpoch++
            val tNs = (timeEpoch * dt * 1e9).toLong()
            val p0 = gtPath[k - 1]
            val p1 = gtPath[k]
            val trueDx = p1.x - p0.x
            val trueDy = p1.y - p0.y
            val trueStepDist = hypot(trueDx, trueDy)
            val trueHeading = atan2(trueDx, trueDy)
            val trueDTheta = wrapAngleRad(trueHeading - prevTrueHeading)
            prevTrueHeading = trueHeading

            // Inject realistic 5 pocket/hand re-grips across the 30-minute walk
            val isRegrip = (k % 650 == 300)
            val regripSlip = if (isRegrip) (12.0 * PI / 180.0) * (if (k % 2 == 0) 1.0 else -1.0) else 0.0
            val isPause = false

            val rawYawDelta = trueDTheta + trueGyroBiasRadSec * dt + regripSlip + nextStdGauss(simRng) * (0.45 * PI / 180.0)

            // Measured raw odometry displacement scaled inversely by trueScale (since particle multiplies by sk)
            val rawFwd = (trueStepDist / trueScale) + nextStdGauss(simRng) * 0.035
            val rawRight = nextStdGauss(simRng) * 0.025

            val delta = InertialOdometryOutput(
                timestampNs = tNs,
                dtSec = dt,
                deltaX = rawRight,
                deltaY = rawFwd,
                covXX = 0.04 * 0.04,
                covYY = 0.045 * 0.045,
                covXY = 0.0,
                headingDeltaRad = rawYawDelta,
                rawHeadingDeltaRad = rawYawDelta,
                headingStdRad = 1.1 * PI / 180.0,
                isStationary = isPause,
                isRegrip = isRegrip,
                zaruGyroZRadPerSec = if (isPause) trueGyroBiasRadSec + nextStdGauss(simRng) * 0.0001 else null,
                zaruStdRadPerSec = 0.000102,
                stepCount = if (isPause) 0 else 1,
                estimatedSpeedMps = if (isPause) 0.0 else trueStepDist / dt,
                sourceName = "SimNIO",
            )

            val t0 = System.nanoTime()
            val est = rbpf.stepWithOdometry(delta)
            totalStepTimeNs += (System.nanoTime() - t0)
            stepCount++

            // 1 Hz gravity-invariant magnetometer update (ZERO Wi-Fi!)
            if (k % 2 == 0) {
                val (bvTrue, bhTrue) = trueMagField(p1.x, p1.y)
                val bvMeas = bvTrue + trueHardIronV + nextStdGauss(simRng) * 1.5
                val bhMeas = bhTrue + trueHardIronH + nextStdGauss(simRng) * 1.5
                // Arbitrary phone orientation: flat upVector = (0, 0, 1) -> B = (bhMeas, 0, -bvMeas)
                rbpf.updateMagnetometer(
                    timestampNs = tNs,
                    bxBodyUt = bhMeas,
                    byBodyUt = 0.0,
                    bzBodyUt = -bvMeas,
                    upVectorInBody = doubleArrayOf(0.0, 0.0, 1.0),
                )
            }

            if (prevEst != null && map.crossesWall(prevEst.xAbs, prevEst.yAbs, est.xAbs, est.yAbs)) {
                println("WALL_VIOLATION at k=$k: prev=(${prevEst.xAbs},${prevEst.yAbs}) -> est=(${est.xAbs},${est.yAbs}) dist=${hypot(est.xAbs - prevEst.xAbs, est.yAbs - prevEst.yAbs)}")
                wallViolations++
            }
            prevEst = est

            val err = hypot(est.xAbs - p1.x, est.yAbs - p1.y)
            errors.add(err)

            if (headingLockedStep < 0 && abs(wrapAngleRad(est.headingRad - trueHeading)) < 10.0 * PI / 180.0) {
                headingLockedStep = k
            }
        }

        errors.sort()
        val medianErr = errors[errors.size / 2]
        val p95Err = errors[(errors.size * 0.95).toInt()]
        val avgStepMs = (totalStepTimeNs / stepCount.toDouble()) / 1_000_000.0
        val finalEst = rbpf.lastEstimate!!

        println(
            "30-MIN ZERO-WIFI BENCHMARK (N=${configRangeSummary(rbpf)}, steps=$stepCount): " +
                "median=${"%.2f".format(medianErr)} m, p95=${"%.2f".format(p95Err)} m, " +
                "lockStep=$headingLockedStep (${"%.1f".format(headingLockedStep * 0.6)} m), " +
                "estBg=${"%.2f".format(finalEst.estimatedGyroBiasDegPerMin)} deg/min (true=$trueGyroBiasDegMin), " +
                "estSk=${"%.3f".format(finalEst.estimatedStrideScale)} (true=$trueScale), " +
                "wallViolations=$wallViolations, avgCpu=${"%.3f".format(avgStepMs)} ms/step",
        )

        assertTrue(medianErr < 2.5, "30-min zero-Wi-Fi median error must be < 2.5 m, got $medianErr m")
        assertTrue(p95Err < 5.0, "30-min zero-Wi-Fi p95 error must be < 5.0 m, got $p95Err m")
        assertEquals(0, wallViolations, "UI estimate must have 0.00% wall crossings!")
        assertTrue(abs(finalEst.estimatedGyroBiasDegPerMin - trueGyroBiasDegMin) < 0.5, "Gyro bias must converge")
        assertTrue(abs(finalEst.estimatedStrideScale - trueScale) < 0.08, "Stride scale must converge")
        assertTrue(avgStepMs < 3.0, "Mean RBPF step time must be ultra-fast (< 3.0 ms JVM), got $avgStepMs ms")
    }

    @Test
    fun testLiveAdminClosureEvictsParticlesCleanly() {
        val map = loadRealFloor2Map()
        val rbpf = MapConstrainedRBPF(map = map, config = RbpfConfig(randomSeed = 11L))
        rbpf.initializeFromMapTap(xAbs = 114.0, yAbs = 248.0, timestampNs = 0L)

        // Drop a live closure right on top of the active particle cloud
        val loc = map.absToLocal(114.0, 248.0)
        rbpf.onAdminClosuresUpdated(
            listOf(
                AdminClosure(
                    id = "emergency_block",
                    title = "Emergency Detour",
                    floor = 2,
                    kind = "circle",
                    x = loc.x,
                    y = loc.y,
                    radiusM = 3.0,
                    active = true,
                    coordinatesAreLocal = true,
                ),
            ),
        )

        var trapped = 0
        for (i in 0 until rbpf.cloud.activeN) {
            if (!map.isWalkable(rbpf.cloud.x[i], rbpf.cloud.y[i])) trapped++
        }
        assertEquals(0, trapped, "All particles must be projected outside newly activated Admin Closure")
    }

    // ------------------------------------------------------------------ path & random test helpers

    private fun configRangeSummary(rbpf: MapConstrainedRBPF): String =
        "${rbpf.config.minParticles}..${rbpf.config.maxParticles}"

    private fun nextStdGauss(r: Random): Double {
        var u1 = r.nextDouble()
        while (u1 <= 1e-12) u1 = r.nextDouble()
        val u2 = r.nextDouble()
        return sqrt(-2.0 * kotlin.math.ln(u1)) * cos(2.0 * PI * u2)
    }

    /**
     * Builds a guaranteed 100% supercover-passable continuous walking trajectory on real `nav2.u16`
     * by BFS-routing between waypoints and looping cleanly until `targetLengthM` is reached.
     */
    private fun buildWalkablePath(
        map: WalkableGridMap,
        waypoints: List<Point2D>,
        targetLengthM: Double,
        stepM: Double,
    ): List<Point2D> {
        val rawPts = ArrayList<Point2D>()
        for (idx in 0 until waypoints.size - 1) {
            val seg = bfsSegment(map, waypoints[idx], waypoints[idx + 1])
            if (seg.isNotEmpty()) {
                if (rawPts.isNotEmpty()) rawPts.removeAt(rawPts.size - 1)
                rawPts.addAll(seg)
            }
        }
        // Resample along polyline at stepM, looping cleanly until >= targetLengthM
        val out = ArrayList<Point2D>()
        if (rawPts.isEmpty()) return out
        out.add(rawPts[0])
        var totalLen = 0.0
        var loopPass = 0
        while (totalLen < targetLengthM && loopPass < 10) {
            loopPass++
            var carry = 0.0
            for (i in 1 until rawPts.size) {
                val a = rawPts[i - 1]
                val b = rawPts[i]
                val segLen = hypot(b.x - a.x, b.y - a.y)
                if (segLen < 1e-6) continue
                var d = stepM - carry
                while (d <= segLen && totalLen < targetLengthM) {
                    val t = d / segLen
                    val cx = a.x + t * (b.x - a.x)
                    val cy = a.y + t * (b.y - a.y)
                    val prev = out.last()
                    if (!map.crossesWall(prev.x, prev.y, cx, cy)) {
                        out.add(Point2D(cx, cy))
                        totalLen += hypot(cx - prev.x, cy - prev.y)
                    }
                    d += stepM
                }
                carry = segLen - (d - stepM)
                if (totalLen >= targetLengthM) break
            }
        }
        return out
    }

    private fun bfsSegment(map: WalkableGridMap, start: Point2D, goal: Point2D): List<Point2D> {
        val sPt = map.nearestWalkable(start.x, start.y, 6.0) ?: return emptyList()
        val gPt = map.nearestWalkable(goal.x, goal.y, 6.0) ?: return emptyList()
        val sc = map.absXToRoiCol(sPt.x)
        val sr = map.absYToRoiRow(sPt.y)
        val gc = map.absXToRoiCol(gPt.x)
        val gr = map.absYToRoiRow(gPt.y)

        val cols = map.roiCols
        val rows = map.roiRows
        val size = cols * rows
        val parent = IntArray(size) { -1 }
        // Wall-clearance-weighted Dijkstra (prefers ~1.2 m wall clearance + avoids booths, matching human walking!)
        val dist = DoubleArray(size) { Double.POSITIVE_INFINITY }
        val heapIdx = IntArray(size)
        val heapCost = DoubleArray(size)
        var heapSize = 0

        fun push(node: Int, cost: Double) {
            var i = heapSize++
            heapIdx[i] = node
            heapCost[i] = cost
            while (i > 0) {
                val p = (i - 1) ushr 1
                if (heapCost[p] <= heapCost[i]) break
                val ti = heapIdx[p]; val tc = heapCost[p]
                heapIdx[p] = heapIdx[i]; heapCost[p] = heapCost[i]
                heapIdx[i] = ti; heapCost[i] = tc
                i = p
            }
        }

        fun pop(): Int {
            val res = heapIdx[0]
            heapSize--
            if (heapSize > 0) {
                heapIdx[0] = heapIdx[heapSize]
                heapCost[0] = heapCost[heapSize]
                var i = 0
                while (true) {
                    val l = (i shl 1) + 1
                    val r = l + 1
                    var s = i
                    if (l < heapSize && heapCost[l] < heapCost[s]) s = l
                    if (r < heapSize && heapCost[r] < heapCost[s]) s = r
                    if (s == i) break
                    val ti = heapIdx[i]; val tc = heapCost[i]
                    heapIdx[i] = heapIdx[s]; heapCost[i] = heapCost[s]
                    heapIdx[s] = ti; heapCost[s] = tc
                    i = s
                }
            }
            return res
        }

        val startIdx = sr * cols + sc
        val goalIdx = gr * cols + gc
        parent[startIdx] = startIdx
        dist[startIdx] = 0.0
        push(startIdx, 0.0)

        val dr = intArrayOf(-1, 1, 0, 0)
        val dc = intArrayOf(0, 0, -1, 1)

        var found = false
        while (heapSize > 0) {
            val cur = pop()
            if (cur == goalIdx) {
                found = true
                break
            }
            val curD = dist[cur]
            val r = cur / cols
            val c = cur % cols
            for (k in 0 until 4) {
                val nr = r + dr[k]
                val nc = c + dc[k]
                if (nr !in 0 until rows || nc !in 0 until cols) continue
                val nIdx = nr * cols + nc
                if (!map.isPassableCell(nr, nc)) continue
                val px = map.roiColToAbsX(nc)
                val py = map.roiRowToAbsY(nr)
                val dWall = map.distanceToWall(px, py)
                val wallPen = if (dWall < 1.2) (1.2 - dWall) * 4.0 else 0.0
                val boothPen = if (map.isInBooth(px, py)) 15.0 else 0.0
                val nd = curD + 0.30 + wallPen + boothPen
                if (nd < dist[nIdx]) {
                    dist[nIdx] = nd
                    parent[nIdx] = cur
                    push(nIdx, nd)
                }
            }
        }
        if (!found) return emptyList()

        val rev = ArrayList<Point2D>()
        var cur = goalIdx
        while (true) {
            val r = cur / cols
            val c = cur % cols
            rev.add(Point2D(map.roiColToAbsX(c), map.roiRowToAbsY(r)))
            if (cur == startIdx) break
            cur = parent[cur]
        }
        rev.reverse()
        // Smooth via greedy shortcutting while keeping >= 0.6 m wall clearance along shortcuts
        val smoothed = ArrayList<Point2D>()
        var i = 0
        smoothed.add(rev[0])
        while (i < rev.size - 1) {
            var next = i + 1
            var probe = minOf(rev.size - 1, i + 25)
            while (probe > i + 1) {
                val a = rev[i]; val b = rev[probe]
                val midX = 0.5 * (a.x + b.x); val midY = 0.5 * (a.y + b.y)
                if (!map.crossesWall(a.x, a.y, b.x, b.y) &&
                    !map.crossesBooth(a.x, a.y, b.x, b.y) &&
                    map.distanceToWall(midX, midY) >= 0.75
                ) {
                    next = probe
                    break
                }
                probe--
            }
            smoothed.add(rev[next])
            i = next
        }
        return smoothed
    }
}
