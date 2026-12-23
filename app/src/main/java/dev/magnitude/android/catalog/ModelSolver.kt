package dev.magnitude.android.catalog

import dev.magnitude.android.hardware.DeviceCapability
import kotlin.math.max
import kotlin.math.roundToInt

enum class FitStatus(val label: String) {
    FITS_IN_RAM("Fits in RAM"),
    STREAMED_MMAP("Flash mmap Streaming"),
    TOO_LARGE_RAM("Exceeds Safe RAM"),
    INSUFFICIENT_STORAGE("Not Enough Storage")
}

data class ModelFitAssessment(
    val model: CatalogModel,
    val status: FitStatus,
    val estimatedTokensPerSec: Double,
    val ramResidentPercent: Int,
    val kvCacheBytes: Long,
    val recommended: Boolean,
    val note: String
)

object ModelSolver {

    fun assess(model: CatalogModel, cap: DeviceCapability): ModelFitAssessment {
        // Rough KV cache estimate for recommended context length
        val kvPerTokenBytes = if (model.totalParamsB >= 7.0) 131_072L else 65_536L
        val kvCacheBytes = kvPerTokenBytes * cap.recommendedContextLength

        val hasStorage = cap.freeStorageBytes > model.sizeBytes + (512L * 1024L * 1024L)
        val totalNeededInRam = model.sizeBytes + kvCacheBytes

        val native = cap.nativeReport
        val isaMultiplier = when {
            native.hasI8mm -> 1.45
            native.hasDotProd -> 1.25
            native.hasNeon -> 1.0
            else -> 0.75
        }
        val coreFactor = (cap.recommendedThreads / 4.0).coerceIn(0.6, 1.5)
        val thermalFactor = cap.thermalState.throttleFactor.toDouble()

        // Base decode throughput from active parameters (memory-bandwidth bound on mobile)
        val baseTps = (26.0 / max(0.4, model.activeParamsB)) * isaMultiplier * coreFactor * thermalFactor

        if (!hasStorage) {
            return ModelFitAssessment(
                model = model,
                status = FitStatus.INSUFFICIENT_STORAGE,
                estimatedTokensPerSec = 0.0,
                ramResidentPercent = 0,
                kvCacheBytes = kvCacheBytes,
                recommended = false,
                note = "Needs ${(model.sizeBytes / (1024.0 * 1024.0 * 1024.0)).format1()} GB free storage."
            )
        }

        if (totalNeededInRam <= cap.safeInferenceRamBytes) {
            val tps = (baseTps * 10.0).roundToInt() / 10.0
            return ModelFitAssessment(
                model = model,
                status = FitStatus.FITS_IN_RAM,
                estimatedTokensPerSec = tps,
                ramResidentPercent = 100,
                kvCacheBytes = kvCacheBytes,
                recommended = model.activeParamsB in 0.5..3.5 || cap.totalRamGb >= 8.0,
                note = "100% RAM-resident with ~${tps} tok/s estimated."
            )
        }

        // Can it stream via mmap? Active weights + KV must fit in safe RAM
        val activeWeightBytes = (model.sizeBytes * (model.activeParamsB / max(0.1, model.totalParamsB))).toLong()
        val canStream = (activeWeightBytes + kvCacheBytes) <= cap.safeInferenceRamBytes &&
            model.sizeBytes <= cap.totalRamBytes * 2.5

        return if (canStream) {
            val residentPct = ((cap.safeInferenceRamBytes.toDouble() / model.sizeBytes) * 100.0)
                .toInt().coerceIn(10, 95)
            // Flash streaming penalty proportional to non-resident fraction & UFS speed
            val flashFactor = (cap.flashReadMBps / 2500.0).coerceIn(0.25, 1.0)
            val streamPenalty = (residentPct / 100.0) + ((100 - residentPct) / 100.0) * 0.32 * flashFactor
            val tps = ((baseTps * streamPenalty) * 10.0).roundToInt() / 10.0
            ModelFitAssessment(
                model = model,
                status = FitStatus.STREAMED_MMAP,
                estimatedTokensPerSec = max(0.5, tps),
                ramResidentPercent = residentPct,
                kvCacheBytes = kvCacheBytes,
                recommended = model.isMoe && residentPct >= 25,
                note = "~$residentPct% in RAM, rest streamed from UFS flash via mmap."
            )
        } else {
            ModelFitAssessment(
                model = model,
                status = FitStatus.TOO_LARGE_RAM,
                estimatedTokensPerSec = 0.0,
                ramResidentPercent = 0,
                kvCacheBytes = kvCacheBytes,
                recommended = false,
                note = "Exceeds safe RAM (${cap.safeRamGb.format1()} GB); risk of Android OOM kill."
            )
        }
    }

    private fun Double.format1(): String = String.format(java.util.Locale.US, "%.1f", this)
}
