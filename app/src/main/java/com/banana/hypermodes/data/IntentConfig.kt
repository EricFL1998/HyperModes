package com.banana.hypermodes.data

import kotlinx.serialization.Serializable

private val intentPackageNamePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")

internal fun isValidIntentPackageName(packageName: String): Boolean =
    intentPackageNamePattern.matches(packageName)

/**
 * Data class for importing app intent configurations from JSON files.
 * Format matches the exported intent configuration from intent capture tools.
 */
@Serializable
data class IntentConfig(
    val appName: String,
    val packageName: String,
    val intents: List<IntentAction>
)

@Serializable
data class IntentAction(
    val name: String,
    val intents: List<String>
)
