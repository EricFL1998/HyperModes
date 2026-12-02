package com.banana.hypermodes.automation

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.ResultReceiver
import android.util.Log
import com.banana.hypermodes.protocol.Protocol
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 应用进程的 AutomationSystemOps 实现：把每个特权操作编码成广播发给
 * system_server（SystemModeHook 注册的 bridge），由 system_server 用
 * 系统 API 真正执行。这样自动化测试/触发器和应用进程都走同一条 hook 路径，
 * 不再依赖 root shell。
 *
 * Waits for the result from the authenticated system bridge before the next block runs.
 */
class BridgeSystemOps(private val context: Context) : AutomationSystemOps {

    private suspend fun send(action: String, configure: Intent.() -> Unit): Boolean =
        withTimeoutOrNull(RESULT_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { result ->
                val completed = AtomicBoolean()
                fun complete(ok: Boolean) {
                    if (completed.compareAndSet(false, true) && result.isActive) result.resume(ok)
                }
                val receiver = object : ResultReceiver(null) {
                    override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                        complete(resultCode == Activity.RESULT_OK)
                    }
                }

                try {
                    context.sendBroadcast(Intent(action).apply(configure)
                        .setPackage(Protocol.FRAMEWORK_PACKAGE)
                        .putExtra(Protocol.EXTRA_RESULT_RECEIVER, receiver))
                } catch (e: RuntimeException) {
                    Log.w(TAG, "bridge broadcast $action failed", e)
                    complete(false)
                }
            }
        } ?: false

    override suspend fun setAppsSuspended(packages: List<String>, suspend: Boolean): Boolean {
        return send(Protocol.ACTION_SET_PACKAGES_SUSPENDED) {
            putExtra(Protocol.EXTRA_PACKAGES, packages.toTypedArray())
            putExtra(Protocol.EXTRA_SUSPENDED, suspend)
        }
    }

    override suspend fun setHotspotEnabled(enabled: Boolean): Boolean {
        return send(Protocol.ACTION_SET_HOTSPOT_ENABLED) {
            putExtra(Protocol.EXTRA_ENABLED, enabled)
        }
    }

    override suspend fun writeSetting(namespace: String, key: String, value: String): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_WRITE_SETTING)
            putExtra(Protocol.EXTRA_NAMESPACE, namespace)
            putExtra(Protocol.EXTRA_KEY, key)
            putExtra(Protocol.EXTRA_VALUE, value)
        }
    }

    override suspend fun setAirplaneEnabled(enabled: Boolean): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_SET_AIRPLANE_ENABLED)
            putExtra(Protocol.EXTRA_ENABLED, enabled)
        }
    }

    override suspend fun setMobileDataEnabled(enabled: Boolean): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_SET_MOBILE_DATA_ENABLED)
            putExtra(Protocol.EXTRA_ENABLED, enabled)
        }
    }

    override suspend fun setFlashlightEnabled(enabled: Boolean): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_SET_FLASHLIGHT_ENABLED)
            putExtra(Protocol.EXTRA_ENABLED, enabled)
        }
    }

    override suspend fun setPreferredSimSlot(slot: Int): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_SET_PREFERRED_SIM_SLOT)
            putExtra(Protocol.EXTRA_SLOT, slot)
        }
    }

    override suspend fun setMotionSicknessReliefEnabled(enabled: Boolean): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_SET_MOTION_SICKNESS_RELIEF)
            putExtra(Protocol.EXTRA_ENABLED, enabled)
        }
    }

    override suspend fun setWifiEnabled(enabled: Boolean): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_SET_WIFI_ENABLED)
            putExtra(Protocol.EXTRA_ENABLED, enabled)
        }
    }

    override suspend fun setBluetoothEnabled(enabled: Boolean): Boolean {
        return send(Protocol.ACTION_SYSTEM_OP) {
            putExtra(Protocol.EXTRA_OP, Protocol.OP_SET_BLUETOOTH_ENABLED)
            putExtra(Protocol.EXTRA_ENABLED, enabled)
        }
    }

    private companion object {
        const val TAG = "BridgeSystemOps"
        const val RESULT_TIMEOUT_MILLIS = 6_000L
    }
}
