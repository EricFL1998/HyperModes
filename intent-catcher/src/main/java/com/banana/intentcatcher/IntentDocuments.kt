package com.banana.intentcatcher

import android.content.Context
import android.net.Uri
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private val packageNamePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")

internal class ConflictingIntentPackagesException(
    val expectedPackage: String,
    val actualPackage: String,
) : IllegalArgumentException("Expected package $expectedPackage but found $actualPackage")

internal fun createExportDocument(
    appName: String,
    packageName: String,
    actionName: String,
    actions: List<String>,
): String {
    validateApp(appName, packageName)
    require(actionName.isNotBlank()) { "Action name is blank" }
    require(actions.isNotEmpty() && actions.none(String::isBlank)) { "Missing intent action" }
    return IntentDocument(
        appName,
        packageName,
        linkedMapOf(actionName to actions.toMutableSet()),
    ).toJson()
}

internal fun mergeIntentDocuments(context: Context, sources: List<Uri>): String {
    require(sources.isNotEmpty()) { "No source documents selected" }
    val resolver = context.contentResolver
    val documents = sources.asSequence().map { source ->
        val stream = resolver.openInputStream(source) ?: throw IOException("Could not open source document")
        val document = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        parseIntentDocument(document)
    }.iterator()

    val merged = documents.next()
    for (document in documents) {
        if (document.packageName != merged.packageName) {
            throw ConflictingIntentPackagesException(merged.packageName, document.packageName)
        }
        document.groups.forEach { (name, actions) ->
            merged.groups.getOrPut(name) { linkedSetOf() }.addAll(actions)
        }
    }
    return merged.toJson()
}

internal fun writeIntentDocument(context: Context, destination: Uri, document: String) {
    val validated = parseIntentDocument(document).toJson()
    val stream = context.contentResolver.openOutputStream(destination, "wt")
        ?: throw IOException("Could not open destination document")
    stream.bufferedWriter(Charsets.UTF_8).use { it.write(validated) }
}

private class IntentDocument(
    val appName: String,
    val packageName: String,
    val groups: MutableMap<String, MutableSet<String>>,
) {
    fun toJson(): String {
        val intents = JSONArray()
        groups.forEach { (name, actions) ->
            intents.put(JSONObject().put("name", name).put("intents", JSONArray(actions)))
        }
        return JSONObject()
            .put("appName", appName)
            .put("packageName", packageName)
            .put("intents", intents)
            .toString(2)
    }
}

private fun parseIntentDocument(document: String): IntentDocument {
    val tokens = JSONTokener(document)
    val json = JSONObject(tokens)
    require(tokens.nextClean() == '\u0000' && !tokens.more()) { "Unexpected data after document" }
    val appName = requireNotNull(json.get("appName") as? String) { "App name must be a string" }
    val packageName = requireNotNull(json.get("packageName") as? String) { "Package name must be a string" }
    validateApp(appName, packageName)

    val groups = linkedMapOf<String, MutableSet<String>>()
    val intents = json.getJSONArray("intents")
    require(intents.length() > 0) { "No intent groups" }
    for (index in 0 until intents.length()) {
        val entry = intents.getJSONObject(index)
        val name = requireNotNull(entry.get("name") as? String) { "Action name must be a string" }
        require(name.isNotBlank()) { "Action name is blank" }
        val actions = entry.getJSONArray("intents")
        require(actions.length() > 0) { "No intent actions" }
        val group = groups.getOrPut(name) { linkedSetOf() }
        for (actionIndex in 0 until actions.length()) {
            val action = requireNotNull(actions.get(actionIndex) as? String) { "Intent action must be a string" }
            require(action.isNotBlank()) { "Intent action is blank" }
            group.add(action)
        }
    }
    return IntentDocument(appName, packageName, groups)
}

private fun validateApp(appName: String, packageName: String) {
    require(appName.isNotBlank()) { "App name is blank" }
    require(packageNamePattern.matches(packageName)) { "Invalid package name" }
}
