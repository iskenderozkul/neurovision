package com.neurovision.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.neurovision.ui.theme.AmberAccent
import com.neurovision.ui.theme.CyanAccent
import com.neurovision.ui.theme.DarkSurface
import com.neurovision.ui.theme.DarkSurfaceElevated
import com.neurovision.ui.theme.EmeraldSuccess
import com.neurovision.ui.theme.RoseError
import com.neurovision.ui.theme.TextPrimary
import com.neurovision.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Save / reopen sheet. Every write runs on Dispatchers.IO: the mesh export
 * re-meshes the whole volume on the native worker and can take seconds, which
 * used to freeze the UI thread (ANR risk).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportMeshSheet(
    sheetState: SheetState,
    triangleCount: Int,
    vertexCount: Int,
    pointCount: Int,
    onDismiss: () -> Unit,
    onExport: (String) -> File?,
    onExportCloud: () -> File?,
    onSaveSession: () -> File?,
    listSaved: () -> List<File>,
    onOpenSaved: (File) -> String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedFormat by remember { mutableStateOf("PLY") }
    var exportedFile by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<List<File>>(emptyList()) }

    fun refreshSaved() {
        scope.launch { saved = withContext(Dispatchers.IO) { listSaved() } }
    }
    LaunchedEffect(Unit) { refreshSaved() }

    fun run(label: String, failure: String, block: () -> File?) {
        if (busy != null) return
        busy = label
        errorMessage = null
        scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching(block).getOrNull() }
            busy = null
            exportedFile = file
            if (file == null) errorMessage = failure
            refreshSaved()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DarkSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Kaydet ve aç",
                color = TextPrimary,
                fontSize = 18.sp,
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "$triangleCount üçgen · $vertexCount köşe · $pointCount ölçülmüş nokta",
                color = TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text("Mesh (TSDF yüzeyi)", color = CyanAccent, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FormatCard(
                    title = "Stanford .PLY",
                    description = "Renkli mesh, uygulamada tekrar açılır",
                    isSelected = selectedFormat == "PLY",
                    onClick = { selectedFormat = "PLY" },
                    modifier = Modifier.weight(1f)
                )
                FormatCard(
                    title = "Wavefront .OBJ",
                    description = "Köşe, normal ve renk",
                    isSelected = selectedFormat == "OBJ",
                    onClick = { selectedFormat = "OBJ" },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    run("mesh", "Henüz mesh yok: bir yüzeyi tarayıp tekrar deneyin.") {
                        onExport(selectedFormat)
                    }
                },
                enabled = busy == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .testTag("confirm_export_button"),
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Description, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text(".$selectedFormat mesh kaydet", color = Color.Black, fontSize = 14.sp)
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        run("cloud", "Henüz nokta yok: bir yüzey en az iki karede ölçülmeli.") {
                            onExportCloud()
                        }
                    },
                    enabled = busy == null,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Nokta bulutu .PLY", color = TextPrimary, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        run("session", "Kaydedilecek ölçüm yok.") { onSaveSession() }
                    },
                    enabled = busy == null,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Tüm oturumu kaydet", color = TextPrimary, fontSize = 12.sp)
                }
            }
            Text(
                text = "Oturum klasörü: mesh.ply + cloud.ply + trajectory.csv + info.txt",
                color = TextSecondary,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))
            if (busy != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = CyanAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Yazılıyor…", color = TextSecondary, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            exportedFile?.let { file ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(EmeraldSuccess.copy(alpha = 0.15f))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Kaydedildi",
                        tint = EmeraldSuccess,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Kaydedildi", color = EmeraldSuccess, fontSize = 13.sp)
                        Text(file.name, color = TextSecondary, fontSize = 11.sp)
                    }
                    if (file.isFile) {
                        Button(
                            onClick = { shareFile(context, file) },
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(
                                Icons.Default.Share,
                                contentDescription = "Paylaş",
                                tint = Color.Black,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Paylaş", color = Color.Black, fontSize = 12.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            errorMessage?.let { message ->
                Text(
                    text = message,
                    color = RoseError,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text("Kayıtlı modeller", color = CyanAccent, fontSize = 12.sp)
            Text(
                text = "Dokunarak 3D ekranında açın (canlı tarama arka planda sürer).",
                color = TextSecondary,
                fontSize = 10.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (saved.isEmpty()) {
                Text("Henüz kayıt yok.", color = TextSecondary, fontSize = 12.sp)
            }
            saved.take(30).forEach { file ->
                SavedRow(
                    file = file,
                    onOpen = {
                        if (busy == null) {
                            busy = "open"
                            errorMessage = null
                            scope.launch {
                                val error = withContext(Dispatchers.IO) {
                                    runCatching { onOpenSaved(file) }.getOrElse {
                                        it.message ?: "açılamadı"
                                    }
                                }
                                busy = null
                                if (error.isNotEmpty()) {
                                    errorMessage = "${file.name} açılamadı: $error"
                                } else {
                                    onDismiss()
                                }
                            }
                        }
                    },
                    onShare = { shareFile(context, file) }
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SavedRow(file: File, onOpen: () -> Unit, onShare: () -> Unit) {
    val stamp = remember(file) {
        SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date(file.lastModified()))
    }
    val label = remember(file) {
        val parent = file.parentFile?.name.orEmpty()
        if (parent.startsWith("session_")) "$parent/${file.name}" else file.name
    }
    val sizeMb = file.length() / (1024f * 1024f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceElevated)
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = AmberAccent,
            modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = TextPrimary, fontSize = 12.sp, maxLines = 1)
            Text(
                String.format(Locale.US, "%s · %.1f MB", stamp, sizeMb),
                color = TextSecondary,
                fontSize = 10.sp
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onShare)
                .padding(6.dp)
        ) {
            Icon(Icons.Default.Share, contentDescription = "Paylaş", tint = CyanAccent,
                modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun FormatCard(
    title: String,
    description: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) CyanAccent.copy(alpha = 0.15f) else DarkSurfaceElevated)
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Column {
            Text(
                text = title,
                color = if (isSelected) CyanAccent else TextPrimary,
                fontSize = 14.sp,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = description, color = TextSecondary, fontSize = 11.sp)
        }
    }
}

private fun shareFile(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Dosyayı paylaş"))
    } catch (e: Exception) {
        e.printStackTrace()
    }
}
