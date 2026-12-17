package com.banana.hypermodes.hook

import com.banana.hypermodes.protocol.Protocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal object AiKeyV2Items {
    const val KIND_MODE = "mode"
    const val KIND_AUTOMATION = "automation"
    private const val FUNCTION_NONE = "none"
    private const val ICON_MODE = "icon_input_zen"
    private const val ICON_AUTOMATION = "icon_input_ai_key"

    fun inject(
        rawJson: String,
        selectedKind: String?,
        modeLabel: String,
        automationLabel: String
    ): String {
        val original = runCatching {
            Json.parseToJsonElement(rawJson) as? JsonArray
        }.getOrNull() ?: return rawJson

        val existing = original.mapNotNull { element -> element as? JsonObject }
            .filterNot { it.function() in HYPERMODES_FUNCTIONS }
        val normalized = if (selectedKind == KIND_MODE || selectedKind == KIND_AUTOMATION) {
            existing.map(::clearNativeSelection)
        } else {
            existing
        }
        val injected = listOf(
            item(
                function = Protocol.AI_KEY_ACTION_MODE,
                label = modeLabel,
                icon = ICON_MODE,
                selected = selectedKind == KIND_MODE
            ),
            item(
                function = Protocol.AI_KEY_ACTION_AUTOMATION,
                label = automationLabel,
                icon = ICON_AUTOMATION,
                selected = selectedKind == KIND_AUTOMATION
            )
        )
        val noneIndex = normalized.indexOfFirst { it.function() == FUNCTION_NONE }
        val result = ArrayList<JsonObject>(normalized.size + injected.size)
        if (noneIndex >= 0) {
            result.addAll(normalized.subList(0, noneIndex))
            result.addAll(injected)
            result.addAll(normalized.subList(noneIndex, normalized.size))
        } else {
            result.addAll(normalized)
            result.addAll(injected)
        }
        return JsonArray(result).toString()
    }

    private fun item(
        function: String,
        label: String,
        icon: String,
        selected: Boolean
    ): JsonObject = JsonObject(
        mapOf(
            "type" to JsonPrimitive(-1),
            "name" to JsonPrimitive(label),
            "function" to JsonPrimitive(function),
            "ico" to JsonPrimitive(icon),
            "singleCardMode" to JsonPrimitive(false),
            "isOpenApplication" to JsonPrimitive(false),
            "isDefault" to JsonPrimitive(false),
            "isSelected" to JsonPrimitive(selected)
        )
    )

    private fun clearNativeSelection(item: JsonObject): JsonObject =
        JsonObject(item + ("isSelected" to JsonPrimitive(false)))

    private fun JsonObject.function(): String? =
        (get("function") as? JsonPrimitive)?.contentOrNull

    private val HYPERMODES_FUNCTIONS = setOf(
        Protocol.AI_KEY_ACTION_MODE,
        Protocol.AI_KEY_ACTION_AUTOMATION
    )
}
