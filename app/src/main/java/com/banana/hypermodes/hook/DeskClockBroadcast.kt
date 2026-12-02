package com.banana.hypermodes.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.banana.hypermodes.protocol.Protocol

internal fun isFromDeskClock(context: Context, senderPackage: String?, senderUid: Int): Boolean {
    if (senderPackage != Protocol.TARGET_PACKAGE || senderUid < 0) return false

    return try {
        @Suppress("DEPRECATION")
        val clock = context.packageManager.getApplicationInfo(Protocol.TARGET_PACKAGE, 0)
        val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        clock.uid == senderUid && (clock.flags and systemFlags) != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
