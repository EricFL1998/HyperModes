package com.banana.hypermodes.controlcenter

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import com.banana.hypermodes.systemserver.config.ModeConfig

internal class FocusModeDisplayNameResolver private constructor(
    private val resourcesForDisplay: () -> Resources,
    private val packageName: String
) {
    constructor(resources: Resources, packageName: String) : this({ resources }, packageName)

    constructor(moduleContext: Context, displayContext: Context) : this({
        val resources = moduleContext.resources
        val locales = runCatching { displayContext.resources.configuration.locales }.getOrNull()
        if (locales == null || locales.isEmpty || resources.configuration.locales == locales) {
            resources
        } else {
            moduleContext.createConfigurationContext(Configuration().apply { setLocales(locales) }).resources
        }
    }, moduleContext.packageName)
    fun resolve(mode: ModeConfig): String {
        if (mode.name.isBlank()) return resolveStringByName("focus_card_fallback") ?: "Focus mode"
        val mapping = builtInMappings[mode.id] ?: return mode.name
        return if (mode.name in mapping.defaultNames) {
            resolveStringByName(mapping.resourceEntryName) ?: mode.name
        } else {
            mode.name
        }
    }

    private fun resolveStringByName(entryName: String): String? {
        return runCatching {
            val resources = resourcesForDisplay()
            val resId = resources.getIdentifier(entryName, "string", packageName)
            if (resId != 0) resources.getString(resId) else null
        }.getOrNull()
    }

    private data class BuiltInModeNameMapping(
        val resourceEntryName: String,
        val defaultNames: Set<String>
    )

    private companion object {
        val builtInMappings = mapOf(
            "dnd" to BuiltInModeNameMapping(
                resourceEntryName = "mode_dnd",
                defaultNames = setOf("Do Not Disturb", "勿扰", "勿扰模式")
            ),
            "bedtime" to BuiltInModeNameMapping(
                resourceEntryName = "mode_bedtime",
                defaultNames = setOf("Bedtime", "睡眠", "睡眠模式")
            ),
            "driving" to BuiltInModeNameMapping(
                resourceEntryName = "mode_driving",
                defaultNames = setOf("Driving", "驾驶", "驾驶模式")
            ),
            "cinema" to BuiltInModeNameMapping(
                resourceEntryName = "mode_cinema",
                defaultNames = setOf("Cinema", "影院模式")
            )
        )
    }
}
