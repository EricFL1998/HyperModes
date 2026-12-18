package com.banana.hypermodes.ui

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.SavedThirdPartyAction
import com.banana.hypermodes.thirdparty.DiscoveredProvider
import com.banana.hypermodes.thirdparty.ThirdPartyActionClient
import com.banana.hypermodes.thirdparty.ThirdPartyAuthStore
import com.banana.hypermodes.thirdparty.ThirdPartyDiscovery
import com.banana.hypermodes.thirdparty.ThirdPartyExecutionResult
import com.banana.hypermodes.thirdparty.ThirdPartyReasons
import com.banana.hypermodes.ui.components.GlassActionButton
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.glassInlineControl
import io.github.ericfl1998.hypermodes.sdk.ActionContext
import io.github.ericfl1998.hypermodes.sdk.ActionParam
import io.github.ericfl1998.hypermodes.sdk.ActionParamValidator
import io.github.ericfl1998.hypermodes.sdk.CatalogAction
import io.github.ericfl1998.hypermodes.sdk.ParamType
import io.github.ericfl1998.hypermodes.sdk.ParamValidationError
import io.github.ericfl1998.hypermodes.sdk.ParamValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun android.graphics.drawable.Drawable.toThirdPartyIconBitmap(size: Int = 96) =
    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp ->
        val canvas = Canvas(bmp)
        setBounds(0, 0, size, size)
        draw(canvas)
    }.asImageBitmap()

@Composable
internal fun ThirdPartyAppIcon(
    packageName: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bitmap = remember(packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(packageName).toThirdPartyIconBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = modifier.clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MiuixTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "🔌",
                style = MiuixTheme.textStyles.body1
            )
        }
    }
}

/** Localized text for a non-receipt execution reason. */
internal fun thirdPartyReasonText(context: Context, reason: String): String {
    val res = context.resources
    val resId: Int? = when (reason) {
        ThirdPartyReasons.APP_NOT_INSTALLED -> R.string.third_party_reason_app_not_installed
        ThirdPartyReasons.DECLARATION_CONFLICT -> R.string.third_party_reason_declaration_conflict
        ThirdPartyReasons.CATALOG_UNAVAILABLE -> R.string.third_party_reason_catalog_unavailable
        ThirdPartyReasons.VERSION_INCOMPATIBLE -> R.string.third_party_reason_version_incompatible
        ThirdPartyReasons.IDENTITY_MISMATCH -> R.string.third_party_reason_identity_mismatch
        ThirdPartyReasons.ACTION_REMOVED -> R.string.third_party_reason_action_removed
        ThirdPartyReasons.CONTRACT_MISMATCH -> R.string.third_party_reason_contract_mismatch
        ThirdPartyReasons.CONTEXT_UNSUPPORTED -> R.string.third_party_reason_context_unsupported
        ThirdPartyReasons.INVALID_ARGUMENT -> R.string.third_party_reason_invalid_argument
        ThirdPartyReasons.NOT_AUTHORIZED -> R.string.third_party_reason_not_authorized
        ThirdPartyReasons.CONNECT_FAILED -> R.string.third_party_reason_connect_failed
        ThirdPartyReasons.DEADLINE_EXCEEDED -> R.string.third_party_reason_deadline_exceeded
        ThirdPartyReasons.DEVICE_LOCKED -> R.string.third_party_reason_device_locked
        ThirdPartyReasons.PROTOCOL_INCOMPATIBLE -> R.string.third_party_reason_protocol_incompatible
        ThirdPartyReasons.PROVIDER_UNAVAILABLE -> R.string.third_party_reason_provider_unavailable
        ThirdPartyReasons.TIMEOUT -> R.string.third_party_reason_timeout
        ThirdPartyReasons.DISCONNECTED -> R.string.third_party_reason_disconnected
        ThirdPartyReasons.BINDING_DIED -> R.string.third_party_reason_binding_died
        ThirdPartyReasons.REMOTE_ERROR -> R.string.third_party_reason_remote_error
        else -> null
    }
    return if (resId != null) res.getString(resId) else reason
}

internal fun thirdPartyResultText(context: Context, result: ThirdPartyExecutionResult): String {
    val res = context.resources
    return when (result) {
        is ThirdPartyExecutionResult.Receipt -> when (result.receipt.status) {
            "SUCCESS" -> result.receipt.message?.takeIf { it.isNotBlank() }
                ?: res.getString(R.string.third_party_exec_success)
            "INVALID_ARGUMENT" -> res.getString(
                R.string.third_party_exec_invalid_argument,
                result.receipt.fieldId.orEmpty(),
                result.receipt.message.orEmpty()
            )
            "UNSUPPORTED_ACTION" -> res.getString(R.string.third_party_exec_unsupported)
            "USER_ACTION_REQUIRED" -> res.getString(
                R.string.third_party_exec_user_action,
                result.receipt.message.orEmpty()
            )
            else -> res.getString(
                R.string.third_party_exec_failed,
                result.receipt.message?.takeIf { it.isNotBlank() } ?: result.receipt.status
            )
        }
        is ThirdPartyExecutionResult.NotExecuted -> when (result.reason) {
            ThirdPartyReasons.NOT_AUTHORIZED -> res.getString(R.string.third_party_exec_not_authorized)
            ThirdPartyReasons.APP_NOT_INSTALLED -> res.getString(R.string.third_party_exec_app_not_installed)
            ThirdPartyReasons.INVALID_ARGUMENT -> res.getString(
                R.string.third_party_exec_invalid_argument,
                result.fieldId.orEmpty(),
                result.message?.let { thirdPartyReasonText(context, result.reason) }
                    ?: thirdPartyReasonText(context, result.reason)
            )
            else -> {
                val reason = thirdPartyReasonText(context, result.reason)
                res.getString(R.string.third_party_exec_not_executed, reason)
            }
        }
        is ThirdPartyExecutionResult.Unknown -> res.getString(R.string.third_party_exec_unknown)
    }
}

internal fun resultRecordText(context: Context, outcome: String, status: String, message: String?): String {
    val res = context.resources
    return when (outcome) {
        "RECEIPT" -> when (status) {
            "SUCCESS" -> message?.takeIf { it.isNotBlank() } ?: res.getString(R.string.third_party_exec_success)
            "INVALID_ARGUMENT" -> res.getString(R.string.third_party_exec_invalid_argument, "", message.orEmpty())
            "UNSUPPORTED_ACTION" -> res.getString(R.string.third_party_exec_unsupported)
            "USER_ACTION_REQUIRED" -> res.getString(R.string.third_party_exec_user_action, message.orEmpty())
            else -> res.getString(R.string.third_party_exec_failed, message?.takeIf { it.isNotBlank() } ?: status)
        }
        "RESULT_UNKNOWN" -> res.getString(R.string.third_party_exec_unknown)
        else -> res.getString(R.string.third_party_exec_not_executed, thirdPartyReasonText(context, status))
    }
}

/** Shared picker: lists discovered apps grouped by app and filters actions by entry context. */
@Composable
fun ThirdPartyActionPickerDialog(
    show: Boolean,
    contextType: ActionContext,
    onDismiss: () -> Unit,
    onSelect: (DiscoveredProvider, CatalogAction) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var providers by remember { mutableStateOf<List<DiscoveredProvider>?>(null) }
    var collapsedApps by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(show) {
        if (show) {
            query = ""
            collapsedApps = emptySet()
            val discovered = withContext(Dispatchers.IO) {
                ThirdPartyDiscovery.discover(context).providers
            }
            providers = discovered
            collapsedApps = discovered.map { it.packageName }.toSet()
        }
    }
    LaunchedEffect(query) {
        collapsedApps = if (query.isNotBlank()) {
            emptySet()
        } else {
            providers?.map { it.packageName }?.toSet() ?: emptySet()
        }
    }
    if (!show) return
    GlassBottomSheet(
        backdrop = LocalPageBackdrop.current,
        show = show,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.third_party_apps),
        insideMargin = DpSize(0.dp, 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
        ) {
            AutomationPickerSearch(
                query = query,
                onQueryChange = { query = it },
                label = stringResource(R.string.third_party_search_hint),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            )
            val loaded = providers
            if (loaded == null) {
                Text(
                    text = stringResource(R.string.third_party_test_running),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(24.dp)
                )
            } else {
                val grouped = loaded.mapNotNull { provider ->
                    if (provider.conflict) return@mapNotNull null
                    val actions = provider.actions.filter { contextType in it.contexts }
                    val appMatches = query.isBlank() ||
                        provider.appLabel.contains(query, ignoreCase = true) ||
                        provider.packageName.contains(query, ignoreCase = true)
                    val matched = actions.filter {
                        appMatches ||
                            it.label.contains(query, ignoreCase = true) ||
                            (it.description?.contains(query, ignoreCase = true) == true) ||
                            it.id.contains(query, ignoreCase = true)
                    }
                    if (matched.isEmpty()) null else provider to matched
                }
                if (grouped.isEmpty()) {
                    Text(
                        text = stringResource(R.string.third_party_no_apps),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(24.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 16.dp)
                    ) {
                        grouped.forEach { (provider, actions) ->
                            val expanded = provider.packageName !in collapsedApps
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        collapsedApps = if (expanded) {
                                            collapsedApps + provider.packageName
                                        } else {
                                            collapsedApps - provider.packageName
                                        }
                                    }
                                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ThirdPartyAppIcon(provider.packageName, Modifier.size(32.dp))
                                Spacer(Modifier.size(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = provider.appLabel,
                                        style = MiuixTheme.textStyles.title3
                                    )
                                    Text(
                                        text = provider.packageName,
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                                Icon(
                                    painter = rememberSymbolPainter(
                                        if (expanded) MiuixIcons.Symbol.ExpandLess
                                        else MiuixIcons.Symbol.ExpandMore1
                                    ),
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                            if (expanded) actions.forEach { action ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = 6.dp),
                                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                    cornerRadius = 18.dp,
                                    onClick = { onSelect(provider, action) }
                                ) {
                                    Column {
                                        Text(
                                            text = action.label,
                                            style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        val actionDescription = action.description
                                        if (!actionDescription.isNullOrBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = actionDescription,
                                                style = MiuixTheme.textStyles.body2,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class PendingConfigAction { SAVE, TEST }

private fun formValues(action: CatalogAction, initial: SavedThirdPartyAction?): Map<String, String> =
    action.params.associate { param ->
        val value = initial?.params?.get(param.id)?.toParamValue() ?: param.defaultValue
        param.id to when (value) {
            is ParamValue.BooleanValue -> value.value.toString()
            is ParamValue.IntegerValue -> value.value.toString()
            is ParamValue.StringValue -> value.value
            null -> ""
        }
    }

private fun rawValues(action: CatalogAction, form: Map<String, String>): Map<String, Any?> {
    val raw = linkedMapOf<String, Any?>()
    for (param in action.params) {
        val text = form[param.id].orEmpty()
        if (text.isEmpty()) continue
        when (param.type) {
            ParamType.BOOLEAN -> raw[param.id] = text == "true"
            ParamType.ENUM -> raw[param.id] = text
            ParamType.INTEGER -> raw[param.id] = text.trim().toIntOrNull() ?: text
        }
    }
    return raw
}

@Composable
private fun paramErrorText(error: ParamValidationError, param: ActionParam?): String {
    return when (error.code) {
        ParamValidationError.Code.MISSING_REQUIRED,
        ParamValidationError.Code.NULL_VALUE -> stringResource(R.string.third_party_param_missing_required)
        ParamValidationError.Code.OUT_OF_RANGE,
        ParamValidationError.Code.STEP_MISMATCH -> {
            val min = param?.min
            val max = param?.max
            if (param?.type == ParamType.INTEGER && min != null && max != null) {
                stringResource(R.string.third_party_integer_unit_hint, min, max, param.step)
            } else {
                error.message
            }
        }
        else -> error.message
    }
}

/**
 * Parameter form for a discovered action. Handles authorization on first use and offers
 * a real test run that shares the exact validation and receipt path used by rules.
 */
@Composable
fun ThirdPartyActionConfigDialog(
    provider: DiscoveredProvider,
    action: CatalogAction,
    contextType: ActionContext,
    initial: SavedThirdPartyAction? = null,
    onDismiss: () -> Unit,
    onConfirm: (SavedThirdPartyAction) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var form by remember(provider.packageName, action.id, action.contractVersion, initial) {
        mutableStateOf(formValues(action, initial))
    }
    val validation = remember(form, action) {
        ActionParamValidator.validate(action, rawValues(action, form))
    }
    var authorized by remember(provider.packageName, action.id) {
        mutableStateOf(ThirdPartyAuthStore.isAuthorized(context, provider, action.id))
    }
    var showAuthConfirm by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingConfigAction?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ThirdPartyExecutionResult?>(null) }

    fun buildSaved(): SavedThirdPartyAction {
        val base = SavedThirdPartyAction(
            packageName = provider.packageName,
            signature = provider.signerDigest,
            actionId = action.id,
            contractVersion = action.contractVersion,
            appLabel = provider.appLabel,
            actionLabel = action.label,
            kind = action.kind.wireName
        )
        return base.withNormalizedParams(validation.normalized)
    }

    fun runTest(saved: SavedThirdPartyAction) {
        testing = true
        testResult = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ThirdPartyActionClient.execute(context, saved, contextType.wireName)
            }
            testResult = result
            testing = false
        }
    }

    fun proceed(pending: PendingConfigAction) {
        if (!validation.valid) return
        val saved = buildSaved()
        when (pending) {
            PendingConfigAction.SAVE -> onConfirm(saved)
            PendingConfigAction.TEST -> runTest(saved)
        }
    }

    fun requestAction(pending: PendingConfigAction) {
        if (!validation.valid) return
        if (!authorized) {
            pendingAction = pending
            showAuthConfirm = true
        } else {
            proceed(pending)
        }
    }

    GlassDialog(
        backdrop = LocalPageBackdrop.current,
        show = true,
        onDismissRequest = onDismiss
    ) {
        if (showAuthConfirm) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.third_party_authorize_title),
                    style = MiuixTheme.textStyles.title3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ThirdPartyAppIcon(provider.packageName, Modifier.size(40.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        text = provider.appLabel,
                        style = MiuixTheme.textStyles.title3
                    )
                }
                Text(
                    text = stringResource(R.string.third_party_authorize_desc, provider.appLabel),
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Text(
                    text = stringResource(R.string.third_party_authorize_package, provider.packageName),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.third_party_authorize_signer, provider.signerShort()),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.third_party_authorize_action, action.label),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = {
                            showAuthConfirm = false
                            pendingAction = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                    GlassActionButton(
                        text = stringResource(R.string.third_party_authorize_confirm),
                        onClick = {
                            ThirdPartyAuthStore.authorize(
                                context, provider, action, provider.appLabel, action.label
                            )
                            authorized = true
                            showAuthConfirm = false
                            val pending = pendingAction
                            pendingAction = null
                            if (pending != null) proceed(pending)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ThirdPartyAppIcon(provider.packageName, Modifier.size(40.dp))
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = action.label,
                            style = MiuixTheme.textStyles.title3
                        )
                        Text(
                            text = provider.appLabel,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
                val actionDescription = action.description
                if (!actionDescription.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = actionDescription,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(
                        R.string.third_party_authorize_package,
                        provider.packageName
                    ) + " · " + stringResource(
                        R.string.third_party_authorize_signer,
                        provider.signerShort()
                    ),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(12.dp))

                if (action.params.isEmpty()) {
                    Text(
                        text = stringResource(R.string.third_party_no_params),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                } else {
                    action.params.forEach { param ->
                        ParamFormField(
                            param = param,
                            value = form[param.id].orEmpty(),
                            onValueChange = { value -> form = form + (param.id to value) },
                            error = validation.errorFor(param.id)
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }

                if (!validation.valid && validation.firstError()?.fieldId == null) {
                    Text(
                        text = validation.firstError()?.message.orEmpty(),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error
                    )
                }

                if (!authorized) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.third_party_unauthorized),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }

                testResult?.let { result ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.third_party_result) + ": " +
                            thirdPartyResultText(context, result),
                        style = MiuixTheme.textStyles.body2,
                        color = if (result.success) MiuixTheme.colorScheme.primary
                        else MiuixTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    GlassActionButton(
                        text = if (testing) stringResource(R.string.third_party_test_running)
                        else stringResource(R.string.third_party_test_run),
                        onClick = { requestAction(PendingConfigAction.TEST) },
                        enabled = validation.valid && !testing,
                        modifier = Modifier.weight(1f)
                    )
                    GlassActionButton(
                        text = stringResource(R.string.done),
                        onClick = { requestAction(PendingConfigAction.SAVE) },
                        enabled = validation.valid,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ParamFormField(
    param: ActionParam,
    value: String,
    onValueChange: (String) -> Unit,
    error: ParamValidationError?
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = param.label,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium
        )
        val paramDescription = param.description
        if (!paramDescription.isNullOrBlank()) {
            Text(
                text = paramDescription,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        Spacer(Modifier.height(4.dp))
        when (param.type) {
            ParamType.BOOLEAN -> {
                val options = listOf(
                    "true" to (param.trueLabel ?: stringResource(R.string.option_on)),
                    "false" to (param.falseLabel ?: stringResource(R.string.option_off))
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { (key, label) ->
                        val selected = value == key
                        Box(
                            modifier = Modifier
                                .glassInlineControl(selected)
                                .clickable { onValueChange(key) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            ParamType.ENUM -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    param.options.forEach { option ->
                        val selected = value == option.id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .glassInlineControl(selected)
                                .clickable { onValueChange(option.id) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = option.label,
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            val optionDescription = option.description
                            if (!optionDescription.isNullOrBlank()) {
                                Text(
                                    text = optionDescription,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }
                    }
                }
            }
            ParamType.INTEGER -> {
                val min = param.min ?: Int.MIN_VALUE
                val max = param.max ?: Int.MAX_VALUE
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = value,
                        onValueChange = { onValueChange(it.filter { ch -> ch.isDigit() || ch == '-' }) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MiuixTheme.textStyles.body1.copy(
                            color = MiuixTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .glassInlineControl()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    val unit = param.unit
                    if (!unit.isNullOrBlank()) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = unit,
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
                val paramMin = param.min
                val paramMax = param.max
                if (paramMin != null && paramMax != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(
                            R.string.third_party_integer_unit_hint,
                            paramMin, paramMax, param.step
                        ),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }
        if (error != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = paramErrorText(error, param),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error
            )
        }
    }
}
