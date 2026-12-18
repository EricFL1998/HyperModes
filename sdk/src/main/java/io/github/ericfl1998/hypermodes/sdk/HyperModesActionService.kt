package io.github.ericfl1998.hypermodes.sdk

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import org.xmlpull.v1.XmlPullParser
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Result returned by a registered action handler. The SDK adds the request id
 * and guarantees that only one final receipt leaves the service per request.
 */
data class ActionResult(
    val status: String = ReceiptStatus.SUCCESS,
    val fieldId: String? = null,
    val message: String? = null
)

/** Typed read access to the validated parameters of the current action. */
class ActionParams internal constructor(private val values: Map<String, ParamValue>) {
    fun contains(id: String): Boolean = values.containsKey(id)
    fun getString(id: String): String? = values[id]?.let { (it as? ParamValue.StringValue)?.value }
    fun getBoolean(id: String): Boolean? = values[id]?.let { (it as? ParamValue.BooleanValue)?.value }
    fun getInt(id: String): Int? = values[id]?.let { (it as? ParamValue.IntegerValue)?.value }
    fun all(): Map<String, ParamValue> = values
}

fun interface ActionHandler {
    fun handle(params: ActionParams, deadlineElapsedRealtimeMs: Long): ActionResult
}

class ActionRegistry {
    internal data class Registration(val contractVersion: Int, val handler: ActionHandler)
    internal val registrations = linkedMapOf<String, Registration>()

    fun register(actionId: String, contractVersion: Int, handler: ActionHandler) {
        require(actionId.isNotBlank()) { "actionId must not be blank" }
        require(contractVersion >= 1) { "contractVersion must be >= 1" }
        require(actionId !in registrations) { "Action '$actionId' is already registered" }
        registrations[actionId] = Registration(contractVersion, handler)
    }
}

/**
 * Base service for third-party action providers.
 *
 * Declare a subclass in the third-party app's manifest with:
 *  - `android:exported="true"`
 *  - `android:permission="io.github.ericfl1998.hypermodes.permission.EXECUTE_SDK_ACTION"`
 *  - an intent filter for `io.github.ericfl1998.hypermodes.sdk.ACTION_PROVIDER`
 *  - meta-data `io.github.ericfl1998.hypermodes.sdk.ACTION_CATALOG` pointing to `@xml/hypermodes_actions`
 */
abstract class HyperModesActionService : Service() {

    private val registry = ActionRegistry()
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "HyperModesActionHandler").apply { isDaemon = true }
    }
    private var catalogResult: CatalogLoadResult? = null

    /** Register handlers for every action declared with this service's catalog. */
    protected abstract fun registerActions(registry: ActionRegistry)

    /** Optional override for tools that don't use manifest meta-data. */
    protected open fun catalogResourceId(): Int = 0

    override fun onCreate() {
        super.onCreate()
        registerActions(registry)
        catalogResult = loadCatalog()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun loadCatalog(): CatalogLoadResult? {
        return try {
            var resId = catalogResourceId()
            if (resId == 0) {
                val info = packageManager.getServiceInfo(
                    ComponentName(this, javaClass),
                    PackageManager.GET_META_DATA
                )
                resId = info.metaData?.getInt(ActionProtocol.ACTION_CATALOG) ?: 0
            }
            if (resId == 0) return null
            val parser = resources.getXml(resId)
            ActionCatalogParser.parse(parser, AndroidResourceResolver.create(resources, packageName))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to load action catalog", e)
            CatalogLoadResult(
                CatalogLoadStatus.CORRUPT,
                null,
                listOf(
                    CatalogIssue(
                        CatalogIssue.Severity.ERROR,
                        CatalogIssue.Code.MALFORMED_XML,
                        "Unable to load action catalog: ${e.message}"
                    )
                )
            )
        }
    }

    private fun callerAuthorized(): Boolean {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return true
        if (checkCallingPermission(ActionProtocol.PERMISSION_EXECUTE) == PackageManager.PERMISSION_GRANTED) {
            return true
        }
        // Package visibility can hide HyperModes from third-party apps, so this is a best-effort fallback.
        return try {
            val appInfo = packageManager.getApplicationInfo(ActionProtocol.HYPERMODES_PACKAGE, 0)
            appInfo.uid == uid
        } catch (_: Exception) {
            false
        }
    }

    private val binder = object : IActionService.Stub() {
        override fun getProtocolVersion(): Int = ActionProtocol.PROTOCOL_VERSION

        override fun execute(request: ActionRequest?, callback: IActionCallback?) {
            if (!callerAuthorized()) {
                throw SecurityException("Caller is not authorized to execute SDK actions")
            }
            if (request == null || callback == null) return
            executor.execute { handleRequest(request, callback) }
        }
    }

    private fun handleRequest(request: ActionRequest, callback: IActionCallback) {
        val responded = AtomicBoolean(false)
        fun reply(receipt: ActionReceipt) {
            if (!responded.compareAndSet(false, true)) return
            try {
                callback.onResult(receipt)
            } catch (_: RemoteException) {
            } catch (e: Exception) {
                Log.w(TAG, "Unable to deliver action receipt", e)
            }
        }

        try {
            if (request.protocolVersion != ActionProtocol.PROTOCOL_VERSION) {
                reply(
                    ActionReceipt(
                        request.requestId,
                        ReceiptStatus.UNSUPPORTED_ACTION,
                        message = "Unsupported protocolVersion ${request.protocolVersion}"
                    )
                )
                return
            }
            if (SystemClock.elapsedRealtime() > request.deadlineElapsedRealtimeMs) {
                reply(
                    ActionReceipt(
                        request.requestId,
                        ReceiptStatus.FAILED,
                        message = "Request deadline expired before execution"
                    )
                )
                return
            }
            val registration = registry.registrations[request.actionId]
            if (registration == null || registration.contractVersion != request.contractVersion) {
                reply(
                    ActionReceipt(
                        request.requestId,
                        ReceiptStatus.UNSUPPORTED_ACTION,
                        message = "Action '${request.actionId}' contract ${request.contractVersion} is not supported"
                    )
                )
                return
            }
            val catalogResult = catalogResult
            if (catalogResult != null) {
                when (catalogResult.status) {
                    CatalogLoadStatus.INCOMPATIBLE_VERSION -> {
                        reply(
                            ActionReceipt(
                                request.requestId,
                                ReceiptStatus.UNSUPPORTED_ACTION,
                                message = "Catalog version is incompatible"
                            )
                        )
                        return
                    }
                    CatalogLoadStatus.CORRUPT -> {
                        reply(
                            ActionReceipt(
                                request.requestId,
                                ReceiptStatus.UNSUPPORTED_ACTION,
                                message = "Catalog is invalid: ${catalogResult.issues.firstOrNull()?.message ?: "corrupt"}"
                            )
                        )
                        return
                    }
                    CatalogLoadStatus.OK -> {
                        val catalogAction = catalogResult.catalog?.action(request.actionId)
                        if (catalogAction == null) {
                            reply(
                                ActionReceipt(
                                    request.requestId,
                                    ReceiptStatus.UNSUPPORTED_ACTION,
                                    message = "Action '${request.actionId}' is not declared in this app's catalog"
                                )
                            )
                            return
                        }
                        if (catalogAction.contractVersion != request.contractVersion) {
                            reply(
                                ActionReceipt(
                                    request.requestId,
                                    ReceiptStatus.UNSUPPORTED_ACTION,
                                    message = "Action '${request.actionId}' contract version mismatch"
                                )
                            )
                            return
                        }
                        val validation = ActionParamValidator.validateBundle(catalogAction, request.params)
                        if (!validation.valid) {
                            val first = validation.firstError()!!
                            reply(
                                ActionReceipt(
                                    request.requestId,
                                    ReceiptStatus.INVALID_ARGUMENT,
                                    fieldId = first.fieldId,
                                    message = first.message
                                )
                            )
                            return
                        }
                        val result = registration.handler.handle(
                            ActionParams(validation.normalized),
                            request.deadlineElapsedRealtimeMs
                        )
                        reply(
                            ActionReceipt(
                                request.requestId,
                                result.status,
                                result.fieldId,
                                result.message
                            )
                        )
                    }
                }
            } else {
                executeUnvalidated(registration, request, ::reply)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Action handler failed", e)
            reply(
                ActionReceipt(
                    request.requestId,
                    ReceiptStatus.FAILED,
                    message = e.message ?: "Action execution failed"
                )
            )
        }
    }

    private fun executeUnvalidated(
        registration: ActionRegistry.Registration,
        request: ActionRequest,
        reply: (ActionReceipt) -> Unit
    ) {
        val values = linkedMapOf<String, ParamValue>()
        for (key in request.params.keySet()) {
            when (val value = request.params.get(key)) {
                is Boolean -> values[key] = ParamValue.BooleanValue(value)
                is Int -> values[key] = ParamValue.IntegerValue(value)
                is String -> values[key] = ParamValue.StringValue(value)
                null -> {
                    reply(
                        ActionReceipt(
                            request.requestId,
                            ReceiptStatus.INVALID_ARGUMENT,
                            fieldId = key,
                            message = "Parameter '$key' must not be null"
                        )
                    )
                    return
                }
                else -> {
                    reply(
                        ActionReceipt(
                            request.requestId,
                            ReceiptStatus.INVALID_ARGUMENT,
                            fieldId = key,
                            message = "Parameter '$key' has an unsupported type"
                        )
                    )
                    return
                }
            }
        }
        val result = registration.handler.handle(values.toMap().let(::ActionParams), request.deadlineElapsedRealtimeMs)
        reply(ActionReceipt(request.requestId, result.status, result.fieldId, result.message))
    }

    companion object {
        private const val TAG = "HyperModesActionSvc"
    }
}

/**
 * Convenience helper for local verification of a catalog XML resource from the command line
 * or an in-app developer screen.
 */
object CatalogCheckTool {
    fun check(
        parser: XmlPullParser,
        resolver: ResourceResolver
    ): CatalogLoadResult = ActionCatalogParser.parse(parser, resolver)
}
