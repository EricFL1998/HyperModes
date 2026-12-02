package com.banana.hypermodes.utils

import android.util.Log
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
    private const val REPOSITORY = "EricFL1998/HyperModes"
    private const val GITHUB_API_URL = "https://api.github.com/repos/$REPOSITORY/releases?per_page=100"
    private const val RELEASE_URL = "https://github.com/$REPOSITORY/releases"
    private const val OS4_PREFIX = "os4-"

    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient()
    private val apkName = Regex("[A-Za-z0-9._-]+\\.apk", RegexOption.IGNORE_CASE)

    suspend fun fetchIfNewer(currentVersion: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(GITHUB_API_URL)
            .header("Accept", "application/vnd.github+json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                selectUpdate(body, currentVersion)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch update", e)
            null
        }
    }

    internal fun selectUpdate(body: String, currentVersion: String): UpdateInfo? {
        val current = Version.parse(currentVersion) ?: return null
        val newest = json.decodeFromString<List<GitHubRelease>>(body).asSequence()
            .filter { !it.draft && !it.prerelease && it.tag.startsWith(OS4_PREFIX) }
            .mapNotNull { release -> Version.parse(release.tag.removePrefix(OS4_PREFIX))?.let { it to release } }
            .filter { (version, _) -> version > current }
            .maxByOrNull { (version, _) -> version }
            ?.second ?: return null
        val apk = newest.assets.filter { asset ->
            apkName.matches(asset.name) && !asset.name.contains("unsigned", ignoreCase = true) &&
                !asset.name.startsWith("IntentCatcher-", ignoreCase = true) &&
                asset.downloadUrl == "$RELEASE_URL/download/${newest.tag}/${asset.name}"
        }.maxByOrNull { !it.name.endsWith("-debug.apk", ignoreCase = true) }
        return UpdateInfo(
            tag = newest.tag.removePrefix(OS4_PREFIX),
            url = apk?.downloadUrl ?: "$RELEASE_URL/tag/${newest.tag}",
            changelog = newest.body.orEmpty()
        )
    }

    fun isNewer(remote: String, current: String): Boolean {
        val remoteVersion = Version.parse(remote.removePrefix(OS4_PREFIX)) ?: return false
        val currentVersion = Version.parse(current) ?: return false
        return remoteVersion > currentVersion
    }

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

    private data class Version(val major: Int, val minor: Int, val patch: Int, val beta: Int?) : Comparable<Version> {
        override fun compareTo(other: Version): Int = compareValuesBy(
            this, other, Version::major, Version::minor, Version::patch, { it.beta == null }, Version::beta
        )

        companion object {
            private val format = Regex("([0-9]+)\\.([0-9]+)(?:\\.([0-9]+))?(?:-beta([0-9]+))?")

            fun parse(value: String): Version? {
                val (major, minor, patch, beta) = format.matchEntire(value)?.destructured ?: return null
                return Version(
                    major.toIntOrNull() ?: return null,
                    minor.toIntOrNull() ?: return null,
                    patch.ifEmpty { "0" }.toIntOrNull() ?: return null,
                    if (beta.isEmpty()) null else beta.toIntOrNull() ?: return null
                )
            }
        }
    }
}
