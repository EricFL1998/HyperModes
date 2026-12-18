package io.github.ericfl1998.hypermodes.sdk

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Reader
import java.io.StringReader

fun interface ResourceResolver {
    /** Resolves an attribute value such as `@string/foo` to its localized text. */
    fun resolve(rawValue: String): String?
}

/**
 * Parses and validates a `hypermodes_actions.xml` action catalog.
 *
 * Invalid action declarations are isolated individually; an unrecoverable XML or
 * header problem marks the whole catalog as unusable.
 */
object ActionCatalogParser {

    private val idPattern = Regex("^[a-z][a-z0-9_]{0,63}$")

    fun parse(reader: Reader, resolver: ResourceResolver): CatalogLoadResult =
        parse(createParser().apply { setInput(reader) }, resolver)

    fun parse(xml: String, resolver: ResourceResolver): CatalogLoadResult =
        parse(StringReader(xml), resolver)

    fun parse(parser: XmlPullParser, resolver: ResourceResolver): CatalogLoadResult {
        try {
            var event = parser.eventType
            if (event == XmlPullParser.START_DOCUMENT) event = parser.next()
            while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) {
                event = parser.next()
            }
            if (event == XmlPullParser.END_DOCUMENT) {
                return corrupt(CatalogIssue.Code.MISSING_ROOT, "Catalog XML has no root element")
            }
            if (parser.name != "catalog") {
                return corrupt(
                    CatalogIssue.Code.MISSING_ROOT,
                    "Catalog root must be <catalog>, found <${parser.name}>"
                )
            }

            val issues = mutableListOf<CatalogIssue>()
            val schemaRaw = parser.attr("schemaVersion")
            val protocolRaw = parser.attr("protocolVersion")
            val schemaVersion = schemaRaw?.toIntOrNull()
            val protocolVersion = protocolRaw?.toIntOrNull()
            if (schemaVersion == null) {
                issues += error(CatalogIssue.Code.MISSING_FIELD, "Missing or invalid schemaVersion")
            }
            if (protocolVersion == null) {
                issues += error(CatalogIssue.Code.MISSING_FIELD, "Missing or invalid protocolVersion")
            }
            if (issues.isEmpty() && schemaVersion != ActionProtocol.SCHEMA_VERSION) {
                issues += error(
                    CatalogIssue.Code.UNSUPPORTED_SCHEMA_VERSION,
                    "Unsupported catalog schemaVersion $schemaVersion"
                )
                return CatalogLoadResult(CatalogLoadStatus.INCOMPATIBLE_VERSION, null, issues)
            }
            if (issues.isEmpty() && protocolVersion != ActionProtocol.PROTOCOL_VERSION) {
                issues += error(
                    CatalogIssue.Code.UNSUPPORTED_PROTOCOL_VERSION,
                    "Unsupported protocolVersion $protocolVersion"
                )
                return CatalogLoadResult(CatalogLoadStatus.INCOMPATIBLE_VERSION, null, issues)
            }
            if (issues.isNotEmpty()) {
                return CatalogLoadResult(CatalogLoadStatus.CORRUPT, null, issues)
            }

            val appLabel = resolveOptionalHeaderString(
                parser.attr("appLabel"), resolver, "appLabel", issues
            )
            val description = resolveOptionalHeaderString(
                parser.attr("description"), resolver, "description", issues
            )

            data class RawAction(val rawId: String?, val action: CatalogAction?)
            val parsedActions = mutableListOf<RawAction>()
            val rawIdCounts = mutableMapOf<String, Int>()

            while (true) {
                val next = parser.next()
                if (next == XmlPullParser.END_DOCUMENT) {
                    return corrupt(CatalogIssue.Code.MALFORMED_XML, "Catalog XML ended unexpectedly")
                }
                if (next == XmlPullParser.END_TAG && parser.depth == 1) break
                if (next == XmlPullParser.START_TAG) {
                    if (parser.name == "action") {
                        val rawId = parser.attr("id")
                        if (rawId != null) rawIdCounts[rawId] = (rawIdCounts[rawId] ?: 0) + 1
                        val actionIssues = mutableListOf<CatalogIssue>()
                        val action = parseAction(parser, resolver, actionIssues)
                        issues += actionIssues
                        parsedActions += RawAction(rawId, action)
                    } else {
                        skipCurrentTag(parser)
                    }
                }
            }

            val duplicateIds = rawIdCounts.filterValues { it > 1 }.keys
            if (duplicateIds.isNotEmpty()) {
                for (id in duplicateIds) {
                    issues += error(
                        CatalogIssue.Code.DUPLICATE_ACTION_ID,
                        "Action id '$id' is declared more than once; all entries are isolated",
                        actionId = id
                    )
                }
            }

            val actions = parsedActions
                .mapNotNull { it.action }
                .filterNot { it.id in duplicateIds }

            val catalog = ActionCatalog(
                schemaVersion = schemaVersion!!,
                protocolVersion = protocolVersion!!,
                appLabel = appLabel,
                description = description,
                actions = actions
            )
            return CatalogLoadResult(CatalogLoadStatus.OK, catalog, issues)
        } catch (e: XmlPullParserException) {
            return corrupt(CatalogIssue.Code.MALFORMED_XML, e.message ?: "Malformed catalog XML")
        } catch (e: Exception) {
            return corrupt(CatalogIssue.Code.MALFORMED_XML, e.message ?: "Unable to parse catalog XML")
        }
    }

    private fun parseAction(
        parser: XmlPullParser,
        resolver: ResourceResolver,
        issues: MutableList<CatalogIssue>
    ): CatalogAction? {
        val rawId = parser.attr("id")
        val actionIssues = mutableListOf<CatalogIssue>()
        fun fail(code: CatalogIssue.Code, message: String, fieldId: String? = null): Nothing {
            actionIssues += error(code, message, actionId = rawId, fieldId = fieldId)
            throw ActionInvalidException
        }

        var action: CatalogAction? = null
        try {
            val id = rawId
            if (id.isNullOrBlank() || !idPattern.matches(id)) {
                fail(CatalogIssue.Code.INVALID_FIELD, "Invalid action id '${id ?: "<missing>"}'")
            }
            val label = requiredString(parser.attr("label"), resolver, "label", ::fail)
            val description = optionalString(parser.attr("description"), resolver, "description", ::fail)
            val contractVersion = parser.attr("contractVersion")?.toIntOrNull()
            if (contractVersion == null || contractVersion < 1) {
                fail(CatalogIssue.Code.INVALID_FIELD, "contractVersion must be an integer >= 1")
            }
            val kind = ActionKind.fromWire(parser.attr("kind"))
                ?: fail(CatalogIssue.Code.INVALID_FIELD, "kind must be 'setting' or 'command'")
            val contexts = parseContexts(parser.attr("contexts"), ::fail)

            val params = mutableListOf<ActionParam>()
            while (true) {
                val next = parser.next()
                if (next == XmlPullParser.END_DOCUMENT) throw ActionInvalidException
                if (next == XmlPullParser.END_TAG && parser.depth == 2) break
                if (next == XmlPullParser.START_TAG) {
                    if (parser.name == "param") {
                        val param = parseParam(parser, resolver, ::fail)
                        if (params.any { it.id == param.id }) {
                            fail(
                                CatalogIssue.Code.INVALID_FIELD,
                                "Duplicate param id '${param.id}'",
                                fieldId = param.id
                            )
                        }
                        params += param
                    } else {
                        skipCurrentTag(parser)
                    }
                }
            }
            action = CatalogAction(
                id = id!!,
                label = label!!,
                description = description,
                contractVersion = contractVersion!!,
                kind = kind,
                contexts = contexts,
                params = params
            )
        } catch (_: ActionInvalidException) {
            // Isolated below.
        }
        if (actionIssues.isNotEmpty()) {
            issues += actionIssues
            return null
        }
        return action
    }

    private fun parseParam(
        parser: XmlPullParser,
        resolver: ResourceResolver,
        fail: (CatalogIssue.Code, String, String?) -> Nothing
    ): ActionParam {
        val id = parser.attr("id")
        if (id.isNullOrBlank() || !idPattern.matches(id)) {
            fail(CatalogIssue.Code.INVALID_FIELD, "Invalid param id '${id ?: "<missing>"}'", id)
        }
        val type = ParamType.fromWire(parser.attr("type"))
            ?: fail(CatalogIssue.Code.INVALID_FIELD, "Param '$id' has invalid type", id)
        val label = requiredString(parser.attr("label"), resolver, "label", fail, id)
        val description = optionalString(parser.attr("description"), resolver, "description", fail, id)
        val required = parseOptionalBooleanAttribute(parser.attr("required"), "required", id, fail) ?: true
        val defaultRaw = parser.attr("default")
        val trueLabel = optionalString(parser.attr("trueLabel"), resolver, "trueLabel", fail, id)
        val falseLabel = optionalString(parser.attr("falseLabel"), resolver, "falseLabel", fail, id)
        val unit = optionalString(parser.attr("unit"), resolver, "unit", fail, id)

        val options = mutableListOf<ParamOption>()
        // For enum/other params, child option elements are collected here.
        // The parser is currently positioned on the <param> start tag.
        while (true) {
            val next = parser.next()
            if (next == XmlPullParser.END_DOCUMENT) fail(CatalogIssue.Code.INVALID_FIELD, "Unexpected end of XML", id)
            if (next == XmlPullParser.END_TAG && parser.depth == 3) break
            if (next == XmlPullParser.START_TAG) {
                if (parser.name == "option") {
                    val optId = parser.attr("id")
                    if (optId.isNullOrBlank() || !idPattern.matches(optId)) {
                        fail(CatalogIssue.Code.INVALID_FIELD, "Invalid option id '${optId ?: "<missing>"}'", id)
                    }
                    if (options.any { it.id == optId }) {
                        fail(CatalogIssue.Code.INVALID_FIELD, "Duplicate option id '$optId'", id)
                    }
                    val optLabel = requiredString(parser.attr("label"), resolver, "label", fail, id)
                    val optDescription = optionalString(parser.attr("description"), resolver, "description", fail, id)
                    skipCurrentTag(parser)
                    options += ParamOption(optId!!, optLabel!!, optDescription)
                } else {
                    skipCurrentTag(parser)
                }
            }
        }

        return when (type) {
            ParamType.BOOLEAN -> {
                val default = defaultRaw?.let {
                    when (it) {
                        "true" -> ParamValue.BooleanValue(true)
                        "false" -> ParamValue.BooleanValue(false)
                        else -> fail(CatalogIssue.Code.INVALID_FIELD, "Boolean default must be true or false", id)
                    }
                }
                ActionParam(
                    id = id!!,
                    type = type,
                    label = label!!,
                    description = description,
                    required = required,
                    defaultValue = default,
                    trueLabel = trueLabel,
                    falseLabel = falseLabel
                )
            }
            ParamType.ENUM -> {
                if (options.isEmpty()) {
                    fail(CatalogIssue.Code.INVALID_FIELD, "Enum param '$id' needs at least one option", id)
                }
                val default = defaultRaw?.let {
                    if (options.none { option -> option.id == it }) {
                        fail(CatalogIssue.Code.INVALID_FIELD, "Enum default '$it' is not a declared option", id)
                    }
                    ParamValue.StringValue(it)
                }
                ActionParam(
                    id = id!!,
                    type = type,
                    label = label!!,
                    description = description,
                    required = required,
                    defaultValue = default,
                    options = options
                )
            }
            ParamType.INTEGER -> {
                val min = parser.attr("min")?.toIntOrNull()
                val max = parser.attr("max")?.toIntOrNull()
                if (min == null || max == null) {
                    fail(CatalogIssue.Code.INVALID_FIELD, "Integer param '$id' needs integer min and max", id)
                }
                if (min!! > max!!) {
                    fail(CatalogIssue.Code.INVALID_FIELD, "Integer param '$id' has min > max", id)
                }
                val step = parser.attr("step")?.let {
                    it.toIntOrNull() ?: fail(CatalogIssue.Code.INVALID_FIELD, "Integer step must be an integer", id)
                } ?: 1
                if (step < 1) {
                    fail(CatalogIssue.Code.INVALID_FIELD, "Integer step must be >= 1", id)
                }
                val default = defaultRaw?.let {
                    val value = it.toIntOrNull()
                        ?: fail(CatalogIssue.Code.INVALID_FIELD, "Integer default must be an integer", id)
                    if (value < min || value > max || (value - min) % step != 0) {
                        fail(CatalogIssue.Code.INVALID_FIELD, "Integer default $value is outside the declared range/step", id)
                    }
                    ParamValue.IntegerValue(value)
                }
                ActionParam(
                    id = id!!,
                    type = type,
                    label = label!!,
                    description = description,
                    required = required,
                    defaultValue = default,
                    min = min,
                    max = max,
                    step = step,
                    unit = unit
                )
            }
        }
    }

    private fun parseContexts(
        raw: String?,
        fail: (CatalogIssue.Code, String, String?) -> Nothing
    ): Set<ActionContext> {
        if (raw == null) return setOf(ActionContext.MODE, ActionContext.AUTOMATION)
        val parts = raw.split(',').map { it.trim() }
        if (parts.isEmpty() || parts.any { it.isEmpty() }) {
            fail(CatalogIssue.Code.INVALID_FIELD, "contexts must be a comma-separated list of mode/automation", null)
        }
        val result = linkedSetOf<ActionContext>()
        for (part in parts) {
            val context = ActionContext.fromWire(part)
                ?: fail(CatalogIssue.Code.INVALID_FIELD, "Unknown action context '$part'", null)
            result += context
        }
        return result
    }

    private fun requiredString(
        raw: String?,
        resolver: ResourceResolver,
        field: String,
        fail: (CatalogIssue.Code, String, String?) -> Nothing,
        fieldId: String? = null
    ): String? {
        if (raw.isNullOrBlank()) {
            fail(CatalogIssue.Code.MISSING_FIELD, "Missing required attribute '$field'", fieldId)
        }
        val resolved = resolver.resolve(raw!!)?.takeIf { it.isNotBlank() }
            ?: fail(CatalogIssue.Code.UNRESOLVED_RESOURCE, "Unable to resolve '$raw' for '$field'", fieldId)
        return resolved
    }

    private fun optionalString(
        raw: String?,
        resolver: ResourceResolver,
        field: String,
        fail: (CatalogIssue.Code, String, String?) -> Nothing,
        fieldId: String? = null
    ): String? {
        if (raw == null) return null
        if (raw.isBlank()) fail(CatalogIssue.Code.INVALID_FIELD, "Empty attribute '$field'", fieldId)
        return resolver.resolve(raw)?.takeIf { it.isNotBlank() }
            ?: fail(CatalogIssue.Code.UNRESOLVED_RESOURCE, "Unable to resolve '$raw' for '$field'", fieldId)
    }

    private fun parseOptionalBooleanAttribute(
        raw: String?,
        field: String,
        fieldId: String?,
        fail: (CatalogIssue.Code, String, String?) -> Nothing
    ): Boolean? {
        if (raw == null) return null
        return when (raw) {
            "true" -> true
            "false" -> false
            else -> fail(CatalogIssue.Code.INVALID_FIELD, "'$field' must be true or false", fieldId)
        }
    }

    private fun resolveOptionalHeaderString(
        raw: String?,
        resolver: ResourceResolver,
        field: String,
        issues: MutableList<CatalogIssue>
    ): String? {
        if (raw == null) return null
        val resolved = resolver.resolve(raw)?.takeIf { it.isNotBlank() }
        if (resolved == null) {
            issues += CatalogIssue(
                CatalogIssue.Severity.WARNING,
                CatalogIssue.Code.UNRESOLVED_RESOURCE,
                "Unable to resolve $field '$raw'",
                fieldId = field
            )
        }
        return resolved
    }

    private fun XmlPullParser.attr(name: String): String? = getAttributeValue(null, name)

    private fun skipCurrentTag(parser: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun createParser(): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()

    private fun corrupt(code: CatalogIssue.Code, message: String) = CatalogLoadResult(
        CatalogLoadStatus.CORRUPT,
        null,
        listOf(error(code, message))
    )

    private fun error(
        code: CatalogIssue.Code,
        message: String,
        actionId: String? = null,
        fieldId: String? = null
    ) = CatalogIssue(CatalogIssue.Severity.ERROR, code, message, actionId, fieldId)

    private object ActionInvalidException : RuntimeException()
}

/** Human-readable diagnostics for local catalog checks. */
object CatalogDiagnostics {
    fun format(result: CatalogLoadResult): String = buildString {
        appendLine("Status: ${result.status}")
        appendLine("Actions: ${result.catalog?.actions?.size ?: 0}")
        if (result.issues.isEmpty()) {
            appendLine("No issues")
        } else {
            for (issue in result.issues) {
                val where = listOfNotNull(issue.actionId?.let { "action=$it" }, issue.fieldId?.let { "field=$it" })
                    .joinToString(" ")
                appendLine("${issue.severity} ${issue.code}${if (where.isEmpty()) "" else " ($where)"}: ${issue.message}")
            }
        }
    }.trimEnd()
}
