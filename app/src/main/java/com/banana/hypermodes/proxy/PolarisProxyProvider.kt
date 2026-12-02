package com.banana.hypermodes.proxy

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import com.banana.hypermodes.utils.HyperLog
import com.banana.hypermodes.systemserver.geofence.PolarisCallbackReceiver
import com.banana.hypermodes.systemserver.geofence.PolarisContract
import com.banana.hypermodes.systemserver.geofence.PolarisFenceSpec
import com.xiaomi.gnss.polaris.geofence.MiGeofence
import com.xiaomi.gnss.polaris.sdk.PolarisManager
import com.xiaomi.gnss.polaris.sdk.exception.PolarisException
import com.xiaomi.gnss.polaris.sdk.geofence.PolarisGeofenceService
import java.util.UUID

/**
 * ContentProvider-based proxy for Polaris SDK.
 * Runs in app process and provides access to Polaris from system_server.
 *
 * This solves the problem that system_server cannot directly bind to third-party services.
 * SecurityCenter uses the same pattern with AutoTaskServiceProvider.
 * 
 * Thread-safe implementation with proper synchronization.
 */
class PolarisProxyProvider : ContentProvider() {

    private val lock = Any()
    
    @Volatile
    private var polarisManager: PolarisManager? = null
    
    @Volatile
    private var geofenceService: PolarisGeofenceService? = null
    
    @Volatile
    private var isConnected = false
    
    private val liveById = mutableMapOf<String, PolarisFenceSpec>()
    private var connectionSession: String? = null
    private var lastInitAttemptTime = -MIN_INIT_INTERVAL_MS
    private var initInProgress = false
    private var initAttemptCount = 0
    
    companion object {
        private const val TAG = "PolarisProxyProvider"
        private const val POLARIS_PACKAGE = "com.xiaomi.gnss.polaris"
        private const val MIN_INIT_INTERVAL_MS = 2000L
    }

    override fun onCreate(): Boolean {
        HyperLog.i(TAG, "PolarisProxyProvider created in process ${android.os.Process.myPid()}")
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val callerUid = Binder.getCallingUid()
        if (callerUid != Process.SYSTEM_UID && callerUid != Process.myUid()) {
            throw SecurityException("Polaris proxy is available only to HyperModes and the system")
        }

        return when (method) {
            PolarisProxyContract.METHOD_INIT -> handleInit()
            PolarisProxyContract.METHOD_ADD_GEOFENCE -> synchronized(lock) { handleAddGeofence(extras) }
            PolarisProxyContract.METHOD_REMOVE_GEOFENCE -> synchronized(lock) { handleRemoveGeofence(extras) }
            PolarisProxyContract.METHOD_CLEAR_ALL -> synchronized(lock) { handleClearAll() }
            PolarisProxyContract.METHOD_IS_CONNECTED -> handleIsConnected()
            PolarisProxyContract.METHOD_FENCE_STATUSES -> synchronized(lock) { handleFenceStatuses() }
            else -> {
                Log.w(TAG, "Unknown method: $method")
                Bundle().apply {
                    putBoolean(PolarisProxyContract.RESULT_SUCCESS, false)
                    putString(PolarisProxyContract.RESULT_ERROR_MSG, "Unknown method: $method")
                }
            }
        }
    }

    private fun handleInit(): Bundle {
        synchronized(lock) {
            // If already connected, return success immediately
            if (refreshConnectionLocked()) {
                HyperLog.i(TAG, "Already connected, skipping re-initialization")
                return Bundle().apply {
                    putBoolean(PolarisProxyContract.RESULT_SUCCESS, true)
                    putString(PolarisProxyContract.RESULT_ERROR_MSG, "Already connected (attempt #$initAttemptCount)")
                }
            }
            
            if (initInProgress) return errorBundle("Connection already in progress")

            val now = SystemClock.elapsedRealtime()
            if (now - lastInitAttemptTime < MIN_INIT_INTERVAL_MS) {
                val waitTime = MIN_INIT_INTERVAL_MS - (now - lastInitAttemptTime)
                Log.w(TAG, "Init called too soon after last attempt (${now - lastInitAttemptTime}ms ago), throttling")
                return errorBundle("Init throttled, try again in ${waitTime}ms")
            }
            lastInitAttemptTime = now
            initInProgress = true
            initAttemptCount++
        }

        HyperLog.i(TAG, "===== Polaris Init Attempt #$initAttemptCount =====")

        return try {
            val appContext = context?.applicationContext ?: context
            if (appContext == null) {
                Log.e(TAG, "Context is null!")
                return errorBundle("Context is null")
            }

            // 1. Check if Polaris package is installed
            val polarisInstalled = try {
                appContext.packageManager.getPackageInfo(POLARIS_PACKAGE, 0)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }

            if (!polarisInstalled) {
                Log.e(TAG, "Polaris package ($POLARIS_PACKAGE) is not installed!")
                return errorBundle("Polaris package not installed")
            }
            HyperLog.i(TAG, "✓ Polaris package is installed")

            // 2. Check if user is unlocked
            val userManager = appContext.getSystemService(UserManager::class.java)
            if (userManager == null) {
                Log.e(TAG, "✗ UserManager is null")
                return errorBundle("UserManager is null")
            }

            if (!userManager.isUserUnlocked) {
                Log.w(TAG, "✗ User is locked, cannot connect to Polaris")
                return errorBundle("User is locked")
            }
            HyperLog.i(TAG, "✓ User is unlocked")

            // 3. Connect to Polaris
            HyperLog.i(TAG, "Connecting to Polaris service...")
            
            val manager = try {
                PolarisManager.getInstance(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get PolarisManager instance", e)
                return errorBundle("Failed to get PolarisManager: ${e.message}")
            }

            // Start and bind to Polaris service
            try {
                manager.connectPolarisServiceSync()
            } catch (e: PolarisException) {
                Log.e(TAG, "Failed to connect to Polaris service", e)
                return errorBundle("Failed to connect: ${e.message}")
            }

            val geoService = try {
                manager.getSubService(PolarisManager.ServiceType.Geofence) as? PolarisGeofenceService
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get PolarisGeofenceService", e)
                return errorBundle("Failed to get geofence service: ${e.message}")
            }

            if (geoService == null) {
                Log.e(TAG, "PolarisGeofenceService is null after connection")
                return errorBundle("Geofence service is null")
            }

            // 4. Register component with Polaris to receive events
            val component = ComponentName(appContext, PolarisCallbackReceiver::class.java)
            try {
                geoService.registerComponent(component)
                HyperLog.i(TAG, "✓ Registered component with Polaris: $component")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to register component", e)
                return errorBundle("Failed to register component: ${e.message}")
            }

            synchronized(lock) {
                polarisManager = manager
                geofenceService = geoService
                isConnected = true
                connectionSession = UUID.randomUUID().toString()
            }

            HyperLog.i(TAG, "===== Polaris Connected Successfully! (Attempt #$initAttemptCount) =====")

            Bundle().apply {
                putBoolean(PolarisProxyContract.RESULT_SUCCESS, true)
                putString(PolarisProxyContract.RESULT_ERROR_MSG, "Connected after attempt #$initAttemptCount")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error during Polaris initialization", e)
            errorBundle("Unexpected error: ${e.message}")
        } finally {
            synchronized(lock) { initInProgress = false }
        }
    }

    private fun refreshConnectionLocked(): Boolean {
        val registeredService = geofenceService
        if (!isConnected || registeredService == null) return false
        val currentService = try {
            polarisManager?.geofenceService
        } catch (e: Exception) {
            Log.w(TAG, "Lost the Polaris connection", e)
            null
        }
        if (currentService !== registeredService) {
            isConnected = false
            geofenceService = null
        }
        return isConnected
    }

    private fun handleAddGeofence(extras: Bundle?): Bundle {
        if (extras == null) {
            return errorBundle("Missing parameters")
        }

        if (!refreshConnectionLocked()) return errorBundle("Polaris not connected")
        val service = geofenceService ?: return errorBundle("Geofence service is null")

        return try {
            val fenceId = extras.getString(PolarisProxyContract.PARAM_FENCE_ID) ?: return errorBundle("Missing fence_id")
            val modeId = extras.getString(PolarisProxyContract.PARAM_MODE_ID) ?: return errorBundle("Missing mode_id")
            val triggerId = extras.getString(PolarisProxyContract.PARAM_TRIGGER_ID) ?: return errorBundle("Missing trigger_id")
            val latitude = extras.getDouble(PolarisProxyContract.PARAM_LATITUDE, Double.NaN)
            val longitude = extras.getDouble(PolarisProxyContract.PARAM_LONGITUDE, Double.NaN)
            val radius = extras.getInt(PolarisProxyContract.PARAM_RADIUS)
            val transitionType = extras.getInt(PolarisProxyContract.PARAM_TRANSITION_TYPE)
            val confidence = extras.getInt(PolarisProxyContract.PARAM_CONFIDENCE)
            if (!fenceId.startsWith(PolarisContract.FENCE_PREFIX) ||
                latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || radius <= 0
            ) return errorBundle("Invalid geofence parameters")

            val miGeofence = MiGeofence().apply {
                setId(fenceId)
                setLatitude(latitude)
                setLongitude(longitude)
                setRadius(radius)
                setTransitionType(transitionType)
                setConfidence(confidence)
            }

            val existing = runCatching { service.getGeofence(fenceId) }.getOrNull()
            when {
                existing == null -> service.addGeofence(miGeofence)
                !MiGeofence.equalsSettings(miGeofence, existing) -> service.updateGeofence(miGeofence)
            }

            liveById[fenceId] = PolarisFenceSpec(
                fenceId = fenceId,
                modeId = modeId,
                triggerId = triggerId,
                latitude = latitude,
                longitude = longitude,
                radiusMeters = radius,
                transitionType = transitionType,
                confidence = confidence
            )

            HyperLog.i(TAG, "Added geofence: $fenceId")

            Bundle().apply {
                putBoolean(PolarisProxyContract.RESULT_SUCCESS, true)
            }
        } catch (e: Exception) {
            Log.e(TAG, "✗ Failed to add geofence", e)
            errorBundle("Failed to add geofence: ${e.message}")
        }
    }

    private fun handleRemoveGeofence(extras: Bundle?): Bundle {
        if (extras == null) {
            return errorBundle("Missing parameters")
        }

        if (!refreshConnectionLocked()) return errorBundle("Polaris not connected")
        val service = geofenceService ?: return errorBundle("Geofence service is null")

        return try {
            val fenceId = extras.getString(PolarisProxyContract.PARAM_FENCE_ID) ?: return errorBundle("Missing fence_id")

            if (!fenceId.startsWith(PolarisContract.FENCE_PREFIX)) return errorBundle("Invalid fence_id")
            service.deleteGeofence(fenceId)
            liveById.remove(fenceId)

            HyperLog.i(TAG, "✓ Removed geofence: $fenceId")

            Bundle().apply {
                putBoolean(PolarisProxyContract.RESULT_SUCCESS, true)
            }
        } catch (e: Exception) {
            Log.e(TAG, "✗ Failed to remove geofence", e)
            errorBundle("Failed to remove geofence: ${e.message}")
        }
    }

    private fun handleClearAll(): Bundle {
        if (!refreshConnectionLocked()) return errorBundle("Polaris not connected")
        val service = geofenceService ?: return errorBundle("Geofence service is null")

        for (fenceId in liveById.keys.toList()) {
            try {
                service.deleteGeofence(fenceId)
                liveById.remove(fenceId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to remove fence during clear: $fenceId", e)
            }
        }
        if (liveById.isNotEmpty()) return errorBundle("Some geofences could not be removed")
        return Bundle().apply { putBoolean(PolarisProxyContract.RESULT_SUCCESS, true) }
    }

    private fun handleIsConnected(): Bundle = synchronized(lock) {
        val connected = refreshConnectionLocked()
        Bundle().apply {
            putBoolean(PolarisProxyContract.RESULT_SUCCESS, true)
            putBoolean(PolarisProxyContract.RESULT_IS_CONNECTED, connected)
            if (connected) {
                putString(PolarisProxyContract.RESULT_CONNECTION_SESSION, connectionSession)
            } else {
                putString(PolarisProxyContract.RESULT_ERROR_MSG, 
                    "Not connected. Attempted init $initAttemptCount time(s)")
            }
        }
    }

    private fun handleFenceStatuses(): Bundle {
        if (!refreshConnectionLocked()) return errorBundle("Polaris not connected")
        val service = geofenceService ?: return errorBundle("Geofence service is null")
        return try {
            val statuses = readPolarisFenceStatuses(service.allGeofenceStatus, liveById.keys)
            Bundle().apply {
                putBoolean(PolarisProxyContract.RESULT_SUCCESS, true)
                putBundle(PolarisProxyContract.RESULT_FENCE_STATUSES, statuses)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read Polaris fence status", e)
            errorBundle("Could not read geofence status")
        }
    }

    private fun errorBundle(message: String): Bundle {
        return Bundle().apply {
            putBoolean(PolarisProxyContract.RESULT_SUCCESS, false)
            putString(PolarisProxyContract.RESULT_ERROR_MSG, message)
        }
    }

    override fun shutdown() {
        super.shutdown()
        
        // Unregister component
        synchronized(lock) {
            if (refreshConnectionLocked()) {
                try {
                    geofenceService?.unregisterComponent()
                    HyperLog.i(TAG, "✓ Unregistered component from Polaris")
                } catch (e: Exception) {
                    Log.e(TAG, "✗ Failed to unregister component", e)
                }
            }
            isConnected = false
            geofenceService = null
            polarisManager = null
        }
    }

    // Standard ContentProvider methods - not used, but required
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                      selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?,
                       selectionArgs: Array<out String>?): Int = 0
}

/** OS4 Polaris stores its integer states in a Serializable map named mapStatus. */
internal fun readPolarisFenceStatuses(vendorStatuses: Bundle?, enrolledIds: Set<String>): Bundle {
    val result = Bundle()
    val statusMap = vendorStatuses?.getSerializable("mapStatus", HashMap::class.java)
    for (id in enrolledIds) {
        val status = if (statusMap != null) statusMap[id] as? Int else vendorStatuses?.getInt(id)
        if (status == PolarisContract.STATUS_IN || status == PolarisContract.STATUS_OUT) {
            result.putInt(id, status)
        }
    }
    return result
}
