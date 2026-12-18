package com.banana.hypermodes.data

import io.github.ericfl1998.hypermodes.sdk.ParamValue
import kotlinx.serialization.Serializable

/**
 * Persisted, typed value of one third-party action parameter.
 * Types are stored explicitly so `false`, `0` and `""` survive round trips.
 */
@Serializable
data class SavedActionValue(
    val type: String,
    val boolValue: Boolean? = null,
    val intValue: Int? = null,
    val stringValue: String? = null
) {
    fun toParamValue(): ParamValue? = when (type) {
        TYPE_BOOLEAN -> boolValue?.let { ParamValue.BooleanValue(it) }
        TYPE_INTEGER -> intValue?.let { ParamValue.IntegerValue(it) }
        TYPE_STRING -> stringValue?.let { ParamValue.StringValue(it) }
        else -> null
    }

    fun displayText(): String = when (type) {
        TYPE_BOOLEAN -> if (boolValue == true) "true" else "false"
        TYPE_INTEGER -> intValue?.toString() ?: ""
        else -> stringValue ?: ""
    }

    companion object {
        const val TYPE_BOOLEAN = "boolean"
        const val TYPE_INTEGER = "integer"
        const val TYPE_STRING = "string"

        fun from(value: ParamValue): SavedActionValue = when (value) {
            is ParamValue.BooleanValue -> SavedActionValue(TYPE_BOOLEAN, boolValue = value.value)
            is ParamValue.IntegerValue -> SavedActionValue(TYPE_INTEGER, intValue = value.value)
            is ParamValue.StringValue -> SavedActionValue(TYPE_STRING, stringValue = value.value)
        }
    }
}

/**
 * A saved reference to a third-party action plus the user's concrete parameter values.
 * Used by both mode settings and automation blocks. Rules export only this reference.
 */
@Serializable
data class SavedThirdPartyAction(
    val packageName: String,
    val signature: String,
    val actionId: String,
    val contractVersion: Int,
    val params: Map<String, SavedActionValue> = emptyMap(),
    val appLabel: String = "",
    val actionLabel: String = "",
    val kind: String = "setting"
) {
    val isCommand: Boolean get() = kind.equals("command", ignoreCase = true)

    fun toSdkParams(): Map<String, Any?> = params.mapValues { (_, value) -> value.toParamValue() }

    fun withNormalizedParams(normalized: Map<String, ParamValue>): SavedThirdPartyAction =
        copy(params = normalized.mapValues { SavedActionValue.from(it.value) })

    /** Stable identity of this configured entry, including concrete parameter values. */
    fun stableKey(): String = buildString {
        append(packageName).append('|')
        append(signature).append('|')
        append(actionId).append('|')
        append(contractVersion).append('|')
        params.entries.sortedBy { it.key }.forEach { (key, value) ->
            append(key).append('=').append(value.type).append(':').append(value.displayText()).append(';')
        }
    }

    companion object {
        fun matchesIdentity(packageName: String, actionId: String): (SavedThirdPartyAction) -> Boolean =
            { it.packageName == packageName && it.actionId == actionId }
    }
}
