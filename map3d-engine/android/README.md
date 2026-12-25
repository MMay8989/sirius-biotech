# Sirius.Biotech 2027 — Android Programmatic 3D Floor-2 Engine & Dev Wi-Fi-Only Locator

Self-contained, zero-dependency drop-in Kotlin module (`com.gmcnav.navi.map3d`) for **Научно-технологический университет «Сириус», Floor 2 (`elev = 5.25 m`)**.

## Included Components

| File | Responsibility |
|---|---|
| [`Floor2Mesh3DBuilder.kt`](src/main/kotlin/com/gmcnav/navi/map3d/Floor2Mesh3DBuilder.kt) | Parses sanitized `floor2.bin` (`room_xy/room_idx/room_rgb`, `wall_xy/wall_idx`, `door_xy`, `stair_xy`, `furn_xy`) + `places.json` (+ optional `event-map.json`) and programmatically extrudes: Floor-2 metric slab (`z = -0.30..0.00 m`), outer plinth (`-0.35..-0.02 m`, never burying corridors), 5 pale-mint service islands (`3.6 m` + `1.10 m` analytical AO skirt), welded architectural walls (`3.8 m`, `11,107` verts, `11,181` boundary edges, `0` non-manifold), 9 carved NW conference doorway portals, translucent teal Biotech halls (`4.2 m` Fresnel glass + `2.4 m` mullions), **Зал «Атом» 12-tier stepped amphitheater** (`0.25..3.00 m` + curved seats & radial aisles from `furn_xy`), 23 U-shaped open-front exhibition booths 9–31 (`2.8 m`), 3 twin-bank sloped 3D escalators (`-2.80..0.00 m` + animated UP/DOWN chevrons), elevated glowing 3D route ribbon (`z = 0.35 m`), and 3D red Admin Closure barriers (circle & polygon). Includes native binary **glTF 2.0 (`.glb`)** and quantized **3D Gaussian Splat (`.splat` / `.spz`)** loaders aligned to exact `Floor2LocalMetric (lx, ly, lz)` via proper $\mathbf{M}_{Y\to Z}$ ($\det = +1$). |
| [`Map3DGLRenderer.kt`](src/main/kotlin/com/gmcnav/navi/map3d/Map3DGLRenderer.kt) | OpenGL ES 3.0 `GLSurfaceView.Renderer` + `Map3DGLSurfaceView` + pure-Kotlin `Camera3DController`: 9 GLSL ES 3.00 shader programs, smooth analytic-spring 2D (`pitch = 0°`, `< 0.05 px` parity with `Viewport.toScreen()`) ↔ 3D (`pitch = 52°`) transition, orbit yaw, pinch zoom, 2-finger vertical tilt, pan + fling inertia, compass north reset, directional + hemisphere lighting with crisp top rim shading & `mv/navigator` studio gradient, 3D billboard POI badge atlas with tethers, pulsing destination beacon, and 4-pass occlusion + X-ray ghost route compositing. |
| [`DevWifiOnlyLocator.kt`](src/main/kotlin/com/gmcnav/navi/map3d/DevWifiOnlyLocator.kt) | Exact **Dev Mode Wi-Fi-Only positioning** (physical-radio virtual-BSSID median collapsing + Day-0 differential RSSI & online `Δ_dev` + WKNN + Censored Huber-Gaussian DFS-calibrated likelihood + optional `aps.json` wall-raycast log-distance + optional 802.11mc/az RTT asymmetric NLOS range rings + 1.2 m `nav2.u16` geodesic walkable HMM + RF-stationarity scan stacking + same-room walkable fine snap, **ZERO IMU corruption!**) + `PositioningMode` enum (`DEV_WIFI_ONLY`, `OPTIMAL_HYBRID`, `IMU_MAP_ONLY`) + `PositioningModeRouter` + `AndroidDevWifiSource`. |

---

## 10-Line Drop-In Integration Snippet into `composeApp`

Copy the 3 `.kt` files into `composeApp/src/androidMain/kotlin/com/gmcnav/navi/map3d/` (zero Gradle dependency changes needed!) or include `:map3d-engine:android`, then plug into your map host:

```kotlin
// 1. Build 3D Floor-2 scene off UI thread & bind to Map3DGLSurfaceView
val scene = Floor2Mesh3DBuilder.buildScene(assets.open("map/floor2.bin").readBytes(), assets.open("map/places.json").bufferedReader().readText())
val map3d = Map3DGLSurfaceView(context).apply { setScene(scene, fitCamera = true) }
btn2d3d.setOnClickListener { map3d.toggle2D3D() }
btnCompass.setOnClickListener { map3d.resetCompassNorth() }

// 2. Push live route & /api/v1/map/config Admin Closures into 3D overlays
map3d.setRoute(Route3DState(activeLegs = route.legs.map { RouteLeg3D.fromPlanAbsolute(it.floor, it.xs, it.ys, it.ss) }, progressM = progress.toFloat(), goalLocal = floatArrayOf((goal.x - 200.0).toFloat(), (goal.y - 110.0).toFloat())))
map3d.setClosures(adminClosuresJson.map { AdminClosure3D.fromConfigJson(it) })

// 3. Plug Exact Dev Mode Wi-Fi-Only positioning (ZERO IMU corruption!) into live user marker
val nav2 = NavGrid2D.fromAssets(2, assets.open("map/nav2.u16").readBytes(), assets.open("map/places.json").bufferedReader().readText())
val locator = DevWifiOnlyLocator(mapOf(2 to nav2)).apply { loadPackedWifiJson(assets.open("radio/wifi.json").bufferedReader().readText()) }
val router = PositioningModeRouter(locator, mapOf(2 to nav2), mode = PositioningMode.DEV_WIFI_ONLY)
AndroidDevWifiSource(context, posHandler) { t, aps, rtts -> router.onWifiScan(t, aps, rtts)?.let { fix -> map3d.setUserPose(UserPose3D(fix.lx, fix.ly, fix.headingRad.toFloat(), fix.accRadius68M.toFloat())) } }.start()
```

### Optional S24 Ultra `.glb` / `.splat` / `.spz` Photogrammetry Drop-In (Zero Drift)

```kotlin
val glb = Floor2Mesh3DBuilder.loadGlbOverlay(glbBytes, chunkId = "gallery_booths_9_31")
val splats = Floor2Mesh3DBuilder.loadSplatOverlay(spzBytes, chunkId = "atom_amphitheater")
map3d.queueEvent { map3d.renderer3D.setS24PhotoOverlays(listOf(glb), listOf(splats)); map3d.renderer3D.photo3DEnabled = true }
```

All `.glb` and `.splat`/`.spz` vertices/means and normals/rotations are transformed via canonical $\mathbf{M}_{Y \to Z}$ (`lx = gx, ly = -gz, lz = gy`, $\det = +1$), sharing the exact same `(lx, ly, lz)` GPU origin `(0, 0, 0)` as `floor2.bin` (`< 0.02 mm` float32 precision across Floor 2).

## Coordinate & Mode Contracts

- **Canonical Frame:** `Floor2LocalMetric` Right-Handed Z-Up (`planAbs = local + (200.0, 110.0)`, `elev = 5.25 m`, `northRot = +1.584349 rad`).
- **2D ↔ 3D Zero-Jump Parity:** `Camera3DController` switches seamlessly from exact orthographic (`pitch < 0.2°`, `< 0.05 px` vs `Viewport.toScreen()`) to scale-invariant perspective (`D = H / (2 * scale * tan(fovY/2))`).
- **Zero-IMU Guarantee:** Calling `router.onImuStep(...)` or `router.onBarometerDelta(...)` while `router.mode == PositioningMode.DEV_WIFI_ONLY` is a strict no-op — position is computed 100% from Wi-Fi + optional 802.11mc RTT + `nav2.u16`.
