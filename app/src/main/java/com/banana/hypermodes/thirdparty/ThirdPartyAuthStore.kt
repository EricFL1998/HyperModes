package com.banana.hypermodes.thirdparty

import android.content.Context
import android.os.Process
import com.banana.hypermodes.data.SavedThirdPartyAction
import io.github.ericfl1998.hypermodes.sdk.CatalogAction
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ThirdPartyGrant(
    val userId: Int,
    val packageName: String,
    val signerDigest: String,
    val actionId: String,
    val appLabel: String = "",
    val actionLabel: String = "",
    val grantedAt: Long = 0L
)

@Serializable
data class ThirdPartyResultRecord(
    val userId: Int,
    val packageName: String,
    val actionId: String,
    val appLabel: String = "",
    val actionLabel: String = "",
    val requestId: String = "",
    /** `RECEIPT`, `NOT_EXECUTED` or `RESULT_UNKNOWN`. */
    val outcome: String,
    /** Receipt status, or a reason code for non-receipt outcomes. */
    val status: String,
    val fieldId: String? = null,
    val message: String? = null,
    val timestamp: Long = 0L
)

@Serializable
private data class ThirdPartyStoreDto(
    val grants: List<ThirdPartyGrant> = emptyList(),
    val results: List<ThirdPartyResultRecord> = emptyList()
)

/**
 * Local-only authorization grants and recent execution results.
 * Grants bind Android user, real package name, signing identity and action id.
 */
object ThirdPartyAuthStore {
    private const val PREF_NAME = "hypermodes_third_party"
    private const val KEY_STORE = "store_v1"
    private const val MAX_RESULTS = 200

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun read(context: Context): ThirdPartyStoreDto {
        return try {
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_STORE, null) ?: return ThirdPartyStoreDto()
            json.decodeFromString<ThirdPartyStoreDto>(raw)
        } catch (_: Exception) {
            ThirdPartyStoreDto()
        }
    }

    @Synchronized
    private fun write(context: Context, store: ThirdPartyStoreDto): Boolean {
        return try {
            context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_STORE, json.encodeToString(store))
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun grants(context: Context): List<ThirdPartyGrant> =
        read(context).grants.filter { it.userId == Process.myUid() / 100000 }

    fun latestResults(context: Context): List<ThirdPartyResultRecord> {
        val user = Process.myUid() / 100000
        return read(context).results
            .filter { it.userId == user }
            .sortedByDescending { it.timestamp }
    }

    fun latestResult(context: Context, packageName: String, actionId: String): ThirdPartyResultRecord? =
        latestResults(context).firstOrNull {
            it.packageName == packageName && it.actionId == actionId
        }

    fun isAuthorized(context: Context, provider: DiscoveredProvider, actionId: String): Boolean {
        val grant = grants(context).firstOrNull {
            it.packageName == provider.packageName && it.actionId == actionId
        } ?: return false
        return grant.signerDigest == provider.signerDigest || grant.signerDigest in provider.signerHistory
    }

    fun isAuthorized(context: Context, saved: SavedThirdPartyAction, provider: DiscoveredProvider?): Boolean {
        if (provider == null || provider.packageName != saved.packageName) return false
        if (!ThirdPartyDiscovery.identityMatches(saved.signature, provider)) return false
        return isAuthorized(context, provider, saved.actionId)
    }

    fun authorize(
        context: Context,
        provider: DiscoveredProvider,
        action: CatalogAction,
        appLabel: String = provider.appLabel,
        actionLabel: String = action.label
    ): Boolean {
        val grant = ThirdPartyGrant(
            userId = Process.myUid() / 100000,
            packageName = provider.packageName,
            signerDigest = provider.signerDigest,
            actionId = action.id,
            appLabel = appLabel,
            actionLabel = actionLabel,
            grantedAt = System.currentTimeMillis()
        )
        val store = read(context)
        val updated = store.copy(
            grants = store.grants
                .filterNot {
                    it.userId == grant.userId &&
                        it.packageName == grant.packageName &&
                        it.actionId == grant.actionId
                } + grant
        )
        return write(context, updated)
    }

    fun revokeAction(context: Context, packageName: String, actionId: String): Boolean {
        val user = Process.myUid() / 100000
        val store = read(context)
        val updated = store.copy(
            grants = store.grants.filterNot {
                it.userId == user && it.packageName == packageName && it.actionId == actionId
            }
        )
        return write(context, updated)
    }

    fun revokeApp(context: Context, packageName: String): Boolean {
        val user = Process.myUid() / 100000
        val store = read(context)
        val updated = store.copy(
            grants = store.grants.filterNot {
                it.userId == user && it.packageName == packageName
            }
        )
        return write(context, updated)
    }

    fun recordResult(context: Context, record: ThirdPartyResultRecord): Boolean {
        val store = read(context)
        val updated = store.copy(
            results = (store.results + record).takeLast(MAX_RESULTS)
        )
        return write(context, updated)
    }
}
