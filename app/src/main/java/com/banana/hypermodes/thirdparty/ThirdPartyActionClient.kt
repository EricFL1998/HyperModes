package com.banana.hypermodes.thirdparty

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import android.os.Process
import android.os.UserManager
import com.banana.hypermodes.data.SavedThirdPartyAction
import io.github.ericfl1998.hypermodes.sdk.ActionContext
import io.github.ericfl1998.hypermodes.sdk.ActionParamValidator
import io.github.ericfl1998.hypermodes.sdk.ActionProtocol
import io.github.ericfl1998.hypermodes.sdk.ActionReceipt
import io.github.ericfl1998.hypermodes.sdk.ActionRequest
import io.github.ericfl1998.hypermodes.sdk.CatalogLoadStatus
import io.github.ericfl1998.hypermodes.sdk.IActionCallback
import io.github.ericfl1998.hypermodes.sdk.IActionService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

sealed interface ThirdPartyExecutionResult {
    val requestId: String?

    data class Receipt(val receipt: ActionReceipt) : ThirdPartyExecutionResult {
        override val requestId: String get() = receipt.requestId
        override val success: Boolean get() = receipt.status == "SUCCESS"
    }

    /** The request was definitely not delivered to the third-party app. */
    data class NotExecuted(
        val reason: String,
        val fieldId: String? = null,
        val message: String? = null,
        override val requestId: String? = null
    ) : ThirdPartyExecutionResult

    /** The request may have reached the app, then timed out, disconnected or crashed. */
    data class Unknown(
        val reason: String,
        override val requestId: String,
        val message: String? = null
    ) : ThirdPartyExecutionResult

    val success: Boolean
        get() = this is Receipt && success

    val displayStatus: String
        get() = when (this) {
            is Receipt -> receipt.status
            is NotExecuted -> "NOT_EXECUTED"
            is Unknown -> "RESULT_UNKNOWN"
        }

    val displayReason: String
        get() = when (this) {
            is Receipt -> receipt.status
            is NotExecuted -> reason
            is Unknown -> reason
        }
}

object ThirdPartyReasons {
    const val APP_NOT_INSTALLED = "app_not_installed"
    const val DECLARATION_CONFLICT = "declaration_conflict"
    const val CATALOG_UNAVAILABLE = "catalog_unavailable"
    const val VERSION_INCOMPATIBLE = "version_incompatible"
    const val IDENTITY_MISMATCH = "identity_mismatch"
    const val ACTION_REMOVED = "action_removed"
    const val CONTRACT_MISMATCH = "contract_mismatch"
    const val CONTEXT_UNSUPPORTED = "context_unsupported"
    const val INVALID_ARGUMENT = "invalid_argument"
    const val NOT_AUTHORIZED = "not_authorized"
    const val CONNECT_FAILED = "connect_failed"
    const val DEADLINE_EXCEEDED = "deadline_exceeded"
    const val DEVICE_LOCKED = "device_locked"
    const val PROTOCOL_INCOMPATIBLE = "protocol_incompatible"
    const val PROVIDER_UNAVAILABLE = "provider_unavailable"
    const val TIMEOUT = "timeout"
    const val DISCONNECTED = "disconnected"
    const val BINDING_DIED = "binding_died"
    const val REMOTE_ERROR = "remote_error"
}

/**
 * Validates authorization/catalog/parameters in the HyperModes app process, then binds the
 * third-party service explicitly and waits for its single final receipt within the deadline.
 */
object ThirdPartyActionClient {

    suspend fun execute(
        context: Context,
        saved: SavedThirdPartyAction,
        contextName: String? = null
    ): ThirdPartyExecutionResult {
        val result = executeInternal(context.applicationContext ?: context, saved, contextName)
        record(context, saved, result)
        return result
    }

    fun executeBlocking(
        context: Context,
        saved: SavedThirdPartyAction,
        contextName: String? = null
    ): ThirdPartyExecutionResult = runBlocking { execute(context, saved, contextName) }

    private suspend fun executeInternal(
        context: Context,
        saved: SavedThirdPartyAction,
        contextName: String?
    ): ThirdPartyExecutionResult = withContext(Dispatchers.IO) {
        val userManager = context.getSystemService(UserManager::class.java)
        if (userManager != null && !userManager.isUserUnlocked) {
            return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.DEVICE_LOCKED)
        }
        val provider = ThirdPartyDiscovery.discoverPackage(context, saved.packageName)
            ?: return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.APP_NOT_INSTALLED)
        if (provider.conflict) {
            return@withContext ThirdPartyExecutionResult.NotExecuted(
                ThirdPartyReasons.DECLARATION_CONFLICT,
                message = provider.issues.firstOrNull { it.message.contains("冲突") }?.message
            )
        }
        val catalogResult = provider.catalogResult
            ?: return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.CATALOG_UNAVAILABLE)
        when (catalogResult.status) {
            CatalogLoadStatus.INCOMPATIBLE_VERSION ->
                return@withContext ThirdPartyExecutionResult.NotExecuted(
                    ThirdPartyReasons.VERSION_INCOMPATIBLE,
                    message = catalogResult.issues.firstOrNull()?.message
                )
            CatalogLoadStatus.CORRUPT ->
                return@withContext ThirdPartyExecutionResult.NotExecuted(
                    ThirdPartyReasons.CATALOG_UNAVAILABLE,
                    message = catalogResult.issues.firstOrNull()?.message
                )
            CatalogLoadStatus.OK -> Unit
        }
        if (!ThirdPartyDiscovery.identityMatches(saved.signature, provider)) {
            return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.IDENTITY_MISMATCH)
        }
        val action = provider.catalog?.action(saved.actionId)
            ?: return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.ACTION_REMOVED)
        if (action.contractVersion != saved.contractVersion) {
            return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.CONTRACT_MISMATCH)
        }
        if (contextName != null) {
            val requiredContext = ActionContext.fromWire(contextName)
            if (requiredContext != null && requiredContext !in action.contexts) {
                return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.CONTEXT_UNSUPPORTED)
            }
        }
        val validation = ActionParamValidator.validate(action, saved.toSdkParams())
        if (!validation.valid) {
            val first = validation.firstError()!!
            return@withContext ThirdPartyExecutionResult.NotExecuted(
                ThirdPartyReasons.INVALID_ARGUMENT,
                fieldId = first.fieldId,
                message = first.message
            )
        }
        if (!ThirdPartyAuthStore.isAuthorized(context, saved, provider)) {
            return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.NOT_AUTHORIZED)
        }
        val component = provider.serviceComponent
            ?: return@withContext ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.DECLARATION_CONFLICT)

        val params = Bundle().apply {
            validation.normalized.forEach { (key, value) ->
                when (value) {
                    is io.github.ericfl1998.hypermodes.sdk.ParamValue.BooleanValue -> putBoolean(key, value.value)
                    is io.github.ericfl1998.hypermodes.sdk.ParamValue.IntegerValue -> putInt(key, value.value)
                    is io.github.ericfl1998.hypermodes.sdk.ParamValue.StringValue -> putString(key, value.value)
                }
            }
        }
        val request = ActionRequest(
            protocolVersion = ActionProtocol.PROTOCOL_VERSION,
            requestId = UUID.randomUUID().toString(),
            actionId = saved.actionId,
            contractVersion = saved.contractVersion,
            params = params,
            deadlineElapsedRealtimeMs = SystemClock.elapsedRealtime() + ActionProtocol.DEFAULT_TIMEOUT_MS
        )
        executeBound(context, component, request)
    }

    private suspend fun executeBound(
        context: Context,
        component: ComponentName,
        request: ActionRequest
    ): ThirdPartyExecutionResult {
        val appContext = context.applicationContext ?: context
        val mainHandler = Handler(Looper.getMainLooper())
        val connected = CompletableDeferred<IActionService?>()
        val boundResult = CompletableDeferred<Boolean>()
        val disconnectReason = AtomicReference<String?>(null)
        val sent = AtomicBoolean(false)
        val receiptDeferredRef = AtomicReference<CompletableDeferred<ActionReceipt?>?>(null)

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder == null) {
                    connected.complete(null)
                    return
                }
                connected.complete(IActionService.Stub.asInterface(binder))
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                disconnectReason.set(ThirdPartyReasons.DISCONNECTED)
                connected.complete(null)
                if (sent.get()) receiptDeferredRef.get()?.complete(null)
            }

            override fun onBindingDied(name: ComponentName?) {
                disconnectReason.set(ThirdPartyReasons.BINDING_DIED)
                connected.complete(null)
                if (sent.get()) receiptDeferredRef.get()?.complete(null)
            }

            override fun onNullBinding(name: ComponentName?) {
                connected.complete(null)
            }
        }

        mainHandler.post {
            val ok = try {
                appContext.bindService(
                    android.content.Intent(ActionProtocol.ACTION_PROVIDER).setComponent(component),
                    connection,
                    Context.BIND_AUTO_CREATE
                )
            } catch (_: Exception) {
                false
            }
            boundResult.complete(ok)
        }
        val remainingBeforeBind = request.deadlineElapsedRealtimeMs - SystemClock.elapsedRealtime()
        if (remainingBeforeBind <= 0) {
            return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.DEADLINE_EXCEEDED)
        }
        val bound = try {
            withTimeoutOrNull(remainingBeforeBind) { boundResult.await() } ?: false
        } catch (_: Exception) {
            false
        }
        if (!bound) {
            return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.CONNECT_FAILED)
        }
        try {
            val remainingBeforeConnect = request.deadlineElapsedRealtimeMs - SystemClock.elapsedRealtime()
            if (remainingBeforeConnect <= 0) {
                return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.DEADLINE_EXCEEDED)
            }
            val service = try {
                withTimeoutOrNull(remainingBeforeConnect) { connected.await() }
            } catch (_: Exception) {
                null
            }
            if (service == null) {
                return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.CONNECT_FAILED)
            }
            val protocolVersion = try {
                service.protocolVersion
            } catch (_: RemoteException) {
                return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.CONNECT_FAILED)
            } catch (_: Exception) {
                return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.CONNECT_FAILED)
            }
            if (protocolVersion != ActionProtocol.PROTOCOL_VERSION) {
                return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.PROTOCOL_INCOMPATIBLE)
            }
            val remainingBeforeSend = request.deadlineElapsedRealtimeMs - SystemClock.elapsedRealtime()
            if (remainingBeforeSend <= 0) {
                return ThirdPartyExecutionResult.NotExecuted(ThirdPartyReasons.DEADLINE_EXCEEDED)
            }
            val receiptDeferred = CompletableDeferred<ActionReceipt?>()
            receiptDeferredRef.set(receiptDeferred)
            val callback = object : IActionCallback.Stub() {
                override fun onResult(receipt: ActionReceipt?) {
                    if (receipt == null) {
                        receiptDeferred.complete(null)
                    } else if (receipt.requestId == request.requestId) {
                        receiptDeferred.complete(receipt)
                    }
                }
            }
            sent.set(true)
            try {
                service.execute(request, callback)
            } catch (_: RemoteException) {
                return ThirdPartyExecutionResult.Unknown(
                    ThirdPartyReasons.REMOTE_ERROR,
                    request.requestId
                )
            } catch (_: Exception) {
                return ThirdPartyExecutionResult.Unknown(
                    ThirdPartyReasons.REMOTE_ERROR,
                    request.requestId
                )
            }
            val remaining = (request.deadlineElapsedRealtimeMs - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
            val receipt = try {
                withTimeoutOrNull(remaining) { receiptDeferred.await() }
            } catch (_: Exception) {
                null
            }
            if (receipt == null) {
                val reason = disconnectReason.get() ?: ThirdPartyReasons.TIMEOUT
                return ThirdPartyExecutionResult.Unknown(reason, request.requestId)
            }
            return ThirdPartyExecutionResult.Receipt(receipt)
        } finally {
            mainHandler.post {
                try {
                    appContext.unbindService(connection)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun record(
        context: Context,
        saved: SavedThirdPartyAction,
        result: ThirdPartyExecutionResult
    ) {
        val record = when (result) {
            is ThirdPartyExecutionResult.Receipt -> ThirdPartyResultRecord(
                userId = Process.myUid() / 100000,
                packageName = saved.packageName,
                actionId = saved.actionId,
                appLabel = saved.appLabel,
                actionLabel = saved.actionLabel,
                requestId = result.receipt.requestId,
                outcome = "RECEIPT",
                status = result.receipt.status,
                fieldId = result.receipt.fieldId,
                message = result.receipt.message
            )
            is ThirdPartyExecutionResult.NotExecuted -> ThirdPartyResultRecord(
                userId = Process.myUid() / 100000,
                packageName = saved.packageName,
                actionId = saved.actionId,
                appLabel = saved.appLabel,
                actionLabel = saved.actionLabel,
                requestId = result.requestId.orEmpty(),
                outcome = "NOT_EXECUTED",
                status = result.reason,
                fieldId = result.fieldId,
                message = result.message
            )
            is ThirdPartyExecutionResult.Unknown -> ThirdPartyResultRecord(
                userId = Process.myUid() / 100000,
                packageName = saved.packageName,
                actionId = saved.actionId,
                appLabel = saved.appLabel,
                actionLabel = saved.actionLabel,
                requestId = result.requestId,
                outcome = "RESULT_UNKNOWN",
                status = result.reason,
                message = result.message
            )
        }.copy(timestamp = System.currentTimeMillis())
        ThirdPartyAuthStore.recordResult(context, record)
    }
}
