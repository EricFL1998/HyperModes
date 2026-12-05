package com.banana.intentcatcher

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Annotation
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Merge
import top.yukonga.miuix.kmp.icon.symbol.Scan
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.utils.overScrollVertical

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = ViewModelProvider(this)[CatcherState::class.java]
        setContent {
            val darkMode = isSystemInDarkTheme()
            SideEffect {
                val style = SystemBarStyle.auto(0, 0) { darkMode }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            }
            MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.System) }) {
                CatcherScreen(state)
            }
        }
    }
}

internal data class CaptureRecord(val id: Long, val intent: CapturedIntent)
private enum class Panel { Apps, RawLogs, Export, Merge, Clear }

internal class CatcherState : ViewModel() {
    var hasRoot by mutableStateOf<Boolean?>(null)
        private set
    var apps by mutableStateOf<List<AppInfo>?>(null)
        private set
    var target by mutableStateOf<AppInfo?>(null)
        private set
    private var session by mutableStateOf<CaptureSession?>(null)
    val capturing: Boolean get() = session != null
    val records = mutableStateListOf<CaptureRecord>()
    val rawLogs = mutableStateListOf<String>()
    var notice by mutableStateOf<Int?>(null)
        private set
    var mergeFiles by mutableStateOf(emptyList<Uri>())
    var writing by mutableStateOf(false)
        private set
    var saveRequest by mutableStateOf<String?>(null)
        private set
    private var pendingDocument: String? = null
    private var nextRecordId = 0L
    private var initialized = false

    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        checkRoot()
        val appContext = context.applicationContext
        viewModelScope.launch {
            apps = withContext(Dispatchers.IO) { loadInstalledApps(appContext) }
        }
    }

    fun checkRoot() {
        hasRoot = null
        viewModelScope.launch { hasRoot = checkRootAccess() }
    }

    fun selectApp(app: AppInfo) {
        if (app == target) return
        stopCapture()
        target = app
        clear()
    }

    fun toggleCapture() {
        if (capturing) {
            stopCapture()
            return
        }
        val app = target ?: return
        if (hasRoot != true) return
        clear()
        val active = CaptureSession()
        session = active
        viewModelScope.launch {
            try {
                active.run(
                    packageName = app.packageName,
                    onRawLog = { line ->
                        if (rawLogs.size >= 100) rawLogs.removeAt(0)
                        rawLogs.add(line)
                    },
                    onIntent = { item ->
                        if (records.size >= 500) records.removeAt(0)
                        records.add(CaptureRecord(nextRecordId++, item))
                    }
                )
                if (session === active) notice = R.string.capture_failed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (session === active) notice = R.string.capture_failed
            } finally {
                if (session === active) session = null
            }
        }
    }

    private fun stopCapture() {
        val active = session
        session = null
        active?.stop()
    }

    fun clear() {
        records.clear()
        rawLogs.clear()
        notice = null
    }

    fun dismissNotice() {
        notice = null
    }

    fun prepareExport(fileName: String, actionName: String) {
        val app = target ?: return
        val actions = records.map { it.intent.action.trim() }.filter(String::isNotEmpty).distinct()
        if (actions.isEmpty()) {
            notice = R.string.export_empty
            return
        }
        try {
            pendingDocument = createExportDocument(app.label, app.packageName, actionName, actions)
            saveRequest = jsonName(fileName)
        } catch (_: IllegalArgumentException) {
            notice = R.string.export_invalid
        }
    }

    fun prepareMerge(context: Context, fileName: String) {
        if (writing) return
        writing = true
        val files = mergeFiles
        val appContext = context.applicationContext
        viewModelScope.launch {
            try {
                pendingDocument = withContext(Dispatchers.IO) { mergeIntentDocuments(appContext, files) }
                saveRequest = jsonName(fileName)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice = R.string.prepare_failed
            } finally {
                writing = false
            }
        }
    }

    fun saveRequestHandled() {
        saveRequest = null
    }

    fun finishSave(context: Context, destination: Uri?) {
        val document = pendingDocument
        pendingDocument = null
        if (destination == null || document == null) return
        writing = true
        val appContext = context.applicationContext
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { writeIntentDocument(appContext, destination, document) }
                notice = R.string.saved
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice = R.string.save_failed
            } finally {
                writing = false
            }
        }
    }

    override fun onCleared() {
        stopCapture()
    }
}

@Composable
private fun CatcherScreen(state: CatcherState) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val contentBackdrop = rememberLayerBackdrop(backgroundColor = scheme.surface)
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var selectedRecord by remember { mutableStateOf<CaptureRecord?>(null) }
    val search = rememberTextFieldState()
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        state.finishSave(context, it)
    }
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        state.mergeFiles = files.distinct()
        if (state.mergeFiles.isNotEmpty()) panel = Panel.Merge
    }
    LaunchedEffect(Unit) { state.initialize(context) }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            state.dismissNotice()
        }
    }
    LaunchedEffect(state.saveRequest) {
        state.saveRequest?.let { name ->
            state.saveRequestHandled()
            panel = null
            saveFile.launch(name)
        }
    }
    val query = search.text.toString().trim()
    val filteredRecords by remember(state) {
        derivedStateOf {
            val value = search.text.toString().trim()
            state.records.asReversed().filter { record ->
                value.isBlank() || listOf(record.intent.action, record.intent.component, record.intent.data)
                    .any { it.contains(value, ignoreCase = true) }
            }
        }
    }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = stringResource(R.string.app_name),
                backdrop = contentBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
                actions = {
                    ToolbarButton(MiuixIcons.Symbol.Merge, R.string.merge) {
                        if (!state.writing) openFiles.launch(arrayOf("application/json", "text/plain"))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize()
                .layerBackdrop(contentBackdrop)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .overScrollVertical(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Card(insideMargin = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(
                                    when (state.hasRoot) {
                                        true -> R.string.root_ready
                                        false -> R.string.root_denied
                                        null -> R.string.check_root
                                    }
                                ),
                                modifier = Modifier.weight(1f),
                                style = MiuixTheme.textStyles.body2,
                                color = if (state.hasRoot == false) scheme.error else scheme.onSurfaceVariantSummary
                            )
                            if (state.hasRoot == false) {
                                GlassLabelButton(R.string.retry, onClick = state::checkRoot)
                            }
                        }
                        if (state.hasRoot == false) {
                            Text(stringResource(R.string.root_hint), style = MiuixTheme.textStyles.body2)
                        }
                        Column {
                            Text(stringResource(R.string.target), style = MiuixTheme.textStyles.body2, color = scheme.onSurfaceVariantSummary)
                            state.target?.let { app ->
                                Text(app.label, style = MiuixTheme.textStyles.title3)
                                Text(app.packageName, style = MiuixTheme.textStyles.body2, color = scheme.onSurfaceVariantSummary)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassLabelButton(
                                label = R.string.choose_app,
                                onClick = { panel = Panel.Apps },
                                enabled = !state.capturing,
                                modifier = Modifier.weight(1f)
                            )
                            GlassLabelButton(
                                label = if (state.capturing) R.string.stop_capture else R.string.start_capture,
                                onClick = state::toggleCapture,
                                enabled = state.hasRoot == true && state.target != null,
                                destructive = state.capturing,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (state.capturing) {
                            Text(
                                stringResource(R.string.capturing_app, state.target?.label.orEmpty()),
                                style = MiuixTheme.textStyles.body2
                            )
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.capture_history), style = MiuixTheme.textStyles.title3)
                        Text(stringResource(R.string.event_count, state.records.size), style = MiuixTheme.textStyles.footnote1,
                            color = scheme.onSurfaceVariantSummary)
                    }
                    if (state.rawLogs.isNotEmpty()) {
                        ToolbarButton(MiuixIcons.Symbol.Annotation, R.string.raw_logs) { panel = Panel.RawLogs }
                    }
                    if (state.records.isNotEmpty()) {
                        ToolbarButton(MiuixIcons.Symbol.Share, R.string.export) { panel = Panel.Export }
                    }
                    if (state.rawLogs.isNotEmpty() || state.records.isNotEmpty()) {
                        ToolbarButton(MiuixIcons.Symbol.Delete, R.string.clear) { panel = Panel.Clear }
                    }
                }
            }
            if (state.records.isNotEmpty() || query.isNotBlank()) {
                item { SearchField(search, R.string.search_intents) }
            }
            if (filteredRecords.isEmpty()) {
                item {
                    Card(insideMargin = PaddingValues(22.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Scan),
                                contentDescription = null,
                                modifier = Modifier.size(29.dp),
                                tint = scheme.onSurfaceVariantSummary
                            )
                            Text(stringResource(if (query.isBlank()) R.string.empty_title else R.string.no_matches),
                                style = MiuixTheme.textStyles.title3)
                            if (query.isBlank()) {
                                Text(
                                    stringResource(if (state.capturing) R.string.waiting_hint else R.string.empty_hint),
                                    style = MiuixTheme.textStyles.body2,
                                    color = scheme.onSurfaceVariantSummary
                                )
                            }
                        }
                    }
                }
            }
            items(filteredRecords, key = CaptureRecord::id) { record ->
                EventCard(record.intent) { selectedRecord = record }
            }
        }

        // Miuix registers overlays with the surrounding Scaffold.
        when (panel) {
            Panel.Apps -> AppPicker(
                backdrop = contentBackdrop, apps = state.apps,
                onDismiss = { panel = null },
                onSelect = { app -> state.selectApp(app); panel = null }
            )
            Panel.RawLogs -> Sheet(contentBackdrop, R.string.raw_logs, onDismiss = { panel = null }) {
                val lines = state.rawLogs.asReversed()
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(.65f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(lines) { line -> LogText(line) }
                }
            }
            Panel.Export -> FileSheet(
                backdrop = contentBackdrop,
                title = R.string.export,
                initialName = "intent-capture",
                needsActionName = true,
                busy = state.writing,
                onDismiss = { panel = null },
                onSave = state::prepareExport
            ) {
                Text(stringResource(R.string.export_hint), style = MiuixTheme.textStyles.body2)
            }
            Panel.Merge -> FileSheet(
                backdrop = contentBackdrop,
                title = R.string.merge,
                initialName = "merged-intents",
                needsActionName = false,
                busy = state.writing,
                canSave = state.mergeFiles.size >= 2,
                onDismiss = { panel = null },
                onSave = { name, _ ->
                    state.prepareMerge(context, name)
                }
            ) {
                Text(stringResource(R.string.merge_files_selected, state.mergeFiles.size))
                if (state.mergeFiles.size < 2) Text(stringResource(R.string.merge_need_two))
            }
            Panel.Clear -> GlassDialog(
                backdrop = contentBackdrop,
                title = stringResource(R.string.clear),
                show = true,
                onDismissRequest = { panel = null }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(R.string.clear_confirm))
                    DialogActions(onCancel = { panel = null }) { modifier ->
                        GlassLabelButton(R.string.clear, modifier = modifier, destructive = true, onClick = {
                            state.clear()
                            panel = null
                        })
                    }
                }
            }
            null -> Unit
        }
        selectedRecord?.let { record ->
            EventDetails(contentBackdrop, record.intent, onDismiss = { selectedRecord = null })
        }
    }
}

@Composable
private fun ToolbarButton(symbol: VariableSymbol, label: Int, onClick: () -> Unit) {
    GlassIconButton(onClick = onClick, shadow = null, size = 40.dp) {
        Icon(painter = rememberSymbolPainter(symbol), contentDescription = stringResource(label),
            modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun GlassLabelButton(
    label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false
) {
    GlassDialogButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        role = if (destructive) GlassDialogButtonRole.Destructive else GlassDialogButtonRole.Normal,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(stringResource(label), style = MiuixTheme.textStyles.button)
    }
}

@Composable
private fun SearchField(state: TextFieldState, label: Int) {
    val scheme = MiuixTheme.colorScheme
    GlassTextField(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        label = stringResource(label),
        useLabelAsPlaceholder = true,
        lineLimits = TextFieldLineLimits.SingleLine,
        colors = GlassTextFieldDefaults.textFieldColors(borderColor = scheme.onSurface.copy(alpha = .6f)),
        leadingIcon = {
            Icon(painter = rememberSymbolPainter(MiuixIcons.Symbol.Search), contentDescription = null,
                modifier = Modifier.size(22.dp))
        }
    )
}

@Composable
private fun AppPicker(backdrop: Backdrop, apps: List<AppInfo>?, onDismiss: () -> Unit, onSelect: (AppInfo) -> Unit) {
    val query = rememberTextFieldState()
    val searchText = query.text.toString().trim()
    val resultsState = rememberLazyListState()
    LaunchedEffect(searchText) { resultsState.requestScrollToItem(0) }
    val filtered = remember(apps, searchText) {
        if (searchText.isEmpty()) {
            apps
        } else {
            apps?.filter { app ->
                app.label.contains(searchText, ignoreCase = true) || app.packageName.contains(searchText, ignoreCase = true)
            }?.sortedBy { app ->
                !app.packageName.equals(searchText, ignoreCase = true)
            }
        }
    }
    Sheet(backdrop, R.string.choose_app, onDismiss) {
        SearchField(query, R.string.search_apps)
        if (filtered.isNullOrEmpty()) {
            Text(
                stringResource(if (filtered == null) R.string.loading_apps else R.string.no_apps),
                modifier = Modifier.padding(12.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(.66f),
                state = resultsState,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filtered, key = AppInfo::packageName) { app ->
                    Card(onClick = { onSelect(app) }, insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(app.label, style = MiuixTheme.textStyles.body1)
                            Text(app.packageName, style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Sheet(backdrop: Backdrop, title: Int, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    GlassBottomSheet(show = true, onDismissRequest = onDismiss, title = stringResource(title), backdrop = backdrop) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun FileSheet(
    backdrop: Backdrop,
    title: Int,
    initialName: String,
    needsActionName: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    canSave: Boolean = true,
    summary: @Composable () -> Unit
) {
    val filename = rememberTextFieldState(initialName)
    val actionName = rememberTextFieldState()
    Sheet(backdrop, title, onDismiss) {
        summary()
        GlassTextField(filename, modifier = Modifier.fillMaxWidth(), label = stringResource(R.string.file_name),
            lineLimits = TextFieldLineLimits.SingleLine)
        if (needsActionName) {
            GlassTextField(actionName, modifier = Modifier.fillMaxWidth(), label = stringResource(R.string.action_name),
                lineLimits = TextFieldLineLimits.SingleLine)
        }
        DialogActions(onCancel = onDismiss) { modifier ->
            GlassLabelButton(
                R.string.save,
                modifier = modifier,
                enabled = canSave && !busy && filename.text.isNotBlank() && (!needsActionName || actionName.text.isNotBlank()),
                onClick = { onSave(filename.text.toString().trim(), actionName.text.toString().trim()) }
            )
        }
    }
}

@Composable
private fun DialogActions(onCancel: () -> Unit, action: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassLabelButton(R.string.cancel, modifier = Modifier.weight(1f), onClick = onCancel)
        action(Modifier.weight(1f))
    }
}

@Composable
private fun EventCard(item: CapturedIntent, onClick: () -> Unit) {
    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    Card(onClick = onClick, insideMargin = PaddingValues(14.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(methodLabel(item.method)), modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.footnote1)
                Text(timeFormat.format(Date(item.timestamp)), style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            val title = item.action.ifBlank { item.component }
            if (title.isNotBlank()) Text(title, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.action.isNotBlank() && item.component.isNotBlank()) {
                Text(item.component, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
private fun EventDetails(backdrop: Backdrop, item: CapturedIntent, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val rawLogLabel = stringResource(R.string.raw_logs)
    Sheet(backdrop, R.string.details, onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.62f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Text(stringResource(methodLabel(item.method)), style = MiuixTheme.textStyles.title3) }
            val fields = listOf(
                R.string.field_action to item.action, R.string.field_component to item.component,
                R.string.field_data to item.data, R.string.field_extras to item.extras,
                R.string.field_score to item.score.toString()
            )
            items(fields.filter { it.second.isNotBlank() }) { (label, value) ->
                Column {
                    Text(stringResource(label), style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Text(value, style = MiuixTheme.textStyles.body1)
                }
            }
            item {
                Text(stringResource(R.string.raw_logs), style = MiuixTheme.textStyles.title3)
                LogText(item.rawLog)
            }
        }
        GlassLabelButton(R.string.copy_log, modifier = Modifier.fillMaxWidth(), onClick = {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(rawLogLabel, item.rawLog))
            Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
        })
    }
}

@Composable
private fun LogText(text: String) {
    Card(insideMargin = PaddingValues(10.dp)) {
        Text(text, modifier = Modifier.fillMaxWidth(), style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace))
    }
}

private fun methodLabel(method: String): Int = when (method) {
    "START_ACTIVITY" -> R.string.method_activity
    "START_SERVICE" -> R.string.method_service
    "BROADCAST" -> R.string.method_broadcast
    "BIND_SERVICE" -> R.string.method_bind
    else -> R.string.method_other
}

private fun jsonName(name: String): String = if (name.endsWith(".json", ignoreCase = true)) name else "$name.json"
