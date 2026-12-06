package com.banana.hypermodes.bridge

import android.content.Context
import android.util.Log
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.ModeConfigSettings
import com.banana.hypermodes.data.toModeConfig
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.systemserver.config.FullConfig
import com.banana.hypermodes.systemserver.config.ModeType

/** Updates the config observed by RoutineCoreEngine in system_server. */
object ModeControlBridge {
    private const val TAG = "ModeControlBridge"

    fun activateMode(context: Context, modeId: String): Boolean = update {
        ModeConfigSettings.update(context) { raw ->
            val config = raw?.let(ConfigParser::parseConfig)
                ?: FullConfig(modes = DefaultModes.get().map { it.toModeConfig() }, cinemaModeInitialized = true)
            when {
                config.modes.none { it.id == modeId } -> null
                config.activeModeId == modeId -> raw
                else -> ConfigParser.serializeConfig(config.copy(activeModeId = modeId, lastModeId = modeId))
            }
        }
    }

    fun deactivateMode(context: Context, modeId: String): Boolean = update {
        ModeConfigSettings.read(context) == null || ModeConfigSettings.updateConfig(context) { config ->
            if (config.activeModeId == modeId) config.copy(activeModeId = null) else config
        }
    }

    internal fun applyWatchMode(context: Context, modeId: String, active: Boolean, issuedAt: Long): Boolean = update {
        ModeConfigSettings.updateConfig(context) { config ->
            applyWatchModeConfig(config, modeId, active, issuedAt, System.currentTimeMillis())
        }
    }

    internal fun applyWatchModeConfig(
        config: FullConfig,
        modeId: String,
        active: Boolean,
        issuedAt: Long,
        now: Long
    ): FullConfig? = when {
        issuedAt <= 0L || issuedAt < now - 30_000L || issuedAt > now + 5_000L -> null
        issuedAt <= (config.activeModeChangedAt ?: 0L) -> null
        config.version != 1 || config.modes.none {
            it.id == modeId && (modeId != "bedtime" || it.type == ModeType.BEDTIME)
        } -> null
        active && config.activeModeId != modeId -> config.copy(activeModeId = modeId, lastModeId = modeId)
        !active && config.activeModeId == modeId -> config.copy(activeModeId = null)
        else -> config
    }

    private inline fun update(commit: () -> Boolean): Boolean {
        return try {
            commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update the active mode", e)
            false
        }
    }
}
