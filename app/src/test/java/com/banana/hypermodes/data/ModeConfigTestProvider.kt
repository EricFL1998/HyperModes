package com.banana.hypermodes.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import org.robolectric.shadows.ShadowContentResolver

internal class ModeConfigTestProvider(private val settingsContext: Context) : ContentProvider() {
    var beforeNextCommit: (() -> Unit)? = null
    var available = true

    fun install() {
        ShadowContentResolver.registerProviderInternal("settings", this)
    }

    @Synchronized
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!available || method != ModeConfigSettings.METHOD) return null
        val callback = beforeNextCommit
        beforeNextCommit = null
        callback?.invoke()
        return ModeConfigSettings.handleRequest(settingsContext, extras)
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ) = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
