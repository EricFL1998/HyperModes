package com.banana.hypermodes.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.banana.hypermodes.protocol.Protocol

internal fun isFromDeskClock(context: Context, senderPackage: String?, senderUid: Int): Boolean {
    if (senderPackage != Protocol.TARGET_PACKAGE || senderUid < 0) return false

    return try {
        val packageManager = context.packageManager
        @Suppress("DEPRECATION")
        val clock = packageManager.getApplicationInfo(Protocol.TARGET_PACKAGE, 0)
        if (clock.uid != senderUid) return false
        val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        if ((clock.flags and systemFlags) != 0) return true
        // HyperOS preinstalls DeskClock under /product/data-app and updates it via
        // the app store without setting FLAG_SYSTEM/FLAG_UPDATED_SYSTEM_APP, while
        // keeping the platform ("android") signing certificate.
        packageManager.checkSignatures(Protocol.FRAMEWORK_PACKAGE, Protocol.TARGET_PACKAGE) ==
            PackageManager.SIGNATURE_MATCH
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
