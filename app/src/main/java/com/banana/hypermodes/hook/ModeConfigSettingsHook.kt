package com.banana.hypermodes.hook

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.Process
import com.banana.hypermodes.data.ModeConfigSettings
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.utils.HyperLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

/** Accepts mode config commits in the same system process that owns Settings.Global. */
internal object ModeConfigSettingsHook {
    private const val TAG = "ModeConfigSettingsHook"
    private const val SYSTEM_UI = "com.android.systemui"
    private const val WATCH_SYNC = "io.github.ericfl1998.watchsync"
    private const val WATCH_MODE_PERMISSION = "${Protocol.MODULE_PACKAGE}.permission.WATCH_MODE_CONTROL"

    fun install(context: Context, module: XposedModule) {
        try {
            val provider = context.contentResolver.acquireContentProviderClient("settings")
                ?.use { it.localContentProvider }
                ?: error("SettingsProvider is not local to system_server")
            val lock = provider.javaClass.getDeclaredField("mLock").apply { isAccessible = true }
                .get(provider) ?: error("SettingsProvider has no mutation lock")
            val call = provider.javaClass.getMethod(
                "call", String::class.java, String::class.java, Bundle::class.java
            )
            module.hook(call)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val method = chain.getArg(0) as? String
                        if (method != ModeConfigSettings.METHOD && method != ModeConfigSettings.WATCH_SET_MODE_METHOD) {
                            return chain.proceed()
                        }
                        val callerPid = Binder.getCallingPid()
                        val callerUid = Binder.getCallingUid()
                        val identity = Binder.clearCallingIdentity()
                        try {
                            return if (method == ModeConfigSettings.WATCH_SET_MODE_METHOD) {
                                if (!authorizedWatchControl(context, callerPid, callerUid)) return null
                                synchronized(lock) {
                                    ModeConfigSettings.handleWatchSetMode(
                                        context,
                                        chain.getArg(1) as? String,
                                        chain.getArg(2) as? Bundle
                                    )
                                }
                            } else {
                                if (!authorized(context, callerUid)) return null
                                synchronized(lock) {
                                    ModeConfigSettings.handleRequest(context, chain.getArg(2) as? Bundle)
                                }
                            }
                        } finally {
                            Binder.restoreCallingIdentity(identity)
                        }
                    }
                })
            HyperLog.i(TAG, "Mode config transaction hook installed")
        } catch (failure: Throwable) {
            HyperLog.i(TAG, "Mode config transaction hook unavailable: ${failure.message}")
        }
    }

    private fun authorized(context: Context, uid: Int): Boolean =
        uid == Process.SYSTEM_UID || context.packageManager.getPackagesForUid(uid)?.any {
            it == Protocol.MODULE_PACKAGE || it == SYSTEM_UI
        } == true

    private fun authorizedWatchControl(context: Context, pid: Int, uid: Int): Boolean {
        if (uid == Process.SYSTEM_UID) return true
        val packages = context.packageManager.getPackagesForUid(uid) ?: return false
        if (Protocol.MODULE_PACKAGE in packages) return true
        if (WATCH_SYNC !in packages) return false
        return context.checkPermission(WATCH_MODE_PERMISSION, pid, uid) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}
