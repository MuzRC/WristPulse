package com.muzrc.wristpulse.updater

import android.content.Context
import com.muzrc.wristpulse.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class UpdateManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val _cachedApkPath = MutableStateFlow<String?>(findLatestDownloadedApk()?.absolutePath)
    val cachedApkPath: StateFlow<String?> = _cachedApkPath.asStateFlow()

    fun getUpdatesDir(): File {
        val dir = File(context.filesDir, "updates")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun findLatestDownloadedApk(): File? {
        val dir = getUpdatesDir()
        return dir.listFiles { file ->
            file.isFile && file.name.endsWith(".apk", ignoreCase = true) && file.length() > 0L
        }?.maxByOrNull { it.lastModified() }
    }

    fun refreshCachedApk() {
        _cachedApkPath.value = findLatestDownloadedApk()?.absolutePath
    }

    fun checkForUpdates() {
        if (_updateState.value is UpdateState.Checking || _updateState.value is UpdateState.Downloading) {
            return
        }
        _updateState.value = UpdateState.Checking

        scope.launch {
            try {
                val jsonText = fetchText(VERSION_JSON_URL)
                val obj = JSONObject(jsonText)
                val latestVersion = obj.optString("latestVersion", "").trim()
                val versionCode = obj.optInt("versionCode", 0)
                val releaseNotes = obj.optString("releaseNotes", "").trim()
                val downloadUrl = obj.optString("downloadUrl", "").trim()

                if (latestVersion.isEmpty() || downloadUrl.isEmpty() || versionCode <= 0) {
                    _updateState.value = UpdateState.Error("Format version.json tidak lengkap.")
                    return@launch
                }

                if (versionCode > BuildConfig.VERSION_CODE) {
                    val existingApk = File(getUpdatesDir(), "WristPulse-v$latestVersion.apk")
                    if (existingApk.exists() && existingApk.length() > 0L) {
                        _cachedApkPath.value = existingApk.absolutePath
                        _updateState.value = UpdateState.ReadyToInstall(
                            versionName = latestVersion,
                            apkPath = existingApk.absolutePath
                        )
                    } else {
                        _updateState.value = UpdateState.UpdateAvailable(
                            UpdateInfo(
                                latestVersion = latestVersion,
                                versionCode = versionCode,
                                releaseNotes = releaseNotes,
                                downloadUrl = downloadUrl
                            )
                        )
                    }
                } else {
                    _updateState.value = UpdateState.UpToDate(BuildConfig.VERSION_NAME)
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Ralat rangkaian"
                _updateState.value = UpdateState.Error(msg)
            }
        }
    }

    fun startDownload(info: UpdateInfo) {
        ApkDownloadService.startDownload(
            context = context,
            downloadUrl = info.downloadUrl,
            versionName = info.latestVersion
        )
    }

    fun cancelDownload() {
        ApkDownloadService.cancelDownload(context)
    }

    internal fun updateProgressState(state: UpdateState) {
        _updateState.value = state
        if (state is UpdateState.ReadyToInstall) {
            _cachedApkPath.value = state.apkPath
        }
    }

    private fun fetchText(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "WristPulse-Android/${BuildConfig.VERSION_NAME}")
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                throw IllegalStateException("version.json belum wujud di GitHub (404).")
            }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val VERSION_JSON_URL =
            "https://raw.githubusercontent.com/MuzRC/WristPulse/main/version.json"
    }
}
