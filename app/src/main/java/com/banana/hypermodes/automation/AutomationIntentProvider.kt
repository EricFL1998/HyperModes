package com.banana.hypermodes.automation

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/** Submits generic automation broadcasts from the HyperModes application process. */
class AutomationIntentProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        // ContentProvider.call has no per-method permission enforcement.
        if (Binder.getCallingUid() != Process.SYSTEM_UID) {
            throw SecurityException("Only the system UID can request automation broadcasts")
        }
        if (method != AutomationIntentDispatch.METHOD_SEND || arg == null) return null
        val packageName = extras?.getString(AutomationIntentDispatch.EXTRA_TARGET_PACKAGE) ?: return null

        val caller = clearCallingIdentity()
        val submitted = try {
            AutomationIntentDispatch.sendFromApp(requireContext(), arg, packageName)
        } finally {
            restoreCallingIdentity(caller)
        }
        return Bundle().apply { putBoolean(AutomationIntentDispatch.RESULT_SUBMITTED, submitted) }
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?
    ): Int = 0
}
