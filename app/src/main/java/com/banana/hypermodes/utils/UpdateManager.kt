package com.banana.hypermodes.utils

import android.util.Log
import com.banana.hypermodes.BuildConfig
import com.banana.hypermodes.protocol.Protocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class UpdateInfo(
    val tag: String,
    val url: String,
    val changelog: String
)

object UpdateManager {
    private const val TAG = "UpdateManager"
    private const val REPOSITORY = "Xposed-Modules-Repo/${Protocol.MODULE_PACKAGE}"
    private const val GITHUB_API_URL = "https://api.github.com/repos/$REPOSITORY/releases?per_page=100"
    private const val RELEASE_URL = "https://github.com/$REPOSITORY/releases"

    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient()
    private val releaseTag = Regex("([1-9][0-9]*)-([0-9][A-Za-z0-9.-]*)")
    private val apkName = Regex("[A-Za-z0-9._-]+\\.apk", RegexOption.IGNORE_CASE)

    suspend fun fetchIfNewer(): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(GITHUB_API_URL)
            .header("Accept", "application/vnd.github+json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                selectUpdate(body, BuildConfig.VERSION_CODE)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch update", e)
            null
        }
    }

    internal fun selectUpdate(body: String, currentVersionCode: Int): UpdateInfo? =
        json.decodeFromString<List<GitHubRelease>>(body).asSequence()
            .filter { !it.draft && !it.prerelease }
            .mapNotNull { release ->
                val (versionCodeText, versionName) = releaseTag.matchEntire(release.tag)?.destructured
                    ?: return@mapNotNull null
                val versionCode = versionCodeText.toIntOrNull() ?: return@mapNotNull null
                if (versionCode <= currentVersionCode) return@mapNotNull null
                val apk = release.assets.firstOrNull { asset ->
                    apkName.matches(asset.name) &&
                        !asset.name.contains("unsigned", ignoreCase = true) &&
                        !asset.name.endsWith("-debug.apk", ignoreCase = true) &&
                        asset.downloadUrl == "$RELEASE_URL/download/${release.tag}/${asset.name}"
                } ?: return@mapNotNull null
                versionCode to UpdateInfo(versionName, apk.downloadUrl, release.body.orEmpty())
            }
            .maxByOrNull { (versionCode, _) -> versionCode }
            ?.second

    @Serializable
    private data class GitHubRelease(
        @SerialName("tag_name") val tag: String,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val body: String? = null,
        val assets: List<GitHubAsset> = emptyList()
    )

    @Serializable
    private data class GitHubAsset(
        val name: String,
        @SerialName("browser_download_url") val downloadUrl: String
    )

}
