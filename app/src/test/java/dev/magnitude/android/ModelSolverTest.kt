package dev.magnitude.android

import dev.magnitude.android.catalog.FitStatus
import dev.magnitude.android.catalog.GgufInspector
import dev.magnitude.android.catalog.ModelCatalog
import dev.magnitude.android.catalog.ModelSolver
import dev.magnitude.android.hardware.CapabilityTier
import dev.magnitude.android.hardware.DeviceCapability
import dev.magnitude.android.hardware.NativeHardwareReport
import dev.magnitude.android.hardware.ThermalState
import dev.magnitude.android.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ModelSolverTest {

    private fun fakeCap(totalRamGb: Long, freeStorageGb: Long, hasI8mm: Boolean = true): DeviceCapability {
        val totalBytes = totalRamGb * 1024L * 1024L * 1024L
        val safeBytes = (totalBytes * 0.55).toLong()
        return DeviceCapability(
            deviceModel = "Test Phone",
            manufacturer = "Test",
            socModel = "Snapdragon 8 Gen 3",
            androidVersion = "14",
            apiLevel = 34,
            nativeReport = NativeHardwareReport(
                arch = "arm64-v8a",
                totalCores = 8,
                performanceCores = 4,
                efficiencyCores = 4,
                hasNeon = true,
                hasDotProd = true,
                hasI8mm = hasI8mm,
                vulkanSupported = true
            ),
            totalRamBytes = totalBytes,
            availableRamBytes = (totalBytes * 0.70).toLong(),
            safeInferenceRamBytes = safeBytes,
            freeStorageBytes = freeStorageGb * 1024L * 1024L * 1024L,
            totalStorageBytes = 256L * 1024L * 1024L * 1024L,
            flashReadMBps = 2600.0,
            thermalState = ThermalState.NOMINAL,
            batteryPercent = 90,
            isCharging = false,
            recommendedThreads = 4,
            recommendedContextLength = 4096,
            recommendedBatchSize = 256,
            capabilityTier = CapabilityTier.FLAGSHIP,
            activeBackendLabel = "CPU ARM64+I8MM • Flash mmap"
        )
    }

    @Test
    fun `small model fits in RAM on 8GB phone`() {
        val cap = fakeCap(totalRamGb = 8, freeStorageGb = 32)
        val qwen05 = ModelCatalog.curatedModels.first { it.id == "qwen2.5-0.5b-instruct-q4_k_m" }
        val assessment = ModelSolver.assess(qwen05, cap)
        assertEquals(FitStatus.FITS_IN_RAM, assessment.status)
        assertEquals(100, assessment.ramResidentPercent)
        assertTrue(assessment.estimatedTokensPerSec > 5.0)
    }

    @Test
    fun `sparse MoE streams via flash mmap on 12GB phone`() {
        val cap = fakeCap(totalRamGb = 12, freeStorageGb = 64)
        val moe = ModelCatalog.curatedModels.first { it.id == "qwen3-30b-a3b-q4_k_m" }
        val assessment = ModelSolver.assess(moe, cap)
        assertEquals(FitStatus.STREAMED_MMAP, assessment.status)
        assertTrue(assessment.ramResidentPercent in 10..95)
        assertTrue(assessment.estimatedTokensPerSec > 0.5)
    }

    @Test
    fun `insufficient storage detected before download`() {
        val cap = fakeCap(totalRamGb = 12, freeStorageGb = 2)
        val qwen7b = ModelCatalog.curatedModels.first { it.id == "qwen2.5-7b-instruct-q4_k_m" }
        val assessment = ModelSolver.assess(qwen7b, cap)
        assertEquals(FitStatus.INSUFFICIENT_STORAGE, assessment.status)
    }

    @Test
    fun `gguf inspector validates magic and version`() {
        val tmp = File.createTempFile("test_model", ".gguf")
        try {
            val bb = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(0x46554747) // GGUF
            bb.putInt(3)
            bb.putLong(128L)
            bb.putLong(16L)
            FileOutputStream(tmp).use { it.write(bb.array()) }

            val info = GgufInspector.inspect(tmp)
            assertTrue(info.valid)
            assertEquals(3, info.version)
            assertEquals(128L, info.tensorCount)

            val bad = File.createTempFile("bad_model", ".gguf")
            try {
                FileOutputStream(bad).use { it.write(ByteArray(32) { 0x11 }) }
                assertFalse(GgufInspector.inspect(bad).valid)
            } finally {
                bad.delete()
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `update checker compares semver strings accurately`() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.2.0", "1.1.9"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.9.9", "1.0.0"))
    }
}
