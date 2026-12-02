package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassOverflowButton
import com.banana.hypermodes.ui.components.GlassOverflowMenu
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import com.banana.hypermodes.ui.components.ModeIcon
import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import android.bluetooth.BluetoothManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import android.graphics.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.*
import com.banana.hypermodes.bridge.ModeControlBridge
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.ui.components.TimePickerDialog
import com.banana.hypermodes.ui.components.TriggerSelectionDialog
import com.banana.hypermodes.ui.components.TriggerTypeSelectionDialog
import com.banana.hypermodes.ui.components.CompoundTriggerEditDialog
import com.banana.hypermodes.ui.components.TriggerGroupCard
import com.banana.hypermodes.ui.components.BatteryTriggerPickerDialog
import com.banana.hypermodes.ui.components.HolidayTriggerPickerDialog
import com.banana.hypermodes.ui.components.NfcTriggerPickerDialog
import com.banana.hypermodes.ui.components.WallpaperOverviewCard
import com.banana.hypermodes.ui.components.OfficialTemplatePreview
import java.io.File
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 锁屏子项是否被用户实际修改（JSON 或壁纸图任一变化）。 */
private fun lockItemChanged(before: WallpaperSet?, now: WallpaperSet?): Boolean {
    val a = before?.lock ?: return false
    val b = now?.lock ?: return true
    // 语义比较：系统可能对保存的 JSON 做字段重排/补默认值，字符串不同不代表
    // 用户改了样式；比较关键样式字段（templateId/颜色/信息行等）判断真实变化。
    if (!sameLockscreenJson(a.lockStyleJson, b.lockStyleJson)) return true
    if ((a.effectType ?: 0) != (b.effectType ?: 0)) return true
    return !sameImageFile(a.imagePath, b.imagePath)
}

/** 两个锁屏 JSON 是否表达同一样式（比较关键字段，忽略键顺序/补默认值）。 */
internal fun sameLockscreenJson(j1: String?, j2: String?): Boolean {
    if (j1 == null || j2 == null) return j1 == j2
    if (j1 == j2) return true
    return runCatching {
        val o1 = OfficialTemplatePreview.lockscreenInfo(j1)
        val o2 = OfficialTemplatePreview.lockscreenInfo(j2)
        // Reuse the renderer's model so geometry and newly supported clock fields
        // invalidate the preview together. Live weather/health content is incidental.
        val clock1 = OfficialTemplatePreview.parseClockBeanFields(o1.toString())
            ?.copy(presetWeatherJson = null, presetHealthJson = null)
        val clock2 = OfficialTemplatePreview.parseClockBeanFields(o2.toString())
            ?.copy(presetWeatherJson = null, presetHealthJson = null)
        clock1 == clock2 &&
            sameSubFields(o1, o2, "doodle", DOODLE_FIELDS) &&
            sameSubFields(o1, o2, "smartFrame", SMART_FRAME_FIELDS) &&
            sameSubFields(o1, o2, "wallpaperInfo", WALLPAPER_INFO_FIELDS)
    }.getOrDefault(j1 == j2)
}

/** 比较两个 JSON 的某个子对象在给定关键字段上是否一致（忽略键顺序，容忍新增/补默认字段）。 */
private fun sameSubFields(
    o1: org.json.JSONObject,
    o2: org.json.JSONObject,
    sub: String,
    fields: List<String>
): Boolean {
    val s1 = o1.optJSONObject(sub)
    val s2 = o2.optJSONObject(sub)
    if (s1 == null || s2 == null) return s1 == null && s2 == null
    return fields.all { key -> optEquals(s1.opt(key), s2.opt(key)) }
}

/** 将 JSONObject.NULL 归一化为 null 后比较。 */
private fun optEquals(a: Any?, b: Any?): Boolean {
    val na = if (a === org.json.JSONObject.NULL) null else a
    val nb = if (b === org.json.JSONObject.NULL) null else b
    return na == nb
}

private val DOODLE_FIELDS = listOf("solidColor", "ribbonColor1", "ribbonColor2", "isAutoSolidColor")

private val SMART_FRAME_FIELDS = listOf("solidColor", "isAutoSolidColor", "shape")

private val WALLPAPER_INFO_FIELDS = listOf("supportSubject", "magicType", "largeScreenHierarchyEnable")

/**
 * 合并编辑后的快照与模式已有配置：快照缺失的字段（如系统锁屏无独立源图时
 * imagePath 为 null）保留原值，避免把已保存的壁纸路径覆盖成 null，
 * 导致预览全部丢失。快照有值的字段以快照为准。
 */
private fun mergeSnapshotItem(snap: WallpaperItem?, prev: WallpaperItem?): WallpaperItem? {
    if (snap == null) return prev
    if (prev == null) return snap
    return snap.copy(
        imagePath = snap.imagePath ?: prev.imagePath,
        sysImagePath = snap.sysImagePath ?: prev.sysImagePath,
        subjectMaskPath = snap.subjectMaskPath ?: prev.subjectMaskPath,
        sysSubjectMaskPath = snap.sysSubjectMaskPath ?: prev.sysSubjectMaskPath
    )
}

/** 桌面子项是否被用户实际修改（壁纸图变化）。 */
private fun desktopItemChanged(before: WallpaperSet?, now: WallpaperSet?): Boolean {
    val a = before?.desktop ?: return false
    val b = now?.desktop ?: return true
    return !sameImageFile(a.imagePath, b.imagePath)
}

private fun sameImageFile(p1: String?, p2: String?): Boolean {
    if (p1 == null || p2 == null) return p1 == p2
    val f1 = File(p1)
    val f2 = File(p2)
    if (!f1.exists() || !f2.exists()) return false
    // 快速路径：字节完全一致
    if (runCatching { f1.readBytes().contentEquals(f2.readBytes()) }.getOrDefault(false)) {
        return true
    }
    // 容差路径：解码缩小后逐像素比较，容忍 JPEG 重压缩导致的字节差异
    // （预置保存的样式到系统后再捕获，图片内容相同但字节必然不同）。
    return runCatching {
        val b1 = decodeSampled(f1, 48)
        val b2 = decodeSampled(f2, 48)
        if (b1 == null || b2 == null) return@runCatching false
        if (b1.width != b2.width || b1.height != b2.height) return@runCatching false
        var diff = 0L
        var total = 0
        for (y in 0 until b1.height) {
            for (x in 0 until b1.width) {
                val c1 = b1.getPixel(x, y)
                val c2 = b2.getPixel(x, y)
                diff += Math.abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
                diff += Math.abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
                diff += Math.abs((c1 and 0xFF) - (c2 and 0xFF))
                total++
            }
        }
        // 平均每通道差 < 8/255 ≈ 3%，容错 JPEG 重压缩，区分真正的换图
        diff < total * 3L * 8L
    }.getOrDefault(false)
}

/** 按最大边长采样解码（缩小到 ~48px，像素级比较前先降采样）。 */
private fun decodeSampled(file: File, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample }
    )
}

@Composable
internal fun ModeDetailScreen(
    mode: Mode,
    onBack: () -> Unit,
    onOpenDisplayOptions: (Mode) -> Unit,
    onOpenRepeat: (Mode) -> Unit,
    onOpenApps: (Mode) -> Unit,
    onOpenPausedApps: (Mode) -> Unit,
    onOpenAppTriggerPicker: (Mode) -> Unit,
    onOpenWifiTriggerPicker: (Mode) -> Unit,
    onOpenBluetoothTriggerPicker: (Mode) -> Unit,
    onOpenLocationTriggerPicker: (Mode) -> Unit,
    onOpenIntentTriggerPicker: (Mode) -> Unit,
    onOpenDrivingBluetoothPicker: (Mode) -> Unit,
    onOpenDeviceControl: (Mode) -> Unit,
    onOpenDrivingDetect: (Mode) -> Unit,
    /** caller: "lock" 或 "desktop"，用于进入对应的自定义界面。 */
    onOpenWallpaper: (Mode, String) -> Boolean,
    onRename: (Mode) -> Unit,
    onDelete: (Mode) -> Unit,
    onSave: (Mode) -> Boolean,
    showEditDialog: Boolean,
    modeToEdit: Mode?,
    isCreatingNewMode: Boolean,
    onDismissEdit: () -> Unit,
    compoundTriggerDraft: CompoundTriggerDraft?,
    onCompoundTriggerDraftChange: (CompoundTriggerDraft?) -> Unit,
    showCompoundTriggerDialog: Boolean,
    onShowCompoundTriggerDialogChange: (Boolean) -> Unit,
    onDoneEdit: (Mode) -> Boolean
) {
    BackHandler(onBack = onBack)
    var editedMode by remember(mode.id) { mutableStateOf(mode) }
    val context = LocalContext.current
    LaunchedEffect(mode) {
        val bedtimeSchedule = DeskClockState.schedule.takeIf { mode.id == "bedtime" }
        editedMode = if (bedtimeSchedule != null) {
            mode.copy(settings = mode.settings.copy(schedule = bedtimeSchedule))
        } else {
            mode
        }
    }
    fun saveModeChange(updated: Mode): Boolean {
        if (!onSave(updated)) return false
        editedMode = updated
        return true
    }

    // Resolve bonded-device names for display; falls back to the raw MAC when
    // unpaired or BLUETOOTH_CONNECT is denied.
    val deviceNames = remember(editedMode.settings.drivingTargetDevices) {
        val names = mutableMapOf<String, String>()
        try {
            val manager = context.getSystemService(BluetoothManager::class.java)
            manager?.adapter?.bondedDevices?.forEach { device ->
                device.name?.let { names[device.address] = it }
            }
        } catch (_: SecurityException) {
            // Permission denied: labels fall back to MAC addresses
        }
        names
    }
    var showContactDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    val overflowAnchor = rememberGlassPopupAnchor()
    var showReminderDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val wallpaperRecovery = remember(context) { WallpaperEditRecovery.get(context) }
    var systemWallpaper by remember(mode.id) { mutableStateOf<WallpaperSet?>(null) }
    var beforeWallpaper by remember(mode.id) { mutableStateOf<WallpaperSet?>(null) }
    var wallpaperEditId by remember(mode.id) { mutableStateOf<String?>(null) }
    var pendingWallpaperCapture by remember(mode.id) { mutableStateOf(false) }
    var wallpaperRefreshTick by remember(mode.id) { mutableIntStateOf(0) }
    var isPreparingWallpaper by remember(mode.id) { mutableStateOf(false) }
    var isPagePresent by remember(mode.id) { mutableStateOf(true) }

    fun refreshWallpaperPreview() {
        if (wallpaperRecovery.hasPending()) return
        WallpaperSnapshotBridge.captureCurrent(context) { snapshot ->
            if (isPagePresent && snapshot != null && !wallpaperRecovery.hasPending()) {
                systemWallpaper = snapshot
                wallpaperRefreshTick++
            }
        }
    }

    fun showWallpaperRecoveryError() {
        Toast.makeText(context, R.string.wallpaper_recovery_error, Toast.LENGTH_SHORT).show()
    }

    fun recoverWallpaper(onRecovered: () -> Unit) {
        val started = wallpaperRecovery.recover(
            restore = { id, done -> WallpaperSnapshotBridge.restoreEdit(context, id, done) }
        ) { restored ->
            isPreparingWallpaper = false
            if (isPagePresent) {
                if (restored) onRecovered() else showWallpaperRecoveryError()
            }
        }
        if (!started) isPreparingWallpaper = false
    }

    fun finishWallpaperEdit(id: String, keepChanges: Boolean) {
        if (!wallpaperRecovery.owns(id)) return
        wallpaperEditId = null
        beforeWallpaper = null
        if (keepChanges) {
            val committed = wallpaperRecovery.keepChanges(id)
            isPreparingWallpaper = false
            if (committed) refreshWallpaperPreview() else showWallpaperRecoveryError()
        } else {
            wallpaperRecovery.release(id)
            recoverWallpaper(::refreshWallpaperPreview)
        }
    }

    fun captureAndOpenWallpaperEditor(caller: String, which: Int) {
        isPreparingWallpaper = true
        WallpaperSnapshotBridge.captureForEdit(context) { capture ->
            val baseline = capture?.preview
            if (!isPagePresent || capture == null || baseline?.lock == null ||
                baseline.desktop == null || !wallpaperRecovery.begin(capture.id)
            ) {
                isPreparingWallpaper = false
                if (isPagePresent) {
                    Toast.makeText(context, R.string.wallpaper_edit_error, Toast.LENGTH_SHORT).show()
                }
                return@captureForEdit
            }

            wallpaperEditId = capture.id
            val configured = editedMode.settings.wallpaper
            val staged = WallpaperSet(
                lock = configured?.lock?.takeIf {
                    !it.lockStyleJson.isNullOrEmpty() || !it.imagePath.isNullOrEmpty() ||
                        !it.sysImagePath.isNullOrEmpty()
                } ?: baseline.lock,
                desktop = configured?.desktop?.takeIf {
                    !it.imagePath.isNullOrEmpty() || !it.sysImagePath.isNullOrEmpty()
                } ?: baseline.desktop
            )
            beforeWallpaper = staged
            WallpaperSnapshotBridge.prepareEditSet(context, staged, which, editId = capture.id) { prepared ->
                if (!wallpaperRecovery.owns(capture.id)) return@prepareEditSet
                if (prepared && isPagePresent && onOpenWallpaper(editedMode, caller)) {
                    pendingWallpaperCapture = true
                    isPreparingWallpaper = false
                } else {
                    if (isPagePresent) {
                        Toast.makeText(context, R.string.wallpaper_edit_error, Toast.LENGTH_SHORT).show()
                    }
                    finishWallpaperEdit(capture.id, keepChanges = false)
                }
            }
        }
    }

    fun startWallpaperEdit(caller: String, which: Int) {
        if (isPreparingWallpaper || pendingWallpaperCapture) return
        if (wallpaperRecovery.hasPending()) {
            isPreparingWallpaper = true
            recoverWallpaper { captureAndOpenWallpaperEditor(caller, which) }
        } else {
            captureAndOpenWallpaperEditor(caller, which)
        }
    }

    LaunchedEffect(mode.id) {
        systemWallpaper = WallpaperSnapshotBridge.readCachedCurrent(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mode.id) {
        isPagePresent = true
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            val editId = wallpaperEditId
            if (!pendingWallpaperCapture || editId == null || !wallpaperRecovery.owns(editId)) {
                if (!isPreparingWallpaper) refreshWallpaperPreview()
                return@LifecycleEventObserver
            }

            pendingWallpaperCapture = false
            isPreparingWallpaper = true
            WallpaperSnapshotBridge.capture(context, editedMode.id) { snapshot ->
                if (!wallpaperRecovery.owns(editId)) return@capture
                val before = beforeWallpaper
                val lockChanged = snapshot?.lock != null && lockItemChanged(before, snapshot)
                val desktopChanged = snapshot?.desktop != null && desktopItemChanged(before, snapshot)
                val saved = if (isPagePresent && snapshot != null && (lockChanged || desktopChanged)) {
                    val previous = editedMode.settings.wallpaper
                    val newWallpaper = WallpaperSet(
                        lock = if (lockChanged) mergeSnapshotItem(snapshot.lock, previous?.lock)
                            else previous?.lock,
                        desktop = if (desktopChanged) mergeSnapshotItem(snapshot.desktop, previous?.desktop)
                            else previous?.desktop
                    )
                    saveModeChange(editedMode.copy(settings = editedMode.settings.copy(wallpaper = newWallpaper)))
                } else {
                    false
                }
                if (saved) wallpaperRefreshTick++
                val active = ModeStore.getCurrentActiveModeId(context) == editedMode.id
                finishWallpaperEdit(editId, keepChanges = saved && active)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            isPagePresent = false
            lifecycleOwner.lifecycle.removeObserver(observer)
            wallpaperEditId?.takeIf(wallpaperRecovery::owns)?.let { editId ->
                wallpaperRecovery.release(editId)
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    recoverWallpaper {}
                }
            }
        }
    }

    // v1.3 Trigger UI State - keyed by mode.id to reset when mode changes
    var showTriggerSelector by remember(mode.id) { mutableStateOf(false) }
    var showTimePicker by remember(mode.id) { mutableStateOf(false) }
    var showEndTimePicker by remember(mode.id) { mutableStateOf(false) }
    var showBatteryPicker by remember(mode.id) { mutableStateOf(false) }
    var showNfcPicker by remember(mode.id) { mutableStateOf(false) }
    var showHolidayPicker by remember(mode.id) { mutableStateOf(false) }
    var pendingStartTime by remember(mode.id) { mutableStateOf<Pair<Int, Int>?>(null) }

    var showTriggerTypeDialog by remember(mode.id) { mutableStateOf(false) }

    fun returnToCompoundDraft() {
        if (compoundTriggerDraft != null) onShowCompoundTriggerDialogChange(true)
    }

    fun addTrigger(trigger: ModeTrigger) {
        val draft = compoundTriggerDraft
        if (draft != null) {
            onCompoundTriggerDraftChange(draft.adding(listOf(trigger)))
            onShowCompoundTriggerDialogChange(true)
        } else {
            val updated = editedMode.withStandaloneTriggers(listOf(trigger))
            if (updated !== editedMode) saveModeChange(updated)
        }
    }

    // For bedtime: refresh the schedule from DeskClock when this screen opens,
    // and keep the UI in sync with whatever the Clock actually stores.
    if (mode.id == "bedtime") {
        LaunchedEffect(Unit) {
            DeskClockState.sendCommand(context, Protocol.ACTION_QUERY_SCHEDULE)
        }
        val liveSchedule = DeskClockState.schedule
        LaunchedEffect(liveSchedule) {
            if (liveSchedule != null) {
                editedMode = editedMode.copy(
                    settings = editedMode.settings.copy(schedule = liveSchedule)
                )
            }
        }
    }

    val localizedName = localizedModeName(editedMode)

    val scrollBehavior = MiuixScrollBehavior()

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = localizedName,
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
                    text = stringResource(R.string.rename),
                    onClick = {
                    showOverflowMenu = false
                    onRename(editedMode)
                    }
                )
                GlassPopupItem(
                    text = stringResource(R.string.delete),
                    onClick = {
                    showOverflowMenu = false
                    showDeleteConfirm = true
                    }
                )
            }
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
            // Hero: big icon + description + 立即开启 button (Pixel layout)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 32.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .squircleBackground(
                                color = MiuixTheme.colorScheme.secondaryContainer,
                                cornerRadius = 48.dp
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        ModeIcon(editedMode.icon, modifier = Modifier.size(46.dp))
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                    AdaptiveHeroDescription(
                        text = when (editedMode.id) {
                            "dnd" -> stringResource(R.string.mode_dnd_hero_desc)
                            "bedtime" -> stringResource(R.string.bedtime_hero_desc)
                            "driving" -> stringResource(R.string.driving_intro_subtitle)
                            else -> editedMode.description.ifEmpty {
                                stringResource(R.string.custom_mode_hero_desc)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    // Primary action button: MIUI Clock "Finish" style (Blue pill)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 28.dp)
                            .squircleSurface(
                                color = MiuixTheme.colorScheme.primary,
                                cornerRadius = 28.dp
                            )
                            .clickable {
                                val enabled = !editedMode.enabled
                                val accepted = if (enabled) {
                                    ModeControlBridge.activateMode(context, editedMode.id)
                                } else {
                                    ModeControlBridge.deactivateMode(context, editedMode.id)
                                }
                                if (!accepted) {
                                    Toast.makeText(
                                        context, R.string.mode_change_error, Toast.LENGTH_SHORT
                                    ).show()
                                    return@clickable
                                }
                                editedMode = editedMode.copy(enabled = enabled)
                                // Bedtime's card mirrors the official DeskClock state,
                                // which only settles after an async round trip through
                                // system_server -> DeskClock -> back (seconds if the
                                // DeskClock process has to cold-start). Update the mirror
                                // optimistically; the query reply still reconciles truth.
                                if (editedMode.id == "bedtime") {
                                    DeskClockState.updateBedtimeActive(context, enabled)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (editedMode.enabled) stringResource(R.string.turn_off)
                            else stringResource(R.string.turn_on_now),
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Schedule section (for bedtime)
            if (editedMode.id == "bedtime") {
                item {
                    SmallTitle(
                        text = stringResource(R.string.when_to_turn_on),
                        modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp)
                    )
                }

                item {
                    ScheduleCard(
                        schedule = editedMode.settings.schedule ?: ModeSchedule(),
                        onScheduleChange = { newSchedule ->
                            saveModeChange(editedMode.copy(
                                settings = editedMode.settings.copy(schedule = newSchedule)
                            ))
                        }
                    )
                }

                // Grouped options for bedtime
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(0.dp)
                    ) {
                        Column {
                            // 就寝提醒 row (图三): official options 准时/15/30/60分钟/无
                            ValueSettingItem(
                                title = stringResource(R.string.sleep_reminder),
                                subtitle = "",
                                value = reminderSummary(DeskClockState.reminderMinutes),
                                onClick = { showReminderDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            )

                            // 重复周期 row (图四): opens the repeat picker sub-page
                            ValueSettingItem(
                                title = stringResource(R.string.repeat_cycle),
                                subtitle = stringResource(R.string.repeat_cycle_desc),
                                value = repeatSummary(
                                    (editedMode.settings.schedule ?: ModeSchedule()).repeatDays
                                ),
                                onClick = { onOpenRepeat(editedMode) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Driving: 何时自动开启 + 驾车时 row (opens 驾车勿扰 detection page)
            if (editedMode.id == "driving") {
                item {
                    SmallTitle(
                        text = stringResource(R.string.when_to_turn_on),
                        modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp)
                    )
                }
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        onClick = { onOpenDrivingDetect(editedMode) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.driving_when_driving),
                                    style = MiuixTheme.textStyles.body1
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.mode_driving_desc),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Icon(
                                imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = editedMode.settings.drivingAutoDetect,
                                onCheckedChange = { on ->
                                    saveModeChange(editedMode.copy(
                                        settings = editedMode.settings.copy(drivingAutoDetect = on)
                                    ))
                                }
                            )
                        }
                    }
                }

                if (editedMode.settings.drivingAutoDetect) {
                    item {
                        SmallTitle(
                            text = stringResource(R.string.driving_devices_title),
                            modifier = Modifier.padding(start = 28.dp, top = 4.dp, bottom = 8.dp)
                        )
                    }

                    editedMode.settings.drivingTargetDevices.forEach { address ->
                        item {
                            TriggerRowCard(
                                icon = "🎧",
                                label = deviceNames[address] ?: address,
                                onDelete = {
                                    saveModeChange(editedMode.copy(
                                        settings = editedMode.settings.copy(
                                            drivingTargetDevices =
                                                editedMode.settings.drivingTargetDevices - address
                                        )
                                    ))
                                }
                            )
                        }
                    }

                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                            onClick = { onOpenDrivingBluetoothPicker(editedMode) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "＋",
                                    style = MiuixTheme.textStyles.title2,
                                    color = MiuixTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Text(
                                    text = stringResource(R.string.add_device),
                                    style = MiuixTheme.textStyles.body1
                                )
                            }
                        }
                    }
                }
            }

            // Complex trigger UI (v1.3). Bedtime keeps its own Clock-driven
            // schedule UI and driving keeps its auto-detect section; every
            // other mode — built-in dnd included — gets complex triggers.
            if (editedMode.id != "bedtime" && editedMode.id != "driving") {
                item {
                    SmallTitle(
                        text = stringResource(R.string.when_to_turn_on),
                        modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp)
                    )
                }

                // Display existing trigger groups (v2.0)
                editedMode.settings.triggerGroups.forEachIndexed { index, group ->
                    item(key = "trigger_group_$index") {
                        TriggerGroupCard(
                            group = group,
                            onRemove = {
                                saveModeChange(editedMode.copy(
                                    settings = editedMode.settings.copy(
                                        triggerGroups = editedMode.settings.triggerGroups.filterIndexed { i, _ -> i != index }
                                    )
                                ))
                            },
                            onEdit = if (group is ModeTriggerGroup.Compound) {
                                {
                                    onCompoundTriggerDraftChange(CompoundTriggerDraft(group, index, group.triggers))
                                    onShowCompoundTriggerDialogChange(true)
                                }
                            } else null,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }

                // Add Schedule card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                        onClick = { showTriggerTypeDialog = true }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "＋",
                                style = MiuixTheme.textStyles.title2,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = stringResource(R.string.add_trigger),
                                style = MiuixTheme.textStyles.body1
                            )
                        }
                    }
                }
            }

            // 壁纸 section: 标题 + 锁屏/桌面概览大卡片（在触发条件下面、通知过滤上面）
            item {
                SmallTitle(
                    text = stringResource(R.string.wallpaper),
                    modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp)
                )
            }
            item {
                Box {
                    WallpaperOverviewCard(
                        wallpaper = editedMode.settings.wallpaper,
                        systemWallpaper = systemWallpaper,
                        refreshTick = wallpaperRefreshTick,
                        onLockClick = { startWallpaperEdit("lock", WallpaperManager.FLAG_LOCK) },
                        onDesktopClick = { startWallpaperEdit("desktop", WallpaperManager.FLAG_SYSTEM) },
                        onClear = {
                            saveModeChange(editedMode.copy(
                                settings = editedMode.settings.copy(wallpaper = null)
                            ))
                            // 恢复初始后立即刷新系统当前壁纸，预览切到系统当前状态
                            wallpaperRefreshTick++
                            refreshWallpaperPreview()
                        },
                        modifier = Modifier
                    )
                    // 预置壁纸到系统期间的加载遮罩（setStream 重新裁剪耗时）
                    if (isPreparingWallpaper) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }

            // 通知过滤条件 section
            item {
                SmallTitle(
                    text = stringResource(R.string.notif_filter),
                    modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    insideMargin = PaddingValues(0.dp)
                ) {
                    Column {
                        // Allow all notifications (inverse of DND)
                        SettingItem(
                            title = stringResource(R.string.allow_all_notifications),
                            subtitle = "",
                            checked = !editedMode.settings.enableDnd,
                            onCheckedChange = { allowAll ->
                                saveModeChange(editedMode.copy(
                                    settings = editedMode.settings.copy(enableDnd = !allowAll)
                                ))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Contacts row: who may interrupt (none / all / starred).
                        // Official behavior: People/Apps are hidden while 允许所有通知 is on.
                        if (editedMode.settings.enableDnd) {
                            SettingItem(
                                title = stringResource(R.string.contacts),
                                subtitle = when (editedMode.settings.contactFilter) {
                                    CONTACT_FILTER_ALL -> stringResource(R.string.all_contacts)
                                    CONTACT_FILTER_STARRED -> stringResource(R.string.starred_contacts)
                                    else -> stringResource(R.string.no_contacts)
                                },
                                checked = false,
                                onCheckedChange = {},
                                onClick = { showContactDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            )

                            // Apps row: which apps may interrupt
                            SettingItem(
                                title = stringResource(R.string.apps),
                                subtitle = if (editedMode.settings.allowedApps.isEmpty()) {
                                    stringResource(R.string.no_apps_except)
                                } else {
                                    ""
                                },
                                checked = false,
                                onCheckedChange = {},
                                onClick = { onOpenApps(editedMode) },
                                modifier = Modifier.fillMaxWidth(),
                                subtitleContent = if (editedMode.settings.allowedApps.isEmpty()) {
                                    null
                                } else {
                                    {
                                        AppIconStack(
                                            packageNames = editedMode.settings.allowedApps,
                                            modifier = Modifier.padding(end = 12.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Paused apps entry in its own Card immediately after notification filters
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    insideMargin = PaddingValues(0.dp)
                ) {
                    SettingItem(
                        title = stringResource(R.string.paused_apps),
                        subtitle = if (editedMode.settings.pausedApps.isEmpty()) {
                            stringResource(R.string.no_apps_paused)
                        } else {
                            ""
                        },
                        checked = false,
                        onCheckedChange = {},
                        onClick = { onOpenPausedApps(editedMode) },
                        modifier = Modifier.fillMaxWidth(),
                        subtitleContent = if (editedMode.settings.pausedApps.isEmpty()) {
                            null
                        } else {
                            {
                                AppIconStack(
                                    packageNames = editedMode.settings.pausedApps,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                        }
                    )
                }
            }

            // 更多设置 section
            item {
                SmallTitle(
                    text = stringResource(R.string.more_settings),
                    modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    insideMargin = PaddingValues(0.dp)
                ) {
                    Column {
                        // Display settings row with dynamic summary
                        SettingItem(
                            title = stringResource(R.string.display_settings),
                            subtitle = displayOptionsSummary(editedMode.settings),
                            checked = false,
                            onCheckedChange = {},
                            onClick = { onOpenDisplayOptions(editedMode) },
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Device Control entry in the More settings Card
                        SettingItem(
                            title = stringResource(R.string.device_control),
                            subtitle = deviceControlSummary(editedMode.settings),
                            checked = false,
                            onCheckedChange = {},
                            onClick = { onOpenDeviceControl(editedMode) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Bottom spacer with navigation bar padding
            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }

        // Dialogs

        TriggerSelectionDialog(
            show = showTriggerSelector,
            onDismissRequest = {
                showTriggerSelector = false
                returnToCompoundDraft()
            },
            onSelect = { type ->
                showTriggerSelector = false
                when (type) {
                    "time" -> showTimePicker = true
                    "app" -> onOpenAppTriggerPicker(editedMode)
                    "wifi" -> onOpenWifiTriggerPicker(editedMode)
                    "bluetooth" -> onOpenBluetoothTriggerPicker(editedMode)
                    "location" -> onOpenLocationTriggerPicker(editedMode)
                    "intent" -> onOpenIntentTriggerPicker(editedMode)
                    "battery" -> showBatteryPicker = true
                    "holiday" -> showHolidayPicker = true
                    "nfc" -> showNfcPicker = true
                    "music" -> addTrigger(ModeTrigger.Music)
                }
            }
        )

        TriggerTypeSelectionDialog(
            show = showTriggerTypeDialog,
            onDismissRequest = { showTriggerTypeDialog = false },
            onSelectSingle = {
                showTriggerTypeDialog = false
                onCompoundTriggerDraftChange(null)
                showTriggerSelector = true
            },
            onSelectCompound = {
                showTriggerTypeDialog = false
                onCompoundTriggerDraftChange(CompoundTriggerDraft())
                onShowCompoundTriggerDialogChange(true)
            }
        )

        CompoundTriggerEditDialog(
            show = showCompoundTriggerDialog,
            triggers = compoundTriggerDraft?.triggers.orEmpty(),
            onDismissRequest = {
                onShowCompoundTriggerDialogChange(false)
                onCompoundTriggerDraftChange(null)
            },
            onConfirm = {
                val updated = compoundTriggerDraft?.applyTo(editedMode)
                if (updated != null && (updated == editedMode || onSave(updated))) {
                    editedMode = updated
                    onShowCompoundTriggerDialogChange(false)
                    onCompoundTriggerDraftChange(null)
                }
            },
            onRemoveTrigger = { index ->
                compoundTriggerDraft?.let { draft ->
                    onCompoundTriggerDraftChange(draft.copy(
                        triggers = draft.triggers.filterIndexed { i, _ -> i != index }
                    ))
                }
            },
            onAddTrigger = {
                onShowCompoundTriggerDialogChange(false)
                showTriggerSelector = true
            }
        )

        // An end time earlier than the start time is an overnight window.
        TimePickerDialog(
            title = stringResource(R.string.start_time),
            initialHour = ModeSchedule().startHour,
            initialMinute = ModeSchedule().startMinute,
            show = showTimePicker,
            onDismissRequest = {
                showTimePicker = false
                returnToCompoundDraft()
            },
            onConfirm = { h, m ->
                pendingStartTime = h to m
                showTimePicker = false
                showEndTimePicker = true
            }
        )

        TimePickerDialog(
            title = stringResource(R.string.end_time),
            initialHour = pendingStartTime?.let { (it.first + 1) % 24 } ?: ModeSchedule().endHour,
            initialMinute = pendingStartTime?.second ?: ModeSchedule().endMinute,
            show = showEndTimePicker,
            onDismissRequest = {
                pendingStartTime = null
                showEndTimePicker = false
                returnToCompoundDraft()
            },
            onConfirm = { endH, endM ->
                val start = pendingStartTime
                pendingStartTime = null
                showEndTimePicker = false
                if (start != null) {
                    addTrigger(ModeTrigger.Time(ModeSchedule(
                        enabled = true,
                        startHour = start.first,
                        startMinute = start.second,
                        endHour = endH,
                        endMinute = endM
                    )))
                }
            }
        )

        BatteryTriggerPickerDialog(
            initialThreshold = 20,
            initialOperator = "below",
            show = showBatteryPicker,
            onDismissRequest = {
                showBatteryPicker = false
                returnToCompoundDraft()
            },
            onConfirm = { threshold, operator ->
                showBatteryPicker = false
                addTrigger(ModeTrigger.Battery(threshold, operator))
            }
        )

        HolidayTriggerPickerDialog(
            show = showHolidayPicker,
            onDismissRequest = {
                showHolidayPicker = false
                returnToCompoundDraft()
            },
            onConfirm = { kind ->
                showHolidayPicker = false
                addTrigger(ModeTrigger.Holiday(kind))
            }
        )

        NfcTriggerPickerDialog(
            show = showNfcPicker,
            onDismissRequest = {
                showNfcPicker = false
                returnToCompoundDraft()
            },
            onConfirm = { tagId ->
                showNfcPicker = false
                addTrigger(ModeTrigger.Nfc(tagId))
            }
        )

        // 就寝提醒 lead-time picker
        SleepReminderDialog(
            show = showReminderDialog,
            current = DeskClockState.reminderMinutes,
            onDismiss = { showReminderDialog = false },
            onSelect = { minutes ->
                DeskClockState.sendCommand(context, Protocol.ACTION_SET_SLEEP_REMINDER) {
                    putExtra(Protocol.EXTRA_REMINDER_MINUTES, minutes)
                }
                showReminderDialog = false
            }
        )

        // Contact filter picker
        ContactFilterDialog(
            show = showContactDialog,
            current = editedMode.settings.contactFilter,
            onDismiss = { showContactDialog = false },
            onSelect = { filter ->
                saveModeChange(editedMode.copy(
                    settings = editedMode.settings.copy(contactFilter = filter)
                ))
                showContactDialog = false
            }
        )

        // Delete confirmation dialog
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
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                Text(
                    text = stringResource(R.string.delete_mode_confirm, localizedName),
                    style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 20.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = { showDeleteConfirm = false },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        text = stringResource(R.string.delete),
                        onClick = {
                            showDeleteConfirm = false
                            onDelete(editedMode)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }

        // 修改模式 dialog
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
