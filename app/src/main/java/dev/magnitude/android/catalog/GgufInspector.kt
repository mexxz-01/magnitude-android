package dev.magnitude.android.catalog

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufHeaderInfo(
    val valid: Boolean,
    val version: Int = 0,
    val tensorCount: Long = 0,
    val metadataKvCount: Long = 0,
    val fileSizeBytes: Long = 0,
    val error: String? = null
)

object GgufInspector {
    private const val GGUF_MAGIC = 0x46554747 // "GGUF" little-endian

    fun inspect(file: File): GgufHeaderInfo {
        if (!file.exists() || !file.isFile) {
            return GgufHeaderInfo(valid = false, error = "File does not exist")
        }
        val size = file.length()
        if (size < 24) {
            return GgufHeaderInfo(valid = false, fileSizeBytes = size, error = "File too small for GGUF header")
        }
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(24)
                raf.readFully(buf)
                val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
                val magic = bb.int
                if (magic != GGUF_MAGIC) {
                    return GgufHeaderInfo(valid = false, fileSizeBytes = size, error = "Invalid GGUF magic")
                }
                val version = bb.int
                val tensorCount = bb.long
                val kvCount = bb.long
                GgufHeaderInfo(
                    valid = version in 1..4 && tensorCount > 0,
                    version = version,
                    tensorCount = tensorCount,
                    metadataKvCount = kvCount,
                    fileSizeBytes = size
                )
            }
        } catch (e: Exception) {
            GgufHeaderInfo(valid = false, fileSizeBytes = size, error = e.message)
        }
    }
}
