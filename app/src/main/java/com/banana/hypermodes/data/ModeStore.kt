package com.banana.hypermodes.data

import android.content.Context
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.systemserver.config.FullConfig

/**
 * Persists the user's mode list to Settings.Global using the system_server config format.
 * This replaces the previous SharedPreferences-based storage.
 */
object ModeStore {
    const val CONFIG_KEY = ModeConfigSettings.KEY

    val BUILT_IN_IDS = listOf("dnd", "bedtime", "driving", DefaultModes.CINEMA_ID)

    internal fun initializeCinemaMode(context: Context): Boolean = try {
        val existing = ModeConfigSettings.read(context)?.let(ConfigParser::parseConfig)
        if (existing == null) true
        else {
            val migratedPreview = migrateOrSeedCinema(existing)
            if (migratedPreview == existing) true
            else ModeConfigSettings.updateConfig(context) { config ->
                migrateOrSeedCinema(config)
            }
        }
    } catch (e: Exception) {
        android.util.Log.w("ModeStore", "Unable to initialize Cinema mode", e)
        false
    }

    internal fun migrateOrSeedCinema(config: FullConfig): FullConfig {
        val normalized = ConfigParser.ensureFixedCinemaId(config, seedIfUninitialized = true)
        if (normalized.cinemaModeInitialized) return normalized
        val modes = if (normalized.modes.any { it.id == DefaultModes.CINEMA_ID }) normalized.modes
            else normalized.modes + DefaultModes.cinema().toModeConfig()
        return normalized.copy(modes = modes, cinemaModeInitialized = true)
    }

    /**
     * Load the persisted mode list from Settings.Global, or the defaults on first run.
     */
    fun load(context: Context, defaults: () -> List<Mode>): List<Mode> {
        return try {
            val jsonString = ModeConfigSettings.read(context)
                ?: return defaults()

            val fullConfig = ConfigParser.parseConfig(jsonString)
            fullConfig.modes.map { it.toMode(isActive = it.id == fullConfig.activeModeId) }
        } catch (e: Exception) {
            // Parse error or missing config - return defaults
            defaults()
        }
    }

    /** Save the mode list while keeping runtime state and clearing an active mode if deleted. */
    fun save(context: Context, modes: List<Mode>): Boolean {
        return try {
            val modeConfigs = modes.map { it.toModeConfig() }
            ModeConfigSettings.update(context) { raw ->
                val existing = raw?.let {
                    try {
                        ConfigParser.parseConfig(it)
                    } catch (e: Exception) {
                        android.util.Log.w("ModeStore", "Stored config unparseable, overwriting", e)
                        null
                    }
                }
                val activeId = existing?.activeModeId
                val removesActiveMode = existing != null && activeId != null &&
                    existing.modes.any { it.id == activeId } && modeConfigs.none { it.id == activeId }
                val updated = ConfigParser.ensureFixedCinemaId(
                    existing?.copy(
                        modes = modeConfigs,
                        activeModeId = activeId.takeUnless { removesActiveMode },
                        cinemaModeInitialized = true
                    ) ?: FullConfig(modes = modeConfigs, cinemaModeInitialized = true)
                )
                ConfigParser.serializeConfig(updated)
            }
        } catch (e: Exception) {
            // Serialization error - log but don't crash
            android.util.Log.e("ModeStore", "Failed to save modes", e)
            false
        }
    }

    /**
     * Get the currently active mode ID from Settings.Global.
     * @return Active mode ID, or null if no mode is active
     */
    fun getCurrentActiveModeId(context: Context): String? {
        return try {
            val jsonString = ModeConfigSettings.read(context)
                ?: return null

            val fullConfig = ConfigParser.parseConfig(jsonString)
            fullConfig.activeModeId
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Set the currently active mode ID in Settings.Global.
     * @param modeId Mode ID to activate, or null to deactivate
     */
    fun setActiveModeId(context: Context, modeId: String?) {
        try {
            if (!ModeConfigSettings.updateConfig(context) { config ->
                    config.copy(activeModeId = modeId, lastModeId = modeId ?: config.lastModeId)
                }
            ) {
                android.util.Log.w("ModeStore", "Active mode update was not committed")
            }
        } catch (e: Exception) {
            android.util.Log.e("ModeStore", "Failed to set active mode ID", e)
        }
    }
}
