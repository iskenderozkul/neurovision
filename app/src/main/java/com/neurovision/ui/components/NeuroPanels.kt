package com.neurovision.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neurovision.recon.ReconMetrics
import com.neurovision.ui.theme.AmberAccent
import com.neurovision.ui.theme.CyanAccent
import com.neurovision.ui.theme.DarkBackground
import com.neurovision.ui.theme.DarkSurface
import com.neurovision.ui.theme.DarkSurfaceElevated
import com.neurovision.ui.theme.EmeraldSuccess
import com.neurovision.ui.theme.RoseError
import com.neurovision.ui.theme.TextPrimary
import com.neurovision.ui.theme.TextSecondary
import java.util.Locale

private fun f1(v: Float): String = String.format(Locale.US, "%.1f", v)
private fun f2(v: Float): String = String.format(Locale.US, "%.2f", v)
private fun pct(v: Float): String = "${(v * 100f).toInt()}%"

/**
 * Event View. The bitmap is produced by the native software-DVS engine from
 * real camera luma: cyan = positive log-intensity change, magenta = negative.
 * There is no synthetic motion here; a static scene produces no events.
 */
@Composable
fun EventPanel(
    metrics: ReconMetrics,
    threshold: Float,
    decay: Float,
    onThresholdChange: (Float) -> Unit,
    onDecayChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val neuro = metrics.neuro

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "EVENT VIEW",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Yazılımsal DVS · log parlaklık değişimi",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = DarkSurface
            ) {
                Text(
                    text = "C = ${f2(neuro.eventThreshold)}",
                    color = CyanAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(1.dp, CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
        ) {
            val bitmap = neuro.eventPreview
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Event haritası",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(
                    text = "Kamera karesi bekleniyor…",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(CyanAccent, "pozitif")
                Spacer(Modifier.width(10.dp))
                LegendDot(Color(0xFFFF4696), "negatif")
            }
        }

        // Event counters are not shown; they are written to the session log.

        Spacer(Modifier.height(8.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurface
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Eşik (log Δ)", color = TextPrimary, fontSize = 12.sp)
                    Text(f2(threshold), color = CyanAccent, fontSize = 12.sp)
                }
                Slider(
                    value = threshold,
                    onValueChange = onThresholdChange,
                    valueRange = 0.02f..0.80f
                )
                Text(
                    text = "Düşük eşik = daha çok event, daha çok gürültü. " +
                        "Yüksek eşik = yalnızca belirgin değişimler.",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("İz kalıcılığı (sönüm)", color = TextPrimary, fontSize = 12.sp)
                    Text(f2(decay), color = CyanAccent, fontSize = 12.sp)
                }
                Slider(
                    value = decay,
                    onValueChange = onDecayChange,
                    valueRange = 0.40f..0.98f
                )
                Text(
                    text = "Event motoru işlem süresi: ${f1(neuro.eventProcessMs)} ms/kare",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
        }
    }
}

/**
 * Depth View. The heat map comes from the reconstruction core's depth grid;
 * on devices without the ARCore Depth API the same map is produced by the
 * on-device multi-view stereo fallback. Colours are inverse-depth: warm is
 * near, cold is far. It never invents samples the sensor did not return.
 */
@Composable
fun DepthPanel(metrics: ReconMetrics, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "DEPTH VIEW",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Yakın sıcak · uzak soğuk · renk = ters derinlik",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            Surface(shape = RoundedCornerShape(12.dp), color = DarkSurface) {
                Text(
                    text = metrics.depthSourceLabel,
                    color = when (metrics.depthSource) {
                        1 -> EmeraldSuccess
                        2 -> AmberAccent
                        else -> TextSecondary
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        val depth = metrics.depthPreview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(1.dp, CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
        ) {
            if (depth != null) {
                Image(
                    bitmap = depth.asImageBitmap(),
                    contentDescription = "Derinlik haritası",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(
                    text = "Derinlik yok. ARCore Depth API bu cihazda desteklenmiyor olabilir; " +
                        "MVS yedeği ilk karelerden sonra devreye girer.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }
        }

        // Depth statistics are not shown; they are written to the session log.

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val confidence = metrics.confidencePreview
            if (confidence != null) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Güven haritası", color = TextSecondary, fontSize = 11.sp)
                    Image(
                        bitmap = confidence.asImageBitmap(),
                        contentDescription = "Güven haritası",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(3f / 4f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, DarkSurfaceElevated, RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Fit
                    )
                    Text(
                        text = "ARCore güveni; düşük güvenli pikseller füzyona alınmaz.",
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

/** Compact live perception strip shown over the AR camera. */
@Composable
fun LivePerceptionBar(metrics: ReconMetrics, modifier: Modifier = Modifier) {
    val neuro = metrics.neuro
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = DarkSurface.copy(alpha = 0.86f),
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = neuro.directionLabel,
                color = when (neuro.motionDirection) {
                    0 -> TextSecondary
                    else -> CyanAccent
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "${f1(neuro.flowSpeedPxPerS)} px/s",
                color = TextSecondary,
                fontSize = 11.sp
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "${neuro.featureCount} özellik",
                color = TextSecondary,
                fontSize = 11.sp
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "${neuro.eventRate.toInt()} ev/s",
                color = CyanAccent,
                fontSize = 11.sp
            )
        }
    }
}

/**
 * Measured sparse-flow vectors drawn over the live camera. Each line is a
 * feature the native Lucas-Kanade tracker actually followed between the last
 * two frames; the start/end points come from the tracker, and [toNdc] is
 * ARCore's measured 320x240-grid -> screen transform, so the lines land on the
 * same pixels the camera preview shows. When no transform is available the
 * overlay stays empty instead of guessing.
 */
@Composable
fun MotionTracksOverlay(
    tracks: List<Float>,
    toNdc: FloatArray?,
    modifier: Modifier = Modifier
) {
    if (toNdc == null || toNdc.size < 6 || tracks.size < 4) return
    Canvas(modifier = modifier) {
        fun project(x: Float, y: Float): Offset {
            val nx = toNdc[0] * x + toNdc[1] * y + toNdc[2]
            val ny = toNdc[3] * x + toNdc[4] * y + toNdc[5]
            return Offset((nx + 1f) * 0.5f * size.width, (1f - ny) * 0.5f * size.height)
        }
        val stroke = 2.dp.toPx()
        val dot = 2.4.dp.toPx()
        val count = tracks.size / 4
        for (i in 0 until count) {
            val start = project(tracks[i * 4], tracks[i * 4 + 1])
            val end = project(tracks[i * 4 + 2], tracks[i * 4 + 3])
            drawLine(CyanAccent.copy(alpha = 0.65f), start, end, strokeWidth = stroke)
            drawCircle(CyanAccent, radius = dot, center = end)
        }
    }
}

private fun compact(n: Int): String = when {
    n >= 1_000_000 -> "${f1(n / 1_000_000f)}M"
    n >= 1_000 -> "${f1(n / 1_000f)}k"
    else -> n.toString()
}

/**
 * Slim status line over the live camera: tracking, depth source and how much
 * of the world has been measured so far, plus one guidance sentence when the
 * scan cannot progress. Everything shown is a live measurement.
 */
@Composable
fun LiveStatusOverlay(
    metrics: ReconMetrics,
    overlayLabel: String,
    onCycleOverlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DarkSurface.copy(alpha = 0.82f),
                // The pill gives way first, so the view chip never wraps to
                // one word per line (seen on a 1080 px wide HONOR screen).
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (metrics.tracking) EmeraldSuccess else RoseError)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (metrics.tracking) "Takip" else "Takip yok",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = metrics.depthSourceLabel,
                        color = when (metrics.depthSource) {
                            1 -> EmeraldSuccess
                            2 -> AmberAccent
                            else -> TextSecondary
                        },
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${compact(metrics.world.visiblePoints)} nokta · " +
                            "${compact(metrics.triangles)} üçgen",
                        color = CyanAccent,
                        fontSize = 11.sp
                    )
                    if (!metrics.scanning) {
                        Spacer(Modifier.width(8.dp))
                        Text("DURAKLATILDI", color = AmberAccent, fontSize = 10.sp,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Chip("Görünüm: $overlayLabel", CyanAccent, onCycleOverlay)
        }
        Text(
            text = "NeuroVision v${rememberAppVersion()}",
            color = TextSecondary.copy(alpha = 0.8f),
            fontSize = 10.sp
        )

        val hint = when {
            !metrics.tracking ->
                "Takip aranıyor: telefonu yavaşça sağa-sola hareket ettirin, " +
                    "dokulu ve iyi aydınlatılmış yüzeylere doğrultun."
            metrics.depthSource == 0 && !metrics.depthApiSupported && metrics.keyframes < 2 ->
                "Bu cihazda ARCore Depth yok: MVS yedeği için telefonu birkaç adım " +
                    "kaydırarak farklı açılardan bakın."
            metrics.depthSource == 0 ->
                "Derinlik bekleniyor: 0.3–4 m mesafedeki yüzeylere doğrultun."
            metrics.depthValidShare in 0.001f..0.08f ->
                "Derinlik çok seyrek: daha yakına gelin veya ışığı artırın."
            !metrics.scanning -> "Tarama duraklatıldı; yeşil düğmeyle devam edin."
            metrics.world.mapFull -> "Nokta haritası doldu (bellek sınırı); dışa aktarıp sıfırlayın."
            else -> null
        }
        if (hint != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = DarkSurface.copy(alpha = 0.82f)) {
                Text(
                    text = hint,
                    color = TextPrimary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
    }
}

/** Free-orbit controls for the 3D world screen, drawn over the GL surface. */
@Composable
fun WorldOverlay(
    metrics: ReconMetrics,
    layers: Int,
    pointSize: Float,
    onToggleLayer: (Int) -> Unit,
    onPointSize: (Float) -> Unit,
    onResetView: () -> Unit,
    onCloseLoaded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val world = metrics.world
    Column(
        modifier = modifier
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (world.viewingLoaded) "KAYITLI MODEL" else "3D DÜNYA",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "1 parmak: döndür · 2 parmak: kaydır/yakınlaştır",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
            Chip("Görünümü sıfırla", TextSecondary, onResetView)
        }

        if (world.viewingLoaded) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = RoundedCornerShape(12.dp), color = DarkSurface.copy(alpha = 0.85f)) {
                    Text(
                        text = "${compact(world.loadedVertices)} köşe · " +
                            "${compact(world.loadedTriangles)} üçgen",
                        color = CyanAccent,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Chip("Canlı taramaya dön", AmberAccent, onCloseLoaded)
            }
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToggleChip("Mesh", layers and com.neurovision.recon.WorldLayers.MESH != 0) {
                onToggleLayer(com.neurovision.recon.WorldLayers.MESH)
            }
            ToggleChip("Nokta", layers and com.neurovision.recon.WorldLayers.POINTS != 0) {
                onToggleLayer(com.neurovision.recon.WorldLayers.POINTS)
            }
            ToggleChip("Kontur", layers and com.neurovision.recon.WorldLayers.EDGES_ONLY != 0) {
                onToggleLayer(com.neurovision.recon.WorldLayers.EDGES_ONLY)
            }
            ToggleChip("Yörünge", layers and com.neurovision.recon.WorldLayers.TRAJECTORY != 0) {
                onToggleLayer(com.neurovision.recon.WorldLayers.TRAJECTORY)
            }
            ToggleChip("Izgara", layers and com.neurovision.recon.WorldLayers.GRID != 0) {
                onToggleLayer(com.neurovision.recon.WorldLayers.GRID)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Chip("Nokta −", TextSecondary) { onPointSize((pointSize - 1f).coerceAtLeast(1f)) }
            Text("${pointSize.toInt()} px", color = TextSecondary, fontSize = 11.sp)
            Chip("Nokta +", TextSecondary) { onPointSize((pointSize + 1f).coerceAtMost(10f)) }
            Spacer(Modifier.width(6.dp))
            Surface(shape = RoundedCornerShape(12.dp), color = DarkSurface.copy(alpha = 0.85f)) {
                Text(
                    text = "${compact(world.visiblePoints)} nokta " +
                        "(${compact(world.contourPoints)} kontur) · " +
                        "${compact(metrics.triangles)} üçgen · yol ${f1(world.trajectoryLengthM)} m",
                    color = CyanAccent,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
        if (world.visiblePoints == 0 && metrics.triangles == 0) {
            Surface(shape = RoundedCornerShape(12.dp), color = DarkSurface.copy(alpha = 0.85f)) {
                Text(
                    text = "Henüz ölçülmüş geometri yok. Canlı ekranda telefonu yavaşça " +
                        "gezdirin; bir yüzey en az iki karede ölçülünce burada belirir.",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
    }
}

/** Technical diagnostics: every row is a measured counter, not a guess. */
@Composable
fun DiagnosticsPanel(
    metrics: ReconMetrics,
    selfTestSummary: String?,
    modifier: Modifier = Modifier
) {
    val neuro = metrics.neuro
    val world = metrics.world
    val runtime = Runtime.getRuntime()
    val javaMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
    val nativeMb = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = "TANILAMA",
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Sürüm ${rememberAppVersion()}",
            color = CyanAccent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Canlı ölçümler. Aynı değerler oturum loguna (scan_*.txt) da yazılır.",
            color = TextSecondary,
            fontSize = 11.sp
        )

        DiagSection("Takip ve derinlik")
        DiagRow("ARCore takip", if (metrics.tracking) "TAKİP" else "KAYIP",
            if (metrics.tracking) EmeraldSuccess else RoseError)
        DiagRow("Derinlik kaynağı", metrics.depthSourceLabel)
        DiagRow("Depth API destekli", if (metrics.depthApiSupported) "evet" else "hayır")
        DiagRow("Geçerli derinlik", pct(metrics.depthValidShare))
        DiagRow("Tarama", if (metrics.scanning) "aktif" else "duraklatıldı")

        DiagSection("Yeniden yapılandırma (TSDF)")
        DiagRow("Füzyon kare hızı", "${f1(metrics.fps)} fps")
        DiagRow("Füzyon süresi", "${f1(metrics.processMs)} ms")
        DiagRow("Aşama", phaseName(metrics.phase))
        DiagRow("İşlenen kare", metrics.framesProcessed.toString())
        DiagRow("Füzyona giren kare", metrics.keyframes.toString())
        DiagRow("Üçgen / köşe", "${compact(metrics.triangles)} / ${compact(metrics.vertices)}")
        DiagRow("Blok / segment", metrics.blocks.toString())

        DiagSection("Nokta haritası ve yörünge")
        DiagRow("Görünür nokta", compact(world.visiblePoints))
        DiagRow("Kontur noktası", compact(world.contourPoints))
        DiagRow("Hücre (≥1 gözlem)", compact(world.cells),
            if (world.mapFull) AmberAccent else TextPrimary)
        DiagRow("Haritaya giren kare", world.framesIntegrated.toString())
        DiagRow("Harita entegrasyon", "${f1(world.integrateMs)} ms")
        DiagRow("Yörünge", "${world.trajectoryPoints} poz · ${f1(world.trajectoryLengthM)} m")

        DiagSection("Algı (event + akış)")
        DiagRow("Algı iş parçacığı", "${f1(world.perceptionFps)} fps")
        DiagRow("Event hızı", "${compact(neuro.eventRate.toInt())} ev/s")
        DiagRow("Event +/−", "${neuro.posCount} / ${neuro.negCount}")
        DiagRow("Event süresi", "${f1(neuro.eventProcessMs)} ms")
        DiagRow("Optik akış", "${neuro.directionLabel} · ${f1(neuro.flowSpeedPxPerS)} px/s")
        DiagRow("İzlenen özellik", "${neuro.featureCount} (${pct(neuro.trackedShare)})")
        DiagRow("Akış süresi", "${f1(neuro.motionProcessMs)} ms")

        DiagSection("Bellek")
        DiagRow("Java heap", "$javaMb MB")
        DiagRow("Native heap", "$nativeMb MB")

        if (selfTestSummary != null) {
            DiagSection("Öz-test")
            Text(selfTestSummary, color = TextSecondary, fontSize = 11.sp)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Event'ler yazılımsaldır ve kamera FPS'ini aşamaz. Derinlik ARCore Depth " +
                "API veya cihaz içi MVS'ten gelir; görülmeyen yüzeyler uydurulmaz. Ölçek " +
                "ARCore metrik takibiyle sağlanır; MVS yedeğinde ölçek sınırlıdır.",
            color = TextSecondary,
            fontSize = 10.sp
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ToggleChip(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) CyanAccent.copy(alpha = 0.25f) else DarkSurface.copy(alpha = 0.85f),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (active) CyanAccent else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
}

@Composable

private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(text = label, color = Color.LightGray, fontSize = 10.sp)
    }
}

@Composable
fun StatChip(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = DarkSurface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                color = tint,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = label,
                color = TextSecondary,
                fontSize = 9.sp,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun Chip(label: String, tint: Color, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = DarkSurface,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/** versionName (versionCode) of the installed APK, e.g. "0.3.0 (3)". */
@Composable
fun rememberAppVersion(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION") info.versionCode.toLong()
            }
            "${info.versionName ?: "?"} ($code)"
        }.getOrDefault("?")
    }
}

@Composable
private fun DiagSection(title: String) {
    Spacer(Modifier.height(12.dp))
    Text(
        text = title.uppercase(),
        color = CyanAccent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun DiagRow(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = TextSecondary, fontSize = 12.sp)
        Text(text = value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

private fun phaseName(phase: Int): String = when (phase) {
    1 -> "prepare"
    2 -> "fuse"
    3 -> "feed"
    4 -> "integrate"
    5 -> "mesh"
    6 -> "remesh"
    else -> "idle"
}
