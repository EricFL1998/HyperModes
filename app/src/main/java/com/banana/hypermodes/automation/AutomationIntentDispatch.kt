package com.banana.hypermodes.automation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Process
import androidx.core.net.toUri
import com.banana.hypermodes.data.isValidIntentPackageName
import com.banana.hypermodes.protocol.Protocol

internal object AutomationIntentDispatch {
    const val AUTHORITY = "${Protocol.MODULE_PACKAGE}.provider.automation-intent"
    const val METHOD_SEND = "send_broadcast"
    const val EXTRA_TARGET_PACKAGE = "target_package"
    const val RESULT_SUBMITTED = "submitted"

    private val uri = "content://$AUTHORITY".toUri()

    fun send(context: Context, action: String, packageName: String): Boolean {
        if (Process.myUid() != Process.SYSTEM_UID) return sendFromApp(context, action, packageName)
        if (!isValid(action, packageName)) return false

        val provider = context.packageManager.resolveContentProvider(
            AUTHORITY, PackageManager.ComponentInfoFlags.of(0)
        )
        if (provider?.packageName != Protocol.MODULE_PACKAGE) return false

        val request = Bundle().apply { putString(EXTRA_TARGET_PACKAGE, packageName) }
        val response = context.contentResolver.call(uri, METHOD_SEND, action, request)
        return response?.getBoolean(RESULT_SUBMITTED) == true
    }

    fun sendFromApp(context: Context, action: String, packageName: String): Boolean {
        val uid = Process.myUid()
        if (!Process.isApplicationUid(uid) ||
            context.packageName != Protocol.MODULE_PACKAGE ||
            context.applicationInfo.uid != uid ||
            !isValid(action, packageName)
        ) return false

        val broadcast = Intent(action).setPackage(packageName.ifEmpty { null })
        context.sendBroadcast(broadcast)
        // The framework accepted the call. Receivers can be filtered or run later.
        return true
    }

    private fun isValid(action: String, packageName: String): Boolean =
        action.isNotBlank() &&
            // HyperModes internal broadcasts have their own authenticated, typed callers.
            !action.startsWith("${Protocol.MODULE_PACKAGE}.") &&
            !action.startsWith("${Protocol.LEGACY_MODULE_PACKAGE}.") &&
            (packageName.isEmpty() || isValidIntentPackageName(packageName))
}
