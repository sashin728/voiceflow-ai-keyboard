package com.voiceflow.keyboard.updater

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
    val changelog: String
)

sealed class UpdateCheckResult {
    data class Available(val info: AppUpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersionCode: Int) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Pure Kotlin decision & parsing helpers for VaaniFlow's auto-updater.
 */
object UpdatePolicy {

    const val DEFAULT_VERSION_URL =
        "https://github.com/sashin728/voiceflow-ai-keyboard/releases/latest/download/version.json"
    const val AUTO_CHECK_THROTTLE_MS = 30L * 60L * 1000L // 30 minutes on app open

    fun isUpdateAvailable(remoteVersionCode: Int, currentVersionCode: Int): Boolean =
        remoteVersionCode > currentVersionCode

    fun shouldNotify(
        remoteVersionCode: Int,
        currentVersionCode: Int,
        lastNotifiedVersionCode: Int
    ): Boolean = isUpdateAvailable(remoteVersionCode, currentVersionCode) &&
        remoteVersionCode > lastNotifiedVersionCode

    fun shouldShowKeyboardPill(
        remoteVersionCode: Int,
        currentVersionCode: Int,
        dismissedVersionCode: Int
    ): Boolean = isUpdateAvailable(remoteVersionCode, currentVersionCode) &&
        remoteVersionCode > dismissedVersionCode

    fun shouldThrottleCheck(
        lastCheckedAtMs: Long,
        nowMs: Long,
        minIntervalMs: Long = AUTO_CHECK_THROTTLE_MS
    ): Boolean {
        if (lastCheckedAtMs <= 0L) return false
        val elapsed = nowMs - lastCheckedAtMs
        return elapsed in 0 until minIntervalMs
    }

    fun parseVersionJson(rawJson: String): AppUpdateInfo? {
        return try {
            val obj = JSONObject(rawJson.trim())
            val versionCode = obj.optInt("versionCode", 0)
            val versionName = obj.optString("versionName", "").trim()
            val downloadUrl = obj.optString("downloadUrl", "").trim()
            val changelog = obj.optString("changelog", "").trim()
            if (versionCode <= 0 || versionName.isEmpty() || !downloadUrl.startsWith("https://")) {
                null
            } else {
                AppUpdateInfo(
                    versionCode = versionCode,
                    versionName = versionName,
                    downloadUrl = downloadUrl,
                    changelog = changelog.ifEmpty { "Bug fixes and improvements." }
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}

class UpdateChecker(
    private val versionUrl: String = UpdatePolicy.DEFAULT_VERSION_URL,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient()
) {

    suspend fun checkForUpdate(currentVersionCode: Int): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(versionUrl)
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext UpdateCheckResult.Error(
                            "Update check failed (HTTP ${response.code})."
                        )
                    }
                    val body = response.body?.string().orEmpty()
                    val parsed = UpdatePolicy.parseVersionJson(body)
                        ?: return@withContext UpdateCheckResult.Error("Invalid update metadata.")

                    if (UpdatePolicy.isUpdateAvailable(parsed.versionCode, currentVersionCode)) {
                        UpdateCheckResult.Available(parsed)
                    } else {
                        UpdateCheckResult.UpToDate(currentVersionCode)
                    }
                }
            } catch (e: IOException) {
                UpdateCheckResult.Error(e.message ?: "Unable to reach update server.")
            } catch (e: Exception) {
                UpdateCheckResult.Error(e.message ?: "Update check error.")
            }
        }

    suspend fun downloadApk(
        downloadUrl: String,
        destFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        if (!downloadUrl.startsWith("https://")) {
            throw IOException("Insecure update URL rejected.")
        }
        destFile.parentFile?.mkdirs()
        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        if (tempFile.exists()) tempFile.delete()

        val request = Request.Builder()
            .url(downloadUrl)
            .get()
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download failed (HTTP ${response.code}).")
                }
                val body = response.body ?: throw IOException("Empty download response.")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var lastReportedMs = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportedMs >= 100L || downloadedBytes == totalBytes) {
                                lastReportedMs = now
                                onProgress(downloadedBytes, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                if (downloadedBytes <= 0L) {
                    throw IOException("Downloaded APK is empty.")
                }
                onProgress(downloadedBytes, totalBytes)
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            destFile
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
