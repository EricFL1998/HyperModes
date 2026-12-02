package com.banana.hypermodes.systemserver.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import android.util.Log
import com.banana.hypermodes.utils.HyperLog
import com.banana.hypermodes.protocol.Protocol
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Receives geofence events from Polaris and forwards to LocationTriggerManager.
 * The manifest restricts callers. When the firmware withholds sender identity,
 * the broadcast only prompts a fresh query to the vendor service.
 */
class PolarisCallbackReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "PolarisCallbackReceiver"
        private val refreshInFlight = AtomicBoolean()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val sentFromPackage = getSentFromPackage()
        val sentFromUid = getSentFromUid()
        if (sentFromPackage == null && (sentFromUid < 0 || sentFromUid == Process.SYSTEM_UID)) {
            val id = intent.getStringExtra(PolarisContract.EXTRA_FENCE_ID)
            val event = intent.getIntExtra(PolarisContract.EXTRA_EVENT, -1)
            if (PolarisContract.parseCallback(id, event) != null) refreshVendorStatus(context)
            return
        }
        val packagesForUid = if (sentFromUid >= 0) context.packageManager.getPackagesForUid(sentFromUid) else null

        forwardValidated(context, intent, sentFromPackage, packagesForUid)
    }

    /**
     * Get the package name that sent this broadcast.
     */
    override fun getSentFromPackage(): String? {
        return try {
            super.getSentFromPackage()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get sent-from package", e)
            null
        }
    }

    /**
     * Get the UID that sent this broadcast.
     */
    override fun getSentFromUid(): Int {
        return try {
            super.getSentFromUid()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get sent-from UID", e)
            -1
        }
    }

    /**
     * Internal helper for deterministic testing.
     * Validates sender and payload, then forwards via internal broadcast.
     */
    internal fun forwardValidated(
        context: Context,
        intent: Intent,
        sentFromPackage: String?,
        packagesForUid: Array<String>?
    ) {
        // Verify sender is Polaris
        if (!PolarisContract.senderIsPolaris(sentFromPackage, packagesForUid)) {
            Log.w(TAG, "Rejected callback from unauthorized package: $sentFromPackage")
            return
        }

        // Extract and validate callback payload
        val fenceId = intent.getStringExtra(PolarisContract.EXTRA_FENCE_ID)
        val event = intent.getIntExtra(PolarisContract.EXTRA_EVENT, -1)
        val callback = PolarisContract.parseCallback(fenceId, event)

        if (callback == null) {
            Log.w(TAG, "Invalid geofence callback: fenceId=$fenceId, event=$event")
            return
        }

        forward(context, callback)
    }

    private fun refreshVendorStatus(context: Context) {
        if (!refreshInFlight.compareAndSet(false, true)) return
        val pending = goAsync()
        val appContext = context.applicationContext ?: context
        Thread({
            try {
                val statuses = PolarisProxyClient(appContext).readFenceStatuses()
                HyperLog.i(TAG, "Read ${statuses.size} enrolled fence statuses from Polaris")
                statuses.forEach { forward(appContext, it) }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not refresh Polaris statuses", e)
            } finally {
                refreshInFlight.set(false)
                pending.finish()
            }
        }, "HyperModes-PolarisCallback").start()
    }

    private fun forward(context: Context, callback: PolarisCallback) {
        HyperLog.i(TAG, "Forwarding validated geofence event: ${callback.fenceId}, event=${callback.event}")
        context.sendBroadcast(
            Intent(Protocol.ACTION_POLARIS_GEOFENCE_EVENT)
                .setPackage(Protocol.FRAMEWORK_PACKAGE)
                .putExtra(Protocol.EXTRA_POLARIS_FENCE_ID, callback.fenceId)
                .putExtra(Protocol.EXTRA_POLARIS_EVENT, callback.event)
        )
    }
}
