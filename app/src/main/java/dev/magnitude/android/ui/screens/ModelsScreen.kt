package dev.magnitude.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.magnitude.android.catalog.FitStatus
import dev.magnitude.android.engine.EngineState
import dev.magnitude.android.ui.MagnitudeViewModel
import dev.magnitude.android.ui.theme.MagnitudeAmber
import dev.magnitude.android.ui.theme.MagnitudeGreen
import dev.magnitude.android.ui.theme.MagnitudeMuted
import dev.magnitude.android.ui.theme.MagnitudePrimary
import dev.magnitude.android.ui.theme.MagnitudeRed
import dev.magnitude.android.ui.theme.MagnitudeSurface
import java.util.Locale

@Composable
fun ModelsScreen(
    vm: MagnitudeViewModel,
    modifier: Modifier = Modifier,
    onOpenChat: () -> Unit
) {
    val assessments by vm.assessments.collectAsState()
    val downloaded by vm.downloadedModels.collectAsState()
    val activeDownload by vm.activeDownload.collectAsState()
    val downloadError by vm.downloadError.collectAsState()
    val engineState by vm.engineState.collectAsState()

    var showCustomDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Models & Auto-Fit", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { showCustomDialog = true }) {
                Text("Custom GGUF")
            }
        }

        if (downloadError != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MagnitudeRed.copy(alpha = 0.15f))) {
                Text(
                    text = "Download error: $downloadError",
                    color = MagnitudeRed,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        val engineErr = engineState as? EngineState.Error
        if (engineErr != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MagnitudeRed.copy(alpha = 0.15f))) {
                Text(
                    text = engineErr.message,
                    color = MagnitudeRed,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        activeDownload?.let { dl ->
            Card(colors = CardDefaults.cardColors(containerColor = MagnitudeSurface)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Downloading ${dl.modelId}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { vm.cancelDownload() }) { Text("Cancel") }
                    }
                    LinearProgressIndicator(progress = { dl.progressFraction }, modifier = Modifier.fillMaxWidth())
                    val mbDone = dl.downloadedBytes / (1024.0 * 1024.0)
                    val mbTotal = dl.totalBytes / (1024.0 * 1024.0)
                    val mbps = dl.speedBytesPerSec / (1024.0 * 1024.0)
                    Text(
                        text = "${String.format(Locale.US, "%.1f", mbDone)} / ${String.format(Locale.US, "%.1f", mbTotal)} MB • ${String.format(Locale.US, "%.1f", mbps)} MB/s",
                        color = MagnitudeMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (downloaded.isNotEmpty()) {
            Text("On Device", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            downloaded.forEach { item ->
                val isLoaded = (engineState as? EngineState.Ready)?.modelName == item.file.name
                val isLoading = (engineState as? EngineState.Loading)?.modelName == item.file.name
                Card(colors = CardDefaults.cardColors(containerColor = MagnitudeSurface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.file.name, fontWeight = FontWeight.SemiBold)
                                val gb = item.file.length() / (1024.0 * 1024.0 * 1024.0)
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", gb)} GB • GGUF v${item.header.version} (${item.header.tensorCount} tensors)",
                                    color = MagnitudeMuted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (isLoaded) {
                                Surface(color = MagnitudeGreen.copy(alpha = 0.2f), shape = MaterialTheme.shapes.small) {
                                    Text("Active", color = MagnitudeGreen, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isLoaded) {
                                Button(onClick = onOpenChat, modifier = Modifier.weight(1f)) { Text("Open Chat") }
                                OutlinedButton(onClick = { vm.unloadModel() }) { Text("Unload") }
                            } else {
                                Button(
                                    onClick = { vm.loadModel(item.file) },
                                    enabled = !isLoading,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (isLoading) "Loading..." else "Load Engine")
                                }
                            }
                            OutlinedButton(onClick = { vm.deleteDownloadedModel(item.file.name) }) {
                                Text("Delete")
                            }
                        }
                    }
                }
            }
        }

        Text("Magnitude Catalog (Scored for Your Phone)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        assessments.forEach { item ->
            val m = item.model
            val badgeColor = when (item.status) {
                FitStatus.FITS_IN_RAM -> MagnitudeGreen
                FitStatus.STREAMED_MMAP -> MagnitudeAmber
                FitStatus.TOO_LARGE_RAM, FitStatus.INSUFFICIENT_STORAGE -> MagnitudeRed
            }
            val alreadyDownloaded = downloaded.any { it.file.name == m.ggufFilename }

            Card(colors = CardDefaults.cardColors(containerColor = MagnitudeSurface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m.name, fontWeight = FontWeight.SemiBold)
                            Text("${m.lab} • ${m.quant} • ${String.format(Locale.US, "%.2f", m.sizeBytes / (1024.0 * 1024.0 * 1024.0))} GB", color = MagnitudeMuted, style = MaterialTheme.typography.bodySmall)
                        }
                        Surface(color = badgeColor.copy(alpha = 0.2f), shape = MaterialTheme.shapes.small) {
                            Text(
                                text = item.status.label,
                                color = badgeColor,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(m.description, style = MaterialTheme.typography.bodySmall)
                    Text(item.note, color = MagnitudePrimary, style = MaterialTheme.typography.bodySmall)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (alreadyDownloaded) {
                            Text("Downloaded", color = MagnitudeGreen, style = MaterialTheme.typography.labelMedium)
                        } else {
                            Button(
                                onClick = { vm.downloadCatalogModel(m) },
                                enabled = activeDownload == null && item.status != FitStatus.INSUFFICIENT_STORAGE
                            ) {
                                Text("Download")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomDialog) {
        var url by remember { mutableStateOf("") }
        var filename by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Download Custom GGUF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("Direct .gguf URL (Hugging Face)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = filename,
                        onValueChange = { filename = it },
                        label = { Text("Local filename (e.g. model.gguf)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (url.isNotBlank() && filename.isNotBlank()) {
                            vm.downloadCustomModel(url, filename)
                            showCustomDialog = false
                        }
                    }
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }
}
