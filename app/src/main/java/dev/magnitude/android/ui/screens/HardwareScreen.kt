package dev.magnitude.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.magnitude.android.hardware.CapabilityTier
import dev.magnitude.android.hardware.ThermalState
import dev.magnitude.android.ui.MagnitudeViewModel
import dev.magnitude.android.ui.theme.MagnitudeAmber
import dev.magnitude.android.ui.theme.MagnitudeGreen
import dev.magnitude.android.ui.theme.MagnitudeMuted
import dev.magnitude.android.ui.theme.MagnitudePrimary
import dev.magnitude.android.ui.theme.MagnitudeRed
import dev.magnitude.android.ui.theme.MagnitudeSurface
import java.util.Locale

@Composable
fun HardwareScreen(vm: MagnitudeViewModel, modifier: Modifier = Modifier) {
    val cap by vm.capability.collectAsState()
    val isBenchmarking by vm.isBenchmarking.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Magnitude Hardware Profile",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        val c = cap
        if (c == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("Probing phone CPU, RAM, Vulkan GPU, and UFS flash...")
            }
            return@Column
        }

        val tierColor = when (c.capabilityTier) {
            CapabilityTier.FLAGSHIP -> MagnitudeGreen
            CapabilityTier.MID_RANGE -> MagnitudePrimary
            CapabilityTier.ENTRY -> MagnitudeAmber
            CapabilityTier.LOW_MEMORY -> MagnitudeRed
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MagnitudeSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(c.deviceModel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Surface(color = tierColor.copy(alpha = 0.2f), shape = MaterialTheme.shapes.small) {
                        Text(
                            text = c.capabilityTier.label,
                            color = tierColor,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                Text("SoC: ${c.socModel} • Android ${c.androidVersion} (API ${c.apiLevel})", color = MagnitudeMuted)
                Text("Active Engine: ${c.activeBackendLabel}", color = MagnitudePrimary, style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MagnitudeSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CPU & SIMD Acceleration", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                SpecRow("ISA", c.isaSummary())
                SpecRow("Topology", "${c.nativeReport.totalCores} cores (${c.nativeReport.performanceCores} perf / ${c.nativeReport.efficiencyCores} eff)")
                SpecRow("Max Clock", "${c.nativeReport.maxFreqKHz / 1000} MHz")
                SpecRow("Auto Threads", "${c.recommendedThreads} performance threads")
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MagnitudeSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Memory & Flash Tiering", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                SpecRow("Total RAM", "${fmt1(c.totalRamGb)} GB")
                SpecRow("Available RAM", "${fmt1(c.availableRamGb)} GB")
                SpecRow("Safe RAM Budget", "${fmt1(c.safeRamGb)} GB (lmkd-safe)")
                val usedRatio = ((c.totalRamBytes - c.availableRamBytes).toFloat() / c.totalRamBytes.coerceAtLeast(1L)).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { usedRatio }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                SpecRow("Free UFS Storage", "${fmt1(c.freeStorageGb)} GB")
                SpecRow("Flash Read Speed", "${fmt1(c.flashReadMBps)} MB/s")
                SpecRow("Auto Context / Batch", "${c.recommendedContextLength} ctx / ${c.recommendedBatchSize} batch")
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MagnitudeSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("GPU & Thermals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (c.nativeReport.vulkanSupported) {
                    SpecRow("Vulkan GPU", "${c.nativeReport.gpuName} (${c.gpuVendorName()})")
                    SpecRow("Vulkan API", c.nativeReport.vulkanApiVersion)
                    SpecRow("GPU Heap", "${fmt1(c.nativeReport.gpuMaxHeapBytes / (1024.0 * 1024.0 * 1024.0))} GB")
                } else {
                    SpecRow("Vulkan GPU", "Unavailable (CPU NEON/mmap mode)")
                }
                val thermalColor = when (c.thermalState) {
                    ThermalState.NOMINAL, ThermalState.LIGHT -> MagnitudeGreen
                    ThermalState.MODERATE -> MagnitudeAmber
                    ThermalState.SEVERE, ThermalState.CRITICAL -> MagnitudeRed
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Thermal Status", color = MagnitudeMuted, style = MaterialTheme.typography.bodySmall)
                    Text(c.thermalState.label, color = thermalColor, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
                SpecRow("Battery", "${c.batteryPercent}% ${if (c.isCharging) "(Charging)" else "(On Battery)"}")
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { vm.refreshHardware(benchmarkStorage = false) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Refresh Probe")
            }
            Button(
                onClick = { vm.refreshHardware(benchmarkStorage = true) },
                enabled = !isBenchmarking,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (isBenchmarking) "Benchmarking..." else "Flash Benchmark")
            }
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MagnitudeMuted, style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
