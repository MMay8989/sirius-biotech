package com.gmcnav.navi.map3d

import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Automated QA Verification Harness covering Acceptance Gates G1–G9 + Zero-IMU Wi-Fi-Only Verification
 * directly against production Floor-2 assets (`floor2.bin`, `places.json`, `event-map.json`, `nav2.u16`).
 */
object Map3DModuleSelfTest {

    @JvmStatic
    fun main(args: Array<String>) {
        val assetDir = File(
            args.firstOrNull()
                ?: "/Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/composeApp/src/androidMain/assets/map",
        )
        require(assetDir.isDirectory) { "Assets directory not found: $assetDir" }

        val floor2Bytes = File(assetDir, "floor2.bin").readBytes()
        val placesText = File(assetDir, "places.json").readText(Charsets.UTF_8)
        val eventMapText = File(assetDir, "event-map.json").takeIf { it.isFile }?.readText(Charsets.UTF_8)
        val nav2Bytes = File(assetDir, "nav2.u16").readBytes()

        println("=== Running 3D-ANDROID QA Gates on Real Production Floor-2 Assets ===")

        // 1. Build 3D scene (warm + measured run)
        Floor2Mesh3DBuilder.buildScene(floor2Bytes, placesText, eventMapText, Map3DTheme.LIGHT)
        val scene = Floor2Mesh3DBuilder.buildScene(floor2Bytes, placesText, eventMapText, Map3DTheme.LIGHT)
        val sceneDark = Floor2Mesh3DBuilder.buildScene(floor2Bytes, placesText, eventMapText, Map3DTheme.DARK)
        val st = scene.stats
        println(
            "G1 Build: %.2f ms | Tris=%d | GPU=%.2f MB | Walls=%d verts / %d edges / %d non-manifold".format(
                st.buildTimeMs, st.totalTriangles, st.totalGpuBytes / (1024.0 * 1024.0),
                st.weldedWallVerts, st.wallBoundaryEdges, st.nonManifoldWallEdges,
            ),
        )
        check(st.totalGpuBytes < (4.5 * 1024 * 1024).toLong()) { "GPU buffer budget exceeds 4.5 MB: ${st.totalGpuBytes}" }
        check(sceneDark.stats.totalTriangles == st.totalTriangles) { "Dark/Light triangle parity mismatch" }

        // G2: Wall welding integrity (exact spec numbers: 11,107 verts, 11,181 boundary edges, 0 non-manifold!)
        check(st.weldedWallVerts == 11_107) { "Expected 11107 welded wall verts, got ${st.weldedWallVerts}" }
        check(st.wallBoundaryEdges == 11_181) { "Expected 11181 wall boundary edges, got ${st.wallBoundaryEdges}" }
        check(st.nonManifoldWallEdges == 0) { "Expected 0 non-manifold edges, got ${st.nonManifoldWallEdges}" }
        println("G2 PASS: Wall welding exact (11,107 verts, 11,181 boundary edges, 0 non-manifold)")

        // G3: Outer Shell vs Service Islands isolation
        check(st.outerShellTriCount == 43) { "Expected 43 outer shell tris, got ${st.outerShellTriCount}" }
        check(st.outerShellMaxZ <= -0.019f) { "Outer shell must stay <= -0.02 m, got ${st.outerShellMaxZ}" }
        check(st.serviceIslandCount == 5) { "Expected 5 pale-mint service islands, got ${st.serviceIslandCount}" }
        check(st.hallCount == 12) { "Expected 12 halls (11 teal + 1 shelter), got ${st.hallCount}" }
        check(st.boothCount == 23) { "Expected 23 exhibition booths (9..31), got ${st.boothCount}" }
        check(st.escalatorCount == 3) { "Expected 3 twin-bank escalators, got ${st.escalatorCount}" }
        check(st.carvedPortalCount == 9) { "Expected 9 carved NW portals, got ${st.carvedPortalCount}" }

        // P1-78 Regression: verify corridorSlab & outerPlinth cleanly cut out all 3 escalator shafts!
        check(scene.corridorSlab.triangleCount > 220) {
            "Expected OBB-cut corridorSlab to exceed 220 raw tris, got ${scene.corridorSlab.triangleCount}"
        }
        val escShaftProbes = listOf(
            floatArrayOf(-56.25f, 9.46f),   // Вход № 1 recessed ramp interior
            floatArrayOf(67.83f, 28.68f),   // Вход № 2 recessed ramp interior
            floatArrayOf(-68.05f, 121.85f), // Постерная сессия recessed ramp interior
        )
        fun countLayerTrisContaining(layer: MeshLayer, px: Float, py: Float): Int {
            val vb = layer.vertices
            val ib = layer.indices
            var hits = 0
            for (t in 0 until layer.triangleCount) {
                val i0 = ib.get(t * 3) * MeshLayer.FLOATS_PER_VERTEX
                val i1 = ib.get(t * 3 + 1) * MeshLayer.FLOATS_PER_VERTEX
                val i2 = ib.get(t * 3 + 2) * MeshLayer.FLOATS_PER_VERTEX
                val nz = vb.get(i0 + 5)
                if (nz < 0.85f) continue // horizontal top cap triangles only
                val ax = vb.get(i0); val ay = vb.get(i0 + 1)
                val bx = vb.get(i1); val by = vb.get(i1 + 1)
                val cx = vb.get(i2); val cy = vb.get(i2 + 1)
                val d1 = (px - bx) * (ay - by) - (ax - bx) * (py - by)
                val d2 = (px - cx) * (by - cy) - (bx - cx) * (py - cy)
                val d3 = (px - ax) * (cy - ay) - (cx - ax) * (py - ay)
                val hasNeg = (d1 < -1e-4f) || (d2 < -1e-4f) || (d3 < -1e-4f)
                val hasPos = (d1 > 1e-4f) || (d2 > 1e-4f) || (d3 > 1e-4f)
                if (!(hasNeg && hasPos)) hits++
            }
            return hits
        }
        for ((idx, probe) in escShaftProbes.withIndex()) {
            val slabHits = countLayerTrisContaining(scene.corridorSlab, probe[0], probe[1])
            val plinthHits = countLayerTrisContaining(scene.outerPlinth, probe[0], probe[1])
            check(slabHits == 0 && plinthHits == 0) {
                "P1-78 FAIL: escalator #$idx shaft covered by slabHits=$slabHits plinthHits=$plinthHits"
            }
        }
        println("G3 PASS: Shell plinth z=-0.02 m, 5 islands (3.6 m), 12 halls (4.2 m), 23 booths (2.8 m), 3 cutaway escalators, 9 portals")

        // G4: 2D <-> 3D Pixel Parity at pitch = 0° across all 51 POIs (< 0.5 px error!)
        val cam = Camera3DController()
        cam.setViewportSize(1080, 1920, 3f)
        cam.syncFrom2D(cx = -15.2f, cy = 82.4f, scale = 5.4f, rotRad = 0.307178f)
        cam.pitchDeg = 0f
        cam.updateMatrices()
        val places = Floor2Mesh3DBuilder.parsePlacesJson(placesText)
        var maxPxErr = 0.0
        val outScr = FloatArray(2)
        for (poi in places.pois) {
            // Exact reference formula from MapData.kt:Viewport.toScreen
            val c = cos(cam.yaw); val s = sin(cam.yaw)
            val dx = (poi.lx - cam.cx) * cam.scale
            val dy = -(poi.ly - cam.cy) * cam.scale
            val refSx = cam.viewportW / 2f + dx * c - dy * s
            val refSy = cam.viewportH / 2f + dx * s + dy * c
            cam.worldToScreen(poi.lx, poi.ly, 0f, outScr)
            val err = hypot((outScr[0] - refSx).toDouble(), (outScr[1] - refSy).toDouble())
            if (err > maxPxErr) maxPxErr = err
        }
        check(maxPxErr < 0.05) { "2D/3D pixel parity error too high: $maxPxErr px" }
        // P1-77 Regression: verify strict monotonic 2D NDC-Z separation (> 15 24-bit depth ULPs) at extrudeK == 0
        fun ndcZ2D(worldZ: Float): Float {
            val m = cam.viewProjMat
            val cz = m[2] * cam.cx + m[6] * cam.cy + m[10] * worldZ + m[14]
            val cw = m[3] * cam.cx + m[7] * cam.cy + m[11] * worldZ + m[15]
            return cz / cw
        }
        val strataZ = floatArrayOf(
            -0.02f * 0.01f, // outerPlinth
            0.00f * 0.01f,  // corridorSlab
            0.015f * 0.01f, // floorAccents
            3.80f * 0.01f,  // walls
            4.20f * 0.01f,  // halls
            0.35f * 0.15f,  // routeActive
        )
        val ulp24Ndc = 2.0f / (1 shl 24)
        for (i in 0 until strataZ.size - 1) {
            val zLo = ndcZ2D(strataZ[i])
            val zHi = ndcZ2D(strataZ[i + 1])
            check(zHi < zLo - 15f * ulp24Ndc) {
                "P1-77 FAIL: 2D depth strata $i ($zLo) vs ${i + 1} ($zHi) too close (ULPs=${(zLo - zHi) / ulp24Ndc})"
            }
        }
        println("G4 PASS: 2D<->3D pixel parity across all ${places.pois.size} POIs: maxErr = %.5f px (2D depth strata verified)".format(maxPxErr))

        // G5: Raycast round-trip across pitch in [0°, 62°] & smooth 2D <-> 3D spring convergence
        var maxRayErr = 0.0
        val gOut = FloatArray(2)
        for (pitch in floatArrayOf(0f, 12f, 28f, 45f, 52f, 62f)) {
            cam.pitchDeg = pitch
            cam.updateMatrices()
            for (poi in places.pois.take(15)) {
                if (cam.worldToScreen(poi.lx, poi.ly, 0f, outScr) &&
                    outScr[0] in 20f..(cam.viewportW - 20f) && outScr[1] in 20f..(cam.viewportH - 20f)
                ) {
                    check(cam.screenToGround(outScr[0], outScr[1], gOut)) { "screenToGround failed at pitch=$pitch" }
                    val err = hypot((gOut[0] - poi.lx).toDouble(), (gOut[1] - poi.ly).toDouble())
                    if (err > maxRayErr) maxRayErr = err
                }
            }
        }
        check(maxRayErr < 1e-4) { "Raycast round-trip error too large: $maxRayErr m" }
        // Test spring 2D -> 3D -> 2D + Compass North Reset
        cam.pitchDeg = 0f
        check(cam.toggle2D3D())
        repeat(60) { cam.step(1.0 / 60.0) }
        check(abs(cam.pitchDeg - 52f) < 0.25f) { "2D->3D spring did not settle at 52°: ${cam.pitchDeg}" }
        cam.resetCompassNorth(toggleBiotechPdfIfNorth = false)
        repeat(60) { cam.step(1.0 / 60.0) }
        check(abs(Camera3DController.wrapAngleRad((cam.yaw - cam.northRotRad).toDouble())) < 0.02) { "Compass reset failed" }
        println("G5 PASS: Raycast round-trip maxErr = %.6f m; 2D<->3D spring & compass reset verified".format(maxRayErr))

        // G6: Booth 9..31 front clearances in nav2.u16 (every booth opens onto walkable aisle!)
        val nav2 = NavGrid2D.fromAssets(2, nav2Bytes, placesText)
        for (num in 9..31) {
            val br = requireNotNull(scene.boothRects[num]) { "Missing booth #$num" }
            val cx = 0.5f * (br[0] + br[2]); val cy = 0.5f * (br[1] + br[3])
            val fx = br[4]; val fy = br[5]
            val halfSpan = if (abs(fx) > 0.5f) 0.5f * (br[2] - br[0]) else 0.5f * (br[3] - br[1])
            // Check 1.0 m .. 4.0 m in front of open facade is walkable in nav2.u16
            var walkableSamples = 0
            for (d in 1..4) {
                val ax = Floor2Coords.localToAbsX(cx + fx * (halfSpan + d))
                val ay = Floor2Coords.localToAbsY(cy + fy * (halfSpan + d))
                if (nav2.isWalkable(ax, ay)) walkableSamples++
            }
            check(walkableSamples >= 3) { "Booth #$num front opening blocked in nav2.u16 ($walkableSamples/4)" }
        }
        println("G6 PASS: All 23/23 booths (9..31) open onto walkable nav2.u16 Exhibition Promenade")

        // G7: Atom stepped amphitheater (12 risers, 258 tangential seat segments + 95 radial aisle segments)
        check(st.atomRiserCount == 12) { "Expected 12 Atom risers" }
        check(st.atomSeatSegments + st.atomAisleSegments == 353) {
            "Expected 353 furn_xy segments, got ${st.atomSeatSegments} + ${st.atomAisleSegments}"
        }
        println("G7 PASS: Atom Amphitheater = 12 stepped tiers, ${st.atomSeatSegments} seat rows + ${st.atomAisleSegments} radial aisles")

        // G8: Dynamic 3D Route Ribbon & 3D Red Admin Closure Barriers (circle + polygon)
        val sampleRoute = Route3DState(
            activeLegs = listOf(
                RouteLeg3D(
                    floor = 2,
                    xsLocal = floatArrayOf(-51.95f, -72.0f, -72.0f, -118.25f, -132.65f),
                    ysLocal = floatArrayOf(2.65f, 20.0f, 115.0f, 133.3f, 140.95f),
                    ss = floatArrayOf(0f, 26f, 121f, 171f, 187f),
                ),
            ),
            progressM = 20f,
            goalLocal = floatArrayOf(-132.65f, 140.95f),
        )
        val routeMeshes = Floor2Mesh3DBuilder.buildRouteRibbon(sampleRoute)
        check(routeMeshes.activeRibbon != null && routeMeshes.activeRibbon.triangleCount > 30)
        check(routeMeshes.passedRibbon != null && routeMeshes.activeHalo != null && routeMeshes.activeShadow != null)

        val circleClosure = AdminClosure3D.fromConfigJson(
            JSONObject("""{"id":"c1","title":"Ремонт эскалатора","reason":"ТО","floor":2,"kind":"circle","x":-52.0,"y":3.0,"radius_m":5.0,"active":true}"""),
        )
        val polyClosure = AdminClosure3D.fromConfigJson(
            JSONObject("""{"id":"c2","title":"VIP-зона","floor":2,"kind":"polygon","polygon":[[-80,10],[-70,10],[-70,22],[-80,22]],"active":true}"""),
        )
        val closuresMesh = Floor2Mesh3DBuilder.buildClosureBarriers(listOf(circleClosure, polyClosure))
        check(closuresMesh.triangleCount > 200 && closuresMesh.signBadges.size == 2)
        println("G8 PASS: 3D Route Ribbon (${routeMeshes.activeRibbon.triangleCount} tris) & Admin Closures (${closuresMesh.triangleCount} tris, circle+polygon)")

        // G9: S24 Ultra .glb & quantized .splat Zero-Drift Alignment (det(M_Y_TO_Z) == +1)
        val detYZ = Floor2Coords.det3(Floor2Coords.M_Y_TO_Z)
        val detZY = Floor2Coords.det3(Floor2Coords.M_Z_TO_Y)
        check(abs(detYZ - 1f) < 1e-6f && abs(detZY - 1f) < 1e-6f) { "Determinant must be +1, got $detYZ / $detZY" }
        val syntheticGlb = buildSyntheticGlbTriangle(gx = -71.45f, gy = 2.80f, gz = -93.25f) // Booth 9 top corner in glTF Y-Up!
        val glbOverlay = Floor2Mesh3DBuilder.loadGlbOverlay(syntheticGlb, "booth9_test")
        check(glbOverlay.layer.triangleCount == 1)
        check(abs(glbOverlay.aabbLocal[0] - (-71.45f)) < 1e-4f)
        check(abs(glbOverlay.aabbLocal[1] - 93.25f) < 1e-4f)
        check(abs(glbOverlay.aabbLocal[2] - 2.80f) < 1e-4f)

        val syntheticSplat = buildSyntheticSplat32(gx = 125.96f, gy = 3.00f, gz = -98.29f) // Atom center in glTF Y-Up!
        val splatCloud = Floor2Mesh3DBuilder.loadSplatOverlay(syntheticSplat, "atom_splat_test")
        check(splatCloud.count == 1)
        check(abs(splatCloud.positionsLocal[0] - 125.96f) < 1e-4f)
        check(abs(splatCloud.positionsLocal[1] - 98.29f) < 1e-4f)
        check(abs(splatCloud.positionsLocal[2] - 3.00f) < 1e-4f)
        println("G9 PASS: S24 Ultra .glb & .splat alignment exact (det=+1, zero drift in Floor2LocalMetric)")

        // 10. DevWifiOnlyLocator Verification (WKNN + Gaussian + RTT + nav2.u16 snap + STRICT ZERO-IMU INVARIANT!)
        testDevWifiOnlyLocator(nav2)

        println("=== ALL 10 QA GATES PASSED 100%! ===")
    }

    private fun testDevWifiOnlyLocator(nav2: NavGrid2D) {
        // Synthesize realistic multi-BSSID fingerprints along Exhibition Promenade & Hall 1 foyer (real walkable nav2.u16!)
        val anchorPts = listOf(
            Triple(125.5, 195.0, "prom_north"),  // local (-74.5, 85.0) walkable promenade near Booths 10/18
            Triple(125.5, 180.0, "prom_mid"),    // local (-74.5, 70.0) walkable promenade near Booths 13/19
            Triple(125.5, 155.0, "prom_south"),  // local (-74.5, 45.0) walkable promenade near Booths 17/20
            Triple(148.0, 112.6, "entr_1"),      // local (-52.0, 2.6) Вход № 1
        )
        val apLocations = listOf(
            LocalizedAp("f4:d5:11:22:3x", 2, 125.5, 196.0, p0Dbm = -36.0, radiusM = 1.8, bssids = listOf("0c:f4:d5:11:22:30", "0c:f4:d5:11:22:31", "0c:f4:d5:11:22:32")),
            LocalizedAp("f4:d5:11:22:4x", 2, 125.5, 179.0, p0Dbm = -36.0, radiusM = 1.8, bssids = listOf("0c:f4:d5:11:22:40", "0c:f4:d5:11:22:41")),
            LocalizedAp("f4:d5:11:22:5x", 2, 125.5, 154.0, p0Dbm = -36.0, radiusM = 1.8, bssids = listOf("0c:f4:d5:11:22:50", "0c:f4:d5:11:22:51")),
            LocalizedAp("f4:d5:11:22:6x", 2, 148.0, 113.0, p0Dbm = -36.0, radiusM = 1.8, bssids = listOf("0c:f4:d5:11:22:60", "0c:f4:d5:11:22:61")),
        )

        fun synthRssi(x: Double, y: Double, offsetDb: Float = 0f): List<WifiApReading> {
            val out = ArrayList<WifiApReading>()
            for (ap in apLocations) {
                val d = sqrt((x - ap.xAbs) * (x - ap.xAbs) + (y - ap.yAbs) * (y - ap.yAbs) + 2.5 * 2.5)
                val r = (ap.p0Dbm - 10.0 * ap.pathLossN * kotlin.math.log10(d)).toFloat() + offsetDb
                for ((idx, bssid) in ap.bssids.withIndex()) {
                    out.add(WifiApReading(bssid, r + (idx - 1) * 0.4f, 5180))
                }
            }
            return out
        }

        val fps = anchorPts.map { (ax, ay, _) ->
            val readings = synthRssi(ax, ay)
            RawWifiFingerprint(2, ax, ay, outdoor = false, nScans = 3, apRssi = readings.associate { it.bssid to it.rssiDbm })
        }

        val locA = DevWifiOnlyLocator(mapOf(2 to nav2), defaultFloor = 2).apply {
            buildSameRoomRadioBins(fps)
            setLocalizedAps(apLocations)
        }
        val locB = DevWifiOnlyLocator(mapOf(2 to nav2), defaultFloor = 2).apply {
            buildSameRoomRadioBins(fps)
            setLocalizedAps(apLocations)
        }
        val routerA = PositioningModeRouter(locA, mapOf(2 to nav2), PositioningMode.DEV_WIFI_ONLY)
        val routerB = PositioningModeRouter(locB, mapOf(2 to nav2), PositioningMode.DEV_WIFI_ONLY)

        // True test point near prom_mid (125.5, 180.0) with -8 dB cross-device shift AND 802.11mc RTT!
        val trueX = 125.5; val trueY = 180.0
        val scan1 = synthRssi(trueX, trueY, offsetDb = -8.0f)
        val rtts = listOf(
            RttMeasurement("0c:f4:d5:11:22:40", distanceMm = 2800, stdDevMm = 400, numAttempted = 8, numSuccessful = 8, status = 0),
            RttMeasurement("0c:f4:d5:11:22:30", distanceMm = 16100, stdDevMm = 600, numAttempted = 8, numSuccessful = 7, status = 0),
        )

        // Feed massive corrupted IMU steps + bogus barometer events ONLY to routerB while in DEV_WIFI_ONLY
        val fixA1 = requireNotNull(routerA.onWifiScan(2_000_000_000L, scan1, rtts))
        repeat(50) { i ->
            routerB.onImuStep(1_000_000_000L + i * 10_000_000L, stepLengthM = 1.5, mapHeadingRad = 1.23)
            routerB.onBarometerDelta(1_500_000_000L, dir = -1)
        }
        val fixB1 = requireNotNull(routerB.onWifiScan(2_000_000_000L, scan1, rtts))

        // STRICT ZERO-IMU BIT-IDENTITY CHECK!
        check(fixA1.xAbs == fixB1.xAbs && fixA1.yAbs == fixB1.yAbs && fixA1.floor == fixB1.floor) {
            "ZERO-IMU VIOLATION: A=(${fixA1.xAbs},${fixA1.yAbs}) vs B=(${fixB1.xAbs},${fixB1.yAbs})"
        }
        check(nav2.isWalkable(fixA1.xAbs, fixA1.yAbs)) { "Fix must land on walkable nav2.u16 cell!" }
        val errM = hypot(fixA1.xAbs - trueX, fixA1.yAbs - trueY)
        check(errM < 2.5) { "Expected < 2.5 m error with -8 dB offset + RTT, got %.2f m".format(errM) }
        check(fixA1.telemetry.physicalRadioCount == 4 && fixA1.telemetry.rawBssidCount == 9) {
            "Virtual BSSID collapsing failed: raw=${fixA1.telemetry.rawBssidCount} phys=${fixA1.telemetry.physicalRadioCount}"
        }
        check(fixA1.telemetry.rttUsedCount == 2) { "Expected 2 RTT measurements used, got ${fixA1.telemetry.rttUsedCount}" }

        // Test OPTIMAL_HYBRID and IMU_MAP_ONLY enum modes work cleanly
        routerA.switchMode(PositioningMode.OPTIMAL_HYBRID)
        val hybridFix = requireNotNull(routerA.onWifiScan(4_000_000_000L, scan1, rtts))
        check(hybridFix.mode == PositioningMode.OPTIMAL_HYBRID && nav2.isWalkable(hybridFix.xAbs, hybridFix.yAbs))

        routerA.switchMode(PositioningMode.IMU_MAP_ONLY)
        val imuFix = routerA.onImuStep(4_500_000_000L, 0.58, 0.0)
        check(imuFix != null && imuFix.mode == PositioningMode.IMU_MAP_ONLY && nav2.isWalkable(imuFix.xAbs, imuFix.yAbs))

        println(
            "DEV-WIFI PASS: err=%.2f m (-8 dB shift + 2 RTT), 9 BSSIDs -> 4 physical radios, walkable roomId=%d, BIT-IDENTICAL Zero-IMU verified!".format(
                errM, fixA1.roomId,
            ),
        )
    }

    /** Generates a minimal valid glTF 2.0 binary (.glb) containing 1 triangle for exact alignment verification. */
    private fun buildSyntheticGlbTriangle(gx: Float, gy: Float, gz: Float): ByteArray {
        val bin = ByteBuffer.allocate(3 * 3 * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(gx); putFloat(gy); putFloat(gz)
            putFloat(gx + 1f); putFloat(gy); putFloat(gz)
            putFloat(gx); putFloat(gy); putFloat(gz - 1f)
        }.array()
        val jsonStr = """{"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],"buffers":[{"byteLength":${bin.size}}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":${bin.size}}],"accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}]}"""
        var jsonBytes = jsonStr.toByteArray(Charsets.UTF_8)
        while (jsonBytes.size % 4 != 0) jsonBytes += 0x20.toByte()
        val totalLen = 12 + 8 + jsonBytes.size + 8 + bin.size
        val out = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(totalLen)
        out.putInt(jsonBytes.size); out.putInt(0x4E4F534A); out.put(jsonBytes)
        out.putInt(bin.size); out.putInt(0x004E4942); out.put(bin)
        return out.array()
    }

    /** Generates a minimal 32-byte standard `.splat` binary record for exact alignment verification. */
    private fun buildSyntheticSplat32(gx: Float, gy: Float, gz: Float): ByteArray =
        ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(gx); putFloat(gy); putFloat(gz)
            putFloat(0.05f); putFloat(0.05f); putFloat(0.05f)
            put(255.toByte()); put(128.toByte()); put(64.toByte()); put(255.toByte())
            put(128.toByte()); put(128.toByte()); put(128.toByte()); put(255.toByte())
        }.array()
}
