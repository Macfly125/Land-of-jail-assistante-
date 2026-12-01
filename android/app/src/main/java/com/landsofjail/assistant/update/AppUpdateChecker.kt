package com.landsofjail.assistant.update

import android.content.Context
import com.landsofjail.assistant.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val apkUrl: String
)

object AppUpdateChecker {
    private const val RELEASE_API =
        "https://api.github.com/repos/Macfly125/Land-of-jail-assistante-/releases/tags/android-latest"
    private const val PREFS = "app_update_check_v1"
    private const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    fun check(context: Context): AppUpdateInfo? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_successful_check", 0L) < CHECK_INTERVAL_MS) return null

        return runCatching {
            val releaseBody = get(RELEASE_API) ?: return null
            val assets = JSONObject(releaseBody).optJSONArray("assets") ?: return null
            var metadataUrl: String? = null
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                if (asset.optString("name") == "app-update.json") {
                    metadataUrl = asset.optString("browser_download_url").takeIf { it.startsWith("https://") }
                    break
                }
            }
            val metadataBody = metadataUrl?.let(::get) ?: return null
            val metadata = JSONObject(metadataBody)
            val remoteVersionCode = metadata.optInt("versionCode", -1)
            val versionName = metadata.optString("versionName").takeIf { it.isNotBlank() } ?: return null
            val apkUrl = metadata.optString("downloadUrl").takeIf {
                it.startsWith("https://github.com/Macfly125/Land-of-jail-assistante-/releases/download/")
            } ?: return null
            val notes = metadata.optString("releaseNotes").takeIf { it.isNotBlank() }
                ?: "Corrections et améliorations."
            prefs.edit().putLong("last_successful_check", now).apply()
            if (remoteVersionCode > BuildConfig.VERSION_CODE) {
                AppUpdateInfo(remoteVersionCode, versionName, notes, apkUrl)
            } else {
                null
            }
        }.getOrNull()
    }

    private fun get(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "LandsOfJailAssistant-Android")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.string()
        }
    }
}
