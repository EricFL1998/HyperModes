package com.banana.hypermodes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.thirdparty.DiscoveredProvider
import com.banana.hypermodes.thirdparty.ThirdPartyAuthStore
import com.banana.hypermodes.thirdparty.ThirdPartyDiscovery
import com.banana.hypermodes.thirdparty.ThirdPartyGrant
import com.banana.hypermodes.thirdparty.ThirdPartyReferences
import com.banana.hypermodes.thirdparty.ThirdPartyResultRecord
import com.banana.hypermodes.ui.components.GlassBackButton
import com.banana.hypermodes.ui.components.GlassPageScaffold
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun ThirdPartyAccessScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var providers by remember { mutableStateOf<List<DiscoveredProvider>?>(null) }
    LaunchedEffect(refresh) {
        providers = withContext(Dispatchers.IO) {
            ThirdPartyDiscovery.discover(context).providers
        }
    }
    val grants = remember(refresh) { ThirdPartyAuthStore.grants(context) }
    val results = remember(refresh) { ThirdPartyAuthStore.latestResults(context) }

    val scrollBehavior = MiuixScrollBehavior()
    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.third_party_access_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = { GlassBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        val loaded = providers
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = padding
        ) {
            item { Spacer(Modifier.height(12.dp)) }
            if (loaded == null) {
                item {
                    Text(
                        text = stringResource(R.string.third_party_test_running),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            } else if (loaded.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.third_party_no_apps),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            } else {
                items(loaded, key = { it.packageName }) { provider ->
                    ProviderCard(
                        provider = provider,
                        grants = grants.filter { it.packageName == provider.packageName },
                        results = results,
                        onRevoked = { refresh++ }
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ProviderCard(
    provider: DiscoveredProvider,
    grants: List<ThirdPartyGrant>,
    results: List<ThirdPartyResultRecord>,
    onRevoked: () -> Unit
) {
    val context = LocalContext.current
    val catalogActions = provider.actions
    val actionIds = catalogActions.map { it.id }.toSet()
    val orphanGrants = grants.filter { it.actionId !in actionIds }
    val errorIssues = provider.issues.filter { it.severity == io.github.ericfl1998.hypermodes.sdk.CatalogIssue.Severity.ERROR }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThirdPartyAppIcon(provider.packageName, Modifier.size(42.dp))
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = provider.appLabel,
                        style = MiuixTheme.textStyles.title3
                    )
                    Text(
                        text = stringResource(R.string.third_party_authorize_package, provider.packageName),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        text = stringResource(R.string.third_party_authorize_signer, provider.signerShort()),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }

            if (errorIssues.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.third_party_issue_title),
                    style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold),
                    color = MiuixTheme.colorScheme.error
                )
                errorIssues.forEach { issue ->
                    Text(
                        text = issue.message + if (issue.actionId != null) " (${issue.actionId})" else "",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error
                    )
                }
            }

            if (catalogActions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.third_party_access_authorized_actions),
                    style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold)
                )
            }

            catalogActions.forEach { action ->
                val authorized = grants.any { it.actionId == action.id }
                val references = ThirdPartyReferences.find(context, provider.packageName, action.id)
                val latest = results.firstOrNull {
                    it.packageName == provider.packageName && it.actionId == action.id
                }
                ActionAccessRow(
                    title = action.label,
                    actionId = action.id,
                    authorized = authorized,
                    references = references,
                    latest = latest,
                    onRevoke = if (authorized) {
                        {
                            ThirdPartyAuthStore.revokeAction(context, provider.packageName, action.id)
                            onRevoked()
                        }
                    } else null
                )
            }

            orphanGrants.forEach { grant ->
                val references = ThirdPartyReferences.find(context, provider.packageName, grant.actionId)
                val latest = results.firstOrNull {
                    it.packageName == provider.packageName && it.actionId == grant.actionId
                }
                ActionAccessRow(
                    title = grant.actionLabel.ifBlank { grant.actionId },
                    actionId = grant.actionId,
                    authorized = true,
                    references = references,
                    latest = latest,
                    onRevoke = {
                        ThirdPartyAuthStore.revokeAction(context, provider.packageName, grant.actionId)
                        onRevoked()
                    }
                )
            }

            if (grants.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    text = stringResource(R.string.third_party_revoke_app),
                    onClick = {
                        ThirdPartyAuthStore.revokeApp(context, provider.packageName)
                        onRevoked()
                    }
                )
            }
        }
    }
}

@Composable
private fun ActionAccessRow(
    title: String,
    actionId: String,
    authorized: Boolean,
    references: List<com.banana.hypermodes.thirdparty.ThirdPartyReference>,
    latest: ThirdPartyResultRecord?,
    onRevoke: (() -> Unit)?
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = title, style = MiuixTheme.textStyles.body1)
                Text(
                    text = "$actionId · " + stringResource(
                        if (authorized) R.string.third_party_authorized else R.string.third_party_unauthorized
                    ),
                    style = MiuixTheme.textStyles.body2,
                    color = if (authorized) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            if (onRevoke != null) {
                TextButton(
                    text = stringResource(R.string.third_party_revoke),
                    onClick = onRevoke
                )
            }
        }
        val refsText = if (references.isEmpty()) {
            stringResource(R.string.third_party_no_references)
        } else {
            val modesLabel = stringResource(R.string.modes)
            val automationsLabel = stringResource(R.string.automations)
            references.joinToString("、") { ref ->
                when (ref.kind) {
                    com.banana.hypermodes.thirdparty.ThirdPartyReference.Kind.MODE ->
                        modesLabel + " · " + ref.name
                    com.banana.hypermodes.thirdparty.ThirdPartyReference.Kind.AUTOMATION ->
                        automationsLabel + " · " + ref.name
                }
            }
        }
        Text(
            text = stringResource(R.string.third_party_references, refsText),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        Text(
            text = stringResource(
                R.string.third_party_latest_result,
                latest?.let { resultRecordText(context, it.outcome, it.status, it.message) }
                    ?: stringResource(R.string.third_party_no_result)
            ),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}
