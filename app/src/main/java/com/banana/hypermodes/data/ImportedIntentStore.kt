package com.banana.hypermodes.data

import android.content.Context
import android.util.Log
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persists intent configs imported from the automations screen so the
 * intent trigger picker can reuse them.
 */
object ImportedIntentStore {
    private const val PREF_NAME = "hypermodes_prefs"
    private const val KEY_IMPORTED_INTENTS = "imported_intent_configs"

    /** 进程内缓存：避免每次读取都解析 SharedPreferences JSON。 */
    private var cache: List<IntentConfig>? = null

    private val packageNamePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** 带进程级缓存的读取。 */
    @Synchronized
    fun loadAllCached(context: Context): List<IntentConfig> {
        cache?.let { return it }
        return loadAll(context).also { cache = it }
    }

    fun loadAll(context: Context): List<IntentConfig> {
        return try {
            read(context)
        } catch (e: Exception) {
            Log.w("ImportedIntentStore", "Could not read imported intents", e)
            emptyList()
        }
    }

    private fun read(context: Context): List<IntentConfig> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_IMPORTED_INTENTS, null) ?: return emptyList()
        return json.decodeFromString<List<IntentConfig>>(raw)
    }

    fun save(context: Context, config: IntentConfig): Boolean {
        if (config.appName.isBlank() || !packageNamePattern.matches(config.packageName)) return false
        val actions = config.intents.filter { it.name.isNotBlank() && it.intents.any(String::isNotBlank) }
        if (actions.isEmpty()) return false
        return edit(context) { existing ->
            val index = existing.indexOfFirst { it.packageName == config.packageName }
            if (index >= 0) {
                // Keep the positions of activation/deactivation actions and merge by display name.
                val merged = (existing[index].intents + actions).distinctBy { it.name }
                existing[index] = config.copy(intents = merged)
            } else {
                existing.add(0, config.copy(intents = actions.distinctBy { it.name }))
            }
        }
    }

    /** 删除整个 app 类别的意图配置。 */
    fun deleteApp(context: Context, packageName: String): Boolean = edit(context) { existing ->
        existing.removeAll { it.packageName == packageName }
    }

    /** 删除指定 app 类别中的单个意图；删除后为空则移除整个类别。 */
    fun deleteIntent(context: Context, packageName: String, intentName: String): Boolean = edit(context) { existing ->
        val index = existing.indexOfFirst { it.packageName == packageName }
        if (index < 0) return@edit
        val config = existing[index]
        val remaining = config.intents.filterNot { it.name == intentName }
        if (remaining.isEmpty()) {
            existing.removeAt(index)
        } else {
            existing[index] = config.copy(intents = remaining)
        }
    }

    @Synchronized
    private fun edit(context: Context, transform: (MutableList<IntentConfig>) -> Unit): Boolean {
        return try {
            val original = read(context)
            val updated = original.toMutableList().apply(transform)
            if (updated == original) return true
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val raw = json.encodeToString<List<IntentConfig>>(updated)
            // apply() updates process-local preferences before starting the background write.
            prefs.edit().putString(KEY_IMPORTED_INTENTS, raw).apply()
            cache = updated.toList()
            true
        } catch (e: Exception) {
            Log.w("ImportedIntentStore", "Could not update imported intents", e)
            false
        }
    }
}
