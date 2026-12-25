# S24 Ultra Floor-2 3D & Radio Scanner (`ru.siriusbiotech.scanner`)

Standalone Android application specifically engineered for **Samsung Galaxy S24 Ultra (`SM-S928B`)** to capture Sirius.Biotech 2027 Floor-2 (`floor2.bin`) 3D reconstruction datasets + simultaneous geomagnetic & Wi-Fi/RTT radio surveys.

Installs **side-by-side** alongside `ru.siriusbiotech.app` (`applicationId = "ru.siriusbiotech.scanner"`).

## Key Modules (`app/src/main/java/ru/siriusbiotech/scanner/`)
1. **`S24HardwareProbe.kt`** — Runtime Camera2 logical & physical camera discovery (`Wide 23mm`, `Ultra-Wide 13mm 120°`, `Tele 3x/5x`), focal lengths, sensor sizes, OIS/EIS/RAW/MANUAL flags, ARCore `DepthMode.AUTOMATIC` + Raw Depth 16-bit probe, IEEE 802.11mc Wi-Fi RTT + Android scan throttling check, and `LSM6DSV` / `LSM6DSO` / `AK09918` / `LPS22DF` sensor rates & FIFO depths (`device_hardware_probe.json`).
2. **`ArCoreDepthScanner.kt`** — ARCore 6DoF (`Config.DepthMode.AUTOMATIC`, `Config.FocusMode.AUTO`/`FIXED`, `Config.UpdateMode.LATEST_CAMERA_IMAGE`, max-res CPU camera config) with blur-gated keyframes (`gyro < 0.45 rad/s`, `>= 0.45 m` translation OR `>= 12°` rotation, dense `0.25 m / 8°` hero option), lossless 16-bit Raw Depth PNG (`depth/depth_XXXXXX.png`) + 8-bit Confidence PNG (`conf/conf_XXXXXX.png`), RGB JPEG (`frames/frame_XXXXXX.jpg`), live 3D sparse point cloud, plane logging (`planes.jsonl`), and Floor-2 `0.75 m` coverage heatmap.
3. **`MultiCameraCaptureHelper.kt`** — Camera2 physical Ultra-Wide (`13mm 120°`, zero OIS) + Wide (`23mm`) rigid-optics (`OIS=OFF`, `EIS=OFF`, optional hyperfocal lock) high-res 4:3 burst capture for Hero Zones (`Атриум`, `Зал «Атом»`, `Пленарный`, `Ряды стендов`), cleanly pausing/resuming ARCore.
4. **`SensorWifiCoLogger.kt`** — Simultaneous 200 Hz `LSM6DSV` Accel + `LSM6DSO` Gyro (cal & uncal) + 100 Hz `AK09918` Magnetometer (for iOS geomagnetic map) + 25 Hz `LPS22DF` Barometer + 100 Hz 6-axis `Game Rotation Vector` (`imu_mag_baro.jsonl`) + continuous Wi-Fi AP scans & IEEE 802.11mc RTT ranging (`wifi_scans.jsonl`).
5. **`Floor2Aligner.kt` & `Floor2MapStore.kt`** — Interactive `SE(2)` / `Sim(3)` gravity-aligned Floor-2 coordinate aligner over bundled `assets/map/floor2.bin`, `meta.json`, `places.json` with live RMS alignment error in centimetres (`floor2_align.json`).
6. **`ColmapSessionExporter.kt`** — Exports directly into standard COLMAP (`colmap/sparse/0/cameras.txt`, `images.txt`, `points3D.txt`), Nerfstudio/gsplat `transforms.json`, `floor2_align.json`, `imu_mag_baro.jsonl`, `wifi_scans.jsonl`, `planes.jsonl`, and `device_hardware_probe.json` under `/sdcard/Android/data/ru.siriusbiotech.scanner/files/sessions/<session_id>/`.
7. **`ScannerUi.kt` & `MainActivity.kt`** — Dark-HUD split ARCore viewfinder + interactive `floor2.bin` mini-map with painted green coverage cells, live trajectory, gyro blur alert, anchor chips (`«Закрепить точку на 2 этаже»`), Hero burst dialog, Hardware Readiness card, and Export dialog with copyable `adb pull` command.

## Build & Side-by-Side Install
```bash
cd s24-scanner-app
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew assembleDebug testDebugUnitTest

# Side-by-side install on S24 Ultra (does not touch ru.siriusbiotech.app)
"$ANDROID_HOME/platform-tools/adb" install -r app/build/outputs/apk/debug/app-debug.apk

# Pull captured session for Colab A100 reconstruction
"$ANDROID_HOME/platform-tools/adb" pull /sdcard/Android/data/ru.siriusbiotech.scanner/files/sessions/<session_id> ./
```
