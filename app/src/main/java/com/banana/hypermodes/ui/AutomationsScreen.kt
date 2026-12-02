package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassActionButton
import com.banana.hypermodes.ui.components.glassInlineControl
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.banana.hypermodes.ui.components.AutomationIcon
import com.banana.hypermodes.ui.components.automationSymbolChoice
import com.banana.hypermodes.ui.components.automationSymbolChoices
import com.banana.hypermodes.ui.components.GlassOverflowButton
import com.banana.hypermodes.ui.components.GlassOverflowMenu
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.automation.SavedAutomation
import com.banana.hypermodes.automation.AutomationStore
import com.banana.hypermodes.automation.AutomationExecutor
import com.banana.hypermodes.data.ImportedIntentStore
import com.banana.hypermodes.data.IntentAction
import com.banana.hypermodes.data.IntentConfig
import java.util.UUID
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.aspectRatio

@Composable
fun AutomationsScreen(
    onBack: () -> Unit,
    bottomBarPadding: Dp,
    onEditAutomation: (SavedAutomation) -> Unit = {},
    refreshTrigger: Int = 0,
    onRefreshNeeded: () -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scrollBehavior = MiuixScrollBehavior()
    val executor = remember { AutomationExecutor(context) }
    val coroutineScope = rememberCoroutineScope()
    var runningAutomationIds by remember { mutableStateOf(emptySet<String>()) }
    
    // Long press delete state
    var menuAutomation by remember { mutableStateOf<SavedAutomation?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // Overflow menu (⋮): import intent configs / view imported intents / import automation
    var showOverflowMenu by remember { mutableStateOf(false) }
    val overflowAnchor = rememberGlassPopupAnchor()
    var importedConfigs by remember { mutableStateOf(emptyList<IntentConfig>()) }
    var showImportedIntentsDialog by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<IntentConfig?>(null) }
    var showImportConfirm by remember { mutableStateOf(false) }
    var pendingAutomationImport by remember { mutableStateOf<SavedAutomation?>(null) }
    var showAutomationImportConfirm by remember { mutableStateOf(false) }
    var pendingDeleteIntent by remember { mutableStateOf<Pair<IntentConfig, IntentAction>?>(null) }
    var pendingDeleteApp by remember { mutableStateOf<IntentConfig?>(null) }
    var showIntentDeleteConfirm by remember { mutableStateOf(false) }
    var showAppDeleteConfirm by remember { mutableStateOf(false) }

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
                if (fileContent != null) {
                    val config = json.decodeFromString<IntentConfig>(fileContent)
                    pendingImport = config
                    showImportConfirm = true
                }
            } catch (e: Exception) {
                Toast.makeText(context, R.string.import_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val automationImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val inputStream = context.contentResolver.openInputStream(it)
                val fileContent = inputStream?.bufferedReader()?.use { reader -> reader.readText() }
                if (fileContent != null) {
                    val automation = AutomationStore.importFromJson(fileContent)
                    if (automation != null) {
                        pendingAutomationImport = automation
                        showAutomationImportConfirm = true
                    } else {
                        Toast.makeText(context, R.string.import_automation_error, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, R.string.import_automation_error, Toast.LENGTH_SHORT).show()
            }
        }
    }
    
    var automations by remember(context) { mutableStateOf<List<SavedAutomation>?>(null) }
    var localRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(context, refreshTrigger, localRefresh) {
        automations = withContext(Dispatchers.IO) { AutomationStore.load(context) }
    }

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.automations),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassBackButton(onClick = onBack)
                },
                actions = {
                    GlassOverflowButton(overflowAnchor, onClick = { showOverflowMenu = true })
                }
            )
        },
        overlay = {
            GlassOverflowMenu(overflowAnchor, showOverflowMenu, onDismiss = { showOverflowMenu = false }) {
                GlassPopupItem(
                    text = stringResource(R.string.import_intent_config),
                    onClick = {
                    showOverflowMenu = false
                    filePickerLauncher.launch(arrayOf("application/json"))
                    }
                )
                GlassPopupItem(
                    text = stringResource(R.string.view_imported_intents),
                    onClick = {
                    showOverflowMenu = false
                    importedConfigs = ImportedIntentStore.loadAll(context)
                    showImportedIntentsDialog = true
                    }
                )
                GlassPopupItem(
                    text = stringResource(R.string.import_automation),
                    onClick = {
                    showOverflowMenu = false
                    automationImportLauncher.launch(arrayOf("application/json"))
                    }
                )
            }
        }
    ) { padding ->
        val bottomPadding = maxOf(bottomBarPadding, padding.calculateBottomPadding()) + 12.dp
        val loadedAutomations = automations
        if (loadedAutomations?.isEmpty() == true) {
            Box(
                modifier = Modifier.fillMaxSize().padding(
                    start = 24.dp,
                    end = 24.dp,
                    top = padding.calculateTopPadding(),
                    bottom = bottomPadding
                ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.automations_empty_title),
                        style = MiuixTheme.textStyles.title3,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.automations_empty_subtitle),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (loadedAutomations != null) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding(),
                    bottom = bottomPadding
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = stringResource(R.string.automations_empty_desc),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    )
                }
                items(loadedAutomations, key = { it.id }) { automation ->
                    AutomationCard(
                        automation = automation,
                        isRunning = automation.id in runningAutomationIds,
                        onClick = { onEditAutomation(automation) },
                        onRun = run@{
                            if (automation.id in runningAutomationIds) return@run
                            runningAutomationIds = runningAutomationIds + automation.id
                            coroutineScope.launch {
                                try {
                                    val result = executor.execute(automation.blocks)
                                    Toast.makeText(
                                        context,
                                        resources.getString(
                                            if (result.success) R.string.automation_result_success
                                            else R.string.automation_result_failure,
                                            result.message
                                        ),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } finally {
                                    runningAutomationIds = runningAutomationIds - automation.id
                                }
                            }
                        },
                        onLongPress = {
                            menuAutomation = automation
                            showDeleteConfirm = true
                        }
                    )
                }
            }
        }

        // Delete confirmation dialog for automations
        menuAutomation?.let { automation ->
            GlassDialog(
                backdrop = LocalPageBackdrop.current,
                show = showDeleteConfirm,
                onDismissRequest = { showDeleteConfirm = false }
            ) {
                Column(
                    modifier = Modifier
                        .padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 5.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.delete),
                        style = MiuixTheme.textStyles.title3,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                    )
                    Text(
                        text = stringResource(R.string.delete_automation_confirm, automation.name),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TextButton(
                            text = stringResource(android.R.string.cancel),
                            onClick = { showDeleteConfirm = false },
                            modifier = Modifier.weight(1f)
                        )
                        GlassActionButton(
                            text = stringResource(R.string.delete),
                            destructive = true,
                            onClick = {
                                if (AutomationStore.delete(context, automation.id)) {
                                    showDeleteConfirm = false
                                    localRefresh++
                                    onRefreshNeeded()
                                } else {
                                    Toast.makeText(context, R.string.automation_save_error, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Import intent config confirmation dialog
        if (showImportConfirm && pendingImport != null) {
            GlassDialog(
                backdrop = LocalPageBackdrop.current,
                show = showImportConfirm,
                onDismissRequest = { showImportConfirm = false }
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
                        text = stringResource(
                            R.string.import_intent_config_message,
                            pendingImport?.appName ?: ""
                        ),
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
                            onClick = {
                                showImportConfirm = false
                                pendingImport = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                        GlassActionButton(
                            text = stringResource(R.string.import_confirmed),
                            onClick = {
                                pendingImport?.let { config ->
                                    if (ImportedIntentStore.save(context, config)) {
                                        importedConfigs = ImportedIntentStore.loadAll(context)
                                        showImportConfirm = false
                                        pendingImport = null
                                    } else {
                                        Toast.makeText(context, R.string.import_error, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Import automation confirmation dialog
        if (showAutomationImportConfirm && pendingAutomationImport != null) {
            GlassDialog(
                backdrop = LocalPageBackdrop.current,
                show = showAutomationImportConfirm,
                onDismissRequest = { showAutomationImportConfirm = false }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.import_automation_title),
                        style = MiuixTheme.textStyles.headline2
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(
                            R.string.import_automation_message,
                            pendingAutomationImport?.name ?: ""
                        ),
                        style = MiuixTheme.textStyles.body1
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TextButton(
                            text = stringResource(R.string.cancel),
                            onClick = {
                                showAutomationImportConfirm = false
                                pendingAutomationImport = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                        GlassActionButton(
                            text = stringResource(R.string.import_confirmed),
                            onClick = {
                                pendingAutomationImport?.let { automation ->
                                    val imported = automation.copy(id = UUID.randomUUID().toString())
                                    val saved = AutomationStore.add(context, imported)
                                    Toast.makeText(
                                        context,
                                        if (saved) R.string.import_automation_success else R.string.import_automation_error,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    if (saved) {
                                        localRefresh++
                                        onRefreshNeeded()
                                        showAutomationImportConfirm = false
                                        pendingAutomationImport = null
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // View imported intents dialog (app name + intent names only)
        if (showImportedIntentsDialog) {
            GlassDialog(
                backdrop = LocalPageBackdrop.current,
                show = showImportedIntentsDialog,
                onDismissRequest = { showImportedIntentsDialog = false },
                title = stringResource(R.string.imported_intents_title)
            ) {
                Column {
                    if (importedConfigs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.no_imported_intents),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 420.dp)
                        ) {
                            items(importedConfigs.size, key = { importedConfigs[it].packageName }) { configIndex ->
                                val config = importedConfigs[configIndex]
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp, horizontal = 4.dp)
                                ) {
                                    // App 名行：长按删除整个 app 类别
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(
                                                onClick = { },
                                                onLongClick = {
                                                    pendingDeleteApp = config
                                                    showAppDeleteConfirm = true
                                                }
                                            )
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = config.appName,
                                            style = MiuixTheme.textStyles.body1,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = stringResource(R.string.long_press_delete),
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    // 意图横向排开：每个意图一个胶囊，长按删除单个意图
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(config.intents, key = { it.name }) { action ->
                                            Box(
                                                modifier = Modifier
                                                    .glassInlineControl()
                                                    .combinedClickable(
                                                        onClick = { },
                                                        onLongClick = {
                                                            pendingDeleteIntent = config to action
                                                            showIntentDeleteConfirm = true
                                                        }
                                                    )
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = action.name,
                                                    style = MiuixTheme.textStyles.body2,
                                                    color = MiuixTheme.colorScheme.onSurface,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = { showImportedIntentsDialog = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    // 删除单个意图确认
                    if (showIntentDeleteConfirm && pendingDeleteIntent != null) {
                        val (config, action) = pendingDeleteIntent!!
                        GlassDialog(
                            backdrop = LocalPageBackdrop.current,
                            show = showIntentDeleteConfirm,
                            onDismissRequest = { showIntentDeleteConfirm = false }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.delete_intent),
                                    style = MiuixTheme.textStyles.headline2
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = stringResource(
                                        R.string.delete_intent_confirm,
                                        action.name,
                                        config.appName
                                    ),
                                    style = MiuixTheme.textStyles.body1
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TextButton(
                                        text = stringResource(R.string.cancel),
                                        onClick = { showIntentDeleteConfirm = false },
                                        modifier = Modifier.weight(1f)
                                    )
                                    GlassActionButton(
                                        text = stringResource(R.string.delete),
                            destructive = true,
                                        onClick = {
                                            if (ImportedIntentStore.deleteIntent(context, config.packageName, action.name)) {
                                                importedConfigs = ImportedIntentStore.loadAll(context)
                                                showIntentDeleteConfirm = false
                                            } else {
                                                Toast.makeText(context, R.string.intent_save_error, Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    // 删除整个 app 类别确认
                    if (showAppDeleteConfirm && pendingDeleteApp != null) {
                        val config = pendingDeleteApp!!
                        GlassDialog(
                            backdrop = LocalPageBackdrop.current,
                            show = showAppDeleteConfirm,
                            onDismissRequest = { showAppDeleteConfirm = false }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.delete_app_intents),
                                    style = MiuixTheme.textStyles.headline2
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = stringResource(
                                        R.string.delete_app_intents_confirm,
                                        config.appName
                                    ),
                                    style = MiuixTheme.textStyles.body1
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TextButton(
                                        text = stringResource(R.string.cancel),
                                        onClick = { showAppDeleteConfirm = false },
                                        modifier = Modifier.weight(1f)
                                    )
                                    GlassActionButton(
                                        text = stringResource(R.string.delete),
                            destructive = true,
                                        onClick = {
                                            if (ImportedIntentStore.deleteApp(context, config.packageName)) {
                                                importedConfigs = ImportedIntentStore.loadAll(context)
                                                showAppDeleteConfirm = false
                                            } else {
                                                Toast.makeText(context, R.string.intent_save_error, Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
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

@Composable
private fun AutomationCard(
    automation: SavedAutomation,
    isRunning: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onRun: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
        insideMargin = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        onClick = onClick,
        onLongPress = onLongPress
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AutomationIcon(automation.icon, modifier = Modifier.size(32.dp))
                Text(text = automation.name, style = MiuixTheme.textStyles.body1)
            }
            GlassIconButton(
                onClick = onRun,
                size = 48.dp,
                shadow = null,
                // Keep taps on the button while running so they do not open the card's editor.
                modifier = Modifier.semantics {
                    role = Role.Button
                    if (isRunning) disabled()
                }
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Play.toImageVector(),
                    contentDescription = stringResource(R.string.run_named_automation, automation.name),
                    tint = if (isRunning) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun CreateAutomationDialog(
    show: Boolean,
    initialName: String? = null,
    initialIcon: String = "🤖",
    onDismissRequest: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    onDone: (name: String, icon: String) -> Unit
) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    
    val nameState = remember(show, initialName) { TextFieldState(initialName.orEmpty()) }
    var icon by remember(show, initialIcon) { mutableStateOf(initialIcon) }

    GlassBottomSheet(
        backdrop = LocalPageBackdrop.current,
        show = show,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        title = stringResource(if (initialName == null) R.string.create_automation else R.string.rename)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .navigationBarsPadding()
        ) {
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                // Big icon preview
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(48.dp))
                                .background(MiuixTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            AutomationIcon(icon, modifier = Modifier.size(46.dp))
                        }
                    }
                }

                item {
                    GlassTextField(
                        state = nameState,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                        label = stringResource(R.string.automation_name),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        onKeyboardAction = { focusManager.clearFocus() }
                    )
                }

                // Icon grid
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        SmallTitle(
                            text = stringResource(R.string.choose_icon),
                            modifier = Modifier.padding(bottom = 12.dp),
                            insideMargin = PaddingValues(0.dp)
                        )
                    }
                }
                
                item {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 5.dp)) {
                        val columns = (maxWidth / 56.dp).toInt().coerceIn(1, 5)
                        val selectedChoice = automationSymbolChoice(icon)
                        Column(Modifier.selectableGroup()) {
                            automationSymbolChoices.chunked(columns).forEach { rowChoices ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    rowChoices.forEach { choice ->
                                        val selected = selectedChoice == choice
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(4.dp)
                                                .aspectRatio(1f)
                                                .glassInlineControl(selected)
                                                .selectable(selected = selected, role = Role.RadioButton) {
                                                    icon = choice.storedValue
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AutomationIcon(
                                                choice.storedValue,
                                                modifier = Modifier.size(26.dp),
                                                contentDescription = stringResource(choice.label),
                                                tint = MiuixTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                    repeat(columns - rowChoices.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val defaultName = stringResource(R.string.new_automation)
            GlassActionButton(
                text = stringResource(R.string.done),
                onClick = {
                    val finalName = nameState.text.toString().ifBlank { defaultName }
                    onDone(finalName, icon)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
    }
}
