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
                        if (chain.getArg(0) != ModeConfigSettings.METHOD) return chain.proceed()
                        val callerUid = Binder.getCallingUid()
                        val identity = Binder.clearCallingIdentity()
                        try {
                            if (!authorized(context, callerUid)) return null
                            return synchronized(lock) {
                                ModeConfigSettings.handleRequest(context, chain.getArg(2) as? Bundle)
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
}
