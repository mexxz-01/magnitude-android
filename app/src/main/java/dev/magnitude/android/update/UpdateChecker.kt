package dev.magnitude.android.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.magnitude.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@Serializable
data class GitHubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0L
)

@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubAsset> = emptyList()
)

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val releaseNotes: String,
        val apkDownloadUrl: String?,
        val releasePageUrl: String
    ) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object UpdateChecker {
    const val REPO_OWNER = "mexxz-01"
    const val REPO_NAME = "magnitude-android"
    const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val WATERMARK_TEXT = "Made by mexxz"
    const val BUY_ME_A_COFFEE_URL = "https://buymeacoffee.com/mexxz"

    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun checkLatestRelease(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val current = BuildConfig.VERSION_NAME
        val url = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Magnitude-Android/$current")
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return@withContext UpdateCheckResult.UpToDate(current)
                }
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub API HTTP ${resp.code}")
                }
                val body = resp.body?.string() ?: return@withContext UpdateCheckResult.Error("Empty response")
                val release = json.decodeFromString<GitHubRelease>(body)
                val latest = release.tagName.removePrefix("v").trim()

                if (isNewerVersion(latest, current)) {
                    val apkAsset = release.assets.firstOrNull {
                        it.name.endsWith(".apk", ignoreCase = true)
                    }
                    UpdateCheckResult.UpdateAvailable(
                        currentVersion = current,
                        latestVersion = latest,
                        releaseNotes = release.body.ifBlank { "New release available." },
                        apkDownloadUrl = apkAsset?.downloadUrl,
                        releasePageUrl = release.htmlUrl.ifBlank { "$REPO_URL/releases/latest" }
                    )
                } else {
                    UpdateCheckResult.UpToDate(current)
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Update check failed")
        }
    }

    suspend fun downloadAndInstallApk(context: Context, apkUrl: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "magnitude-update.apk")
                val req = Request.Builder().url(apkUrl).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                    }
                    val stream = resp.body?.byteStream()
                        ?: return@withContext Result.failure(IllegalStateException("Empty APK stream"))
                    FileOutputStream(apkFile).use { fos ->
                        stream.copyTo(fos)
                        fos.fd.sync()
                    }
                }
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(intent)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun isNewerVersion(latest: String, current: String): Boolean {
        val lParts = latest.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = current.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }
}
