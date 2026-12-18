package com.banana.hypermodes.thirdparty

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.core.net.toUri
import com.banana.hypermodes.data.SavedThirdPartyAction
import com.banana.hypermodes.protocol.Protocol
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Bridges executions initiated by the system_server engine to the HyperModes app process.
 * The app process owns package discovery, authorization checks and service binding.
 */
object ThirdPartyActionDispatch {
    const val AUTHORITY = "${Protocol.MODULE_PACKAGE}.provider.third-party"
    const val METHOD_EXECUTE = "execute_third_party_action"

    const val EXTRA_ACTION_JSON = "action_json"
    const val EXTRA_CONTEXT = "context_name"

    const val RESULT_KIND = "kind"
    const val RESULT_STATUS = "status"
    const val RESULT_FIELD_ID = "field_id"
    const val RESULT_MESSAGE = "message"
    const val RESULT_REASON = "reason"
    const val RESULT_REQUEST_ID = "request_id"

    const val KIND_RECEIPT = "receipt"
    const val KIND_NOT_EXECUTED = "not_executed"
    const val KIND_UNKNOWN = "unknown"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(action: SavedThirdPartyAction): String = json.encodeToString(action)

    fun decode(raw: String): SavedThirdPartyAction? = try {
        json.decodeFromString<SavedThirdPartyAction>(raw)
    } catch (_: Exception) {
        null
    }

    fun execute(
        context: Context,
        saved: SavedThirdPartyAction,
        contextName: String?
    ): ThirdPartyExecutionResult {
        if (Process.myUid() == Process.SYSTEM_UID) {
            val extras = Bundle().apply {
                putString(EXTRA_ACTION_JSON, encode(saved))
                putString(EXTRA_CONTEXT, contextName)
            }
            val response = try {
                context.contentResolver.call(
                    "content://$AUTHORITY".toUri(),
                    METHOD_EXECUTE,
                    null,
                    extras
                )
            } catch (_: Exception) {
                null
            }
            return response?.toExecutionResult()
                ?: ThirdPartyActionClient.executeBlocking(context, saved, contextName)
        }
        return ThirdPartyActionClient.executeBlocking(context, saved, contextName)
    }

    fun resultToBundle(result: ThirdPartyExecutionResult): Bundle = Bundle().apply {
        when (result) {
            is ThirdPartyExecutionResult.Receipt -> {
                putString(RESULT_KIND, KIND_RECEIPT)
                putString(RESULT_STATUS, result.receipt.status)
                putString(RESULT_FIELD_ID, result.receipt.fieldId)
                putString(RESULT_MESSAGE, result.receipt.message)
                putString(RESULT_REQUEST_ID, result.receipt.requestId)
            }
            is ThirdPartyExecutionResult.NotExecuted -> {
                putString(RESULT_KIND, KIND_NOT_EXECUTED)
                putString(RESULT_REASON, result.reason)
                putString(RESULT_FIELD_ID, result.fieldId)
                putString(RESULT_MESSAGE, result.message)
                putString(RESULT_REQUEST_ID, result.requestId)
            }
            is ThirdPartyExecutionResult.Unknown -> {
                putString(RESULT_KIND, KIND_UNKNOWN)
                putString(RESULT_REASON, result.reason)
                putString(RESULT_MESSAGE, result.message)
                putString(RESULT_REQUEST_ID, result.requestId)
            }
        }
    }

    fun Bundle.toExecutionResult(): ThirdPartyExecutionResult? {
        val kind = getString(RESULT_KIND) ?: return null
        val message = getString(RESULT_MESSAGE)
        val requestId = getString(RESULT_REQUEST_ID)
        return when (kind) {
            KIND_RECEIPT -> ThirdPartyExecutionResult.Receipt(
                io.github.ericfl1998.hypermodes.sdk.ActionReceipt(
                    requestId = requestId.orEmpty(),
                    status = getString(RESULT_STATUS).orEmpty(),
                    fieldId = getString(RESULT_FIELD_ID),
                    message = message
                )
            )
            KIND_NOT_EXECUTED -> ThirdPartyExecutionResult.NotExecuted(
                reason = getString(RESULT_REASON).orEmpty(),
                fieldId = getString(RESULT_FIELD_ID),
                message = message,
                requestId = requestId
            )
            KIND_UNKNOWN -> ThirdPartyExecutionResult.Unknown(
                reason = getString(RESULT_REASON).orEmpty(),
                requestId = requestId.orEmpty(),
                message = message
            )
            else -> null
        }
    }
}
