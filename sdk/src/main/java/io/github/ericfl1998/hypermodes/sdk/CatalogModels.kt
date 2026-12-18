package io.github.ericfl1998.hypermodes.sdk

 enum class ParamType(val wireName: String) {
    BOOLEAN("boolean"),
    ENUM("enum"),
    INTEGER("integer");

    companion object {
        fun fromWire(value: String?): ParamType? = entries.firstOrNull { it.wireName == value }
    }
}

enum class ActionKind(val wireName: String) {
    SETTING("setting"),
    COMMAND("command");

    companion object {
        fun fromWire(value: String?): ActionKind? = entries.firstOrNull { it.wireName == value }
    }
}

enum class ActionContext(val wireName: String) {
    MODE("mode"),
    AUTOMATION("automation");

    companion object {
        fun fromWire(value: String?): ActionContext? = entries.firstOrNull { it.wireName == value }
    }
}

data class ParamOption(
    val id: String,
    val label: String,
    val description: String? = null
)

data class ActionParam(
    val id: String,
    val type: ParamType,
    val label: String,
    val description: String? = null,
    val required: Boolean = true,
    val defaultValue: ParamValue? = null,
    val trueLabel: String? = null,
    val falseLabel: String? = null,
    val min: Int? = null,
    val max: Int? = null,
    val step: Int = 1,
    val unit: String? = null,
    val options: List<ParamOption> = emptyList()
)

data class CatalogAction(
    val id: String,
    val label: String,
    val description: String? = null,
    val contractVersion: Int,
    val kind: ActionKind,
    val contexts: Set<ActionContext> = setOf(ActionContext.MODE, ActionContext.AUTOMATION),
    val params: List<ActionParam> = emptyList()
)

data class ActionCatalog(
    val schemaVersion: Int,
    val protocolVersion: Int,
    val appLabel: String? = null,
    val description: String? = null,
    val actions: List<CatalogAction> = emptyList()
) {
    fun action(id: String): CatalogAction? = actions.firstOrNull { it.id == id }
}

enum class CatalogLoadStatus {
    OK,
    INCOMPATIBLE_VERSION,
    CORRUPT
}

data class CatalogIssue(
    val severity: Severity,
    val code: Code,
    val message: String,
    val actionId: String? = null,
    val fieldId: String? = null
) {
    enum class Severity { ERROR, WARNING }

    enum class Code {
        MALFORMED_XML,
        MISSING_ROOT,
        MISSING_FIELD,
        INVALID_FIELD,
        UNSUPPORTED_SCHEMA_VERSION,
        UNSUPPORTED_PROTOCOL_VERSION,
        DUPLICATE_ACTION_ID,
        INVALID_ACTION,
        UNRESOLVED_RESOURCE,
        MISSING_CATALOG
    }
}

data class CatalogLoadResult(
    val status: CatalogLoadStatus,
    val catalog: ActionCatalog?,
    val issues: List<CatalogIssue> = emptyList()
) {
    val usable: Boolean get() = status == CatalogLoadStatus.OK && catalog != null
    val rejectedActionIds: Set<String>
        get() = issues.mapNotNull { it.actionId }.toSet()
}
