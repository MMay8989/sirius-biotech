package ru.siriusbiotech.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.ar.core.ArCoreApk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Main entry point for the standalone Samsung Galaxy S24 Ultra Floor-2 3D/Radio Scanner
 * (`ru.siriusbiotech.scanner`), engineered to install side-by-side alongside `ru.siriusbiotech.app`.
 *
 * Coordinates:
 *  - [S24HardwareProbe] (Camera2 logical/physical lenses, ARCore Depth, 802.11mc RTT, LSM6DSV/AK09918/LPS22DF)
 *  - [ArCoreDepthScanner] (6DoF VIO + 16-bit Raw Depth + blur-gated RGB keyframes + sparse cloud + coverage)
 *  - [MultiCameraCaptureHelper] (Camera2 13mm Ultra-Wide / 23mm Wide rigid-optics Hero bursts)
 *  - [SensorWifiCoLogger] (200 Hz IMU + 100 Hz Mag + 25 Hz Baro + Wi-Fi/RTT co-logging)
 *  - [Floor2Aligner] & [Floor2MapStore] (interactive Sim(3)/SE(2) alignment to `floor2.bin`)
 *  - [ColmapSessionExporter] (COLMAP + Nerfstudio `transforms.json` + `floor2_align.json` + JSONL logs)
 */
class MainActivity : ComponentActivity() {

    private lateinit var aligner: Floor2Aligner
    private lateinit var sensorWifiLogger: SensorWifiCoLogger
    private lateinit var arScanner: ArCoreDepthScanner
    private lateinit var multiCamHelper: MultiCameraCaptureHelper

    private var glSurfaceView: GLSurfaceView? = null
    private var arInstallRequested = false

    private var activeSessionId by mutableStateOf<String?>(null)
    private var activeSessionDir: File? = null

    private var permissionsGranted by mutableStateOf(false)
    private var probeReport by mutableStateOf<HardwareProbeReport?>(null)
    private var floor2Map by mutableStateOf<Floor2MapData?>(null)
    private var alignmentState by mutableStateOf(AlignmentTransform.IDENTITY)
    private var correspondencesState by mutableStateOf<List<AnchorCorrespondence>>(emptyList())
    private var heroProgress by mutableStateOf(HeroBurstProgress())
    private var heroBurstCount by mutableIntStateOf(0)
    private var exportSummary by mutableStateOf<ExportSummary?>(null)
    private var statusToast by mutableStateOf<String?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionsGranted = hasRequiredPermissions()
        if (permissionsGranted) {
            sensorWifiLogger.startMonitoring()
            resumeArAndProbe()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        aligner = Floor2Aligner()
        multiCamHelper = MultiCameraCaptureHelper(this)
        lateinit var scannerRef: ArCoreDepthScanner
        sensorWifiLogger = SensorWifiCoLogger(this) {
            if (::arScanner.isInitialized) arScanner.currentPosePair() else (null to null)
        }
        scannerRef = ArCoreDepthScanner(
            context = this,
            aligner = aligner,
            gyroNormProvider = { sensorWifiLogger.latestGyroNormRadS },
        )
        arScanner = scannerRef

        permissionsGranted = hasRequiredPermissions()

        // Load floor2.bin + meta.json + places.json & initial hardware probe off main thread
        lifecycleScope.launch(Dispatchers.IO) {
            val loadedMap = runCatching { Floor2MapStore.load(this@MainActivity) }.getOrNull()
            val initialProbe = runCatching { S24HardwareProbe.probe(this@MainActivity) }.getOrNull()
            withContext(Dispatchers.Main) {
                floor2Map = loadedMap
                if (loadedMap != null) {
                    aligner.updateFloor2Metadata(
                        centerX = loadedMap.centerX,
                        centerY = loadedMap.centerY,
                        elevM = loadedMap.floorElevM,
                    )
                }
                probeReport = initialProbe
            }
        }

        setContent {
            val arState by arScanner.liveState.collectAsState()
            val sensorStats by sensorWifiLogger.stats.collectAsState()

            S24ScannerScreen(
                permissionsGranted = permissionsGranted,
                onRequestPermissions = { requestMissingPermissions() },
                scanner = arScanner,
                arState = arState,
                sensorStats = sensorStats,
                probeReport = probeReport,
                floor2Map = floor2Map,
                alignment = alignmentState,
                correspondences = correspondencesState,
                heroProgress = heroProgress,
                heroBurstCount = heroBurstCount,
                sessionActive = activeSessionDir != null,
                sessionId = activeSessionId,
                exportSummary = exportSummary,
                statusToast = statusToast,
                onToggleCapture = { handleToggleCapture() },
                onManualKeyframe = {
                    ensureSessionInitialized()
                    arScanner.requestManualKeyframe()
                    showTransientToast("Принудительный кадр поставлен в очередь")
                },
                onToggleDenseMode = { enabled ->
                    arScanner.setDenseHeroBaselineMode(enabled)
                    showTransientToast(if (enabled) "Плотный шаг: 0.25 м / 8°" else "Стандартный шаг: 0.45 м / 12°")
                },
                onToggleFixedFocus = { fixed ->
                    arScanner.setFocusFixed(fixed)
                    showTransientToast(if (fixed) "ARCore фокус: FIXED" else "ARCore фокус: AUTO")
                },
                onAddAnchor = { anchor -> handleAddAnchor(anchor) },
                onUndoAnchor = {
                    alignmentState = aligner.removeLastAnchor()
                    correspondencesState = aligner.getCorrespondences()
                    arScanner.refreshAlignedGeometry()
                },
                onClearAnchors = {
                    alignmentState = aligner.clearAnchors()
                    correspondencesState = aligner.getCorrespondences()
                    arScanner.refreshAlignedGeometry()
                },
                onToggleAlignmentMode = { mode ->
                    alignmentState = aligner.setAlignmentMode(mode)
                    correspondencesState = aligner.getCorrespondences()
                    arScanner.refreshAlignedGeometry()
                },
                onLaunchHeroBurst = { zone, lens, count, hyperfocal ->
                    handleHeroBurst(zone, lens, count, hyperfocal)
                },
                onExportSession = { handleExportSession() },
                onDismissExportSummary = { exportSummary = null },
                onRefreshProbe = { refreshProbeSnapshot() },
                onBindGlSurfaceView = { view -> glSurfaceView = view },
            )
        }

        if (!permissionsGranted) {
            requestMissingPermissions()
        }
    }

    override fun onResume() {
        super.onResume()
        permissionsGranted = hasRequiredPermissions()
        if (permissionsGranted) {
            sensorWifiLogger.startMonitoring()
            resumeArAndProbe()
        }
    }

    override fun onPause() {
        super.onPause()
        glSurfaceView?.onPause()
        arScanner.pauseSession(forHeroBurst = false)
    }

    override fun onDestroy() {
        super.onDestroy()
        sensorWifiLogger.stopAll()
        arScanner.destroy()
    }

    private fun resumeArAndProbe() {
        // Trigger ARCore Play Services install/update prompt once if needed
        runCatching {
            val installStatus = ArCoreApk.getInstance().requestInstall(this, !arInstallRequested)
            if (installStatus == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                arInstallRequested = true
                return
            }
        }
        val ok = arScanner.resumeSession()
        if (ok) {
            glSurfaceView?.onResume()
        }
        refreshProbeSnapshot()
    }

    private fun refreshProbeSnapshot() {
        lifecycleScope.launch(Dispatchers.IO) {
            val report = runCatching {
                S24HardwareProbe.probe(
                    context = this@MainActivity,
                    activeArSession = arScanner.getActiveSession(),
                    allowTempArProbe = false,
                )
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (report != null) probeReport = report
            }
        }
    }

    private fun ensureSessionInitialized(): File {
        val existing = activeSessionDir
        if (existing != null) return existing
        val id = ColmapSessionExporter.newSessionId()
        val dir = ColmapSessionExporter.createSessionDir(this, id)
        activeSessionId = id
        activeSessionDir = dir
        multiCamHelper.clearRecords()
        heroBurstCount = 0
        return dir
    }

    private fun handleToggleCapture() {
        val isCapturing = arScanner.liveState.value.isCapturing
        if (isCapturing) {
            arScanner.pauseCapture()
            sensorWifiLogger.pauseRecording()
            showTransientToast("Захват на паузе")
        } else if (activeSessionDir == null) {
            val dir = ensureSessionInitialized()
            arScanner.startCapture(dir, resetBuffers = true)
            sensorWifiLogger.startRecording(dir)
            showTransientToast("Старт сессии ${activeSessionId}")
        } else {
            arScanner.resumeCapture()
            sensorWifiLogger.resumeRecording()
            showTransientToast("Захват продолжен")
        }
    }

    private fun handleAddAnchor(anchor: Floor2AnchorPoint) {
        val pose = arScanner.liveState.value.currentArPose
        if (pose == null) {
            showTransientToast("Дождитесь статуса TRACKING перед закреплением якоря")
            return
        }
        alignmentState = aligner.addAnchor(
            anchor = anchor,
            arPose = pose,
            timestampNs = android.os.SystemClock.elapsedRealtimeNanos(),
        )
        correspondencesState = aligner.getCorrespondences()
        arScanner.refreshAlignedGeometry()
        val msg = if (alignmentState.isAligned) {
            "Якорь «${anchor.label}» · RMS ${String.format(java.util.Locale.US, "%.1f", alignmentState.rmsErrorCm)} см"
        } else {
            "Якорь «${anchor.label}» добавлен (нужна 2-я точка)"
        }
        showTransientToast(msg)
    }

    private fun handleHeroBurst(
        zone: HeroZone,
        lens: HeroLensChoice,
        frameCount: Int,
        lockHyperfocal: Boolean,
    ) {
        val probe = probeReport ?: S24HardwareProbe.probe(this, arScanner.getActiveSession())
        val dir = ensureSessionInitialized()
        val wasCapturing = arScanner.liveState.value.isCapturing
        val (arAnchor, f2Anchor) = arScanner.currentPosePair()

        lifecycleScope.launch {
            if (wasCapturing) arScanner.pauseCapture()
            glSurfaceView?.onPause()
            arScanner.pauseSession(forHeroBurst = true)
            // Brief release window for Samsung Camera2 HAL teardown
            delay(350L)

            val result = multiCamHelper.captureHeroBurst(
                sessionDir = dir,
                probe = probe,
                zone = zone,
                lens = lens,
                frameCount = frameCount,
                lockHyperfocal = lockHyperfocal,
                arPoseAnchor = arAnchor,
                floor2PoseAnchor = f2Anchor,
                onProgress = { p ->
                    runOnUiThread { heroProgress = p }
                },
            )

            heroBurstCount = multiCamHelper.getCapturedRecords().size

            // Resume ARCore cleanly after Camera2 device closes
            delay(250L)
            arScanner.resumeAfterHeroBurst()
            glSurfaceView?.onResume()
            if (wasCapturing) arScanner.resumeCapture()

            result.onSuccess { recs ->
                showTransientToast("Hero +${recs.size} кадров (${zone.labelRu})")
            }.onFailure { err ->
                showTransientToast("Hero ошибка: ${err.message}")
            }
        }
    }

    private fun handleExportSession() {
        val dir = activeSessionDir ?: return
        val id = activeSessionId ?: return
        arScanner.pauseCapture()
        sensorWifiLogger.pauseRecording()

        lifecycleScope.launch(Dispatchers.IO) {
            // Deterministically drain all queued keyframe/plane encodes and JSONL sensor/Wi-Fi writes
            arScanner.awaitFlush()
            sensorWifiLogger.awaitFlush()
            val summary = ColmapSessionExporter.exportSession(
                sessionDir = dir,
                sessionId = id,
                keyframes = arScanner.getKeyframesSnapshot(),
                sparsePoints = arScanner.getSparsePointsSnapshot(),
                heroBursts = multiCamHelper.getCapturedRecords(),
                aligner = aligner,
                hardwareProbe = probeReport,
                sensorStats = sensorWifiLogger.stats.value,
            )
            withContext(Dispatchers.Main) {
                exportSummary = summary
            }
        }
    }

    private fun showTransientToast(msg: String) {
        statusToast = msg
        lifecycleScope.launch {
            delay(3200L)
            if (statusToast == msg) statusToast = null
        }
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        return list.toTypedArray()
    }

    private fun hasRequiredPermissions(): Boolean {
        val camOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val locOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return camOk && locOk
    }

    private fun requestMissingPermissions() {
        permissionLauncher.launch(requiredPermissions())
    }
}
