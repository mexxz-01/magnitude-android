package dev.magnitude.android.hardware

import kotlinx.serialization.Serializable

@Serializable
data class NativeHardwareReport(
    val arch: String = "unknown",
    val hardwareName: String = "",
    val totalCores: Int = 1,
    val performanceCores: Int = 1,
    val efficiencyCores: Int = 0,
    val maxFreqKHz: Long = 0,
    val hasNeon: Boolean = false,
    val hasFp16: Boolean = false,
    val hasDotProd: Boolean = false,
    val hasI8mm: Boolean = false,
    val hasSve: Boolean = false,
    val hasSve2: Boolean = false,
    val hasBf16: Boolean = false,
    val hasAvx2: Boolean = false,
    val totalRamBytes: Long = 0,
    val availableRamBytes: Long = 0,
    val swapTotalBytes: Long = 0,
    val vulkanSupported: Boolean = false,
    val gpuName: String = "",
    val gpuVendorId: Long = 0,
    val vulkanApiVersion: String = "",
    val gpuDeviceType: String = "",
    val gpuMaxHeapBytes: Long = 0
)

enum class ThermalState(val label: String, val throttleFactor: Float) {
    NOMINAL("Nominal", 1.0f),
    LIGHT("Light", 0.9f),
    MODERATE("Moderate", 0.7f),
    SEVERE("Severe", 0.45f),
    CRITICAL("Critical", 0.25f)
}

enum class CapabilityTier(val label: String) {
    FLAGSHIP("Flagship"),
    MID_RANGE("Mid-Range"),
    ENTRY("Entry"),
    LOW_MEMORY("Low Memory")
}

data class DeviceCapability(
    val deviceModel: String,
    val manufacturer: String,
    val socModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val nativeReport: NativeHardwareReport,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val safeInferenceRamBytes: Long,
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val flashReadMBps: Double,
    val thermalState: ThermalState,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val recommendedThreads: Int,
    val recommendedContextLength: Int,
    val recommendedBatchSize: Int,
    val capabilityTier: CapabilityTier,
    val activeBackendLabel: String
) {
    val totalRamGb: Double get() = totalRamBytes / (1024.0 * 1024.0 * 1024.0)
    val availableRamGb: Double get() = availableRamBytes / (1024.0 * 1024.0 * 1024.0)
    val safeRamGb: Double get() = safeInferenceRamBytes / (1024.0 * 1024.0 * 1024.0)
    val freeStorageGb: Double get() = freeStorageBytes / (1024.0 * 1024.0 * 1024.0)

    fun isaSummary(): String {
        val flags = buildList {
            if (nativeReport.hasNeon) add("NEON")
            if (nativeReport.hasFp16) add("FP16")
            if (nativeReport.hasDotProd) add("DotProd")
            if (nativeReport.hasI8mm) add("I8MM")
            if (nativeReport.hasBf16) add("BF16")
            if (nativeReport.hasSve) add("SVE")
            if (nativeReport.hasSve2) add("SVE2")
            if (nativeReport.hasAvx2) add("AVX2")
        }
        return if (flags.isEmpty()) nativeReport.arch else "${nativeReport.arch} (${flags.joinToString(", ")})"
    }

    fun gpuVendorName(): String = when (nativeReport.gpuVendorId.toInt()) {
        0x5143 -> "Qualcomm Adreno"
        0x13B5 -> "ARM Mali"
        0x144D -> "Samsung Xclipse"
        0x1010 -> "Imagination PowerVR"
        0x10DE -> "NVIDIA"
        0x8086 -> "Intel"
        else -> if (nativeReport.gpuName.isNotBlank()) nativeReport.gpuName else "Unknown GPU"
    }
}
