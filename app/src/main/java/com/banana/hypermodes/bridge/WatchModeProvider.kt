package com.banana.hypermodes.bridge

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import com.banana.hypermodes.BuildConfig

class WatchModeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = requireContext()
        if (callingPackage != "io.github.ericfl1998.watchsync") {
            throw SecurityException("Only Watch Sync can request watch mode changes")
        }
        val permission = "${BuildConfig.APPLICATION_ID}.permission.WATCH_MODE_CONTROL"
        if (context.checkPermission(permission, Binder.getCallingPid(), Binder.getCallingUid())
            != PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("Watch Sync mode control requires the trusted signing certificate")
        }
        if (method != "set_mode" || arg.isNullOrBlank() || extras == null || !extras.containsKey("active")) {
            return null
        }

        val active = extras.getBoolean("active")
        val issuedAt = extras.getLong("issued_at")
        val identity = clearCallingIdentity()
        val applied = try {
            ModeControlBridge.applyWatchMode(context, arg, active, issuedAt)
        } finally {
            restoreCallingIdentity(identity)
        }
        return Bundle().apply { putBoolean("applied", applied) }
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
