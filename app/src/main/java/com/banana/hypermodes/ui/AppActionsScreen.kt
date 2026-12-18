package com.banana.hypermodes.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.Mode
import com.banana.hypermodes.data.SavedThirdPartyAction
import com.banana.hypermodes.thirdparty.DiscoveredProvider
import com.banana.hypermodes.thirdparty.ThirdPartyDiscovery
import com.banana.hypermodes.ui.components.GlassActionButton
import com.banana.hypermodes.ui.components.GlassBackButton
import com.banana.hypermodes.ui.components.GlassPageScaffold
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import io.github.ericfl1998.hypermodes.sdk.ActionContext
import io.github.ericfl1998.hypermodes.sdk.CatalogAction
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
fun AppActionsScreen(
    mode: Mode,
    onBack: () -> Unit,
    onSave: (Mode) -> Boolean
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var editedMode by remember(mode.id) { mutableStateOf(mode) }
    val actions = editedMode.settings.appActions
    var providers by remember { mutableStateOf<List<DiscoveredProvider>>(emptyList()) }
    var showPicker by remember { mutableStateOf(false) }
    var configuring by remember { mutableStateOf<Pair<DiscoveredProvider, CatalogAction>?>(null) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var editingInitial by remember { mutableStateOf<SavedThirdPartyAction?>(null) }

    LaunchedEffect(Unit) {
        providers = withContext(Dispatchers.IO) { ThirdPartyDiscovery.discover(context).providers }
    }
    LaunchedEffect(showPicker) {
        if (!showPicker) {
            providers = withContext(Dispatchers.IO) { ThirdPartyDiscovery.discover(context).providers }
        }
    }

    fun saveActions(updated: List<SavedThirdPartyAction>) {
        val updatedMode = editedMode.copy(
            settings = editedMode.settings.copy(appActions = updated)
        )
        if (onSave(updatedMode)) {
            editedMode = updatedMode
        }
    }

    val scrollBehavior = MiuixScrollBehavior()
    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.third_party_actions),
                scrollBehavior = scrollBehavior,
                navigationIcon = { GlassBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = padding
        ) {
            item {
                Spacer(Modifier.height(12.dp))
            }
            if (actions.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.third_party_actions_none),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            } else {
                itemsIndexed(actions, key = { index, action -> "$index-${action.stableKey()}" }) { index, action ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 8.dp),
                        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        onClick = {
                            val provider = providers.firstOrNull { it.packageName == action.packageName }
                            val catalogAction = provider?.catalog?.action(action.actionId)
                            if (provider == null || catalogAction == null) {
                                Toast.makeText(
                                    context,
                                    R.string.third_party_action_unavailable,
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                editingIndex = index
                                editingInitial = action
                                configuring = provider to catalogAction
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ThirdPartyAppIcon(action.packageName, Modifier.size(38.dp))
                            Spacer(Modifier.size(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = action.appLabel.ifBlank { action.packageName },
                                    style = MiuixTheme.textStyles.body1
                                )
                                Text(
                                    text = action.actionLabel.ifBlank { action.actionId },
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                text = stringResource(R.string.third_party_move_up),
                                onClick = {
                                    if (index > 0) {
                                        val updated = actions.toMutableList()
                                        val moved = updated.removeAt(index)
                                        updated.add(index - 1, moved)
                                        saveActions(updated)
                                    }
                                },
                                enabled = index > 0
                            )
                            TextButton(
                                text = stringResource(R.string.third_party_move_down),
                                onClick = {
                                    if (index < actions.lastIndex) {
                                        val updated = actions.toMutableList()
                                        val moved = updated.removeAt(index)
                                        updated.add(index + 1, moved)
                                        saveActions(updated)
                                    }
                                },
                                enabled = index < actions.lastIndex
                            )
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                text = stringResource(R.string.third_party_remove),
                                onClick = {
                                    saveActions(actions.filterIndexed { i, _ -> i != index })
                                }
                            )
                        }
                    }
                }
            }
            item {
                GlassActionButton(
                    text = stringResource(R.string.third_party_add_action),
                    onClick = {
                        editingIndex = null
                        editingInitial = null
                        showPicker = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            item {
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    ThirdPartyActionPickerDialog(
        show = showPicker,
        contextType = ActionContext.MODE,
        onDismiss = { showPicker = false },
        onSelect = { provider, action ->
            showPicker = false
            editingIndex = null
            editingInitial = null
            configuring = provider to action
        }
    )

    configuring?.let { (provider, action) ->
        ThirdPartyActionConfigDialog(
            provider = provider,
            action = action,
            contextType = ActionContext.MODE,
            initial = editingInitial,
            onDismiss = {
                configuring = null
                editingInitial = null
                editingIndex = null
            },
            onConfirm = { saved ->
                val current = editedMode.settings.appActions
                val updated = if (editingIndex != null && editingIndex!! in current.indices) {
                    current.toMutableList().apply { set(editingIndex!!, saved) }
                } else {
                    current + saved
                }
                saveActions(updated)
                configuring = null
                editingInitial = null
                editingIndex = null
            }
        )
    }
}
