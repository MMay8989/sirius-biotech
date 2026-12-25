package ru.siriusbiotech.scanner

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Build
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.NotYetAvailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.FileWriter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

data class ArScannerLiveState(
    val arReady: Boolean = false,
    val arError: String? = null,
    val isCapturing: Boolean = false,
    val isPausedForHeroBurst: Boolean = false,
    val trackingState: String = "STOPPED",
    val depthAutomaticSupported: Boolean = false,
    val rawDepthSupported: Boolean = false,
    val cpuImageResolution: String = "-",
    val depthResolution: String = "-",
    val keyframeCount: Int = 0,
    val depthKeyframeCount: Int = 0,
    val pendingEncodeCount: Int = 0,
    val sparsePointCount: Int = 0,
    val planeCount: Int = 0,
    val coverageCellCount: Int = 0,
    val coverageAreaM2: Float = 0f,
    val blurGatedRejectCount: Int = 0,
    val isBlurring: Boolean = false,
    val lastValidDepthRatio: Float = 0f,
    val lastSharpness: Double = 0.0,
    val denseHeroBaseline: Boolean = false,
    val focusModeFixed: Boolean = false,
    val currentArPose: Pose6DoF? = null,
    val currentFloor2Pose: Pose6DoF? = null,
    val currentFloor2HeadingRad: Double = 0.0,
    val trajectoryFloor2: List<Pair<Float, Float>> = emptyList(),
    val coverageCells: Set<CoverageCell> = emptySet(),
)

private data class PendingKeyframeWrite(
    val index: Int,
    val sessionDir: File,
    val nv21: ByteArray,
    val rgbW: Int,
    val rgbH: Int,
    val depth16: ShortArray?,
    val depthW: Int,
    val depthH: Int,
    val conf8: ByteArray?,
    val confW: Int,
    val confH: Int,
    val depthSource: String,
    val validDepthRatio: Float,
    val timestampNs: Long,
    val arPose: Pose6DoF,
    val intrinsics: CameraIntrinsicsData,
    val gyroNormRadS: Float,
    val trackingState: String,
)

private sealed interface EncodeCommand {
    data class Keyframe(val payload: PendingKeyframeWrite) : EncodeCommand
    data class Planes(val sessionDir: File, val jsonLine: String) : EncodeCommand
    data class Flush(val ack: CompletableDeferred<Unit>) : EncodeCommand
}

/**
 * Core ARCore 6DoF + 16-bit Metric Raw Depth Scanner for Samsung Galaxy S24 Ultra (`SM-S928B`).
 *
 * Key engineering capabilities:
 *  - Configures `Config.DepthMode.AUTOMATIC` (+ acquires 16-bit metric Raw Depth via
 *    `frame.acquireRawDepthImage16Bits()` and 8-bit confidence via `frame.acquireRawDepthConfidenceImage()`,
 *    with automatic fallback to `acquireDepthImage16Bits()` during warm-up).
 *  - Selects the highest-resolution CPU `CameraConfig` from ARCore for crisp `frames/frame_XXXXXX.jpg`.
 *  - Enforces **blur-gated adaptive keyframes**: gyro `< 0.45 rad/s` AND (`>= 0.45 m` translation OR
 *    `>= 12°` rotation; tightened to `0.25 m / 8°` when Dense Hero mode is toggled).
 *  - Offloads JPEG + lossless 16-bit Depth PNG + 8-bit Confidence PNG encoding to a bounded
 *    background coroutine worker so ARCore GL tracking never stalls.
 *  - Accumulates a deduplicated 3D sparse point cloud (`points3D.txt`), architectural planes
 *    (`planes.jsonl`), and a live `0.75 m` Floor-2 coverage heatmap.
 */
class ArCoreDepthScanner(
    private val context: Context,
    private val aligner: Floor2Aligner,
    private val gyroNormProvider: () -> Float,
) : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "ArCoreDepthScanner"
        const val GYRO_BLUR_LIMIT_RAD_S = 0.45f
        const val STANDARD_BASELINE_M = 0.45
        const val STANDARD_ANGLE_DEG = 12.0
        const val HERO_BASELINE_M = 0.25
        const val HERO_ANGLE_DEG = 8.0
        const val COVERAGE_CELL_SIZE_M = 0.75f
        private const val MAX_SPARSE_POINTS = 40_000
    }

    private val sessionLock = Any()
    private var session: Session? = null
    private val bgRenderer = ArBackgroundRenderer()

    @Volatile private var glSurfaceReady = false
    @Volatile private var textureBound = false
    @Volatile private var viewportW = 1
    @Volatile private var viewportH = 1
    @Volatile private var viewportDirty = false

    @Volatile private var activeSessionDir: File? = null
    private val capturing = AtomicBoolean(false)
    private val pausedForHero = AtomicBoolean(false)
    private val forceNextKeyframe = AtomicBoolean(false)
    @Volatile var denseHeroBaseline: Boolean = false
    @Volatile var focusModeFixed: Boolean = false

    private val keyframesLock = Any()
    private val keyframes = ArrayList<KeyframeRecord>()
    private val keyframeCounter = AtomicInteger(0)
    private val depthKeyframeCounter = AtomicInteger(0)
    private val blurRejectCounter = AtomicInteger(0)
    private val pendingWriteCounter = AtomicInteger(0)
    private val inFlightGlCapture = AtomicInteger(0)

    @Volatile private var lastKeyframePose: Pose6DoF? = null
    @Volatile private var lastCurrentArPose: Pose6DoF? = null
    @Volatile private var lastCurrentFloor2Pose: Pose6DoF? = null
    @Volatile private var lastPlaneLogMs: Long = 0L
    @Volatile private var lastUiEmitMs: Long = 0L

    private val sparsePoints = ConcurrentHashMap<Int, SparsePoint3D>()
    private val coverageCells = ConcurrentHashMap.newKeySet<CoverageCell>()
    private val trajectoryLock = Any()
    private val rawArTrajectory = ArrayList<Pose6DoF>()

    private val encodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeChannel = Channel<EncodeCommand>(capacity = 16)
    private val encodeWorkerJob: Job

    private val _liveState = MutableStateFlow(ArScannerLiveState())
    val liveState: StateFlow<ArScannerLiveState> = _liveState.asStateFlow()

    init {
        encodeWorkerJob = encodeScope.launch {
            for (cmd in writeChannel) {
                when (cmd) {
                    is EncodeCommand.Keyframe -> {
                        try {
                            persistKeyframeOnIo(cmd.payload)
                        } catch (t: Throwable) {
                            Log.e(TAG, "Failed writing keyframe ${cmd.payload.index}", t)
                        } finally {
                            pendingWriteCounter.decrementAndGet()
                        }
                    }
                    is EncodeCommand.Planes -> {
                        runCatching {
                            BufferedWriter(FileWriter(File(cmd.sessionDir, "planes.jsonl"), true)).use { bw ->
                                bw.write(cmd.jsonLine)
                                bw.newLine()
                            }
                        }.onFailure { t ->
                            Log.e(TAG, "Failed writing planes.jsonl", t)
                        }
                    }
                    is EncodeCommand.Flush -> {
                        cmd.ack.complete(Unit)
                    }
                }
            }
        }
    }

    fun getActiveSession(): Session? = synchronized(sessionLock) { session }

    fun currentPosePair(): Pair<Pose6DoF?, Pose6DoF?> = lastCurrentArPose to lastCurrentFloor2Pose

    fun getKeyframesSnapshot(): List<KeyframeRecord> = synchronized(keyframesLock) { keyframes.toList() }

    fun getSparsePointsSnapshot(): List<SparsePoint3D> = sparsePoints.values.toList()

    /** Initializes or resumes the ARCore Session (call from Activity onResume when CAMERA permission is granted). */
    fun resumeSession(): Boolean = synchronized(sessionLock) {
        if (pausedForHero.get()) return false
        try {
            if (session == null) {
                val s = Session(context)
                configureSessionLocked(s)
                session = s
                textureBound = false
                viewportDirty = true
            }
            session?.resume()
            _liveState.value = _liveState.value.copy(arReady = true, arError = null)
            true
        } catch (e: CameraNotAvailableException) {
            Log.e(TAG, "Camera not available for ARCore", e)
            _liveState.value = _liveState.value.copy(arReady = false, arError = "Камера занята: ${e.message}")
            false
        } catch (t: Throwable) {
            Log.e(TAG, "ARCore resume failed", t)
            _liveState.value = _liveState.value.copy(arReady = false, arError = "ARCore ошибка: ${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    /** Pauses ARCore session (releases Camera2 hardware cleanly, e.g., before MultiCameraCaptureHelper burst). */
    fun pauseSession(forHeroBurst: Boolean = false) = synchronized(sessionLock) {
        if (forHeroBurst) pausedForHero.set(true)
        runCatching { session?.pause() }
        _liveState.value = _liveState.value.copy(
            isPausedForHeroBurst = pausedForHero.get(),
            trackingState = if (forHeroBurst) "HERO_BURST" else "PAUSED",
        )
    }

    fun resumeAfterHeroBurst(): Boolean = synchronized(sessionLock) {
        pausedForHero.set(false)
        _liveState.value = _liveState.value.copy(isPausedForHeroBurst = false)
        resumeSession()
    }

    fun setFocusFixed(fixed: Boolean) = synchronized(sessionLock) {
        focusModeFixed = fixed
        session?.let { s ->
            runCatching {
                val cfg = s.config
                cfg.focusMode = if (fixed) Config.FocusMode.FIXED else Config.FocusMode.AUTO
                s.configure(cfg)
            }
        }
        _liveState.value = _liveState.value.copy(focusModeFixed = fixed)
    }

    fun setDenseHeroBaselineMode(enabled: Boolean) {
        denseHeroBaseline = enabled
        _liveState.value = _liveState.value.copy(denseHeroBaseline = enabled)
    }

    /** Begins recording blur-gated RGB + Depth16 + Confidence keyframes into [sessionDir]. */
    fun startCapture(sessionDir: File, resetBuffers: Boolean = true) {
        activeSessionDir = sessionDir
        if (resetBuffers) {
            synchronized(keyframesLock) { keyframes.clear() }
            keyframeCounter.set(0)
            depthKeyframeCounter.set(0)
            blurRejectCounter.set(0)
            sparsePoints.clear()
            coverageCells.clear()
            synchronized(trajectoryLock) { rawArTrajectory.clear() }
            lastKeyframePose = null
        }
        capturing.set(true)
        forceNextKeyframe.set(true)
        _liveState.value = _liveState.value.copy(
            isCapturing = true,
            keyframeCount = keyframeCounter.get(),
            depthKeyframeCount = depthKeyframeCounter.get(),
        )
    }

    fun pauseCapture() {
        capturing.set(false)
        _liveState.value = _liveState.value.copy(isCapturing = false)
    }

    fun resumeCapture() {
        if (activeSessionDir == null) return
        capturing.set(true)
        _liveState.value = _liveState.value.copy(isCapturing = true)
    }

    fun requestManualKeyframe() {
        forceNextKeyframe.set(true)
    }

    /** Reprojects accumulated ARCore trajectory & coverage heatmap immediately after user adds/updates Floor-2 anchors. */
    fun refreshAlignedGeometry() {
        val align = aligner.transform
        val trajCopy = synchronized(trajectoryLock) { rawArTrajectory.toList() }
        val newCells = HashSet<CoverageCell>()
        val mappedTraj = ArrayList<Pair<Float, Float>>(trajCopy.size)
        for (p in trajCopy) {
            val mp = if (align.isAligned) align.transformPoint(p.tx, p.ty, p.tz) else doubleArrayOf(p.tx, -p.tz, p.ty)
            val fx = mp[0].toFloat()
            val fy = mp[1].toFloat()
            mappedTraj.add(fx to fy)
            stampCoverageFootprint(newCells, fx, fy, align.cameraHeadingRad(p))
        }
        coverageCells.clear()
        coverageCells.addAll(newCells)

        val curAr = lastCurrentArPose
        val curF2 = curAr?.let { if (align.isAligned) align.transformPose(it) else null }
        lastCurrentFloor2Pose = curF2
        val curHead = curAr?.let { align.cameraHeadingRad(it) } ?: 0.0

        val cellArea = COVERAGE_CELL_SIZE_M * COVERAGE_CELL_SIZE_M
        _liveState.value = _liveState.value.copy(
            currentFloor2Pose = curF2,
            currentFloor2HeadingRad = curHead,
            trajectoryFloor2 = mappedTraj,
            coverageCells = newCells,
            coverageCellCount = newCells.size,
            coverageAreaM2 = newCells.size * cellArea,
        )
    }

    /**
     * Deterministically waits for any in-flight GL frame capture to enqueue and for all queued
     * JPEG / 16-bit Depth PNG / 8-bit Confidence PNG / planes writes to finish persisting to disk.
     */
    suspend fun awaitFlush() {
        withTimeoutOrNull(2_000L) {
            while (inFlightGlCapture.get() > 0) {
                delay(5L)
            }
        }
        if (!encodeWorkerJob.isActive) return
        val ack = CompletableDeferred<Unit>()
        val handle = encodeWorkerJob.invokeOnCompletion { ack.complete(Unit) }
        try {
            try {
                writeChannel.send(EncodeCommand.Flush(ack))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return
            }
            ack.await()
        } finally {
            handle.dispose()
        }
        _liveState.value = _liveState.value.copy(
            pendingEncodeCount = pendingWriteCounter.get(),
            keyframeCount = keyframeCounter.get(),
            depthKeyframeCount = depthKeyframeCounter.get(),
        )
    }

    fun destroy() {
        capturing.set(false)
        synchronized(sessionLock) {
            textureBound = false
            runCatching { session?.pause() }
            runCatching { session?.close() }
            session = null
        }
        writeChannel.close()
        encodeScope.cancel()
    }

    private fun configureSessionLocked(s: Session) {
        // Select highest-resolution rear CPU CameraConfig (e.g., 1920x1080 or 1440x1080 on S24 Ultra)
        val filter = CameraConfigFilter(s).apply {
            facingDirection = CameraConfig.FacingDirection.BACK
        }
        val configs = runCatching { s.getSupportedCameraConfigs(filter) }.getOrDefault(emptyList())
        val bestConfig = configs.sortedWith(
            compareByDescending<CameraConfig> { it.imageSize.width * it.imageSize.height }
                .thenByDescending { if (it.fpsRange.upper == 30) 1 else 0 }
                .thenByDescending { it.textureSize.width * it.textureSize.height }
        ).firstOrNull()

        if (bestConfig != null) {
            runCatching { s.cameraConfig = bestConfig }
        }

        val depthAuto = runCatching { s.isDepthModeSupported(Config.DepthMode.AUTOMATIC) }.getOrDefault(false)
        val rawDepth = runCatching { s.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY) }.getOrDefault(false)

        val cfg = Config(s).apply {
            depthMode = when {
                depthAuto -> Config.DepthMode.AUTOMATIC
                rawDepth -> Config.DepthMode.RAW_DEPTH_ONLY
                else -> Config.DepthMode.DISABLED
            }
            focusMode = if (focusModeFixed) Config.FocusMode.FIXED else Config.FocusMode.AUTO
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
            lightEstimationMode = Config.LightEstimationMode.DISABLED
        }
        s.configure(cfg)

        val cpuRes = bestConfig?.let { "${it.imageSize.width}x${it.imageSize.height}" } ?: "auto"
        _liveState.value = _liveState.value.copy(
            depthAutomaticSupported = depthAuto,
            rawDepthSupported = rawDepth,
            cpuImageResolution = cpuRes,
        )
        Log.i(TAG, "ARCore configured: cpu=$cpuRes depthAuto=$depthAuto rawDepth=$rawDepth focus=${cfg.focusMode}")
    }

    // ---------- GLSurfaceView.Renderer ----------

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.04f, 0.06f, 0.09f, 1.0f)
        bgRenderer.createOnGlThread()
        glSurfaceReady = true
        synchronized(sessionLock) {
            textureBound = false
            val s = session
            if (s != null && bgRenderer.cameraTextureId >= 0) {
                s.setCameraTextureName(bgRenderer.cameraTextureId)
                textureBound = true
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        viewportDirty = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (!glSurfaceReady || pausedForHero.get()) return

        val frame: Frame = synchronized(sessionLock) {
            val s = session ?: return
            if (viewportDirty) {
                val rot = currentDisplayRotation()
                s.setDisplayGeometry(rot, viewportW, viewportH)
                viewportDirty = false
            }
            if (!textureBound && bgRenderer.cameraTextureId >= 0) {
                s.setCameraTextureName(bgRenderer.cameraTextureId)
                textureBound = true
            }
            try {
                s.update()
            } catch (e: CameraNotAvailableException) {
                Log.w(TAG, "ARCore update skipped: camera unavailable")
                return
            } catch (t: Throwable) {
                return
            }
        }

        // 1. Render live camera feed
        bgRenderer.drawCameraBackground(frame)

        val camera = frame.camera
        val tracking = camera.trackingState
        val gyroNorm = gyroNormProvider()
        val isBlurring = gyroNorm >= GYRO_BLUR_LIMIT_RAD_S

        if (tracking == TrackingState.TRACKING) {
            val p = camera.pose
            val arPose = Pose6DoF(
                tx = p.tx().toDouble(),
                ty = p.ty().toDouble(),
                tz = p.tz().toDouble(),
                qx = p.qx().toDouble(),
                qy = p.qy().toDouble(),
                qz = p.qz().toDouble(),
                qw = p.qw().toDouble(),
            )
            lastCurrentArPose = arPose

            val align = aligner.transform
            val f2Pose = if (align.isAligned) align.transformPose(arPose) else null
            lastCurrentFloor2Pose = f2Pose

            // 2. Render & accumulate sparse 3D point cloud
            frame.acquirePointCloud().use { pc ->
                val ptsBuf = pc.points
                val idsBuf = pc.ids
                val nPts = ptsBuf.remaining() / 4
                if (nPts > 0) {
                    bgRenderer.drawPointCloud(frame, ptsBuf, nPts)
                    if (capturing.get() && sparsePoints.size < MAX_SPARSE_POINTS) {
                        ptsBuf.position(0)
                        idsBuf.position(0)
                        val count = minOf(nPts, idsBuf.remaining())
                        for (i in 0 until count) {
                            val id = idsBuf.get(i)
                            val x = ptsBuf.get(i * 4)
                            val y = ptsBuf.get(i * 4 + 1)
                            val z = ptsBuf.get(i * 4 + 2)
                            val conf = ptsBuf.get(i * 4 + 3)
                            if (conf >= 0.25f) {
                                val prev = sparsePoints[id]
                                if (prev == null || conf > prev.confidence) {
                                    sparsePoints[id] = SparsePoint3D(id, x, y, z, conf)
                                }
                            }
                        }
                    }
                }
            }

            // 3. Evaluate blur-gated adaptive keyframe trigger
            if (capturing.get()) {
                inFlightGlCapture.incrementAndGet()
                try {
                    if (capturing.get()) {
                        maybeCaptureKeyframe(frame, arPose, gyroNorm, align)
                        maybeLogPlanes(frame.timestamp)
                    }
                } finally {
                    inFlightGlCapture.decrementAndGet()
                }
            }

            // 4. Throttled HUD state emission (~8 Hz)
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastUiEmitMs >= 120L) {
                lastUiEmitMs = nowMs
                val heading = align.cameraHeadingRad(arPose)
                val cellArea = COVERAGE_CELL_SIZE_M * COVERAGE_CELL_SIZE_M
                val trajSnapshot = buildFloor2TrajectorySnapshot(align)
                _liveState.value = _liveState.value.copy(
                    trackingState = tracking.name,
                    isCapturing = capturing.get(),
                    isBlurring = isBlurring,
                    keyframeCount = keyframeCounter.get(),
                    depthKeyframeCount = depthKeyframeCounter.get(),
                    pendingEncodeCount = pendingWriteCounter.get(),
                    sparsePointCount = sparsePoints.size,
                    blurGatedRejectCount = blurRejectCounter.get(),
                    coverageCellCount = coverageCells.size,
                    coverageAreaM2 = coverageCells.size * cellArea,
                    currentArPose = arPose,
                    currentFloor2Pose = f2Pose,
                    currentFloor2HeadingRad = heading,
                    trajectoryFloor2 = trajSnapshot,
                    coverageCells = HashSet(coverageCells),
                )
            }
        } else {
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastUiEmitMs >= 250L) {
                lastUiEmitMs = nowMs
                _liveState.value = _liveState.value.copy(
                    trackingState = tracking.name,
                    isBlurring = isBlurring,
                )
            }
        }
    }

    private fun maybeCaptureKeyframe(
        frame: Frame,
        arPose: Pose6DoF,
        gyroNorm: Float,
        align: AlignmentTransform,
    ) {
        val dir = activeSessionDir ?: return
        val forced = forceNextKeyframe.getAndSet(false)
        val prev = lastKeyframePose

        val distLimit = if (denseHeroBaseline) HERO_BASELINE_M else STANDARD_BASELINE_M
        val angleLimit = if (denseHeroBaseline) HERO_ANGLE_DEG else STANDARD_ANGLE_DEG
        val baselineMet = prev == null ||
            arPose.translationDistanceTo(prev) >= distLimit ||
            arPose.rotationAngleDegTo(prev) >= angleLimit

        if (!forced && !baselineMet) return

        // Blur gate: reject if phone is rotating >= 0.45 rad/s (unless operator explicitly forced)
        if (!forced && gyroNorm >= GYRO_BLUR_LIMIT_RAD_S) {
            blurRejectCounter.incrementAndGet()
            return
        }

        // Backpressure protection: skip if I/O queue is saturated
        if (pendingWriteCounter.get() >= 10) return

        // Acquire RGB CPU image (YUV_420_888) and immediately copy + close!
        val rgbImage = try {
            frame.acquireCameraImage()
        } catch (_: NotYetAvailableException) {
            return
        } catch (_: Throwable) {
            return
        }

        val rgbW = rgbImage.width
        val rgbH = rgbImage.height
        val nv21: ByteArray
        try {
            nv21 = ImageConversionUtils.yuv420888ToNv21(rgbImage)
        } finally {
            rgbImage.close()
        }

        // Extract exact CPU camera intrinsics matching acquireCameraImage()
        val ci = frame.camera.imageIntrinsics
        val focal = ci.focalLength
        val principal = ci.principalPoint
        val dims = ci.imageDimensions
        val intrinsics = CameraIntrinsicsData(
            fx = focal[0].toDouble(),
            fy = focal[1].toDouble(),
            cx = principal[0].toDouble(),
            cy = principal[1].toDouble(),
            width = dims[0],
            height = dims[1],
        )

        // Acquire 16-bit metric Raw Depth + 8-bit Confidence (or fallback to full Depth16)
        var depth16: ShortArray? = null
        var depthW = 0
        var depthH = 0
        var validRatio = 0f
        var depthSource = "none"
        var conf8: ByteArray? = null
        var confW = 0
        var confH = 0

        try {
            frame.acquireRawDepthImage16Bits().use { dImg ->
                depthW = dImg.width
                depthH = dImg.height
                val (arr, ratio) = ImageConversionUtils.extractDepth16(dImg)
                depth16 = arr
                validRatio = ratio
                depthSource = "arcore_raw_depth_16bit"
            }
            runCatching {
                frame.acquireRawDepthConfidenceImage().use { cImg ->
                    confW = cImg.width
                    confH = cImg.height
                    conf8 = ImageConversionUtils.extractGray8(cImg)
                }
            }
        } catch (_: NotYetAvailableException) {
            // Warm-up fallback: try smoothed AUTOMATIC 16-bit depth if raw depth not ready yet
            runCatching {
                frame.acquireDepthImage16Bits().use { dImg ->
                    depthW = dImg.width
                    depthH = dImg.height
                    val (arr, ratio) = ImageConversionUtils.extractDepth16(dImg)
                    depth16 = arr
                    validRatio = ratio
                    depthSource = "arcore_auto_depth_16bit"
                }
            }
        } catch (_: Throwable) {
            // Depth temporarily unavailable on this frame; RGB + 6DoF still logged cleanly
        }

        // Commit keyframe trigger & update live Floor-2 coverage heatmap
        lastKeyframePose = arPose
        val kfIndex = keyframeCounter.incrementAndGet()
        if (depth16 != null) depthKeyframeCounter.incrementAndGet()

        synchronized(trajectoryLock) {
            rawArTrajectory.add(arPose)
        }
        val mapped = if (align.isAligned) align.transformPoint(arPose.tx, arPose.ty, arPose.tz)
        else doubleArrayOf(arPose.tx, -arPose.tz, arPose.ty)
        stampCoverageFootprint(
            target = coverageCells,
            lx = mapped[0].toFloat(),
            ly = mapped[1].toFloat(),
            headingRad = align.cameraHeadingRad(arPose),
        )

        if (depthW > 0 && depthH > 0) {
            _liveState.value = _liveState.value.copy(
                depthResolution = "${depthW}x${depthH}",
                lastValidDepthRatio = validRatio,
            )
        }

        val job = PendingKeyframeWrite(
            index = kfIndex,
            sessionDir = dir,
            nv21 = nv21,
            rgbW = rgbW,
            rgbH = rgbH,
            depth16 = depth16,
            depthW = depthW,
            depthH = depthH,
            conf8 = conf8,
            confW = confW,
            confH = confH,
            depthSource = depthSource,
            validDepthRatio = validRatio,
            timestampNs = frame.timestamp,
            arPose = arPose,
            intrinsics = intrinsics,
            gyroNormRadS = gyroNorm,
            trackingState = frame.camera.trackingState.name,
        )
        pendingWriteCounter.incrementAndGet()
        if (!writeChannel.trySend(EncodeCommand.Keyframe(job)).isSuccess) {
            pendingWriteCounter.decrementAndGet()
        }
    }

    private fun persistKeyframeOnIo(job: PendingKeyframeWrite) {
        val tag = String.format(Locale.US, "%06d", job.index)
        val rgbRel = "frames/frame_$tag.jpg"
        val sharpness = ImageConversionUtils.computeCenterSharpness(job.nv21, job.rgbW, job.rgbH)
        val jpegBytes = ImageConversionUtils.nv21ToJpeg(job.nv21, job.rgbW, job.rgbH, quality = 92)
        FileOutputStream(File(job.sessionDir, rgbRel)).use { it.write(jpegBytes) }

        var depthRel: String? = null
        if (job.depth16 != null && job.depthW > 0 && job.depthH > 0) {
            depthRel = "depth/depth_$tag.png"
            val png16 = Png16Encoder.encodeGray16(job.depth16, job.depthW, job.depthH)
            FileOutputStream(File(job.sessionDir, depthRel)).use { it.write(png16) }
        }

        var confRel: String? = null
        if (job.conf8 != null && job.confW > 0 && job.confH > 0) {
            confRel = "conf/conf_$tag.png"
            val png8 = Png16Encoder.encodeGray8(job.conf8, job.confW, job.confH)
            FileOutputStream(File(job.sessionDir, confRel)).use { it.write(png8) }
        }

        val rec = KeyframeRecord(
            index = job.index,
            timestampNs = job.timestampNs,
            rgbRelPath = rgbRel,
            depthRelPath = depthRel,
            confRelPath = confRel,
            depthSource = job.depthSource,
            depthWidth = job.depthW,
            depthHeight = job.depthH,
            arPose = job.arPose,
            intrinsics = job.intrinsics,
            gyroNormRadS = job.gyroNormRadS,
            sharpnessScore = sharpness,
            validDepthRatio = job.validDepthRatio,
            trackingState = job.trackingState,
        )
        synchronized(keyframesLock) {
            keyframes.add(rec)
        }
        _liveState.value = _liveState.value.copy(lastSharpness = sharpness)
    }

    /** Logs detected ARCore horizontal/vertical architectural planes every 4 seconds for CAD snapping. */
    private fun maybeLogPlanes(timestampNs: Long) {
        val now = System.currentTimeMillis()
        if (now - lastPlaneLogMs < 4000L) return
        lastPlaneLogMs = now
        val dir = activeSessionDir ?: return
        val s = synchronized(sessionLock) { session } ?: return

        val trackedPlanes = runCatching {
            s.getAllTrackables(Plane::class.java)
                .filter { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null }
        }.getOrDefault(emptyList())

        _liveState.value = _liveState.value.copy(planeCount = trackedPlanes.size)
        if (trackedPlanes.isEmpty()) return

        val snapshotJson = JSONObject().apply {
            put("t_ns", timestampNs)
            put("planes", JSONArray().apply {
                for (pl in trackedPlanes) {
                    val cp = pl.centerPose
                    val normal = FloatArray(3)
                    cp.getTransformedAxis(1, 1.0f, normal, 0)
                    put(JSONObject().apply {
                        put("type", pl.type.name)
                        put("extent_x", pl.extentX)
                        put("extent_z", pl.extentZ)
                        put("center_ar", JSONArray(listOf(cp.tx(), cp.ty(), cp.tz())))
                        put("normal_ar", JSONArray(listOf(normal[0], normal[1], normal[2])))
                    })
                }
            })
        }.toString()

        writeChannel.trySend(EncodeCommand.Planes(dir, snapshotJson))
    }

    /** Paints a 3.5 m wide camera-frustum footprint across the Floor-2 coverage grid (0.75 m cells). */
    private fun stampCoverageFootprint(
        target: MutableSet<CoverageCell>,
        lx: Float,
        ly: Float,
        headingRad: Double,
    ) {
        val fwdX = cos(headingRad).toFloat()
        val fwdY = sin(headingRad).toFloat()
        val sideX = -fwdY
        val sideY = fwdX

        // Stamp observer footprint + forward frustum cone up to 4.5 m
        val steps = listOf(0.0f, 1.2f, 2.4f, 3.6f, 4.5f)
        for (d in steps) {
            val halfWidth = 0.8f + d * 0.55f
            var s = -halfWidth
            while (s <= halfWidth) {
                val px = lx + fwdX * d + sideX * s
                val py = ly + fwdY * d + sideY * s
                val gx = floor(px / COVERAGE_CELL_SIZE_M).toInt()
                val gy = floor(py / COVERAGE_CELL_SIZE_M).toInt()
                target.add(CoverageCell(gx, gy))
                s += COVERAGE_CELL_SIZE_M * 0.85f
            }
        }
    }

    private fun buildFloor2TrajectorySnapshot(align: AlignmentTransform): List<Pair<Float, Float>> {
        val raw = synchronized(trajectoryLock) { rawArTrajectory.toList() }
        return raw.map { p ->
            val m = if (align.isAligned) align.transformPoint(p.tx, p.ty, p.tz)
            else doubleArrayOf(p.tx, -p.tz, p.ty)
            m[0].toFloat() to m[1].toFloat()
        }
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.rotation ?: Surface.ROTATION_0
            } else {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            }
        } catch (_: Throwable) {
            Surface.ROTATION_0
        }
    }
}
