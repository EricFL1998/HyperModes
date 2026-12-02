package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassBackButton
import com.banana.hypermodes.ui.components.ModeIcon
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.banana.hypermodes.R
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.Mode
import com.banana.hypermodes.data.ModeStore
import com.banana.hypermodes.data.ModeTrigger
import com.banana.hypermodes.data.WallpaperSnapshotBridge
import com.banana.hypermodes.automation.AutomationBlock
import com.banana.hypermodes.automation.SavedAutomation
import com.banana.hypermodes.automation.AutomationStore
import com.banana.hypermodes.bridge.ModeControlBridge
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.utils.UpdateManager
import com.banana.hypermodes.utils.UpdateInfo
import com.banana.hypermodes.utils.RefreshRateManager
import com.banana.hypermodes.ui.components.UpdateDialog
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassFloatingActionButton
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Tasks
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun MainTabsScreen(
    modes: List<Mode>,
    initialPage: Int = 0,
    onPageChange: (Int) -> Unit = {},
    onBack: () -> Unit,
    onModeClick: (Mode) -> Unit,
    onCreateCustom: () -> Unit,
    onRestoreBuiltIn: (Mode) -> Unit,
    showEditDialog: Boolean,
    modeToEdit: Mode?,
    isCreatingNewMode: Boolean,
    onDismissEdit: () -> Unit,
    onDoneEdit: (Mode) -> Boolean,
    automationRefreshTrigger: Int = 0,
    onCreateAutomation: (name: String, icon: String) -> Boolean = { _, _ -> true },
    onEditAutomation: (com.banana.hypermodes.automation.SavedAutomation) -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    var showCreateDialog by remember { mutableStateOf(false) }
    var showCreateAutomationDialog by remember { mutableStateOf(false) }

    val modesLabel = stringResource(R.string.modes)
    val automationsLabel = stringResource(R.string.automations)
    val tabs = remember(modesLabel, automationsLabel) {
        listOf(
            GlassNavigationItem(
                icon = MiuixIcons.Symbol.Tune.toImageVector(),
                contentDescription = modesLabel
            ),
            GlassNavigationItem(
                icon = MiuixIcons.Symbol.Tasks.toImageVector(),
                contentDescription = automationsLabel
            )
        )
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size })
    val backdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    // When returning from a detail screen (e.g. automation editor), rememberPagerState
    // restores the saved page instead of honoring the new initialPage. Force the pager
    // to the requested tab so back navigation lands on the correct tab.
    LaunchedEffect(initialPage) {
        if (pagerState.currentPage != initialPage) {
            pagerState.scrollToPage(initialPage)
        }
    }

    // Keep the restored tab in sync with both swipes and navigation taps.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .collect { page -> onPageChange(page) }
    }

    Scaffold(
        modifier = Modifier.layerBackdrop(pageBackdrop),
        bottomBar = {
            GlassNavigationBar(
                items = tabs,
                selectedIndex = pagerState.currentPage,
                onSelect = { index ->
                    coroutineScope.launch { pagerState.animateScrollToPage(index) }
                },
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                trailingAction = {
                    val isModesPage = pagerState.currentPage == 0
                    GlassIconButton(
                        onClick = {
                            if (isModesPage) {
                                if (DefaultModes.get().any { builtIn -> modes.none { it.id == builtIn.id } }) {
                                    showCreateDialog = true
                                } else {
                                    onCreateCustom()
                                }
                            } else {
                                showCreateAutomationDialog = true
                            }
                        },
                        backdrop = backdrop,
                        size = GlassNavigationBarDefaults.Height
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Add.toImageVector(),
                            contentDescription = stringResource(
                                if (isModesPage) R.string.create_mode else R.string.create_automation
                            )
                        )
                    }
                }
            )
        }
    ) { padding ->
        val bottomBarPadding = padding.calculateBottomPadding()
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().layerBackdrop(backdrop)
        ) { page ->
            when (page) {
                0 -> ModesListScreenContent(
                    modes = modes,
                    onBack = onBack,
                    onModeClick = onModeClick,
                    onCreateCustom = onCreateCustom,
                    onRestoreBuiltIn = onRestoreBuiltIn,
                    showEditDialog = showEditDialog,
                    modeToEdit = modeToEdit,
                    isCreatingNewMode = isCreatingNewMode,
                    onDismissEdit = onDismissEdit,
                    onDoneEdit = onDoneEdit,
                    showFab = false,
                    showCreateDialog = false,
                    bottomBarPadding = bottomBarPadding
                )
                1 -> AutomationsScreen(
                    onBack = onBack,
                    bottomBarPadding = bottomBarPadding,
                    refreshTrigger = automationRefreshTrigger,
                    onEditAutomation = onEditAutomation
                )
            }
        }

        CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
            CreateAutomationDialog(
                show = showCreateAutomationDialog,
                onDismissRequest = { showCreateAutomationDialog = false },
                onDone = { name, icon ->
                    if (onCreateAutomation(name, icon)) showCreateAutomationDialog = false
                }
            )
            CreateModeDialog(
                show = showCreateDialog,
                deletedBuiltIns = DefaultModes.get()
                    .filter { builtIn -> modes.none { it.id == builtIn.id } },
                onDismiss = { showCreateDialog = false },
                onCreateCustom = {
                    showCreateDialog = false
                    onCreateCustom()
                },
                onRestoreBuiltIn = { builtIn ->
                    showCreateDialog = false
                    onRestoreBuiltIn(builtIn)
                }
            )

            // EditModeDialog at the top level
            modeToEdit?.let { mode ->
                EditModeDialog(
                    show = showEditDialog,
                    mode = mode,
                    isNew = isCreatingNewMode,
                    onDismissRequest = onDismissEdit,
                    onDone = onDoneEdit
                )
            }
        }
    }
}

@Composable
fun ModesListScreen(
    modes: List<Mode>,
    onBack: () -> Unit,
    onModeClick: (Mode) -> Unit,
    onCreateCustom: () -> Unit,
    onRestoreBuiltIn: (Mode) -> Unit,
    showEditDialog: Boolean,
    modeToEdit: Mode?,
    isCreatingNewMode: Boolean,
    onDismissEdit: () -> Unit,
    onDoneEdit: (Mode) -> Boolean,
) {
    ModesListScreenContent(
        modes = modes,
        onBack = onBack,
        onModeClick = onModeClick,
        onCreateCustom = onCreateCustom,
        onRestoreBuiltIn = onRestoreBuiltIn,
        showEditDialog = showEditDialog,
        modeToEdit = modeToEdit,
        isCreatingNewMode = isCreatingNewMode,
        onDismissEdit = onDismissEdit,
        onDoneEdit = onDoneEdit
    )
}

@Composable
fun ModesListScreenContent(
    modes: List<Mode>,
    onBack: () -> Unit,
    onModeClick: (Mode) -> Unit,
    onCreateCustom: () -> Unit,
    onRestoreBuiltIn: (Mode) -> Unit,
    showEditDialog: Boolean,
    modeToEdit: Mode?,
    isCreatingNewMode: Boolean,
    onDismissEdit: () -> Unit,
    onDoneEdit: (Mode) -> Boolean,
    showFab: Boolean = true,
    showCreateDialog: Boolean = true,
    bottomBarPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    var showCreateDialogLocal by remember { mutableStateOf(false) }
    
    // Long press delete state
    var menuMode by remember { mutableStateOf<Mode?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // Ask the hook for the real schedule whenever this screen is shown.
    LaunchedEffect(Unit) {
        context.sendBroadcast(android.content.Intent(Protocol.ACTION_QUERY_SCHEDULE).apply {
            setPackage(Protocol.TARGET_PACKAGE)
        })
    }

    // Live schedule from DeskClock (null until the hook replies)
    val liveSchedule = DeskClockState.schedule

    val listPrefs = remember { context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }
    val drivingSetUp = listPrefs.getBoolean(KEY_DRIVING_SETUP, false)

    // Exact-alarm nudge: without it, scheduled modes may fire late.
    val alarmManager = remember {
        context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
    }
    val exactAlarmsMissing = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms() &&
            modes.any {
                (it.settings.schedule?.enabled == true && it.id != "bedtime") ||
                        it.settings.triggerGroups.any { group ->
                            when (group) {
                                is com.banana.hypermodes.data.ModeTriggerGroup.Single ->
                                    group.trigger is ModeTrigger.Time
                                is com.banana.hypermodes.data.ModeTriggerGroup.Compound ->
                                    group.triggers.any { trigger -> trigger is ModeTrigger.Time }
                            }
                        }
            }

    // Format like "23:00" (24-hour)
    fun formatTime(hour: Int, minute: Int): String = "%02d:%02d".format(hour, minute)

    val scrollBehavior = MiuixScrollBehavior()

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.modes),
                scrollBehavior = scrollBehavior,
                navigationIcon = { GlassBackButton(onClick = onBack) }
            )
        },
        floatingActionButton = if (showFab) {
            {
                GlassFloatingActionButton(
                    backdrop = LocalPageBackdrop.current,
                    onClick = {
                        val deleted = DefaultModes.get()
                            .filter { builtIn -> modes.none { it.id == builtIn.id } }
                        if (deleted.isNotEmpty()) {
                            showCreateDialogLocal = true
                        } else {
                            onCreateCustom()
                        }
                    }
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Add.toImageVector(),
                        contentDescription = stringResource(R.string.create_mode),
                        tint = MiuixTheme.colorScheme.onPrimary
                    )
                }
            }
        } else {
            { }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = maxOf(bottomBarPadding, padding.calculateBottomPadding()) +
                    if (showFab) 72.dp else 12.dp
            )
        ) {
            // Description text
            item {
                Text(
                    text = stringResource(R.string.welcome_desc),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 18.dp)
                )
            }

            if (exactAlarmsMissing) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.exact_alarm_title),
                                style = MiuixTheme.textStyles.body1
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.exact_alarm_desc),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                text = stringResource(R.string.grant_permission),
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = {
                                    context.startActivity(
                                        Intent(
                                            android.provider.Settings
                                                .ACTION_REQUEST_SCHEDULE_EXACT_ALARM
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Top spacer for breathing room before first card
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Mode items
            items(modes.size) { index ->
                val mode = modes[index]
                ModeItem(
                    icon = mode.icon,
                    title = localizedModeName(mode),
                    subtitle = run {
                        // Official status-first summaries. Bedtime follows the
                        // Clock wake alarm: alarm on -> show the schedule time.
                        val schedule = if (mode.id == "bedtime") {
                            liveSchedule ?: mode.settings.schedule
                        } else {
                            mode.settings.schedule
                        }
                        // "每天 09:30 - 17:00" style schedule text.
                        @Composable
                        fun schedText(s: com.banana.hypermodes.data.ModeSchedule) =
                            repeatSummary(s.repeatDays) + " " +
                                    formatTime(s.startHour, s.startMinute) + " - " +
                                    formatTime(s.endHour, s.endMinute)
                        when {
                            mode.id == "driving" && !drivingSetUp ->
                                stringResource(R.string.not_set_up)
                            mode.enabled ->
                                // 进行中: "已启用 · 每天 09:30 - 17:00"
                                if (mode.id != "dnd" && mode.id != "driving" &&
                                    schedule?.enabled == true
                                ) {
                                    stringResource(R.string.mode_on) + " · " + schedText(schedule)
                                } else {
                                    stringResource(R.string.mode_on)
                                }
                            mode.id == "dnd" -> stringResource(R.string.mode_off)
                            mode.id == "driving" -> if (mode.settings.drivingAutoDetect) {
                                stringResource(R.string.mode_driving_desc)
                            } else {
                                stringResource(R.string.mode_off)
                            }
                            schedule?.enabled == true -> schedText(schedule)
                            else -> stringResource(R.string.mode_off)
                        }
                    },
                    onClick = {
                        // Inject the live schedule into the bedtime mode so the
                        // detail screen opens with the real Clock times.
                        val modeToOpen = if (mode.id == "bedtime" && liveSchedule != null) {
                            mode.copy(settings = mode.settings.copy(schedule = liveSchedule))
                        } else mode
                        onModeClick(modeToOpen)
                    },
                    onLongPress = {
                        menuMode = mode
                        showDeleteConfirm = true
                    },
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp)
                )
            }


        }

        // 创建模式 dialog: 自定义 + individually listed built-ins that were deleted.
        // Must live INSIDE the Scaffold content — OverlayDialog renders via
        // LocalDialogStates, which only the Scaffold provides.
        // Only show if showCreateDialog is true (for standalone ModesListScreen)
        if (showCreateDialog) {
            CreateModeDialog(
                show = showCreateDialogLocal,
                deletedBuiltIns = DefaultModes.get()
                    .filter { builtIn -> modes.none { it.id == builtIn.id } },
                onDismiss = { showCreateDialogLocal = false },
                onCreateCustom = {
                    showCreateDialogLocal = false
                    onCreateCustom()
                },
                onRestoreBuiltIn = { builtIn ->
                    showCreateDialogLocal = false
                    onRestoreBuiltIn(builtIn)
                }
            )
        }

        // 修改/创建模式 dialog - only show if showCreateDialog is true
        if (showCreateDialog) {
            modeToEdit?.let { mode ->
                EditModeDialog(
                    show = showEditDialog,
                    mode = mode,
                    isNew = isCreatingNewMode,
                    onDismissRequest = onDismissEdit,
                    onDone = onDoneEdit
                )
            }
        }
        
        // Delete confirmation dialog for modes
        menuMode?.let { mode ->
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
                        text = stringResource(R.string.delete_mode_title),
                        style = MiuixTheme.textStyles.title3,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                    )
                    Text(
                        text = stringResource(
                            R.string.delete_mode_confirm,
                            when (mode.id) {
                                "dnd" -> stringResource(R.string.mode_dnd)
                                "bedtime" -> stringResource(R.string.mode_bedtime)
                                "driving" -> stringResource(R.string.mode_driving)
                                else -> mode.name
                            }
                        ),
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
                        TextButton(
                            text = stringResource(R.string.delete),
                            onClick = {
                                showDeleteConfirm = false
                                // Delete mode by filtering it out (not calling onDoneEdit)
                                // This will be handled in the parent by not including it in the list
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

@Composable
fun ModeItem(
    icon: String,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    onLongPress: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp),
        insideMargin = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        onClick = onClick,
        onLongPress = onLongPress
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(text = title, style = MiuixTheme.textStyles.title3)
                if (subtitle != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            ModeIcon(icon, modifier = Modifier.size(36.dp))
        }
    }
}
