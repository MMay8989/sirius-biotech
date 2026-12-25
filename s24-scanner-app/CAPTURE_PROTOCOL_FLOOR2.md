# Sirius.Biotech 2027 — Floor-2 Single-Walk Capture Protocol (Galaxy S24 Ultra)

> **Target Device:** Samsung Galaxy S24 Ultra (`SM-S928B` / ADB serial `R5CX52CWN0K`, Snapdragon 8 Gen 3, 12 GB RAM, UFS 4.0)  
> **Scanner App:** `ru.siriusbiotech.scanner` (`s24-scanner-app`, v`1.0.0-s24u`, ARCore 1.47 + Camera2 Ultra-Wide Burst + 200 Hz IMU/Mag/Baro + Wi-Fi/RTT Co-Logger)  
> **Target Venue:** НТУ «Сириус» · **Floor 2 (`elev = 5.25 m`, `bbox = [-147.5, -80.3] .. [162.4, 204.4]` m)**  
> **Single-Walk Budget:** **`1,462 m` verified walkable path on `nav2.u16` → `22–25 minutes` total** (ONE continuous walk capturing **3DGS/2DGS Visual + ARCore Raw Depth + 200 Hz IMU + 100 Hz Magnetometer + 25 Hz Barometer + 20 scans/min Wi-Fi RSSI/RTT**)  
> **Expected Output Size:** `~1.2–1.7 GB` (`~2,600–3,200` RGB+Depth keyframes, `~40–60` full-res 12 MP Ultra-Wide 13 mm Hero Burst stills, `~300k` IMU/Mag/Baro JSONL entries, `~450–500` unthrottled Wi-Fi sweeps, `16` Floor-2 metric anchors, ready-to-train `colmap/sparse/0/` + `transforms.json`)

---

## 1. Mission Overview — Why ONE Single Walk Captures Everything

This protocol is engineered so a single operator holding the Samsung Galaxy S24 Ultra walks **all public Floor-2 spaces once in 22–25 minutes** and walks out with a complete, time-synchronized multi-modal dataset (`CLOCK_BOOTTIME` nanosecond clock shared across ARCore, Camera2, IMU, Magnetometer, Barometer, and Wi-Fi) that simultaneously feeds **three downstream pipelines**:

| Downstream Consumer | Captured Modality in This Single Walk | Target Accuracy / Deliverable |
| :--- | :--- | :--- |
| **1. Photoreal 3D Floor-2 (`map3d-engine` + Colab A100)** | ARCore Wide 23 mm RGB (`1920×1080`, fixed focus) + 16-bit ARCore Raw Depth + 8-bit Confidence + 4 Camera2 **Ultra-Wide 13 mm (`120°`, OIS OFF, EIS OFF)** Hero Bursts (`Атриум`, `Ряды стендов`, `Пленарный`, `Зал «Атом»`) + 16 metric Floor-2 anchors | `< 5 cm` metric registration to `floor2.bin`; `7–11 MB` baked `floor2_arch.glb` + 4 lazy `hero_*.spz` (`1.5–3.5 MB` each) at locked **60 FPS** on Android GLES3 & iOS Metal |
| **2. Android Wi-Fi & Hybrid Positioning (`indoor-nav-nextgen`)** | Unthrottled `WCN7851` tri-band Wi-Fi RSSI sweeps (`3.0 s` trigger cadence in `SensorWifiCoLogger.kt`, ~87 fresh APs/scan) + `802.11mc` RTT responder ranges (`wifi_scans.jsonl`) + 3 s stationary mark windows at all 16 anchors | `< 2.5 m` median / `< 5.0 m` p95 in `OPTIMAL_HYBRID` & pure `DEV_WIFI_ONLY` modes |
| **3. iOS Zero-Wi-Fi 30-Minute Positioning (`mag2.bin` + NIO)** | `STMicro LSM6DSV` 200 Hz cal+uncal Accel/Gyro + `QTI Game Rotation Vector` (100 Hz 6-axis, **no mag yaw**) + `AKM AK09918` 100 Hz cal+uncal Magnetometer `(B_v, B_h)` + `STMicro LPS22DF` 25 Hz Barometer (`imu_mag_baro.jsonl`) + 3 s ZARU stops | High-density `0.60 m` geomagnetic anomaly field `mag2.bin` (`914 KiB`) + real Floor-2 NIO/ZARU validation traces (`< 2.5 m` median with **zero Wi-Fi**) |

---

## 2. Pre-Flight Checklist (5 Minutes Before Walking)

Complete **every** item below before tapping **Start Session**. Skipping even one (especially *Wi-Fi scan throttling* or *removing magnetic mounts*) degrades an entire modality.

### 2.1 Mandatory S24 Ultra System Settings (`SM-S928B`)

| # | Setting on Galaxy S24 Ultra | Required Value | Why It Is Mandatory |
| :-: | :--- | :--- | :--- |
| **1** | **Developer Options → Wi-Fi scan throttling** *(«Ограничение запросов на сканирование Wi-Fi»)* | **OFF (Disabled)** | Android caps stock apps to **4 scans / 2 min** (`~15–30 s` gaps = ~30 m blind zones!). Disabling it unlocks `SensorWifiCoLogger`'s **`3.0 s` continuous cadence (~20 scans/min, ~3 m spacing)**. `s24-scanner-app` shows an **amber warning badge** if this is still ON. |
| **2** | **Airplane Mode → then Wi-Fi ON** *(Cellular 5G OFF, Bluetooth OFF, Wi-Fi ON)* | **5G OFF · BT OFF · Wi-Fi ON** | Cutting 5G + Bluetooth saves **`~1.2 W` SoC heat** (keeping skin temp `< 42°C` across 25 min) while leaving tri-band `WCN7851` Wi-Fi scanning & `802.11mc` RTT 100% active. |
| **3** | **Wi-Fi Network Association** | **NOT connected to any SSID** *(Turn OFF Auto-Reconnect on `Sirius`, `Eduroam`, etc.)* | Being associated to an AP triggers background roaming and channel-dwell aborts (`EXTRA_RESULTS_UPDATED=false`), cutting scan rate in half (`~4 s` vs `~2 s`). |
| **4** | **Location Services** | **ON (High Accuracy)** | Mandatory on Android 14/15 for `WifiManager.scanResults` BSSID readout and `WifiRttManager` ranging. |
| **5** | **App Permissions (`ru.siriusbiotech.scanner`)** | Allow **Camera**, **Precise Location**, **Nearby Wi-Fi Devices** | `HIGH_SAMPLING_RATE_SENSORS` (200 Hz IMU) is granted automatically at install; raw IMU/Mag/Baro need zero runtime prompts. |
| **6** | **Display & Power** | **60 Hz refresh**, **30–35% brightness**, **Do Not Disturb ON**, Battery **`≥ 75%`**, Free UFS storage **`≥ 5 GB`** | Prevents notification banners, screen-dim interruptions, and thermal throttling; expected battery burn is **`~18–22%`**. |
| **7** | **Clean Rear Lenses** | Wipe **Main Wide (1×)** AND **Ultra-Wide (0.6×)** with microfiber cloth | Fingerprints on the `f/1.7` Wide or `f/2.2` Ultra-Wide create blooming halos under Sirius overhead LED strips that produce hazy 3DGS floaters. |

### 2.2 CRITICAL Hardware Rule — ZERO Magnets Near the S24 Ultra!

> **WARNING — MAGNETOMETER PROTECTION (`AK09918`):**  
> Sirius University's Earth geomagnetic baseline is **`49.0 µT`** (`B_v ≈ 43.1 µT`, `B_h ≈ 23.4 µT`). A MagSafe case, magnetic car-mount plate, or brushless motorized gimbal clamp places permanent neodymium magnets 5–15 mm from the `AK09918` Hall sensor, injecting **`±60 to ±300 µT`** of rigid distortion and **destroying `mag2.bin` for iOS navigation**.
>
> - **DO USE:** Bare phone (or thin non-magnetic TPU case) held in a **plastic/carbon mechanical tripod handle** or **two-hand chest cradle**.
> - **DO NOT USE:** MagSafe rings, magnetic quick-release plates, magnetic phone mounts, or a metal lanyard clip touching the rear glass.
> - **GRIP BAROMETER RULE (`LPS22DF`):** S24 Ultra has an IP68-sealed chassis; squeezing the sides hard compresses internal air and injects **`+4 to +15 hPa` (`-35 to -130 m`)** false pressure spikes. Hold firmly by the non-magnetic handle or light two-finger edge grip — **never squeeze the back glass**.

### 2.3 Optional Physical Metric Control (AprilTag `36h11`, Recommended for `< 4 cm` RMSE)

For routine scans, tapping the 16 anchors in `Floor2Aligner` achieves `~10–25 cm` live alignment (subsequently refined to `< 5 cm` offline by `GLOMAP` + `floor2.bin` wall planes). For maximum photogrammetric precision, tape **8–16 printed matte-paper AprilTag `36h11` targets (`30×30 cm`, non-glossy paper)** at floor/waist height on the exact jamb corners listed in Section 5 (`A01`–`A16`) before walking, and remove them after the scan.

---

## 3. Camera Handling, Tilt, Pacing & Lighting Rules

### 3.1 Hold Height, Camera Pitch & Yaw Mechanics

1. **Exact Hold Height — `1.45 m` (Chest / Collarbone Level):**
   - `Floor2Aligner.kt` defaults to **`cameraHeightM = 1.45 m`** so that tapping anchors pins the finished Floor-2 floor slab accurately to **`lz = 0.00 m`**.
   - Keep the phone upright (**portrait orientation**, matching `android:screenOrientation="portrait"` in `AndroidManifest.xml`) at consistent chest-to-chin height (`~1.40–1.50 m`) throughout the walk. Do **not** switch between portrait and landscape mid-session.
2. **Dual-Pitch Tilt Strategy (Defeating Glossy Floor Glare + Capturing High Ceilings):**
   - **Standard / Outbound Lanes (`-10°` downward pitch):** Tilt the top of the phone forward **`8°–12°` below horizontal**. This captures the walkable floor texture (vital for ARCore feature tracking and metric plane fitting), lower wall baseboards, and full booth fronts (`z = 0..2.8 m`), while avoiding the shallow `0°–5°` grazing Fresnel angle where Sirius's polished epoxy/stone tiles turn into mirrors.
   - **Return / Open-Atrium / Hall-Signage Lanes (`+8° to +10°` upward pitch):** Tilt slightly upward **`8°–10°` above horizontal** on return legs, the Curved South Atrium gallery, and hall facades (`Зал пленарных заседаний`, `Зал «Атом»`, `1–8` overhead hall signs) to capture hanging signage, glass transoms, and soffit geometry.
3. **30°–45° Oblique "Crab-Look" in Corridors & Booth Aisles:**
   - Pure straight-ahead walking down a corridor creates degenerate forward epipolar motion (poor ARCore Depth-from-Motion stereo baseline!).
   - Angle the camera **`30°–40°` toward the wall/booth row you are scanning** while walking parallel to the corridor (`2.5–4.0 m` standoff distance). When walking back along the opposite side of the same aisle, angle `30°–40°` toward the opposite wall.
4. **Walking Speed & Corner Discipline (Keeping `ArCoreDepthScanner` Blur Gate Green):**
   - **Target Speed:** Smooth, steady **`0.95–1.05 m/s`** (~1.6 steps/sec, gentle museum-walk pace).
   - **Adaptive Keyframe Cadence:** `ArCoreDepthScanner.kt` automatically saves sharp RGB+Depth16 keyframes every **`0.45 m` translation OR `12°` rotation** (tightened to **`0.25 m / 8°`** whenever you toggle **`Dense Hero Baseline`** ON!) and paints live **`0.75 m` green coverage cells** onto your Floor-2 map overlay.
   - **NEVER spin in place on one heel!** `ArCoreDepthScanner` rejects frames whenever instantaneous gyro rate exceeds **`0.45 rad/s` (`~25.8°/s`)** (`GYRO_BLUR_LIMIT_RAD_S`). Keep all turns comfortably below **`18–20°/s` (`0.35 rad/s`)** so the blur indicator stays off!
   - Around every corner, doorway, or booth-row end, walk a **wide `1.5–2.0 m` smooth arc**, turning your body smoothly (~4–5 seconds for a 90° turn, ~8–10 seconds for a 180° U-turn).
5. **Doorway Peeks (Halls 1, 3, 4, 6, 7, 8, Укрытие, Library):**
   - At each open hall doorway (`doorId 9001–9009`), step **`2.0–2.5 m` inside the threshold** along a smooth curved arc, sweep slowly **`±40°`** across the hall interior (5–6 seconds), then arc smoothly back into the corridor without backing up blindly.

### 3.2 Lighting, Glass & Crowd Playbook (Sirius University Floor 2)

| Venue Challenge | Concrete Field Countermeasure |
| :--- | :--- |
| **Optimal Time Window** | Capture during **`06:30–08:30` (pre-opening)** or **`19:30–21:30` (post-sessions)** with **100% full summit overhead LED lighting turned ON**. Avoid noon sun shafts slicing across the curved South Atrium glass. |
| **Glossy Epoxy / Stone Floors** | Keep camera pitch at **`-10°`** (never `-45°` straight down at reflections). Keep `3–5 m` standoff from bright overhead light reflections on the floor. Optional: clip a **non-magnetic plastic CPL filter** over the camera bar rotated to suppress floor glare (`~60–80%` reduction). |
| **Glass Atrium Railings & Glass Hall Partitions** | Walk at a **`30°–45°` oblique angle** (never perpendicular `90°` straight into glass where your own reflection dominates the frame!). Keep `≥ 2.5 m` distance from transparent balustrades so solid architectural columns and floor mullions remain in view for ARCore tracking. |
| **Bright Backlit Booth Headers & LED Screens** | Do not walk within `< 1.5 m` of glowing LED walls (causes AE pumping). During Camera2 Ultra-Wide Hero Bursts, the app locks fast shutter **`≤ 1/250 s`** (`ISO 100–1600`, `-0.3 EV`) to preserve booth typography without blowing highlights. |
| **Walking Staff / Builders / Cleaning Carts** | **Do NOT freeze, duck, or whip the camera away** if someone walks past! Maintain smooth forward pace and orientation — offline **YOLO11-Seg + WildGaussians** automatically mask transient people cleanly, whereas jerky camera dodges break ARCore VIO. |
| **Blank White Drywall (NW Foyers `1019`/`1031`, WC Corridors)** | Always keep **floor seams, doorway frames, baseboards, ceiling grids, or hall signs** inside at least 40% of the frame. Never fill 100% of the viewfinder with an untextured white wall (triggers ARCore tracking loss). |

### 3.3 How to Execute the 4 Built-In Ultra-Wide Hero Bursts (`MultiCameraCaptureHelper`)

`s24-scanner-app` exposes **4 Hero Zones** (`HeroZone` enum) using **`ULTRA_WIDE_13MM` (`120° FOV`, Sony IMX564 — full 4:3 ~12 MP JPEG Q95, OIS OFF, EIS OFF, `0.40 diopters` ~`2.5 m` hyperfocal lock, `-1` EV compensation)**. Because ARCore holds exclusive Camera2 ownership while active, each Hero Burst tap automatically **pauses ARCore → shoots a 5-frame rapid burst (`350 ms` interval, ~2–3 s) into `hero_bursts/<zone>_uw_13mm/` → resumes ARCore**.

- **Trigger 2–3 Hero Burst taps (`10–15` stills, shifting 2–3 steps sideways between taps, ~15–20 s total per zone) at these exact 4 spots during the walk (optionally toggle `Dense Hero Baseline = 0.25 m / 8°` while walking past each landmark):**
  1. **`BOOTH_ROWS` (`Ряды стендов`)** — Mid-aisle between Booths `14–16` & `20–23` (3 burst taps stepping 2 m north between each, angled slightly left/center/right across both facades floor-to-ceiling).
  2. **`PLENARY` (`Пленарный`)** — Centered `8–10 m` south of `Зал пленарных заседаний` grand portal (3 burst taps from left, center, and right of the portal).
  3. **`ATOM` (`Зал «Атом»`)** — 2 burst taps facing the iconic semicircular western outer facade of `Зал «Атом»` + 2 burst taps from the upper amphitheater rim overlooking all 12 stepped tiers.
  4. **`ATRIUM` (`Атриум`)** — 3 burst taps at the South Atrium overlook (`Фотозона · Атриум`) sweeping the curved gallery soffit, glass balustrade, and escalator arch.
- **Mandatory Resume Check:** After each burst closes, hold still for **`1.5 seconds`** until the HUD badge returns to **`ARCore TRACKING` (green)** before walking again!

---

## 4. Exact Step-by-Step Floor-2 Scanning Route (`1,462 m` · `22–25 Minutes`)

All coordinates below are in canonical **`Floor2LocalMetric (lx, ly)`** metres (matching `floor2.bin`, `meta.json`, `event-map.json`, and `Floor2MapStore.kt`; absolute plan coordinates are `(lx + 200, ly + 110)`). Every distance is verified via 8-connected A* directly on `nav2.u16`.

### 4.1 Route Topology & 5 Interlocking Loop Closures

```mermaid
flowchart LR
    START["A01 START: Вход № 1 (-52.0, 2.7)<br/>0:00 · 5s Fig-8 Mag + 5s ZARU"] --> Z1["ZONE 1: South Wing & Hall 2 «Зима»<br/>Wardrobe -> Hall 2 -> Coffee Break<br/>131 m · 0:00–2:30"]
    Z1 --> Z2["ZONE 2: Exhibition Gallery (Booths 9–31)<br/>West 31..20 -> A04 Photozone 2 -> East 17..10<br/>-> Booth 9/18/19 -> WC-2 -> A06 Esc-3<br/>335 m · 2:30–8:15 · [HERO: BOOTH_ROWS]"]
    Z2 --> Z3["ZONE 3: Consultations & NW Wing (Halls 1,3,4,6,7,8)<br/>Consultations -> Photozone 1 -> Door 9009<br/>-> 1,7,6,8,4,3 -> Укрытие 9007/9008 -> WC-1<br/>339 m · 8:15–13:45 · LOOP CLOSURE #1 @ A06"]
    Z3 --> Z4["ZONE 4: North Wing<br/>Hall 5 «Вектор» -> Plenary Portal -> Partnering<br/>211 m · 13:45–17:30 · [HERO: PLENARY]"]
    Z4 --> Z5["ZONE 5: East Wing<br/>Библиотека -> Зал «Атом» Facade & Tiers<br/>-> WC-3 -> Info-2<br/>218 m · 17:30–21:15 · [HERO: ATOM]"]
    Z5 --> Z6["ZONE 6: Curved South Atrium Gallery<br/>A16 Вход № 2 -> East-to-West Arc (Apex 4.8m)<br/>-> LOOP #2 @ A04 Photozone 2 [HERO: ATRIUM]<br/>-> Info-1 -> MASTER LOOP CLOSURE #3 @ A01<br/>229 m · 21:15–24:30"]
    Z6 -. "Exact Start Tile & Heading" .-> START
```

### 4.2 Pre-Start Calibration Ritual (`-0:15` to `0:00` at `A01 Вход № 1`)

1. Stand at the top arrival landing of **`Вход № 1` Escalator (`lx = -51.95, ly = 2.65`)**, `~2.5 m` away from the metallic escalator comb plate (minimizes local magnetic anomaly), facing South-West toward Hall 2 «Зима».
2. Open **`S24 Scanner` (`ru.siriusbiotech.scanner`)**. Confirm on the live Hardware Probe bar:
   - `ARCore: TRACKING` (green) & `Raw Depth: ACTIVE` (`Config.DepthMode.AUTOMATIC` + 16-bit Raw Depth)
   - **`Fixed Focus: ON`** (`focusModeFixed = true` — locks focal length `(fx, fy)` to prevent focus breathing!)
   - `IMU: 200 Hz` · `Mag: 100 Hz` (`|B|` near `40–60 µT`) · `Baro: 25 Hz`
   - `Wi-Fi Throttle: OFF` (green; ~60–120 APs detected)
   - Alignment Mode: **`SE2_RIGID`** (default)
3. Perform one slow **5-second figure-8 wrist rotation** (calibrates Android `AK09918` hard-iron bias cleanly).
4. Tap **`START RECORDING`**, then hold the phone **completely motionless at `1.45 m` chest height for 5.0 seconds** (locks initial **ZARU** gyro-bias estimate to `< 0.1°/min` and accumulates 2 clean Wi-Fi start sweeps).
5. Tap Quick Anchor **`«Вход № 1»`** (`A01`). Begin walking smoothly!

---

### 4.3 Minute-by-Minute Turn-by-Turn Walking Script (6 Zones)

#### ZONE 1 — South Wing & 2. Зал «Зима» (`0:00 – 2:30` · `130.7 m`)
*Goal: Anchor the SW extremity of Floor 2 (`ly = -64 m`), capture Hall 2 «Зима», Wardrobe, and Coffee-Break zone.*

1. **`0:00 → 1:30` (`99.2 m`) — Walk South-West from `Вход № 1` down the west edge of the South Atrium toward `Гардероб` (`-72.05, -51.95`):**
   - **Pitch:** `-10°`, angled `30°` right (toward outer glass/gallery perimeter).
   - Pass just west of the Escalator 1 shaft; keep steady `1.0 m/s` pace.
2. **`1:30 → 2:00` (`12.9 m`) — `Гардероб` → `2. Зал «Зима»` (`-74.15, -60.05`, `rid=1579`):**
   - Step smoothly through the Hall 2 entrance (`3–5 m` inside), execute a wide `2 m` radius gentle semicircle (`+5°` pitch to capture the hall interior & signage), pause **3 s** near the Hall 2 anchor zone and tap Quick Anchor **`«2. Зал «Зима»»`** (`A02`).
3. **`2:00 → 2:30` (`18.6 m`) — Exit past `Кофе-брейк` (`-80.45, -50.45`):**
   - Pitch `-10°`, arc northward into the wide West Exhibition Promenade approaching Booth `31`.

---

#### ZONE 2 — Main Exhibition Gallery: ALL Booths 9–31 & WC-2 (`2:30 – 8:15` · `334.9 m` + `30 s` Hero Burst)
*Goal: Bidirectional double-sided parallax across every single exhibitor booth (`9–31`), `Фотозона · Атриум`, and `WC-2`, terminating at `Эскалатор · Постеры` (`A06`).*

1. **`2:30 → 3:05` (`37.2 m`) — Approach South End of Booth Row (`31. Информац. партнер`, `-83.45, -14.45`):**
   - Pause **3 s** facing Booth `31` front opening, tap Anchor **`«Стенд 31»`** (`A03`). *(Aligner now solves `SE2_RIGID` with 3 well-spaced anchors — verify live **`RMS < 45 cm`** on HUD!)*
2. **`3:05 → 4:10` (`62.6 m`) — Walk North along the West Booth Row: Booths `31 → 30 → 29 → 28 → 27 → 26 → 25 → 24 → 23 → 22 → 21 → 20`:**
   - **Standoff:** Walk `3.5–4.0 m` east of the booth fronts (`lx ≈ -78.6`).
   - **Angle:** Pitch **`-8°`**, crab-angled **`35°` LEFT** so every booth fascia (`z = 2.45..2.80 m`) and counter enters frame from multiple angles.
   - At **`20. Биолайн`** (`-78.65, 46.15`), pause **3 s** and tap Quick Anchor **`«Стенд 20»`** (`A03b`).
3. **`4:10 → 4:45` (`34.9 m`) — Arc East to `Фотозона · Атриум` (`-46.25, 40.15`):**
   - Pitch `+5°` to capture the wide atrium opening where the Curved South Gallery meets the Exhibition Gallery.
   - Pause **3 s** and tap Anchor **`«Фотозона · Атриум»`** (`A04` — this exact spot becomes **Loop Closure #2** at minute `22:45`!).
4. **`4:45 → 5:50` (`49.4 m` + `30 s` Hero Burst) — Loop back to `17. Артбиолент` (`-68.45, 47.95`) and walk North along the East Booth Row (`17 → 16 → 15 → 14 → 13 → 12 → 11 → 10`):**
   - **Standoff:** Walk down the center aisle (`lx ≈ -68.5`), pitch **`-8°`**, angled **`35°` RIGHT** toward Booths `17..10`.
   - **HERO BURST #1 (`BOOTH_ROWS`):** Mid-aisle between Booths `14` (`Озон / Мабскейл`) and `12` (`ДИАЭМ`), trigger **`Hero → Ряды стендов` (`Ultra-Wide 13mm`)** for **25–30 s**, walking slowly 8 m north while sweeping gently left/right across both rows (`10–17` & `18–19`). Wait `1.5 s` for green `ARCore TRACKING`.
5. **`5:50 → 6:45` (`39.3 m`) — Booth `9. ТД ХИММЕД` (`-71.45, 89.05`) → Loop South past `18. АстраЗенека` & `19. Генериум` (`-76.55, 70.15`):**
   - At Booth `9` south face, pause **3 s** and tap Quick Anchor **`«Стенд 9»`** (`A05`).
   - Curve smoothly west and south along the east fronts of the two large island booths **`18. АстраЗенека`** (`-79.25, 80.35`) and **`19. Генериум`** (`-83.15, 70.15`) at `35°` right angle, capturing their full 4.6 m facades (this closes a tight **Exhibition Figure-8 Loop** with the Booth `10–17` aisle!).
6. **`6:45 → 8:15` (`111.4 m`) — Sweep East into `WC-2` Corridor (`rid=1313`, `-49.25, 95.95`) → Walk North-West to `Постерная сессия` & `Эскалатор · Постеры` (`-75.95, 121.75`):**
   - Peek 4 m into the `WC-2` corridor entrance (do not enter restrooms), arc smoothly back north-west across `Постерная сессия` (`-78.05, 113.95`, pitch `+6°` to capture poster boards).
   - At the arrival landing of **`Эскалатор · Постеры`** (`-75.95, 121.75`), pause **3 s** and tap Anchor **`«Эскалатор · Постеры»`** (`A06` — this exact landing becomes **Loop Closure #1** at minute `13:45`!).

---

#### ZONE 3 — Consultations & NW Conference Corridor: Halls 1, 3, 4, 6, 7, 8 + Укрытие + WC-1 (`8:15 – 13:45` · `339.4 m`)
*Goal: Capture the entire NW Conference Wing including all 9 carved doorways (`doorId 9001–9009`), Укрытие, WC-1, and execute **Loop Closure #1** back onto `A06`.*

1. **`8:15 → 9:25` (`75.8 m`) — Walk West-South-West across the north edge of the service island to `Консультации по биопроцессам` (`-129.05, 96.55`):**
   - Pitch `-10°`, angled `30°` right toward the consultation desks (`[-132.3, 85..114]`).
2. **`9:25 → 10:15` (`60.6 m`) — Turn North along `Консультации` → pass `Фотозона · Север` (`-107.15, 126.55`) → Enter Grand Arch `doorId 9009` (`-118.25, 133.30`, width `4.5 m`):**
   - Pitch **`+8°`** approaching `doorId 9009` so the overhead conference-wing header sign is razor sharp.
   - Pause **3 s** centered in `doorId 9009` archway (anchor corridor entry into `rid=1019`).
3. **`10:15 → 11:25` (`61.3 m`) — Walk North up the West Side of NW Conference Foyer (`rid=1019`), peeking into Halls `1 → 7 → 6 → 8`:**
   - **Rule:** Keep `lx ≈ -124` (`2–3 m` from west wall), pitch **`-6°`** while walking, angled **`35°` LEFT**.
   - **`doorId 9001` (`-127.05, 137.05`) — `1. Зал «Мишень»`:** Step `2 m` inside doorway, smooth `±35°` pan (4 s), pause **3 s** at jamb and tap Quick Anchor **`«1. Зал «Мишень»»`** (`A07`).
   - **`doorId 9002` (`-127.05, 151.35`) — `7. Зал «Динамика»`:** Step `2 m` inside doorway, smooth `±35°` pan (4 s).
   - **`doorId 9003` (`-123.45, 177.20`) — `6. Зал «Лиганд»`:** Step `2 m` inside doorway, smooth `±35°` pan (4 s).
   - **`doorId 9004` (`-123.40, 184.45`) — `8. Комната спикеров`:** Step `2 m` inside doorway, pause **3 s** at jamb and tap Anchor **`«8. Комната спикеров»`** (`A08` — pins the far-NW corner of Floor 2!).
4. **`11:25 → 12:35` (`71.6 m`) — Wide U-Arc at North End of `1019` → Walk South along East Wall, peeking into Halls `4 → 3` → Enter `Укрытие` (`doorId 9007`):**
   - Walk a smooth **`3 m` wide U-arc** (never spin!) across the north end of `rid=1019` (`ly ≈ 190`), switching camera pitch to **`+6°`** (captures north wall + overhead hall numbers) angled **`35°` LEFT** toward the east conference wall.
   - **`doorId 9006` (`-110.70, 186.85`) — `4. Зал «Геном»`:** Step `2 m` inside doorway, smooth `±35°` pan (4 s).
   - **`doorId 9005` (`-110.70, 168.55`) — `3. Зал «Молекула»`:** Step `2 m` inside doorway, smooth `±35°` pan (4 s).
   - **`doorId 9007` (`-110.70, 137.15`) → `Укрытие` (`rid=1251`) → exit via `doorId 9008` (`-100.90, 133.05`):** Walk directly through the purple-accented `Укрытие` chamber (`11.5 m`), pause **3 s** at south exit `doorId 9008`, and tap Anchor **`«Укрытие»`** (`A09`). *(If `Укрытие` doors are locked during setup, loop out via `doorId 9009` and walk east past `9008` along the north gallery wall!)*
5. **`12:35 → 13:45` (`58.5 m`) — Loop North-East into `WC-1` Corridor (`rid=1031`, `-86.15, 146.05`) → **LOOP CLOSURE #1** back to `A06 Эскалатор · Постеры` (`-75.95, 121.75`):**
   - Walk 12 m up the `rid=1031` corridor toward `Туалеты · Залы 1–8` (`-91.55, 158.05`) so both Wi-Fi and magnetic signatures in `1031` are captured, arc smoothly back south to `Эскалатор · Постеры` (`-75.95, 121.75`).
   - **LOOP CLOSURE #1:** Walk smoothly across the exact same `15 m` strip in front of `Эскалатор · Постеры` (matching your earlier `7:45` view for 4 seconds). **Do NOT re-tap `«Эскалатор · Постеры»`** (keeps the original anchor correspondence intact for `Floor2Aligner`!).

---

#### ZONE 4 — North Wing: 5. Зал «Вектор», Plenary Portal & Partnering (`13:45 – 17:30` · `210.6 m` + `25 s` Hero Burst)
*Goal: Capture Hall 5 «Вектор» foyers (`1248/1170`), `Зал пленарных заседаний` grand facade, and the entire 46 m `Партнеринг` B2B table zone.*

1. **`13:45 → 14:45` (`59.3 m`) — `Эскалатор · Постеры` → `5. Зал «Вектор»` (`-59.45, 149.95`, `rid=1248/1141/1170`):**
   - Enter west foyer `1248`, step `3 m` into `5. Зал «Вектор»` (`rid=1141`), sweep slowly `±40°` (`+6°` pitch), pause **3 s** and tap Anchor **`«5. Зал «Вектор»»`** (`A10`). Exit east through foyer `1170`.
2. **`14:45 → 16:30` (`93.7 m` + `25 s` Hero Burst) — Walk East into Plenary Foyer → `Зал пленарных заседаний` Grand Portal (`4.15, 145.15`, `rid=1055`):**
   - Approach the Plenary entrance at `+8°` pitch (captures high glass drum & plenary signage).
   - Pause **3 s** centered in front of the main Plenary doors and tap Quick Anchor **`«Зал пленарных заседаний»`** (`A11`).
   - **HERO BURST #2 (`PLENARY`):** Step back `8–10 m` into the Plenary foyer, trigger **`Hero → Пленарный` (`Ultra-Wide 13mm`)** for **25 s**, gliding smoothly left-to-right (`10 m` lateral arc) framing the entire Plenary facade + doorway. Wait `1.5 s` for green `ARCore TRACKING`.
   - *(Optional `+60 s` if Plenary Hall interior is open & lit: step 8 m inside the center aisle, sweep a slow 180° arc facing the stage, and walk back out.)*
3. **`16:30 → 17:30` (`57.6 m`) — Walk South-East to `Партнеринг` (`23.95, 125.05`) → East End (`47.95, 125.05`):**
   - Walk along the full 46 m `Партнеринг` B2B table strip (`x ∈ [1, 47]`), pitch **`-10°`**, angled `30°` right to capture all 20 partnering tables and adjacent gallery wall.
   - At midpoint (`23.95, 125.05`), pause **3 s** and tap Quick Anchor **`«Партнеринг»`** (`A12`).

---

#### ZONE 5 — East Wing: Библиотека, Зал «Атом» & WC-3 (`17:30 – 21:15` · `217.7 m` + `35 s` Hero Burst)
*Goal: Capture `Библиотека`, the iconic curved semicircular `Зал «Атом»` facade & stepped amphitheater, `WC-3` (`rid=1427`), and `Инфопункт · Библиотека`.*

1. **`17:30 → 18:20` (`46.0 m`) — `Партнеринг` East End → `Библиотека` (`82.45, 98.05`, `rid=1325`):**
   - Pitch `-8°` crossing the wide East Promenade; step into `Библиотека` doorway, sweep `±35°` slowly across reading tables & bookshelves.
   - Pause **3 s** and tap Quick Anchor **`«Библиотека»`** (`A13`).
2. **`18:20 → 19:50` (`71.4 m` + `35 s` Hero Burst) — `Зал «Атом»` West Curved Facade (`101.95, 98.05`) → North Rim (`110.05, 118.15`) → Stepped Amphitheater Stage (`123.55, 98.05`, `rid=1165`):**
   - Approach the dramatic curved outer facade of `Зал «Атом»` (`+10°` pitch!).
   - **HERO BURST #3 (`ATOM`):** Trigger **`Hero → Зал «Атом»` (`Ultra-Wide 13mm`)** for **35 s** — spend 15 s arcing smoothly along the outer curved west facade (`ly = 85 → 115`), then step inside the amphitheater upper rim and sweep smoothly across the **12 concentric stepped seating tiers** down toward the speaker stage (`O_atom_local = (125.96, 98.29)`). Wait `1.5 s` for green `ARCore TRACKING`.
   - Pause **3 s** near the Atom anchor point and tap Quick Anchor **`«Зал «Атом»»`** (`A14`).
3. **`19:50 → 21:15` (`100.3 m`) — Exit South into `WC-3` Corridor (`rid=1427`, `131.95, 58.15`) → Walk West to `Инфопункт · Библиотека` (`81.55, 60.55`):**
   - Walk down `rid=1427` past the south flank of `Зал «Атом»` toward `Туалеты · Атом` (`146.95, 58.15`), pause **3 s** at `A15` (`131.95, 58.15`, pins the far-SE corner of Floor 2!), tap Anchor **`«Туалеты · Атом»`** (`A15`).
   - Return west along the wide southern East-Wing hall (`-10°` pitch) to **`Инфопункт · Библиотека`** (`81.55, 60.55`).

---

#### ZONE 6 — Вход № 2 & Curved South Atrium Gallery → Master Loop Closure (`21:15 – 24:30` · `229.0 m` + `30 s` Hero Burst)
*Goal: Anchor `Вход № 2`, sweep the signature **Curved South Atrium Gallery** (`ARC_CX=17.45, ARC_CY=-46.50`), execute **Hero Burst #4 (`ATRIUM`)**, and close **Loop Closure #2 (`A04`)** + **Master Loop Closure #3 (`A01`)**.*

1. **`21:15 → 21:50` (`29.8 m`) — `Инфопункт · Библиотека` → `Вход № 2` Escalator (`71.95, 34.75`):**
   - Pitch `-8°`, walk smoothly down to the `Вход № 2` arrival landing (`2.5 m` clear of metal comb plate).
   - Pause **3 s** and tap Quick Anchor **`«Вход № 2»`** (`A16`).
   - **Check HUD Scale Warning:** With all 16 anchors spanning 300 m East↔West, check `Floor2Aligner` HUD:
     - If `scale` is within `0.94–1.06x` and `RMS < 50 cm`, stay in **`SE2_RIGID`**.
     - If the yellow banner warns of VIO scale drift (`< 0.94` or `> 1.06`), toggle **`SIM3_SCALE`** once to verify the scale-corrected RMS.
2. **`21:50 → 23:25` (`109.1 m`) — Walk East-to-West along the Curved South Atrium Gallery (`lx = 40 → +10 [Apex] → -20 → -46.25`):**
   - **Geometry Note:** The curved gallery narrows from `6.9 m` (`lx = 40, ly = 61.3`) down to a **`4.8 m` apex pinch** (`lx = +10, ly = 62.3`) before widening again to `9.6–10.2 m` (`lx = -20..-35`)!
   - **Camera Technique on the Curve:** Walk smoothly along the **inner-middle track** (`~2.0 m` from the curved inner glass balustrade), keeping the camera pitched **`+6°` to `+8°`** and angled **`25°–30°` outward** toward the concave north exhibition wall + overhead curved atrium soffit. **Never point perpendicular at the south glass balustrade!**
   - At the `4.8 m` apex (`lx ≈ +10`), slow gently to `0.85 m/s` so the tight curved geometry receives dense `0.5 m` keyframe spacing.
3. **`23:25 → 24:05` (`32.6 m` + `30 s` Hero Burst) — **LOOP CLOSURE #2** at `A04 Фотозона · Атриум` (`-46.25, 40.15`):**
   - Re-cross `Фотозона · Атриум` matching your Zone-2 trajectory (`~10 m` visual overlap!). **Do NOT re-tap `«Фотозона · Атриум»`** so the original Zone-2 correspondence stays preserved.
   - **HERO BURST #4 (`ATRIUM`):** Trigger **`Hero → Атриум` (`Ultra-Wide 13mm`)** for **30 s** overlooking the curved South Atrium centerpiece, escalator arch, and soaring skylight ceiling. Wait `1.5 s` for green `ARCore TRACKING`.
4. **`24:05 → 24:30` (`57.6 m`) — Walk South past `Инфопункт · Вход № 1` (`-44.15, 10.15`) → **MASTER LOOP CLOSURE #3** at exact starting tile `A01 Вход № 1` (`-51.95, 2.65`):**
   - Pass **`Инфопункт · Вход № 1`** (`-44.15, 10.15`, optional 3 s stop + tap **`«Инфопункт · Вход № 1»`** — distinct label from `«Вход № 1»`, giving a clean loop-closure check without overwriting `A01`!).
   - Walk onto the **exact starting floor tile** at **`Вход № 1` (`-51.95, 2.65`)** and rotate smoothly to match your **exact `0:00` starting heading** (facing SW toward Hall 2).
   - **Hold completely still for 5.0 seconds** (final ZARU gyro-bias lock + final visual loop-closure overlap frames!).
   - **CRITICAL:** Do **NOT** re-tap `«Вход № 1»` at the end (`Floor2Aligner.kt` replaces any duplicate label!).
   - Tap **`STOP & EXPORT SESSION`**. Wait until the Export Summary sheet confirms `colmap/sparse/0/`, `transforms.json`, `floor2_align.json`, `imu_mag_baro.jsonl`, `wifi_scans.jsonl`, `planes.jsonl`, `device_hardware_probe.json`, and `session_manifest.json` are flushed to `/sdcard/Android/data/ru.siriusbiotech.scanner/files/sessions/s24_floor2_<timestamp>/`!

---

## 5. Master Anchor Placement & Loop-Closure Reference Table (`16` Anchors)

All 10 starred (`★`) entries are **one-tap Quick Anchor chips** built into `Floor2MapStore.QUICK_ANCHOR_KEYS`; the other 6 are selectable from the full Floor-2 anchor list inside the app.

| Anchor | Time | Exact App Anchor Label (`Floor2MapStore`) | Quick Chip | Local `(lx, ly)` (m) | Plan Abs `(ax, ay)` (m) | Room ID | Role / Optional AprilTag `36h11` ID |
| :-: | :-: | :--- | :-: | :---: | :---: | :-: | :--- |
| **A01** | `0:00` | `Вход № 1` | ★ | `(-51.95, 2.65)` | `(148.05, 112.65)` | `1108` | Start + Master Loop Closure #3 (`Tag 01`) |
| **A02** | `1:45` | `2. Зал «Зима»` | ★ | `(-74.15, -63.95)` | `(125.85, 46.05)` | `1579` | Far-South anchor (`Tag 02`) |
| **A03** | `3:05` | `Стенд 31` | — | `(-87.05, -14.45)` | `(112.95, 95.55)` | `1108` | South exhibition spine (`Tag 03`) |
| **A03b** | `4:10` | `Стенд 20` | ★ | `(-83.15, 46.15)` | `(116.85, 156.15)` | `1108` | Mid-west booth row (`Tag 04`) |
| **A04** | `4:40` | `Фотозона · Атриум` | — | `(-46.25, 40.15)` | `(153.75, 150.15)` | `1108` | Atrium hub + Loop Closure #2 (`Tag 05`) |
| **A05** | `6:15` | `Стенд 9` | ★ | `(-71.45, 93.25)` | `(128.55, 203.25)` | `1108` | North booth hub (`Tag 06`) |
| **A06** | `8:10` | `Эскалатор · Постеры` | — | `(-75.95, 121.75)` | `(124.05, 231.75)` | `1108` | NW hub + Loop Closure #1 (`Tag 07`) |
| **A07** | `10:30` | `1. Зал «Мишень»` | ★ | `(-132.65, 140.95)` | `(67.35, 250.95)` | `1245` | SW corner of NW wing (`door 9001`, `Tag 08`) |
| **A08** | `11:20` | `8. Комната спикеров` | — | `(-131.15, 189.55)` | `(68.85, 299.55)` | `1066` | Far-NW extreme corner (`door 9004`, `Tag 09`) |
| **A09** | `12:30` | `Укрытие` | — | `(-103.25, 140.95)` | `(96.75, 250.95)` | `1251` | South NW exit (`door 9008`, `Tag 10`) |
| **A10** | `14:40` | `5. Зал «Вектор»` | — | `(-59.45, 161.95)` | `(140.55, 271.95)` | `1141` | North-center wing (`Tag 11`) |
| **A11** | `15:50` | `Зал пленарных заседаний` | ★ | `(4.15, 173.95)` | `(204.15, 283.95)` | `1055` | Plenary Grand Portal (`Tag 12`) |
| **A12** | `17:00` | `Партнеринг` | ★ | `(23.95, 125.05)` | `(223.95, 235.05)` | `1108` | B2B strip midpoint (`Tag 13`) |
| **A13** | `18:15` | `Библиотека` | ★ | `(82.45, 98.05)` | `(282.45, 208.05)` | `1325` | East promenade (`Tag 14`) |
| **A14** | `19:45` | `Зал «Атом»` | ★ | `(123.55, 98.05)` | `(323.55, 208.05)` | `1165` | Far-East amphitheater (`Tag 15`) |
| **A15** | `20:30` | `Туалеты · Атом` | — | `(146.95, 58.15)` | `(346.95, 168.15)` | `1434` | Far-SE extreme corner (`Tag 16`) |
| **A16** | `21:45` | `Вход № 2` | ★ | `(71.95, 34.75)` | `(271.95, 144.75)` | `1108` | East curved-gallery entry (`Tag 17`) |
| *(End)* | `24:15` | `Инфопункт · Вход № 1` | — | `(-44.15, 10.15)` | `(155.85, 120.15)` | `1108` | Distinct-label final closure check (do NOT overwrite `A01`!) |

---

## 6. On-Walk Troubleshooting & Recovery

| Symptom on Scanner HUD | Immediate Operator Action |
| :--- | :--- |
| **Amber banner: `Wi-Fi scan throttling ON`** | Stop before walking! Tap the banner → Developer Options → turn OFF *"Wi-Fi scan throttling"*, return to app, verify banner turns green. |
| **`ARCore LOST TRACKING` (red)** | **Freeze in place** (do not keep walking!). Slowly point the phone toward the nearest textured feature (floor seam, doorway jamb, booth poster) `2–4 m` away until `TRACKING` turns green (~1–3 s), then resume smoothly. |
| **`SLOW TURN` flash (gyro `> 20°/s`)** | Widen your turn radius and slow yaw rate to `~15°/s`. No need to restart. |
| **Live `RMS > 80 cm` after an anchor tap** | You likely tapped the wrong label or stood `> 2 m` off the POI center. Tap **`Undo Last Anchor`** (`removeLastAnchor()`), step onto the correct landmark, hold 3 s, and re-tap. |
| **`scaleWarning` banner (`VIO scale < 0.94` or `> 1.06`)** | Toggle alignment mode from `SE2_RIGID` to **`SIM3_SCALE`**. Offline `GLOMAP` + `floor2.bin` PGO will still perform full global bundle adjustment. |
| **Battery temp `> 43°C` warning** | Pause in the shade for 45 seconds (ARCore paused, screen dim) — do **not** terminate the session; resume once temp drops below `40°C`. |

---

## 7. Immediate Post-Walk Transfer to Mac & Google Colab A100

As soon as the session export finishes on the S24 Ultra, connect the phone to your Mac via USB-C and run the automated pull, QA validation, archival, and Google Drive / Colab A100 upload script:

```bash
cd /Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027/s24-scanner-app

# 1. Inspect available sessions on Galaxy S24 Ultra (R5CX52CWN0K)
./pull_and_upload_session.sh --list

# 2. Pull the latest session (`s24_floor2_yyyyMMdd_HHmmss`), run integrity QA, archive .tar.gz + SHA-256, and upload to Google Drive for Colab A100
./pull_and_upload_session.sh

# Optional: pull a specific session and sync straight to a live Colab SSH VM or custom rclone remote
./pull_and_upload_session.sh --session s24_floor2_20270518_071500 --upload auto --drive-folder SiriusBiotech2027/floor2_scans
```

The script verifies `session_manifest.json`, COLMAP `colmap/sparse/0/{cameras,images,points3D}.txt`, Nerfstudio/gsplat `transforms.json`, RGB/Depth16/Conf/Hero counts, `imu_mag_baro.jsonl`, `wifi_scans.jsonl`, `planes.jsonl`, and `floor2_align.json` RMS error, uploads the verified `.tar.gz` bundle + metadata sidecars to Google Drive (`My Drive/SiriusBiotech2027/floor2_scans/<session_id>/`), and prints the exact ready-to-paste **Google Colab A100** unpack & reconstruction cell!
