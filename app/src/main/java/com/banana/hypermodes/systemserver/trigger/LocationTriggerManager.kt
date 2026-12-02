package com.banana.hypermodes.systemserver.trigger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.UserManager
import android.util.Log
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.systemserver.config.ComplexTrigger
import com.banana.hypermodes.systemserver.geofence.PolarisContract
import com.banana.hypermodes.systemserver.geofence.PolarisProxyClient
import com.banana.hypermodes.utils.HyperLog

/**
 * Receives trigger events on the engine's main looper. Polaris binding and
 * registration run on a dedicated worker because the vendor service may block.
 */
class LocationTriggerManager(
    private val context: Context,
    private val callback: (String, String, Boolean) -> Unit
) {
    private val polarisClient = PolarisProxyClient(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    // Keys identify trigger-group members and may contain underscores.
    private var configs: Map<String, List<Pair<String, ComplexTrigger.Location>>> = emptyMap()
    private val insideByTrigger = mutableMapOf<Pair<String, String>, Boolean>()
    private var retryCount = 0
    private var isReleased = false
    private var broadcastRevision = 0L

    private val updatePolaris = Runnable {
        try {
            syncPolaris()
        } catch (e: Exception) {
            Log.w(TAG, "Polaris synchronization failed", e)
        }
    }

    private val userUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_USER_UNLOCKED) return
            synchronized(lock) {
                if (isReleased || configs.isEmpty()) return
                retryCount = 0
                queueSyncLocked()
            }
        }
    }

    private val geofenceEvents = PolarisSystemEventHandler { fenceId, event ->
        val (triggerKey, triggerId) = PolarisProxyClient.parseFenceId(fenceId)
            ?: return@PolarisSystemEventHandler
        synchronized(lock) { broadcastRevision++ }
        onGeofenceEvent(triggerKey, triggerId, event)
    }

    private val geofenceEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Protocol.ACTION_POLARIS_GEOFENCE_EVENT) {
                geofenceEvents.handle(
                    intent.getStringExtra(Protocol.EXTRA_POLARIS_FENCE_ID),
                    intent.getIntExtra(Protocol.EXTRA_POLARIS_EVENT, -1)
                )
            }
        }
    }

    init {
        context.registerReceiver(
            userUnlockReceiver,
            IntentFilter(Intent.ACTION_USER_UNLOCKED),
            null,
            mainHandler,
            Context.RECEIVER_NOT_EXPORTED
        )
        try {
            context.registerReceiver(
                geofenceEventReceiver,
                IntentFilter(Protocol.ACTION_POLARIS_GEOFENCE_EVENT),
                Protocol.PERMISSION_CONTROL,
                mainHandler,
                Context.RECEIVER_EXPORTED
            )
        } catch (e: RuntimeException) {
            runCatching { context.unregisterReceiver(userUnlockReceiver) }
            throw e
        }
    }

    fun updateConfigs(newConfigs: Map<String, List<Pair<String, ComplexTrigger.Location>>>) {
        val changes = mutableListOf<Triple<String, String, Boolean>>()
        synchronized(lock) {
            if (isReleased || configs == newConfigs) return
            for ((triggerKey, oldTriggers) in configs) {
                val newTriggers = newConfigs[triggerKey].orEmpty().toMap()
                for ((triggerId, previous) in oldTriggers) {
                    val next = newTriggers[triggerId]
                    val stateKey = triggerKey to triggerId
                    if (next == null || !sameArea(previous, next)) {
                        insideByTrigger.remove(stateKey)
                        changes.add(Triple(triggerKey, triggerId, false))
                    } else if (previous.transition != next.transition) {
                        insideByTrigger[stateKey]?.let { inside ->
                            changes.add(Triple(triggerKey, triggerId, isActive(next.transition, inside)))
                        }
                    }
                }
            }
            configs = newConfigs
            retryCount = 0
            queueSyncLocked()
        }
        changes.forEach { (triggerKey, triggerId, active) -> callback(triggerKey, "location:$triggerId", active) }
    }

    private fun queueSyncLocked(delayMillis: Long = 0L) {
        val worker = workerHandler ?: HandlerThread("HyperModes-Polaris").let { thread ->
            thread.start()
            workerThread = thread
            Handler(thread.looper).also { workerHandler = it }
        }
        worker.removeCallbacks(updatePolaris)
        worker.postDelayed(updatePolaris, delayMillis)
    }

    private fun syncPolaris() {
        val snapshot = synchronized(lock) {
            if (isReleased) return
            configs
        }
        if (snapshot.isEmpty()) {
            polarisClient.updateTriggers(emptyList())
            return
        }

        val userManager = context.getSystemService(UserManager::class.java)
        if (userManager?.isUserUnlocked != true) return
        try {
            context.packageManager.getPackageInfo(PolarisContract.SERVICE_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } catch (_: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Polaris package is unavailable")
            return
        }
        if (!polarisClient.isConnected()) polarisClient.init()
        if (polarisClient.isConnected()) {
            synchronized(lock) {
                if (isReleased || configs !== snapshot) return
                retryCount = 0
            }
            val triggers = snapshot.flatMap { (key, locations) ->
                locations.map { (id, config) -> Triple(key, id, config) }
            }
            polarisClient.updateTriggers(triggers)
            HyperLog.d(TAG, "Reconciled ${triggers.size} location triggers")
            val revision = synchronized(lock) { broadcastRevision }
            val observations = polarisClient.readFenceStatuses()
            mainHandler.post {
                synchronized(lock) {
                    if (isReleased || configs !== snapshot || broadcastRevision != revision) return@post
                }
                observations.forEach { observation ->
                    val (triggerKey, triggerId) = PolarisProxyClient.parseFenceId(observation.fenceId)
                        ?: return@forEach
                    val event = if (observation.event == PolarisContract.EVENT_ENTER) GeofenceEvent.ENTER else GeofenceEvent.EXIT
                    onGeofenceEvent(triggerKey, triggerId, event)
                }
            }
            synchronized(lock) {
                if (!isReleased && configs === snapshot) queueSyncLocked(STATUS_REFRESH_INTERVAL_MS)
            }
        } else {
            synchronized(lock) {
                if (isReleased || configs !== snapshot) return
                val attempt = retryCount++
                if (retryCount < MAX_RETRIES) {
                    queueSyncLocked(RETRY_DELAYS_MS.getOrElse(attempt) { RETRY_DELAYS_MS.last() })
                } else {
                    Log.w(TAG, "Polaris connection unavailable after $MAX_RETRIES attempts")
                }
            }
        }
    }

    private fun onGeofenceEvent(triggerKey: String, triggerId: String, event: GeofenceEvent) {
        val isInside = event == GeofenceEvent.ENTER
        val active = synchronized(lock) {
            if (isReleased) return
            val trigger = configs[triggerKey]?.firstOrNull { it.first == triggerId }?.second ?: return
            val previous = insideByTrigger.put(triggerKey to triggerId, isInside)
            if (previous == isInside) return
            isActive(trigger.transition, isInside)
        }
        callback(triggerKey, "location:$triggerId", active)
    }

    fun release() {
        synchronized(lock) {
            if (isReleased) return
            isReleased = true
            configs = emptyMap()
            insideByTrigger.clear()
            workerHandler?.let { worker ->
                worker.removeCallbacks(updatePolaris)
                worker.post { polarisClient.cleanup() }
            }
            workerThread?.quitSafely()
        }
        runCatching { context.unregisterReceiver(userUnlockReceiver) }
        runCatching { context.unregisterReceiver(geofenceEventReceiver) }
    }

    private fun sameArea(previous: ComplexTrigger.Location, next: ComplexTrigger.Location): Boolean =
        previous.latitude == next.latitude && previous.longitude == next.longitude && previous.radius == next.radius

    private fun isActive(transition: String, isInside: Boolean): Boolean = when (transition) {
        "ARRIVE" -> isInside
        "LEAVE" -> !isInside
        else -> false
    }

    private companion object {
        const val TAG = "LocationTriggerManager"
        const val MAX_RETRIES = 20
        const val STATUS_REFRESH_INTERVAL_MS = 60_000L
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000, 60_000)
    }
}
