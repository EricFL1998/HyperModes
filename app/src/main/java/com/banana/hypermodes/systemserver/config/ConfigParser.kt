package com.banana.hypermodes.systemserver.config

import com.banana.hypermodes.utils.HyperLog
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.encodeToString

/**
 * Parser for HyperModes configuration stored in Settings.Global.
 * Handles serialization/deserialization of FullConfig to/from JSON.
 */
object ConfigParser {

    private const val TAG = "ConfigParser"

    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    /**
     * Parse JSON string into FullConfig object.
     * @param jsonString JSON configuration string
     * @return Parsed FullConfig
     * @throws kotlinx.serialization.SerializationException if JSON is invalid
     */
    fun parseConfig(jsonString: String): FullConfig {
        val tree = json.parseToJsonElement(jsonString)
        val migrated = migrateLegacyDisplayConfigs(tree)
        
        val config = json.decodeFromJsonElement(FullConfig.serializer(), migrated)
        
        return config
    }

    /**
     * Configs written before tri-state display overrides (pre-v1.2) always encoded
     * every display toggle as a boolean, where "false" meant "this mode does not
     * touch the setting". In the tri-state schema false actively forces the setting
     * off and null means "don't touch", so legacy booleans must be rewritten:
     * darkMode true -> 1, false -> absent; toggle false -> absent, true -> kept.
     * A boolean darkMode marks a display object as legacy (it is Int? since v1.2).
     */
    /**
     * Rewrite legacy config shapes so they decode into the current schema:
     * - pre-v1.2: display toggles were always-encoded booleans (see below)
     * - v1.2: raise-to-wake / wake-for-notifications lived under "device"
     */
    private fun migrateLegacyDisplayConfigs(root: JsonElement): JsonElement {
        val obj = root as? JsonObject ?: return root
        val modes = obj["modes"] as? JsonArray ?: return root
        val migratedModes = modes.map { modeElement ->
            (modeElement as? JsonObject)?.let { migrateMode(it) } ?: modeElement
        }
        return JsonObject(obj.toMutableMap().apply { put("modes", JsonArray(migratedModes)) })
    }

    private fun migrateMode(mode: JsonObject): JsonObject {
        val fields = mode.toMutableMap()
        (fields["display"] as? JsonObject)?.let { fields["display"] = migrateLegacyDisplay(it) }
        hoistV12DeviceWakeKeys(fields)
        normalizeBuiltInModeNames(fields)
        migrateLegacyTriggers(fields)
        return JsonObject(fields)
    }

    /**
     * Migrate v1.3 `complexTriggers` into the v2.0 `triggerGroups` schema.
     * Each legacy trigger becomes its own Single group (v1.3 semantics are OR,
     * and multiple Single groups are also OR'd together), so old configs keep
     * working without the engine retaining the legacy complexTriggers path.
     */
    private fun migrateLegacyTriggers(fields: MutableMap<String, JsonElement>) {
        val complexTriggers = fields["complexTriggers"] as? JsonArray ?: return
        val existingGroups = fields["triggerGroups"] as? JsonArray
        if (complexTriggers.isEmpty()) {
            fields.remove("complexTriggers")
            return
        }
        // Only migrate when the mode has no trigger groups yet; otherwise the
        // newer schema wins and the legacy list is simply dropped.
        if (existingGroups != null && existingGroups.isNotEmpty()) {
            fields.remove("complexTriggers")
            return
        }
        val groups = complexTriggers.map { trigger ->
            JsonObject(
                mapOf(
                    "type" to JsonPrimitive(
                        "com.banana.hypermodes.systemserver.config.TriggerGroup.Single"
                    ),
                    "trigger" to trigger
                )
            )
        }
        fields["triggerGroups"] = JsonArray(groups)
        fields.remove("complexTriggers")
        HyperLog.i(TAG, "Migrated ${groups.size} legacy complexTriggers to triggerGroups")
    }

    private val CINEMA_DEFAULT_NAMES = setOf(
        "影院", "影院模式", "电影院", "剧场", "剧场模式",
        "cinema", "cinema mode", "theater", "theater mode", "theatre", "theatre mode"
    )

    internal fun isCinemaModeName(name: String): Boolean =
        name.trim().lowercase() in CINEMA_DEFAULT_NAMES

    /**
     * Ensures any existing Cinema/Theater mode uses the fixed built-in ID "cinema",
     * matching "bedtime" so watch mode mirroring always maps it to Samsung Theater (105).
     */
    internal fun ensureFixedCinemaId(config: FullConfig, seedIfUninitialized: Boolean = false): FullConfig {
        if (config.modes.any { it.id == "cinema" }) {
            return if (seedIfUninitialized && !config.cinemaModeInitialized) {
                config.copy(cinemaModeInitialized = true)
            } else {
                config
            }
        }
        val legacyIndex = config.modes.indexOfFirst {
            it.id != "dnd" && it.id != "bedtime" && it.id != "driving" && isCinemaModeName(it.name)
        }
        if (legacyIndex >= 0) {
            val legacy = config.modes[legacyIndex]
            val oldId = legacy.id
            val migratedModes = config.modes.toMutableList().apply {
                this[legacyIndex] = legacy.copy(id = "cinema", statusIcon = legacy.statusIcon ?: "ic_stat_movie")
            }
            val migratedDismissed = config.dismissedModes.entries.associate { (k, v) ->
                (if (k == oldId) "cinema" else k) to v
            }
            return config.copy(
                modes = migratedModes,
                activeModeId = if (config.activeModeId == oldId) "cinema" else config.activeModeId,
                lastModeId = if (config.lastModeId == oldId) "cinema" else config.lastModeId,
                dismissedModes = migratedDismissed,
                cinemaModeInitialized = true
            )
        }
        return config
    }

    /**
     * Normalize built-in mode names to their canonical English defaults.
     * Legacy configs may have stored localized names (勿扰模式, 睡眠模式, 驾驶模式, 影院模式)
     * or old English names. Standardize to clean defaults so display resolution
     * works correctly and configs are cleaner.
     */
    private fun normalizeBuiltInModeNames(fields: MutableMap<String, JsonElement>) {
        val id = (fields["id"] as? JsonPrimitive)?.content ?: return
        val currentName = (fields["name"] as? JsonPrimitive)?.content ?: return

        val canonicalName = when (id) {
            "dnd" -> if (currentName in setOf("勿扰", "勿扰模式", "Do Not Disturb")) "Do Not Disturb" else null
            "bedtime" -> if (currentName in setOf("睡眠", "睡眠模式", "Bedtime")) "Bedtime" else null
            "driving" -> if (currentName in setOf("驾驶", "驾驶模式", "Driving")) "Driving" else null
            "cinema" -> if (isCinemaModeName(currentName)) "Cinema" else null
            else -> null
        }

        if (canonicalName != null) {
            fields["name"] = JsonPrimitive(canonicalName)
        }
    }

    /**
     * v1.2 stored raise-to-wake and wake-for-notifications under "device"; v1.3
     * moved them into "display". Hoist non-null values so existing configs keep
     * them; a value already present in "display" wins.
     */
    private fun hoistV12DeviceWakeKeys(fields: MutableMap<String, JsonElement>) {
        val device = fields["device"] as? JsonObject ?: return
        val display = (fields["display"] as? JsonObject)?.toMutableMap() ?: return
        val deviceFields = device.toMutableMap()
        for (key in listOf("enableRaiseToWake", "enableWakeForNotifications")) {
            val value = deviceFields.remove(key) ?: continue
            if (value !is JsonNull) display.putIfAbsent(key, value)
        }
        fields["display"] = JsonObject(display)
        fields["device"] = JsonObject(deviceFields)
    }

    private fun migrateLegacyDisplay(display: JsonObject): JsonObject {
        val legacyDarkMode = (display["darkMode"] as? JsonPrimitive)?.booleanOrNull
            ?: return display // new format: darkMode is a number or null
        val migrated = display.toMutableMap()
        if (legacyDarkMode) migrated["darkMode"] = JsonPrimitive(1) else migrated.remove("darkMode")
        for (key in listOf("grayscale", "keepScreenOff", "eyeCare", "enableRefreshRate")) {
            if ((migrated[key] as? JsonPrimitive)?.booleanOrNull == false) migrated.remove(key)
        }
        return JsonObject(migrated)
    }

    /**
     * Serialize FullConfig object to JSON string.
     * @param config FullConfig to serialize
     * @return JSON string representation
     */
    fun serializeConfig(config: FullConfig): String {
        return json.encodeToString(config)
    }

    /** Assign metadata at the commit point so every writer uses the same revision. */
    internal fun prepareCommit(previous: String?, replacement: String, changedAt: Long): String {
        if (previous == replacement) return replacement
        val old = try {
            previous?.let(json::parseToJsonElement) as? JsonObject
        } catch (_: SerializationException) {
            null
        }
        val new = json.parseToJsonElement(replacement) as? JsonObject
            ?: throw SerializationException("Expected a mode configuration object")
        val before = old?.get("activeModeId") ?: JsonNull
        val after = new["activeModeId"] ?: JsonNull
        val revision = ((old?.get("revision") as? JsonPrimitive)?.longOrNull ?: 0L).coerceAtLeast(0)
        return JsonObject(new.toMutableMap().apply {
            put("version", JsonPrimitive(1))
            put("revision", JsonPrimitive(Math.incrementExact(revision)))
            put("activeModeChangedAt", if (before != after) JsonPrimitive(changedAt)
                else old?.get("activeModeChangedAt") ?: JsonNull)
        }).toString()
    }

    /**
     * Update the activeModeId and dismissedModes in existing JSON config.
     * Non-null modeId also records lastModeId; null clears only activeModeId.
     *
     * @param jsonString Existing JSON config
     * @param modeId New active mode ID (null to clear)
     * @param dismissedModes Current dismissal records
     * @return Updated JSON string
     */
    fun updateActiveModeId(jsonString: String, modeId: String?, dismissedModes: Map<String, Long>? = null): String {
        val config = parseConfig(jsonString)
        val updated = if (modeId == null) {
            config.copy(activeModeId = null, dismissedModes = dismissedModes ?: config.dismissedModes)
        } else {
            config.copy(activeModeId = modeId, lastModeId = modeId, dismissedModes = dismissedModes ?: config.dismissedModes)
        }
        return serializeConfig(updated)
    }

    /**
     * Update only the lastModeId in existing JSON config.
     *
     * @param jsonString Existing JSON config
     * @param modeId New last mode ID (null to clear)
     * @return Updated JSON string
     */
    fun updateLastModeId(jsonString: String, modeId: String?): String {
        val config = parseConfig(jsonString)
        return serializeConfig(config.copy(lastModeId = modeId))
    }
}
