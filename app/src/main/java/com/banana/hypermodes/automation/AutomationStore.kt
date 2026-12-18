package com.banana.hypermodes.automation

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import com.banana.hypermodes.data.SavedThirdPartyAction

/** 持久化 DTO：与 Compose Color 解耦，便于序列化。 */
@Serializable
data class AutomationConfigDto(
    val version: Int = VERSION,
    val automations: List<SavedAutomationDto>
) {
    companion object {
        internal const val VERSION = 2
    }
}

@Serializable
data class SavedAutomationDto(
    val id: String,
    val name: String,
    val icon: String,
    val description: String,
    val enabled: Boolean,
    val createdAt: Long,
    val lastModified: Long,
    val blocks: List<BlockDto>
)

@Serializable
data class BlockDto(
    val id: String,
    val typeId: String,
    val label: String,
    val icon: String,
    val iconColorArgb: Long,
    val parameters: List<ParameterDto> = emptyList(),
    val children: List<BlockDto> = emptyList(),
    val elseChildren: List<BlockDto> = emptyList()
)

@Serializable
data class ParameterDto(
    val kind: String, // bool / int / choice / string
    val key: String,
    val label: String,
    val boolValue: Boolean? = null,
    val intValue: Int? = null,
    val intMin: Int? = null,
    val intMax: Int? = null,
    val stringValue: String? = null,
    val options: List<String> = emptyList()
)

/**
 * 自动化持久化：以 JSON 写入 Settings.Global。
 * 块树（含参数、嵌套子块、图标颜色）完整序列化，修复此前"块丢失"的问题。
 */
object AutomationStore {
    private const val TAG = "AutomationStore"
    internal const val CONFIG_KEY = "hypermodes_automations_config"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(context: Context): List<SavedAutomation> {
        return try {
            read(context)
        } catch (e: Exception) {
            Log.w(TAG, "load failed, returning empty", e)
            emptyList()
        }
    }

    private fun read(context: Context): List<SavedAutomation> {
        val jsonString = Settings.Global.getString(context.contentResolver, CONFIG_KEY) ?: return emptyList()
        val config = json.decodeFromString<AutomationConfigDto>(jsonString)
        require(config.version <= AutomationConfigDto.VERSION) { "Unsupported automation config version" }
        return config.automations.map { it.toAutomation() }
    }

    @Synchronized
    fun save(context: Context, automations: List<SavedAutomation>): Boolean = try {
        val config = AutomationConfigDto(automations = automations.map { it.toDto() })
        Settings.Global.putString(context.contentResolver, CONFIG_KEY, json.encodeToString(config))
    } catch (e: Exception) {
        Log.e(TAG, "save failed", e)
        false
    }

    fun add(context: Context, automation: SavedAutomation): Boolean = edit(context) { current ->
        if (current.any { it.id == automation.id }) null else current + automation
    }

    fun update(context: Context, automation: SavedAutomation): Boolean =
        update(context, automation.id) { automation }

    fun update(context: Context, automationId: String, transform: (SavedAutomation) -> SavedAutomation): Boolean =
        edit(context) { current ->
            val existing = current.firstOrNull { it.id == automationId } ?: return@edit null
            val updated = transform(existing).copy(id = existing.id)
            current.map { if (it.id == automationId) updated else it }
        }

    fun delete(context: Context, automationId: String): Boolean = edit(context) { current ->
        current.filterNot { it.id == automationId }
    }

    @Synchronized
    private fun edit(context: Context, transform: (List<SavedAutomation>) -> List<SavedAutomation>?): Boolean {
        return try {
            val current = read(context)
            val updated = transform(current) ?: return false
            updated == current || save(context, updated)
        } catch (e: Exception) {
            Log.e(TAG, "automation edit failed", e)
            false
        }
    }

    /** 将单个自动化导出为 JSON 字符串。 */
    fun exportToJson(automation: SavedAutomation): String {
        return json.encodeToString(automation.toDto())
    }

    /** 从 JSON 字符串导入单个自动化；失败时返回 null。 */
    fun importFromJson(jsonString: String): SavedAutomation? {
        return try {
            json.decodeFromString<SavedAutomationDto>(jsonString).toAutomation()
        } catch (e: Exception) {
            Log.w(TAG, "importFromJson failed", e)
            null
        }
    }
}

// ==================== DTO <-> 模型转换 ====================

internal fun SavedAutomation.toDto(): SavedAutomationDto = SavedAutomationDto(
    id = id,
    name = name,
    icon = icon,
    description = description,
    enabled = enabled,
    createdAt = createdAt,
    lastModified = lastModified,
    blocks = blocks.map { it.toDto() }
)

internal fun SavedAutomationDto.toAutomation(): SavedAutomation = SavedAutomation(
    id = id,
    name = name,
    icon = icon,
    description = description,
    enabled = enabled,
    createdAt = createdAt,
    lastModified = lastModified,
    blocks = blocks.toBlocksWithUniqueIds()
)

private fun List<BlockDto>.toBlocksWithUniqueIds(): List<AutomationBlock> {
    val reservedIds = mutableSetOf<String>()
    var hasDuplicates = false
    fun reserveIds(block: BlockDto) {
        if (!reservedIds.add(block.id)) hasDuplicates = true
        block.children.forEach(::reserveIds)
        block.elseChildren.forEach(::reserveIds)
    }
    forEach(::reserveIds)
    if (!hasDuplicates) return map { it.toBlock() }

    // Preserve original IDs and give each repeated ID a stable, unused suffix.
    val assignedIds = mutableSetOf<String>()
    val suffixes = mutableMapOf<String, Int>()
    fun uniqueId(id: String): String {
        if (assignedIds.add(id)) return id
        var suffix = suffixes[id] ?: 2
        var candidate = "$id#$suffix"
        while (!reservedIds.add(candidate)) {
            candidate = "$id#${++suffix}"
        }
        suffixes[id] = suffix + 1
        return candidate
    }
    return map { it.toBlock(::uniqueId) }
}

internal fun AutomationBlock.toDto(): BlockDto = BlockDto(
    id = id,
    typeId = type.id,
    label = label,
    icon = icon,
    iconColorArgb = iconColor.value.toLong(),
    parameters = parameters.map { it.toDto() },
    children = children.map { it.toDto() },
    elseChildren = elseChildren.map { it.toDto() }
)

internal fun BlockDto.toBlock(): AutomationBlock = toBlock { it }

private fun BlockDto.toBlock(resolveId: (String) -> String): AutomationBlock = AutomationBlock(
    id = resolveId(id),
    type = BlockType.fromId(typeId) ?: BlockType.Unsupported(typeId),
    label = label,
    icon = icon,
    iconColor = Color(iconColorArgb.toULong()),
    parameters = parameters.map { it.toParameter() },
    children = children.map { it.toBlock(resolveId) },
    elseChildren = elseChildren.map { it.toBlock(resolveId) }
)

internal fun BlockParameter.toDto(): ParameterDto = when (this) {
    is BlockParameter.BooleanParam -> ParameterDto(
        kind = "bool", key = key, label = label, boolValue = value
    )
    is BlockParameter.IntParam -> ParameterDto(
        kind = "int", key = key, label = label,
        intValue = value, intMin = min, intMax = max
    )
    is BlockParameter.ChoiceParam -> ParameterDto(
        kind = "choice", key = key, label = label,
        stringValue = value, options = options
    )
    is BlockParameter.StringParam -> ParameterDto(
        kind = "string", key = key, label = label, stringValue = value
    )
    is BlockParameter.ActionRefParam -> ParameterDto(
        kind = "action_ref", key = key, label = label,
        stringValue = actionRefJson.encodeToString(action)
    )
}

private val actionRefJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal fun ParameterDto.toParameter(): BlockParameter = when (kind) {
    "bool" -> BlockParameter.BooleanParam(key, label, boolValue ?: false)
    "int" -> BlockParameter.IntParam(
        key, label, intValue ?: 0, intMin ?: 0, intMax ?: 100
    )
    "choice" -> BlockParameter.ChoiceParam(key, label, stringValue ?: "", options)
    "action_ref" -> BlockParameter.ActionRefParam(
        key,
        label,
        runCatching {
            actionRefJson.decodeFromString<SavedThirdPartyAction>(stringValue ?: "")
        }.getOrDefault(SavedThirdPartyAction("", "", "", 0))
    )
    else -> BlockParameter.StringParam(key, label, stringValue ?: "")
}
