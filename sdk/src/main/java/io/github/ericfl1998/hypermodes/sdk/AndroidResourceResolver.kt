package io.github.ericfl1998.hypermodes.sdk

import android.content.res.Resources

/**
 * Resolves catalog string attributes against the provider app's resources.
 *
 * Handles both `@string/name` values (when a raw parser is used) and values returned
 * by Android's compiled XML parser style: an already localized string, `@0x...`, or
 * a decimal resource reference. Unresolved references return null. Literal values
 * are accepted because `XmlResourceParser.getAttributeValue` may resolve them."
 */
object AndroidResourceResolver {
    fun create(resources: Resources, packageName: String): ResourceResolver = ResourceResolver { raw ->
        resolve(resources, packageName, raw)
    }

    fun resolve(resources: Resources, packageName: String, raw: String): String? {
        if (raw.isBlank()) return null
        if (raw.startsWith("@string/")) {
            val name = raw.removePrefix("@string/")
            val id = resources.getIdentifier(name, "string", packageName)
            return if (id == 0) null else runCatching { resources.getString(id) }.getOrNull()
        }
        val numericId = when {
            raw.startsWith("@0x") -> raw.removePrefix("@0x").toLongOrNull(16)?.toInt()
            raw.startsWith("@") && raw.length > 1 && raw.substring(1).toLongOrNull() != null ->
                raw.substring(1).toLong().toInt()
            else -> null
        }
        if (numericId != null) {
            return runCatching { resources.getString(numericId) }.getOrNull()
        }
        // Compiled XmlResourceParser may already have resolved the reference to its localized text.
        return if (raw.startsWith("@")) null else raw
    }
}
