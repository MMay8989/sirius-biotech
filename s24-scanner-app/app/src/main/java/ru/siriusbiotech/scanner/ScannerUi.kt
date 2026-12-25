package ru.siriusbiotech.scanner

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.opengl.GLSurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Dark-HUD palette engineered for field visibility & OLED battery efficiency on S24 Ultra
private val BgObsidian = Color(0xFF0A0E14)
private val CardSlate = Color(0xFF121822)
private val CardBorder = Color(0xFF233044)
private val AccentCyan = Color(0xFF00E5FF)
private val AccentEmerald = Color(0xFF00E676)
private val AccentAmber = Color(0xFFFFB300)
private val AccentCoral = Color(0xFFFF5252)
private val TextPrimary = Color(0xFFF0F4FA)
private val TextSecondary = Color(0xFF8FA2B7)

val ScannerDarkScheme = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentEmerald,
    tertiary = AccentAmber,
    background = BgObsidian,
    surface = CardSlate,
    onPrimary = Color(0xFF00141A),
    onBackground = TextPrimary,
    onSurface = TextPrimary,
)

@Composable
fun S24ScannerScreen(
    permissionsGranted: Boolean,
    onRequestPermissions: () -> Unit,
    scanner: ArCoreDepthScanner,
    arState: ArScannerLiveState,
    sensorStats: SensorWifiLiveStats,
    probeReport: HardwareProbeReport?,
    floor2Map: Floor2MapData?,
    alignment: AlignmentTransform,
    correspondences: List<AnchorCorrespondence>,
    heroProgress: HeroBurstProgress,
    heroBurstCount: Int,
    sessionActive: Boolean,
    sessionId: String?,
    exportSummary: ExportSummary?,
    statusToast: String?,
    onToggleCapture: () -> Unit,
    onManualKeyframe: () -> Unit,
    onToggleDenseMode: (Boolean) -> Unit,
    onToggleFixedFocus: (Boolean) -> Unit,
    onAddAnchor: (Floor2AnchorPoint) -> Unit,
    onUndoAnchor: () -> Unit,
    onClearAnchors: () -> Unit,
    onToggleAlignmentMode: (AlignmentMode) -> Unit,
    onLaunchHeroBurst: (HeroZone, HeroLensChoice, Int, Boolean) -> Unit,
    onExportSession: () -> Unit,
    onDismissExportSummary: () -> Unit,
    onRefreshProbe: () -> Unit,
    onBindGlSurfaceView: (GLSurfaceView) -> Unit,
) {
    var showHardwareSheet by remember { mutableStateOf(false) }
    var showAnchorPicker by remember { mutableStateOf(false) }
    var showHeroBurstDialog by remember { mutableStateOf(false) }
    var mapTapAnchorMode by remember { mutableStateOf(false) }

    MaterialTheme(colorScheme = ScannerDarkScheme) {
        Surface(modifier = Modifier.fillMaxSize(), color = BgObsidian) {
            if (!permissionsGranted) {
                PermissionGateView(
                    probeReport = probeReport,
                    onRequestPermissions = onRequestPermissions,
                )
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 1. Top Telemetry & Gyro Blur HUD Bar
                    TopHudStrip(
                        probeReport = probeReport,
                        arState = arState,
                        sensorStats = sensorStats,
                        sessionId = sessionId,
                        onOpenHardwareProbe = {
                            onRefreshProbe()
                            showHardwareSheet = true
                        },
                    )

                    // 2. Top Half: Live ARCore Viewfinder + Overlay Counters
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.47f)
                            .background(Color.Black)
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                GLSurfaceView(ctx).apply {
                                    preserveEGLContextOnPause = true
                                    setEGLContextClientVersion(3)
                                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                                    setRenderer(scanner)
                                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                                    onBindGlSurfaceView(this)
                                }
                            },
                        )

                        // Left viewfinder telemetry chips
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HudChip(
                                label = "KF ${arState.keyframeCount}  ·  D16 ${arState.depthKeyframeCount}",
                                accent = AccentEmerald,
                            )
                            HudChip(
                                label = "PTS ${arState.sparsePointCount}  ·  PLN ${arState.planeCount}",
                                accent = AccentCyan,
                            )
                            HudChip(
                                label = "CPU ${arState.cpuImageResolution} · D ${arState.depthResolution}",
                                accent = TextSecondary,
                            )
                            if (arState.blurGatedRejectCount > 0 || arState.pendingEncodeCount > 0) {
                                HudChip(
                                    label = "Blur-skip ${arState.blurGatedRejectCount} · IO Q:${arState.pendingEncodeCount}",
                                    accent = AccentAmber,
                                )
                            }
                        }

                        // Right viewfinder sensor & radio chips
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HudChip(
                                label = String.format(Locale.US, "IMU %.0fHz · MAG %.0fµT", sensorStats.imuHz, sensorStats.magNormUt),
                                accent = AccentCyan,
                            )
                            HudChip(
                                label = "Wi-Fi ${sensorStats.lastWifiApCount} AP" +
                                    if (sensorStats.rttCapableApCount > 0) " · RTT ${sensorStats.rttCapableApCount}" else " · Scans ${sensorStats.wifiScans}",
                                accent = if (sensorStats.isScanThrottleEnabled) AccentAmber else AccentEmerald,
                            )
                            HudChip(
                                label = String.format(Locale.US, "Baro %.1f hPa · Hero %d", sensorStats.pressureHpa, heroBurstCount),
                                accent = TextSecondary,
                            )
                        }

                        // Bottom viewfinder quick toggles & blur alert
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Color(0x990A0E14))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniToggleChip(
                                    text = if (arState.denseHeroBaseline) "Шаг 0.25м" else "Шаг 0.45м",
                                    active = arState.denseHeroBaseline,
                                    onClick = { onToggleDenseMode(!arState.denseHeroBaseline) },
                                )
                                MiniToggleChip(
                                    text = if (arState.focusModeFixed) "AF: Фикс" else "AF: Авто",
                                    active = arState.focusModeFixed,
                                    onClick = { onToggleFixedFocus(!arState.focusModeFixed) },
                                )
                            }

                            if (arState.isBlurring) {
                                Text(
                                    text = String.format(Locale.US, "МЕДЛЕННЕЕ! %.2f rad/s", sensorStats.gyroNormRadS),
                                    color = AccentCoral,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            } else if (arState.arError != null) {
                                Text(
                                    text = arState.arError,
                                    color = AccentCoral,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else if (statusToast != null) {
                                Text(
                                    text = statusToast,
                                    color = AccentEmerald,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            MiniToggleChip(
                                text = "+Кадр",
                                active = arState.isCapturing,
                                onClick = onManualKeyframe,
                            )
                        }

                        // Active Hero Burst overlay while ARCore is paused
                        if (heroProgress.active) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xCC0A0E14)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(24.dp),
                                ) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(36.dp))
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = heroProgress.statusText,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    LinearProgressIndicator(
                                        progress = {
                                            if (heroProgress.targetInBurst > 0) {
                                                heroProgress.capturedInBurst.toFloat() / heroProgress.targetInBurst.toFloat()
                                            } else 0f
                                        },
                                        modifier = Modifier.fillMaxWidth(0.75f),
                                        color = AccentAmber,
                                    )
                                }
                            }
                        }
                    }

                    // 3. Bottom Half: Split Floor-2 Mini-Map + Coverage Heatmap + Aligner Controls
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.53f)
                            .background(BgObsidian)
                    ) {
                        // Alignment RMS header strip
                        AlignmentStatusBar(
                            alignment = alignment,
                            coverageAreaM2 = arState.coverageAreaM2,
                            mapTapAnchorMode = mapTapAnchorMode,
                            onToggleTapMode = { mapTapAnchorMode = !mapTapAnchorMode },
                            onToggleMode = {
                                val next = if (alignment.mode == AlignmentMode.SE2_RIGID) {
                                    AlignmentMode.SIM3_SCALE
                                } else {
                                    AlignmentMode.SE2_RIGID
                                }
                                onToggleAlignmentMode(next)
                            },
                            onUndo = onUndoAnchor,
                            onClear = onClearAnchors,
                        )

                        // Interactive floor2.bin Canvas with painted green coverage cells & trajectory
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = 1.dp,
                                    color = if (mapTapAnchorMode) AccentAmber else CardBorder,
                                    shape = RoundedCornerShape(10.dp),
                                )
                        ) {
                            if (floor2Map != null) {
                                Floor2MiniMapCanvas(
                                    map = floor2Map,
                                    arState = arState,
                                    alignment = alignment,
                                    correspondences = correspondences,
                                    tapToAnchorEnabled = mapTapAnchorMode,
                                    onMapTappedForAnchor = { lx, ly ->
                                        mapTapAnchorMode = false
                                        val nearest = floor2Map.anchors.minByOrNull {
                                            val dx = it.lx - lx; val dy = it.ly - ly; dx * dx + dy * dy
                                        }
                                        val distSq = nearest?.let {
                                            val dx = it.lx - lx; val dy = it.ly - ly; dx * dx + dy * dy
                                        } ?: Double.MAX_VALUE
                                        val picked = if (nearest != null && distSq <= 36.0) {
                                            nearest
                                        } else {
                                            Floor2AnchorPoint(
                                                id = "tap_${System.currentTimeMillis()}",
                                                label = String.format(Locale.US, "Точка (%.1f, %.1f)", lx, ly),
                                                subtitle = "Указана на плане 2 этажа",
                                                lx = lx,
                                                ly = ly,
                                            )
                                        }
                                        onAddAnchor(picked)
                                    },
                                )
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("Загрузка floor2.bin…", color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }

                        // Quick Floor-2 Anchor Tap Chips
                        if (floor2Map != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Якорь:",
                                    color = AccentAmber,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                for (anchor in floor2Map.quickAnchors) {
                                    val tapped = correspondences.any { it.anchor.label == anchor.label }
                                    Surface(
                                        color = if (tapped) Color(0x3300E676) else CardSlate,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .border(
                                                1.dp,
                                                if (tapped) AccentEmerald else CardBorder,
                                                RoundedCornerShape(16.dp),
                                            )
                                            .clickable { onAddAnchor(anchor) },
                                    ) {
                                        Text(
                                            text = anchor.label,
                                            color = if (tapped) AccentEmerald else TextPrimary,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                                Surface(
                                    color = Color(0x2200E5FF),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .border(1.dp, AccentCyan, RoundedCornerShape(16.dp))
                                        .clickable { showAnchorPicker = true },
                                ) {
                                    Text(
                                        text = "Все точки (${floor2Map.anchors.size})…",
                                        color = AccentCyan,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }

                        // 4. Bottom Primary Control Dock
                        BottomControlDock(
                            isCapturing = arState.isCapturing,
                            sessionActive = sessionActive,
                            keyframeCount = arState.keyframeCount,
                            heroBusy = heroProgress.active,
                            onToggleCapture = onToggleCapture,
                            onOpenAnchorPicker = { showAnchorPicker = true },
                            onOpenHeroBurst = { showHeroBurstDialog = true },
                            onExport = onExportSession,
                        )
                    }
                }
            }
        }

        // Modals
        if (showHardwareSheet && probeReport != null) {
            HardwareReadinessDialog(
                report = probeReport,
                onRefresh = onRefreshProbe,
                onDismiss = { showHardwareSheet = false },
            )
        }

        if (showAnchorPicker && floor2Map != null) {
            AnchorPickerDialog(
                anchors = floor2Map.anchors,
                correspondences = correspondences,
                onSelect = {
                    onAddAnchor(it)
                    showAnchorPicker = false
                },
                onEnableMapTap = {
                    mapTapAnchorMode = true
                    showAnchorPicker = false
                },
                onDismiss = { showAnchorPicker = false },
            )
        }

        if (showHeroBurstDialog) {
            HeroBurstDialog(
                probeReport = probeReport,
                onStartBurst = { zone, lens, count, hyperfocal ->
                    showHeroBurstDialog = false
                    onLaunchHeroBurst(zone, lens, count, hyperfocal)
                },
                onDismiss = { showHeroBurstDialog = false },
            )
        }

        if (exportSummary != null) {
            ExportResultDialog(
                summary = exportSummary,
                onDismiss = onDismissExportSummary,
            )
        }
    }
}

@Composable
private fun TopHudStrip(
    probeReport: HardwareProbeReport?,
    arState: ArScannerLiveState,
    sensorStats: SensorWifiLiveStats,
    sessionId: String?,
    onOpenHardwareProbe: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardSlate)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Device & Hardware Readiness Button
        Surface(
            color = Color(0xFF1A2433),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .border(1.dp, AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenHardwareProbe),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Default.Memory, contentDescription = "HW", tint = AccentCyan, modifier = Modifier.size(15.dp))
                Text(
                    text = "${probeReport?.model ?: "S24U"} · ${probeReport?.readinessPercent ?: 0}%",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Tracking status pill
        val trackColor = when (arState.trackingState) {
            "TRACKING" -> AccentEmerald
            "HERO_BURST" -> AccentAmber
            else -> AccentCoral
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(trackColor)
            )
            Text(
                text = if (sessionId != null && arState.isCapturing) "REC · ${arState.trackingState}" else arState.trackingState,
                color = trackColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Live Gyro Blur Gauge (< 0.45 rad/s threshold)
        val gyro = sensorStats.gyroNormRadS
        val gyroColor = when {
            gyro >= ArCoreDepthScanner.GYRO_BLUR_LIMIT_RAD_S -> AccentCoral
            gyro >= 0.30f -> AccentAmber
            else -> AccentEmerald
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (sensorStats.isScanThrottleEnabled) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = "Wi-Fi throttle",
                    tint = AccentAmber,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onOpenHardwareProbe),
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = String.format(Locale.US, "ω %.2f / 0.45", gyro),
                    color = gyroColor,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFF233044))
                ) {
                    val frac = (gyro / (ArCoreDepthScanner.GYRO_BLUR_LIMIT_RAD_S * 1.4f)).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(frac)
                            .height(4.dp)
                            .background(gyroColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun AlignmentStatusBar(
    alignment: AlignmentTransform,
    coverageAreaM2: Float,
    mapTapAnchorMode: Boolean,
    onToggleTapMode: () -> Unit,
    onToggleMode: () -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val statusStr = when {
                mapTapAnchorMode -> "Нажмите на плане 2 этажа, чтобы закрепить текущую позицию"
                alignment.isAligned -> String.format(
                    Locale.US,
                    "%s · RMS %.1f см · s=%.3f · %d тчк · Покрытие %.0f м²",
                    if (alignment.mode == AlignmentMode.SIM3_SCALE) "Sim(3)" else "SE(2)",
                    alignment.rmsErrorCm,
                    alignment.scale,
                    alignment.anchorCount,
                    coverageAreaM2,
                )
                alignment.anchorCount == 1 -> "1 якорь задан — пройдите ≥3 м и закрепите 2-ю точку"
                else -> String.format(Locale.US, "2 этаж (floor2.bin) · Закрепите 2+ точки · %.0f м²", coverageAreaM2)
            }
            Text(
                text = statusStr,
                color = when {
                    mapTapAnchorMode -> AccentAmber
                    alignment.isAligned && alignment.rmsErrorCm <= 15.0 -> AccentEmerald
                    alignment.isAligned -> AccentAmber
                    else -> TextSecondary
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (alignment.scaleWarning != null) {
                Text(
                    text = alignment.scaleWarning,
                    color = AccentAmber,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniToggleChip(
                text = if (alignment.mode == AlignmentMode.SIM3_SCALE) "Sim(3)" else "SE(2)",
                active = alignment.mode == AlignmentMode.SIM3_SCALE,
                onClick = onToggleMode,
            )
            MiniToggleChip(
                text = if (mapTapAnchorMode) "Отмена" else "Тап",
                active = mapTapAnchorMode,
                onClick = onToggleTapMode,
            )
            if (alignment.anchorCount > 0) {
                IconButton(onClick = onUndo, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo anchor", tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onClear, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Clear anchors", tint = AccentCoral, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/**
 * Interactive high-FPS Floor-2 vector mini-map (`floor2.bin`) with:
 *  - Pre-rendered high-res blueprint bitmap (`room_xy` + `wall_xy` + `door_xy` + `stair_xy`)
 *  - Live painted emerald coverage cells (`0.75 m x 0.75 m`)
 *  - Live cyan trajectory & directional heading chevron
 *  - Amber anchor pins & pinch/pan/tap-to-anchor gestures
 */
@Composable
private fun Floor2MiniMapCanvas(
    map: Floor2MapData,
    arState: ArScannerLiveState,
    alignment: AlignmentTransform,
    correspondences: List<AnchorCorrespondence>,
    tapToAnchorEnabled: Boolean,
    onMapTappedForAnchor: (Double, Double) -> Unit,
) {
    var blueprint by remember(map) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(map) {
        blueprint = withContext(Dispatchers.Default) { renderFloor2Blueprint(map) }
    }

    val minX = map.bbox[0]
    val minY = map.bbox[1]
    val maxX = map.bbox[2]
    val maxY = map.bbox[3]
    val worldW = (maxX - minX).coerceAtLeast(1f)
    val worldH = (maxY - minY).coerceAtLeast(1f)

    var zoom by remember { mutableFloatStateOf(1.15f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var canvasW by remember { mutableFloatStateOf(1f) }
    var canvasH by remember { mutableFloatStateOf(1f) }

    fun baseScale(): Float = minOf(canvasW / worldW, canvasH / worldH) * 0.94f * zoom

    fun worldToScreen(wx: Float, wy: Float): Offset {
        val sc = baseScale()
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val sx = canvasW * 0.5f + panX + (wx - cx) * sc
        val sy = canvasH * 0.5f + panY - (wy - cy) * sc
        return Offset(sx, sy)
    }

    fun screenToWorld(sx: Float, sy: Float): Pair<Double, Double> {
        val sc = baseScale().coerceAtLeast(1e-4f)
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val wx = cx + (sx - canvasW * 0.5f - panX) / sc
        val wy = cy - (sy - canvasH * 0.5f - panY) / sc
        return wx.toDouble() to wy.toDouble()
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0C121B))) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        zoom = (zoom * gestureZoom).coerceIn(0.6f, 14f)
                        panX += pan.x
                        panY += pan.y
                    }
                }
                .pointerInput(tapToAnchorEnabled) {
                    detectTapGestures { offset ->
                        if (tapToAnchorEnabled) {
                            val (wx, wy) = screenToWorld(offset.x, offset.y)
                            onMapTappedForAnchor(wx, wy)
                        }
                    }
                }
        ) {
            canvasW = size.width
            canvasH = size.height

            // 1. Pre-rendered floor2.bin blueprint
            val bmp = blueprint
            if (bmp != null) {
                val tl = worldToScreen(minX, maxY)
                val br = worldToScreen(maxX, minY)
                drawImage(
                    image = bmp,
                    dstOffset = IntOffset(tl.x.roundToInt(), tl.y.roundToInt()),
                    dstSize = IntSize((br.x - tl.x).roundToInt().coerceAtLeast(1), (br.y - tl.y).roundToInt().coerceAtLeast(1)),
                )
            }

            val sc = baseScale()
            val cellSizePx = (ArCoreDepthScanner.COVERAGE_CELL_SIZE_M * sc).coerceAtLeast(2.5f)

            // 2. Painted green coverage heatmap cells across Floor 2
            val cells = arState.coverageCells
            if (cells.isNotEmpty()) {
                val cellColor = AccentEmerald.copy(alpha = 0.42f)
                for (c in cells) {
                    val wx = c.gx * ArCoreDepthScanner.COVERAGE_CELL_SIZE_M
                    val wy = (c.gy + 1) * ArCoreDepthScanner.COVERAGE_CELL_SIZE_M
                    val p = worldToScreen(wx, wy)
                    drawRect(
                        color = cellColor,
                        topLeft = p,
                        size = Size(cellSizePx, cellSizePx),
                    )
                }
            }

            // 3. Key Floor-2 quick anchor landmarks (dim markers)
            for (a in map.quickAnchors) {
                val pt = worldToScreen(a.lx.toFloat(), a.ly.toFloat())
                drawCircle(color = Color(0xFF4F6B8A), radius = 3.5f, center = pt)
            }

            // 4. Live cyan trajectory polyline
            val traj = arState.trajectoryFloor2
            if (traj.size >= 2) {
                val path = Path()
                val p0 = worldToScreen(traj[0].first, traj[0].second)
                path.moveTo(p0.x, p0.y)
                for (i in 1 until traj.size) {
                    val pi = worldToScreen(traj[i].first, traj[i].second)
                    path.lineTo(pi.x, pi.y)
                }
                drawPath(path, color = AccentCyan, style = Stroke(width = 3f, cap = StrokeCap.Round))
            }

            // 5. Tapped Floor-2 anchor pins (amber rings)
            for (c in correspondences) {
                val pt = worldToScreen(c.anchor.lx.toFloat(), c.anchor.ly.toFloat())
                drawCircle(color = AccentAmber.copy(alpha = 0.28f), radius = 14f, center = pt)
                drawCircle(color = AccentAmber, radius = 6f, center = pt)
                drawCircle(color = BgObsidian, radius = 2.5f, center = pt)
            }

            // 6. Live user position & heading arrow
            val curPose = arState.currentFloor2Pose ?: arState.currentArPose?.let {
                Pose6DoF(it.tx, -it.tz, it.ty, it.qx, it.qy, it.qz, it.qw)
            }
            if (curPose != null) {
                val pos = worldToScreen(curPose.tx.toFloat(), curPose.ty.toFloat())
                val h = arState.currentFloor2HeadingRad
                val tipX = pos.x + (cos(h) * 18.0).toFloat()
                val tipY = pos.y - (sin(h) * 18.0).toFloat()
                drawLine(color = AccentCyan, start = pos, end = Offset(tipX, tipY), strokeWidth = 3.5f, cap = StrokeCap.Round)
                drawCircle(color = Color.White, radius = 6.5f, center = pos)
                drawCircle(color = if (alignment.isAligned) AccentEmerald else AccentCyan, radius = 4.5f, center = pos)
            }
        }

        // Recenter / reset zoom button
        Surface(
            color = Color(0xAA121822),
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(32.dp)
                .clickable {
                    zoom = 1.15f
                    panX = 0f
                    panY = 0f
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MyLocation, contentDescription = "Reset map view", tint = AccentCyan, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun renderFloor2Blueprint(map: Floor2MapData): ImageBitmap {
    val minX = map.bbox[0]
    val minY = map.bbox[1]
    val maxX = map.bbox[2]
    val maxY = map.bbox[3]
    val wM = (maxX - minX).coerceAtLeast(1f)
    val hM = (maxY - minY).coerceAtLeast(1f)

    val bmpW = 1400
    val bmpH = ((hM / wM) * bmpW).roundToInt().coerceIn(400, 1600)
    val sx = bmpW / wM
    val sy = bmpH / hM

    fun tx(x: Float) = (x - minX) * sx
    fun ty(y: Float) = (maxY - y) * sy

    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(0xFF0C121B.toInt())

    // 1. Rooms filled dark slate
    val roomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF172231.toInt()
    }
    val roomPath = AndroidPath()
    val rxy = map.roomXY
    val ridx = map.roomIdx
    var i = 0
    while (i + 2 < ridx.size) {
        val i0 = ridx[i] * 2
        val i1 = ridx[i + 1] * 2
        val i2 = ridx[i + 2] * 2
        if (i0 + 1 < rxy.size && i1 + 1 < rxy.size && i2 + 1 < rxy.size) {
            roomPath.moveTo(tx(rxy[i0]), ty(rxy[i0 + 1]))
            roomPath.lineTo(tx(rxy[i1]), ty(rxy[i1 + 1]))
            roomPath.lineTo(tx(rxy[i2]), ty(rxy[i2 + 1]))
            roomPath.close()
        }
        i += 3
    }
    canvas.drawPath(roomPath, roomPaint)

    // 2. Crisp architectural walls (floor2.bin wall_xy)
    val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF56708E.toInt()
    }
    val wallPath = AndroidPath()
    val wxy = map.wallXY
    val widx = map.wallIdx
    i = 0
    while (i + 2 < widx.size) {
        val i0 = widx[i] * 2
        val i1 = widx[i + 1] * 2
        val i2 = widx[i + 2] * 2
        if (i0 + 1 < wxy.size && i1 + 1 < wxy.size && i2 + 1 < wxy.size) {
            wallPath.moveTo(tx(wxy[i0]), ty(wxy[i0 + 1]))
            wallPath.lineTo(tx(wxy[i1]), ty(wxy[i1 + 1]))
            wallPath.lineTo(tx(wxy[i2]), ty(wxy[i2 + 1]))
            wallPath.close()
        }
        i += 3
    }
    canvas.drawPath(wallPath, wallPaint)

    // 3. Escalators / stairs (cyan tint)
    val stairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
        color = 0xFF00ACC1.toInt()
    }
    val sxy = map.stairXY
    var s = 0
    while (s + 3 < sxy.size) {
        canvas.drawLine(tx(sxy[s]), ty(sxy[s + 1]), tx(sxy[s + 2]), ty(sxy[s + 3]), stairPaint)
        s += 4
    }

    // 4. Priority labels baked onto blueprint
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9EB4CA.toInt()
        textSize = 20f
        textAlign = Paint.Align.CENTER
    }
    for (a in map.quickAnchors) {
        canvas.drawText(a.label, tx(a.lx.toFloat()), ty(a.ly.toFloat()) - 8f, textPaint)
    }

    return bmp.asImageBitmap()
}

@Composable
private fun BottomControlDock(
    isCapturing: Boolean,
    sessionActive: Boolean,
    keyframeCount: Int,
    heroBusy: Boolean,
    onToggleCapture: () -> Unit,
    onOpenAnchorPicker: () -> Unit,
    onOpenHeroBurst: () -> Unit,
    onExport: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardSlate)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Primary Start / Pause / Resume
        Button(
            onClick = onToggleCapture,
            enabled = !heroBusy,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isCapturing) AccentAmber else AccentEmerald,
                contentColor = Color(0xFF061018),
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier.weight(1.25f),
        ) {
            Icon(
                imageVector = if (isCapturing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = when {
                    isCapturing -> "Пауза"
                    sessionActive -> "Продолж."
                    else -> "Старт"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            )
        }

        // Anchor tap button
        OutlinedButton(
            onClick = onOpenAnchorPicker,
            enabled = !heroBusy,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            modifier = Modifier.weight(1.05f),
        ) {
            Icon(Icons.Default.Place, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(3.dp))
            Text("Якорь", color = TextPrimary, fontSize = 11.sp, maxLines = 1)
        }

        // Hero Ultra-Wide 13mm / Wide 23mm Camera2 Burst button
        OutlinedButton(
            onClick = onOpenHeroBurst,
            enabled = !heroBusy,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            modifier = Modifier.weight(1.05f),
        ) {
            Icon(Icons.Default.CameraAlt, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(3.dp))
            Text("Hero 13", color = TextPrimary, fontSize = 11.sp, maxLines = 1)
        }

        // Export COLMAP + Nerfstudio + IMU/Wi-Fi
        Button(
            onClick = onExport,
            enabled = sessionActive && !heroBusy,
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentCyan,
                contentColor = Color(0xFF00141A),
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            modifier = Modifier.weight(1.0f),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(3.dp))
            Text(
                text = if (keyframeCount > 0) "Эксп." else "Эксп.",
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun HudChip(label: String, accent: Color) {
    Surface(
        color = Color(0xB80A0E14),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.border(0.75.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp)),
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun MiniToggleChip(text: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) AccentCyan.copy(alpha = 0.22f) else Color(0xAA182230),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .border(0.8.dp, if (active) AccentCyan else CardBorder, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = text,
            color = if (active) AccentCyan else TextPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PermissionGateView(
    probeReport: HardwareProbeReport?,
    onRequestPermissions: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.Memory, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            text = "S24 Ultra Floor-2 Scanner",
            color = TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Для захвата ARCore 6DoF + 16-bit Raw Depth, 13mm Ultra-Wide Hero-серий, 200 Hz IMU/Mag/Baro и Wi-Fi / 802.11mc RTT нужны разрешения камеры и геолокации.",
            color = TextSecondary,
            fontSize = 13.sp,
        )
        if (probeReport != null) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Устройство: ${probeReport.model} (${probeReport.socModel}) · Камер: ${probeReport.rearCameras.size}",
                color = AccentEmerald,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onRequestPermissions,
            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color(0xFF00141A)),
        ) {
            Text("Выдать разрешения", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HardwareReadinessDialog(
    report: HardwareProbeReport,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSlate,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "S24 Hardware Readiness · ${report.readinessPercent}%",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = "${report.model} (${report.device}) · Android ${report.androidRelease} · ${String.format(Locale.US, "%.1f", report.totalRamGb)} GB",
                        color = AccentCyan,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // ARCore & Depth status
                SectionHeader("ARCore & 16-bit Depth")
                ProbeRow("ARCore Status", "${report.arCoreAvailability} (v${report.arCoreVersionName ?: "?"})", report.arCoreAvailability.startsWith("SUPPORTED"))
                ProbeRow("DepthMode.AUTOMATIC", report.arCoreDepthAutomaticSupported?.toString() ?: "откроется с сессией", report.arCoreDepthAutomaticSupported == true)
                ProbeRow("Raw Depth 16-bit", report.arCoreRawDepthSupported?.toString() ?: "откроется с сессией", report.arCoreRawDepthSupported == true)
                ProbeRow("Camera2 ToF DEPTH_OUTPUT", if (report.hasHardwareToFDepth) "Есть ToF" else "Нет (норма S24U -> ARCore Depth)", true)

                HorizontalDivider(color = CardBorder)

                // Wi-Fi & 802.11mc RTT
                SectionHeader("Wi-Fi & IEEE 802.11mc RTT")
                ProbeRow("FEATURE_WIFI_RTT", if (report.hasWifiRttFeature) "Supported" else "No", report.hasWifiRttFeature)
                ProbeRow("RTT Available Now", if (report.isWifiRttAvailableNow) "READY" else "Unavailable (RSSI mode)", report.isWifiRttAvailableNow)
                ProbeRow("Wi-Fi Scan Throttling", if (report.isWifiScanThrottleEnabled) "ВКЛЮЧЕН! Отключите в Dev Opts" else "Выключен (быстрые сканы)", !report.isWifiScanThrottleEnabled)
                ProbeRow("Bands", "5GHz=${report.supports5Ghz} · 6GHz=${report.supports6Ghz}", true)

                HorizontalDivider(color = CardBorder)

                // Rear Cameras
                SectionHeader("Camera2 Rear Logical & Physical (${report.rearCameras.size})")
                for (cam in report.rearCameras) {
                    val parentTag = cam.parentLogicalId?.let { " [phys under $it]" } ?: if (cam.isLogical) " [logical:${cam.physicalSubIds.joinToString(",")}]" else " [public]"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0E1520), RoundedCornerShape(6.dp))
                            .padding(6.dp)
                    ) {
                        Text(
                            text = "ID ${cam.cameraId}$parentTag · ${cam.role.labelRu}",
                            color = AccentCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "f=%.2fmm (eq %.0fmm · %.0f° FOV) · %.1fx%.1fmm · JPEG %dx%d · OIS=%s RAW=%s",
                                cam.focalLengthMm, cam.eq35mmFocal, cam.diagFovDeg,
                                cam.sensorWidthMm, cam.sensorHeightMm,
                                cam.maxJpegW, cam.maxJpegH,
                                if (cam.supportsOis) "Y" else "N",
                                if (cam.supportsRaw) "Y" else "N",
                            ),
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }

                HorizontalDivider(color = CardBorder)

                // Sensors
                SectionHeader("IMU / Magnetometer / Barometer")
                for (s in report.sensors) {
                    ProbeRow(
                        label = s.roleLabel,
                        value = if (s.present) {
                            String.format(Locale.US, "%s · %.0fHz · FIFO %d", s.name.take(22), s.maxRateHz, s.fifoMax)
                        } else {
                            "Отсутствует"
                        },
                        ok = s.present,
                    )
                }

                if (report.warnings.isNotEmpty()) {
                    HorizontalDivider(color = CardBorder)
                    SectionHeader("Рекомендации перед сканом")
                    for (w in report.warnings) {
                        Text("• $w", color = AccentAmber, fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRefresh) { Text("Обновить", color = AccentCyan) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть", color = TextPrimary) }
        },
    )
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        color = TextPrimary,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
    )
}

@Composable
private fun ProbeRow(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextSecondary, fontSize = 11.sp, modifier = Modifier.weight(0.45f))
        Text(
            text = value,
            color = if (ok) AccentEmerald else AccentAmber,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(0.55f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AnchorPickerDialog(
    anchors: List<Floor2AnchorPoint>,
    correspondences: List<AnchorCorrespondence>,
    onSelect: (Floor2AnchorPoint) -> Unit,
    onEnableMapTap: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(anchors, query) {
        if (query.isBlank()) anchors
        else anchors.filter {
            it.label.contains(query, ignoreCase = true) || it.subtitle.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSlate,
        title = {
            Text("Закрепить точку на 2 этаже", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(390.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Поиск: Вход № 1, Атом, Стенд 9…", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onEnableMapTap, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Place, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Указать произвольную точку тапом по карте", fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(filtered, key = { it.id }) { a ->
                        val existing = correspondences.firstOrNull { it.anchor.label == a.label }
                        Surface(
                            color = if (existing != null) Color(0x2200E676) else Color(0xFF0E1520),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(a) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(a.label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    val sub = if (a.subtitle.isNotEmpty()) "${a.subtitle} · " else ""
                                    Text(
                                        text = String.format(Locale.US, "%s(%.1f, %.1f м)", sub, a.lx, a.ly),
                                        color = TextSecondary,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                                if (existing != null) {
                                    Text(
                                        text = String.format(Locale.US, "±%.1f см", existing.residualCm),
                                        color = AccentEmerald,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть", color = AccentCyan) }
        },
    )
}

@Composable
private fun HeroBurstDialog(
    probeReport: HardwareProbeReport?,
    onStartBurst: (HeroZone, HeroLensChoice, Int, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedZone by remember { mutableStateOf(HeroZone.ATRIUM) }
    var selectedLens by remember { mutableStateOf(HeroLensChoice.ULTRA_WIDE_13MM) }
    var frameCount by remember { mutableIntStateOf(5) }
    var lockHyperfocal by remember { mutableStateOf(true) }

    val uwInfo = probeReport?.bestUltraWideCamera()
    val wideInfo = probeReport?.bestWideCamera()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSlate,
        title = {
            Text("Hero Photogrammetry Burst (Camera2)", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "ARCore временно ставится на паузу, Camera2 снимает серию кадров 4:3 с жёсткой оптикой (OIS=OFF, EIS=OFF), затем ARCore автоматически возвращается.",
                    color = TextSecondary,
                    fontSize = 11.sp,
                )

                SectionHeader("Зона 2 этажа")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (z in HeroZone.entries) {
                        FilterChip(
                            selected = selectedZone == z,
                            onClick = { selectedZone = z },
                            label = { Text(z.labelRu, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentCyan.copy(alpha = 0.25f)),
                        )
                    }
                }

                SectionHeader("Объектив S24 Ultra")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (lens in HeroLensChoice.entries) {
                        val info = if (lens == HeroLensChoice.ULTRA_WIDE_13MM) uwInfo else wideInfo
                        val details = info?.let {
                            String.format(Locale.US, "ID %s · %.0fmm eq · %dx%d", it.cameraId, it.eq35mmFocal, it.maxJpegW, it.maxJpegH)
                        } ?: "автовыбор"
                        Surface(
                            color = if (selectedLens == lens) AccentCyan.copy(alpha = 0.18f) else Color(0xFF0E1520),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, if (selectedLens == lens) AccentCyan else CardBorder, RoundedCornerShape(8.dp))
                                .clickable { selectedLens = lens },
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(lens.labelRu, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(details, color = TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }

                SectionHeader("Число кадров в серии")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in listOf(3, 5, 8)) {
                        FilterChip(
                            selected = frameCount == n,
                            onClick = { frameCount = n },
                            label = { Text("$n кадров", fontSize = 11.sp) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Гиперфокал (~2.5 м, без focus-breathing)", color = TextPrimary, fontSize = 11.sp)
                    Switch(checked = lockHyperfocal, onCheckedChange = { lockHyperfocal = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onStartBurst(selectedZone, selectedLens, frameCount, lockHyperfocal) },
                colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color(0xFF0A0E14)),
            ) {
                Text("Снять серию", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = TextSecondary) }
        },
    )
}

@Composable
private fun ExportResultDialog(
    summary: ExportSummary,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSlate,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AccentEmerald)
                Text("Сессия экспортирована", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ID: ${summary.sessionId}", color = AccentCyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                ProbeRow("RGB Keyframes", "${summary.keyframeCount}", summary.keyframeCount > 0)
                ProbeRow("16-bit Depth PNG", "${summary.depthCount}", summary.depthCount > 0)
                ProbeRow("Sparse 3D Points", "${summary.sparsePointCount}", summary.sparsePointCount > 0)
                ProbeRow("Hero Burst Frames", "${summary.heroBurstCount}", true)
                ProbeRow("IMU / Mag / Baro", "${summary.imuSampleCount} семплов", summary.imuSampleCount > 0)
                ProbeRow("Wi-Fi / RTT", "${summary.wifiScanCount} сканов · ${summary.rttRangeCount} RTT", true)
                ProbeRow(
                    "Floor-2 Align",
                    if (summary.alignedToFloor2) String.format(Locale.US, "ALIGNED · RMS %.1f см", summary.alignmentRmsCm) else "Не выровнено (ARCore frame)",
                    summary.alignedToFloor2,
                )

                HorizontalDivider(color = CardBorder)
                Text("COLMAP + Nerfstudio + IMU/Wi-Fi:", color = TextSecondary, fontSize = 11.sp)
                Text(
                    text = summary.sessionDirPath,
                    color = TextPrimary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )

                Surface(
                    color = Color(0xFF0A0E14),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                        .clickable {
                            clipboard.setText(AnnotatedString(summary.adbPullCommand))
                            copied = true
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = summary.adbPullCommand,
                            color = AccentEmerald,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = AccentCyan, modifier = Modifier.size(16.dp))
                    }
                }
                if (copied) {
                    Text("Команда adb pull скопирована!", color = AccentEmerald, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Готово") }
        },
    )
}
