package dev.magnitude.android.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class DownloadProgress {
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : DownloadProgress()

    data class Completed(val file: File, val headerInfo: GgufHeaderInfo) : DownloadProgress()
    data class Failed(val message: String) : DownloadProgress()
}

class ModelDownloader(
    private val modelsDir: File
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    init {
        if (!modelsDir.exists()) modelsDir.mkdirs()
    }

    fun getModelFile(filename: String): File = File(modelsDir, filename)

    fun listDownloadedModels(): List<File> {
        return modelsDir.listFiles { f ->
            f.isFile && f.name.endsWith(".gguf", ignoreCase = true)
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun deleteModel(filename: String): Boolean {
        val part = File(modelsDir, "$filename.part")
        if (part.exists()) part.delete()
        val target = File(modelsDir, filename)
        return if (target.exists()) target.delete() else false
    }

    fun download(url: String, filename: String): Flow<DownloadProgress> = flow {
        val targetFile = File(modelsDir, filename)
        val partFile = File(modelsDir, "$filename.part")

        if (targetFile.exists()) {
            val info = GgufInspector.inspect(targetFile)
            if (info.valid) {
                emit(DownloadProgress.Completed(targetFile, info))
                return@flow
            }
        }

        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder().url(url)
        if (existingBytes > 0) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    emit(DownloadProgress.Failed("HTTP ${response.code}: ${response.message}"))
                    return@flow
                }
                val body = response.body ?: run {
                    emit(DownloadProgress.Failed("Empty response body"))
                    return@flow
                }

                val isResumed = response.code == 206
                val contentLength = body.contentLength()
                val totalBytes = if (isResumed && contentLength > 0) {
                    existingBytes + contentLength
                } else {
                    contentLength
                }

                var downloaded = if (isResumed) existingBytes else 0L
                val buffer = ByteArray(64 * 1024)
                var lastEmitTime = System.currentTimeMillis()
                var bytesSinceLastEmit = 0L

                FileOutputStream(partFile, isResumed).use { fos ->
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            fos.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceLastEmit += read

                            val now = System.currentTimeMillis()
                            val dt = now - lastEmitTime
                            if (dt >= 250) {
                                val speed = (bytesSinceLastEmit * 1000L) / dt.coerceAtLeast(1L)
                                emit(DownloadProgress.Downloading(downloaded, totalBytes, speed))
                                lastEmitTime = now
                                bytesSinceLastEmit = 0L
                            }
                        }
                    }
                    fos.fd.sync()
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    emit(DownloadProgress.Failed("Failed to finalize downloaded file"))
                    return@flow
                }

                val header = GgufInspector.inspect(targetFile)
                if (!header.valid) {
                    emit(DownloadProgress.Failed("Invalid GGUF file: ${header.error ?: "corrupt header"}"))
                } else {
                    emit(DownloadProgress.Completed(targetFile, header))
                }
            }
        } catch (e: Exception) {
            emit(DownloadProgress.Failed(e.message ?: "Download failed"))
        }
    }.flowOn(Dispatchers.IO)
}
