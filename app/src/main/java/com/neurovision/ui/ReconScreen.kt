package com.neurovision.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.neurovision.ar.ReconSurfaceView
import com.neurovision.recon.NeuroScreen
import com.neurovision.recon.ReconMetrics
import com.neurovision.recon.RenderMode
import com.neurovision.recon.ScanLog
import com.neurovision.recon.WorldLayers
import com.neurovision.ui.components.DepthPanel
import com.neurovision.ui.components.DiagnosticsPanel
import com.neurovision.ui.components.EventPanel
import com.neurovision.ui.components.ExportMeshSheet
import com.neurovision.ui.components.LiveStatusOverlay
import com.neurovision.ui.components.ReconControlBar
import com.neurovision.ui.components.WorldOverlay
import com.neurovision.ui.theme.DarkSurface
import com.neurovision.ui.theme.RoseError
import kotlinx.coroutines.delay
import java.util.Locale

private fun phaseName(phase: Int): String = when (phase) {
    1 -> "prepare"
    2 -> "fuse"
    3 -> "feed"
    4 -> "integrate"
    5 -> "mesh"
    6 -> "remesh"
    else -> "idle"
}

private fun f1(v: Float): String = String.format(Locale.US, "%.1f", v)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconScreen(scanLog: ScanLog, selfTestSummary: String? = null) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val surfaceView = remember(context) { ReconSurfaceView(context) }

    var metrics by remember { mutableStateOf(ReconMetrics(scanning = true)) }
    var screen by remember { mutableStateOf(NeuroScreen.LIVE) }
    var overlayMode by remember { mutableStateOf(RenderMode.AR_OVERLAY) }
    var worldLayers by remember { mutableIntStateOf(WorldLayers.DEFAULT) }
    var pointSize by remember { mutableFloatStateOf(3f) }
    var eventThreshold by remember { mutableFloatStateOf(0.20f) }
    var eventDecay by remember { mutableFloatStateOf(0.86f) }
    var showExportSheet by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val currentScreen by rememberUpdatedState(screen)

    // The 3D screen swaps the AR camera for a free orbit camera. ARCore keeps
    // tracking and both workers keep integrating while it is open.
    LaunchedEffect(screen, worldLayers, pointSize) {
        val viewingLoaded = metrics.world.viewingLoaded
        val layers = if (viewingLoaded) worldLayers or WorldLayers.VIEW_LOADED else worldLayers
        surfaceView.setWorldView(screen == NeuroScreen.WORLD, layers, pointSize)
    }
    LaunchedEffect(overlayMode) { surfaceView.setRenderMode(overlayMode) }
    LaunchedEffect(metrics.world.viewingLoaded) {
        val layers = if (metrics.world.viewingLoaded) {
            worldLayers or WorldLayers.VIEW_LOADED
        } else {
            worldLayers
        }
        surfaceView.setWorldView(screen == NeuroScreen.WORLD, layers, pointSize)
    }

    val exportSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    DisposableEffect(lifecycleOwner, surfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> surfaceView.onResumeSession()
                Lifecycle.Event.ON_PAUSE -> surfaceView.onPauseSession()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            surfaceView.release()
        }
    }

    // UI snapshots twice a second; the session log keeps its 1 s cadence.
    // Preview bitmaps are only built for the screen that draws them.
    LaunchedEffect(surfaceView) {
        var lastFrameCount = -1
        var lastProgressAt = System.currentTimeMillis()
        var tick = 0
        while (true) {
            val s = currentScreen
            metrics = surfaceView.snapshotMetrics(
                withDepthPreview = s == NeuroScreen.DEPTH,
                withEventPreview = s == NeuroScreen.EVENTS
            )
            if (tick++ % 2 == 0) {
                val w = metrics.world
                scanLog.log(
                    "t fps=${f1(metrics.fps)} ms=${f1(metrics.processMs)} " +
                        "kf=${metrics.keyframes} tris=${metrics.triangles} " +
                        "blocks=${metrics.blocks} src=${metrics.depthSource} " +
                        "frames=${metrics.framesProcessed} phase=${phaseName(metrics.phase)} " +
                        "tracking=${metrics.tracking} scanning=${metrics.scanning} " +
                        "depth_valid=${f1(metrics.depthValidShare * 100f)} " +
                        "ev_rate=${f1(metrics.neuro.eventRate)} " +
                        "ev_pos=${metrics.neuro.posCount} ev_neg=${metrics.neuro.negCount} " +
                        "ev_ms=${f1(metrics.neuro.eventProcessMs)} " +
                        "flow=(${f1(metrics.neuro.flowDx)},${f1(metrics.neuro.flowDy)}) " +
                        "flow_px_s=${f1(metrics.neuro.flowSpeedPxPerS)} " +
                        "dir=${metrics.neuro.motionDirection} " +
                        "feat=${metrics.neuro.featureCount} " +
                        "motion_ms=${f1(metrics.neuro.motionProcessMs)} " +
                        "pmap_pts=${w.visiblePoints} pmap_edge=${w.contourPoints} " +
                        "pmap_cells=${w.cells} pmap_ms=${f1(w.integrateMs)} " +
                        "pmap_frames=${w.framesIntegrated} traj_m=${f1(w.trajectoryLengthM)} " +
                        "perc_fps=${f1(w.perceptionFps)} screen=${s.name}"
                )
                if (metrics.framesProcessed != lastFrameCount) {
                    lastFrameCount = metrics.framesProcessed
                    lastProgressAt = System.currentTimeMillis()
                } else if (metrics.tracking && metrics.scanning &&
                    System.currentTimeMillis() - lastProgressAt > 6000
                ) {
                    scanLog.log(
                        "stall frames=${metrics.framesProcessed} phase=${phaseName(metrics.phase)}"
                    )
                    lastProgressAt = System.currentTimeMillis()
                }
                scanLog.logBlock(surfaceView.drainDiagnostics())
            }
            delay(500)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = {
                surfaceView.apply {
                    onError = { message ->
                        errorMessage = message
                        scanLog.log("error=$message")
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Orbit gestures on the 3D screen: one finger rotates, two fingers
        // pan and pinch-zoom.
        if (screen == NeuroScreen.WORLD) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.count { it.pressed }
                                val pan = event.calculatePan()
                                if (pressed >= 2) {
                                    val zoom = event.calculateZoom()
                                    if (pan.x != 0f || pan.y != 0f) surfaceView.panBy(pan.x, pan.y)
                                    if (zoom != 1f) surfaceView.zoomBy(zoom)
                                } else if (pressed == 1 && (pan.x != 0f || pan.y != 0f)) {
                                    surfaceView.orbitBy(pan.x * 0.006f, pan.y * 0.006f)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            )
        }

        when (screen) {
            NeuroScreen.EVENTS -> EventPanel(
                metrics = metrics,
                threshold = eventThreshold,
                decay = eventDecay,
                onThresholdChange = {
                    eventThreshold = it
                    surfaceView.setEventThreshold(it)
                },
                onDecayChange = {
                    eventDecay = it
                    surfaceView.setEventDecay(it)
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 118.dp)
            )

            NeuroScreen.DEPTH -> DepthPanel(
                metrics = metrics,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 118.dp)
            )

            NeuroScreen.DIAG -> DiagnosticsPanel(
                metrics = metrics,
                selfTestSummary = selfTestSummary,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 118.dp)
            )

            NeuroScreen.WORLD -> WorldOverlay(
                metrics = metrics,
                layers = worldLayers,
                pointSize = pointSize,
                onToggleLayer = { bit -> worldLayers = worldLayers xor bit },
                onPointSize = { pointSize = it },
                onResetView = { surfaceView.resetOrbit() },
                onCloseLoaded = {
                    surfaceView.closeLoaded()
                    surfaceView.resetOrbit()
                    scanLog.log("viewer=closed")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
            )

            NeuroScreen.LIVE -> LiveStatusOverlay(
                metrics = metrics,
                overlayLabel = overlayMode.title,
                onCycleOverlay = { overlayMode = overlayMode.next() },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
            )
        }

        errorMessage?.let { message ->
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                shape = RoundedCornerShape(16.dp),
                color = DarkSurface.copy(alpha = 0.95f)
            ) {
                Text(
                    text = message,
                    color = RoseError,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        ReconControlBar(
            isScanning = metrics.scanning,
            screen = screen,
            onSelectScreen = { screen = it },
            onToggleScan = {
                val next = !surfaceView.isScanning()
                surfaceView.setScanning(next)
                metrics = metrics.copy(scanning = next)
                scanLog.log("scan_toggle scanning=$next")
            },
            onOpenExport = { showExportSheet = true },
            onResetScan = {
                surfaceView.resetReconstruction()
                surfaceView.resetOrbit()
                scanLog.log("scan_reset")
            },
            onShareLog = {
                val current = scanLog.currentFile()
                if (current != null) ScanLog.shareSessionLog(context, current)
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        if (showExportSheet) {
            ExportMeshSheet(
                sheetState = exportSheetState,
                triangleCount = metrics.triangles,
                vertexCount = metrics.vertices,
                pointCount = metrics.world.visiblePoints,
                onDismiss = { showExportSheet = false },
                onExport = { format ->
                    surfaceView.exportMesh(format).also {
                        scanLog.log("export mesh format=$format ok=${it != null}")
                    }
                },
                onExportCloud = {
                    surfaceView.exportPointCloud().also {
                        scanLog.log("export cloud ok=${it != null}")
                    }
                },
                onSaveSession = {
                    val m = metrics
                    val info = buildString {
                        appendLine("NeuroVision session")
                        appendLine("device=${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                        appendLine("triangles=${m.triangles} vertices=${m.vertices}")
                        appendLine("points=${m.world.visiblePoints} contour=${m.world.contourPoints}")
                        appendLine("trajectory_m=${f1(m.world.trajectoryLengthM)}")
                        appendLine("depth_source=${m.depthSourceLabel}")
                        append("frame=ARCore world, metres (session-local origin)")
                    }
                    surfaceView.saveSession(info).also {
                        scanLog.log("export session ok=${it != null} dir=${it?.name}")
                    }
                },
                listSaved = { surfaceView.savedModels() },
                onOpenSaved = { file ->
                    val error = surfaceView.loadModel(file)
                    scanLog.log("viewer=open file=${file.name} error=${error.ifEmpty { "none" }}")
                    if (error.isEmpty()) {
                        surfaceView.resetOrbit()
                        screen = NeuroScreen.WORLD
                    }
                    error
                }
            )
        }
    }
}
