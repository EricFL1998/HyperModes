package com.banana.hypermodes.bridge

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.ModeStore
import com.banana.hypermodes.data.toModeConfig
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.systemserver.config.FullConfig

/** Updates the config observed by RoutineCoreEngine in system_server. */
object ModeControlBridge {
    private const val TAG = "ModeControlBridge"

    fun activateMode(context: Context, modeId: String): Boolean = update(context) { config ->
        when {
            config.modes.none { it.id == modeId } -> null
            config.activeModeId == modeId -> config
            else -> config.copy(activeModeId = modeId, lastModeId = modeId)
        }
    }

    fun deactivateMode(context: Context, modeId: String): Boolean = update(context) { config ->
        if (config.activeModeId == modeId) config.copy(activeModeId = null) else config
    }

    private inline fun update(context: Context, transform: (FullConfig) -> FullConfig?): Boolean {
        return try {
            val resolver = context.contentResolver
            val config = Settings.Global.getString(resolver, ModeStore.CONFIG_KEY)
                ?.let(ConfigParser::parseConfig)
                ?: FullConfig(modes = DefaultModes.get().map { it.toModeConfig() })
            val updated = transform(config) ?: return false
            updated == config || Settings.Global.putString(
                resolver,
                ModeStore.CONFIG_KEY,
                ConfigParser.serializeConfig(updated)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update the active mode", e)
            false
        }
    }
}
