package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.ModeTrigger
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.banana.hypermodes.data.ImportedIntentStore
import com.banana.hypermodes.data.IntentConfig
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun IntentTriggerPickerScreen(
    selectedTriggers: List<ModeTrigger.Intent>,
    onBack: () -> Unit,
    onSelect: (List<ModeTrigger.Intent>) -> Unit,
    onRemove: ((ModeTrigger.Intent) -> Unit)? = null
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var importedConfigs by remember { mutableStateOf(ImportedIntentStore.loadAll(context)) }
    var importedConfig by remember { mutableStateOf<IntentConfig?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    val json = remember {
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val inputStream = context.contentResolver.openInputStream(it)
                val fileContent = inputStream?.bufferedReader()?.use { reader -> reader.readText() }
                if (fileContent == null) {
                    Toast.makeText(context, R.string.import_error, Toast.LENGTH_SHORT).show()
                } else {
                    val config = json.decodeFromString<IntentConfig>(fileContent)
                    importedConfig = config
                    showImportDialog = true
                }
            } catch (_: Exception) {
                Toast.makeText(context, R.string.import_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val scrollBehavior = MiuixScrollBehavior(top.yukonga.miuix.kmp.basic.rememberTopAppBarState())

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.trigger_intent),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassBackButton(
                        onClick = onBack
                    )
                },
                actions = {
                    IconButton(onClick = {
                        filePickerLauncher.launch(arrayOf("application/json"))
                    }) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Add.toImageVector(),
                            contentDescription = stringResource(R.string.add)
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .overScrollVertical(),
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(LocalLayoutDirection.current) + 12.dp,
                end = padding.calculateEndPadding(LocalLayoutDirection.current) + 12.dp,
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 12.dp
            )
        ) {
            @Composable
            fun resolveIntentName(trigger: ModeTrigger.Intent): String {
                importedConfigs.forEach { config ->
                    if (config.packageName == trigger.packageName) {
                        config.intents.forEach { action ->
                            if (action.intents.any { it == trigger.activateAction || it == trigger.deactivateAction }) {
                                return action.name
                            }
                        }
                    }
                }
                return trigger.activateAction ?: stringResource(R.string.trigger_intent)
            }
            
            if (selectedTriggers.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.trigger_intent_desc),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            selectedTriggers.forEach { trigger ->
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Text(
                                text = resolveIntentName(trigger),
                                style = MiuixTheme.textStyles.body1
                            )
                            if (trigger.packageName != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.intent_package_details, trigger.packageName),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                            if (onRemove != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(
                                    text = stringResource(R.string.delete),
                                    onClick = { onRemove(trigger) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // Imported intent configs from the automations screen
            if (importedConfigs.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.imported_intents_title),
                        style = MiuixTheme.textStyles.title2,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                }
                importedConfigs.forEach { config ->
                    val missingIntents = config.intents.filter { action ->
                        action.intents.any { it.isNotBlank() } &&
                            selectedTriggers.none { trigger ->
                                trigger.packageName == config.packageName &&
                                    action.intents.any { it == trigger.activateAction || it == trigger.deactivateAction }
                            }
                    }
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable(enabled = missingIntents.isNotEmpty()) {
                                    // Add all not-yet-added intents from this config at once
                                    val newTriggers = missingIntents.map { action ->
                                        ModeTrigger.Intent(
                                            activateAction = action.intents.firstOrNull()?.takeIf { it.isNotBlank() },
                                            deactivateAction = action.intents.getOrNull(1)?.takeIf { it.isNotBlank() },
                                            packageName = config.packageName
                                        )
                                    }
                                    onSelect(newTriggers)
                                }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = config.appName,
                                    style = MiuixTheme.textStyles.headline2
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                config.intents.forEach { action ->
                                    Text(
                                        text = action.name,
                                        style = MiuixTheme.textStyles.body1,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Import confirmation dialog
        if (showImportDialog && importedConfig != null) {
            GlassDialog(
                backdrop = LocalPageBackdrop.current,
                show = showImportDialog,
                onDismissRequest = { showImportDialog = false }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.import_intent_config_title),
                        style = MiuixTheme.textStyles.headline2
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.import_intent_config_message, importedConfig?.appName ?: ""),
                        style = MiuixTheme.textStyles.body1
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.import_intent_config_desc),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TextButton(
                            text = stringResource(R.string.cancel),
                            onClick = { showImportDialog = false },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            text = stringResource(R.string.import_confirmed),
                            onClick = {
                                importedConfig?.let { config ->
                                    if (ImportedIntentStore.save(context, config)) {
                                        importedConfigs = ImportedIntentStore.loadAll(context)
                                        showImportDialog = false
                                    } else {
                                        Toast.makeText(context, R.string.import_error, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                    }
                }
            }
        }

    }
}
