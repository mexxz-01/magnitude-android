package dev.magnitude.android.hardware

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import dev.magnitude.android.nativebridge.NativeHardwareProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

object HardwareProfiler {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun profile(context: Context, benchmarkStorage: Boolean = false): DeviceCapability =
        withContext(Dispatchers.IO) {
            val rawJson = runCatching { NativeHardwareProbe.probeHardwareJson() }.getOrDefault("{}")
            val nativeReport = runCatching {
                json.decodeFromString<NativeHardwareReport>(rawJson)
            }.getOrDefault(NativeHardwareReport())

            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)

            val totalRam = max(nativeReport.totalRamBytes, memInfo.totalMem)
            val availRam = if (memInfo.availMem > 0) memInfo.availMem else nativeReport.availableRamBytes

            // Reserve OS + Android UI + lmkd threshold so app stays stable and never OOM-kills
            val headroom = max(memInfo.threshold, 768L * 1024L * 1024L)
            val safeRam = max(512L * 1024L * 1024L, ((availRam - headroom / 2) * 0.72).toLong())

            val stat = StatFs(context.filesDir.absolutePath)
            val freeStorage = stat.availableBytes
            val totalStorage = stat.totalBytes

            val thermal = readThermalState(context)
            val (batteryPct, charging) = readBattery(context)

            val flashMBps = if (benchmarkStorage) {
                measureFlashReadMBps(context.cacheDir)
            } else {
                estimateFlashSpeed(totalRam)
            }

            val baseThreads = nativeReport.performanceCores.coerceIn(2, 6)
            val recommendedThreads = max(2, (baseThreads * thermal.throttleFactor).toInt())

            val totalRamGb = totalRam / (1024.0 * 1024.0 * 1024.0)
            val tier = when {
                totalRamGb >= 10.5 && (nativeReport.hasDotProd || nativeReport.hasI8mm) -> CapabilityTier.FLAGSHIP
                totalRamGb >= 6.5 -> CapabilityTier.MID_RANGE
                totalRamGb >= 3.8 -> CapabilityTier.ENTRY
                else -> CapabilityTier.LOW_MEMORY
            }

            val recCtx = when {
                totalRamGb >= 10.5 -> 4096
                totalRamGb >= 5.5 -> 2048
                else -> 1024
            }

            val recBatch = when (tier) {
                CapabilityTier.FLAGSHIP -> 512
                CapabilityTier.MID_RANGE -> 256
                CapabilityTier.ENTRY -> 128
                CapabilityTier.LOW_MEMORY -> 64
            }

            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
                    ?: nativeReport.hardwareName.ifBlank { Build.HARDWARE }
            } else {
                nativeReport.hardwareName.ifBlank { Build.HARDWARE }
            }

            val backendLabel = buildString {
                append("CPU ")
                if (nativeReport.hasI8mm) append("ARM64+I8MM")
                else if (nativeReport.hasDotProd) append("ARM64+DotProd")
                else if (nativeReport.hasNeon) append("ARM64+NEON")
                else append(nativeReport.arch)
                append(" • Flash mmap")
                if (nativeReport.vulkanSupported) {
                    append(" • Vulkan ${nativeReport.vulkanApiVersion}")
                }
            }

            DeviceCapability(
                deviceModel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
                manufacturer = Build.MANUFACTURER,
                socModel = soc,
                androidVersion = Build.VERSION.RELEASE ?: "14",
                apiLevel = Build.VERSION.SDK_INT,
                nativeReport = nativeReport,
                totalRamBytes = totalRam,
                availableRamBytes = availRam,
                safeInferenceRamBytes = safeRam,
                freeStorageBytes = freeStorage,
                totalStorageBytes = totalStorage,
                flashReadMBps = flashMBps,
                thermalState = thermal,
                batteryPercent = batteryPct,
                isCharging = charging,
                recommendedThreads = recommendedThreads,
                recommendedContextLength = recCtx,
                recommendedBatchSize = recBatch,
                capabilityTier = tier,
                activeBackendLabel = backendLabel
            )
        }

    private fun readThermalState(context: Context): ThermalState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ThermalState.NOMINAL
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> ThermalState.NOMINAL
            PowerManager.THERMAL_STATUS_LIGHT -> ThermalState.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalState.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalState.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalState.CRITICAL
            else -> ThermalState.NOMINAL
        }
    }

    private fun readBattery(context: Context): Pair<Int, Boolean> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return 100 to false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    private fun estimateFlashSpeed(totalRamBytes: Long): Double {
        val gb = totalRamBytes / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb >= 11.0 -> 2800.0 // UFS 4.0 typical
            gb >= 7.0 -> 1600.0  // UFS 3.1 typical
            else -> 750.0        // UFS 2.2 / eMMC
        }
    }

    private fun measureFlashReadMBps(cacheDir: File): Double {
        val probeFile = File(cacheDir, "magnitude_io_probe.tmp")
        return try {
            val sizeBytes = 16 * 1024 * 1024 // 16 MB sequential probe
            val chunk = ByteArray(256 * 1024) { 0x5A }
            FileOutputStream(probeFile).use { fos ->
                repeat(sizeBytes / chunk.size) { fos.write(chunk) }
                fos.fd.sync()
            }
            val startNs = System.nanoTime()
            FileInputStream(probeFile).use { fis ->
                val readBuf = ByteArray(256 * 1024)
                while (fis.read(readBuf) > 0) { /* sequential read */ }
            }
            val elapsedSec = max(0.001, (System.nanoTime() - startNs) / 1_000_000_000.0)
            min(6000.0, (sizeBytes / (1024.0 * 1024.0)) / elapsedSec)
        } catch (_: Exception) {
            1200.0
        } finally {
            probeFile.delete()
        }
    }
}
