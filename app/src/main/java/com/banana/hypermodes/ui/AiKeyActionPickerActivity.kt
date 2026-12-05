package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.AutomationIcon
import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.automation.AutomationStore
import com.banana.hypermodes.automation.SavedAutomation
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.Mode
import com.banana.hypermodes.data.ModeStore
import com.banana.hypermodes.protocol.Protocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.Text
import com.banana.hypermodes.ui.theme.HyperModesTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * AI 键动作选择页。
 *
 * 由 SecurityCore 的原生「AI 键」设置页（短按/长按下拉）在用户选择
 * 「打开应用 / 模式 / 自动化」后拉起，按 [Protocol.AI_KEY_EXTRA_KIND] 只展示
 * 对应类型的列表：
 *   kind=app        -> 应用列表（带搜索栏）
 *   kind=mode       -> 模式列表
 *   kind=automation -> 自动化列表
 *
 * 选择结果通过 ACTION_SYSTEM_OP 写回 Settings.System：
 *   click_mi_ai_key / long_press_mi_ai_key = hypermodes_app|mode|automation
 *   hypermodes_ai_key_{click|long}_target   = app:<pkg> | mode:<id> | automation:<id>
 *   hypermodes_ai_key_{click|long}_label    = 展示名（原生设置页摘要用）
 */
class AiKeyActionPickerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isAllowedCaller()) {
            finish()
            return
        }
        val press = intent?.getStringExtra(Protocol.AI_KEY_EXTRA_PRESS)
            ?: Protocol.AI_KEY_PRESS_CLICK
        val kind = intent?.getStringExtra(Protocol.AI_KEY_EXTRA_KIND) ?: KIND_APP

        setContent {
            HyperModesTheme {
                Box(modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
                    AiKeyPickerScreen(
                        kind = kind,
                        onPick = { pickedKind, id, label ->
                            writeSelection(press, pickedKind, id, label)
                            finish()
                        },
                        onCancel = { finish() }
                    )
                }
            }
        }
    }

    private fun writeSelection(press: String, kind: String, id: String, label: String) {
        val targetKey = if (press == Protocol.AI_KEY_PRESS_LONG) {
            Protocol.AI_KEY_TARGET_LONG
        } else {
            Protocol.AI_KEY_TARGET_CLICK
        }
        val labelKey = if (press == Protocol.AI_KEY_PRESS_LONG) {
            Protocol.AI_KEY_LABEL_LONG
        } else {
            Protocol.AI_KEY_LABEL_CLICK
        }
        // 只写 HyperModes 自己的 target/label：原生 click/long 设置保持不动，
        // 避免 SecurityCore 把不认识的功能码重置回默认值。
        writeSystemSetting(targetKey, "$kind:$id")
        writeSystemSetting(labelKey, label)
    }

    private fun writeSystemSetting(key: String, value: String) {
        sendBroadcast(
            Intent(Protocol.ACTION_SYSTEM_OP)
                .setPackage(Protocol.FRAMEWORK_PACKAGE)
                .putExtra(Protocol.EXTRA_OP, Protocol.OP_WRITE_SETTING)
                .putExtra(Protocol.EXTRA_NAMESPACE, "system")
                .putExtra(Protocol.EXTRA_KEY, key)
                .putExtra(Protocol.EXTRA_VALUE, value)
        )
    }

    /** Use the launch identity shared by the trusted HyperOS settings host. */
    private fun isAllowedCaller(): Boolean {
        val identity = initialCaller
        val caller = identity.getPackage() ?: return false
        val uid = identity.uid
        if (uid < 0 || caller !in ALLOWED_CALLERS) return false
        if (caller == packageName) return uid == applicationInfo.uid

        return try {
            val info = packageManager.getApplicationInfo(caller, PackageManager.ApplicationInfoFlags.of(0))
            val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
            info.uid == uid && (info.flags and systemFlags) != 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun currentTarget(press: String): String? {
        val key = if (press == Protocol.AI_KEY_PRESS_LONG) {
            Protocol.AI_KEY_TARGET_LONG
        } else {
            Protocol.AI_KEY_TARGET_CLICK
        }
        return runCatching {
            Settings.System.getString(contentResolver, key)
        }.getOrNull()
    }

    private data class AppEntry(
        val packageName: String,
        val label: String,
        val icon: androidx.compose.ui.graphics.ImageBitmap?
    )

    @Composable
    private fun AiKeyPickerScreen(
        kind: String,
        onPick: (kind: String, id: String, label: String) -> Unit,
        onCancel: () -> Unit
    ) {
        val context = LocalContext.current
        var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
        var modes by remember { mutableStateOf<List<Mode>>(emptyList()) }
        var automations by remember { mutableStateOf<List<SavedAutomation>>(emptyList()) }
        var query by remember { mutableStateOf("") }
        val selectedTarget = remember(kind) {
            currentTarget(
                if (intent?.getStringExtra(Protocol.AI_KEY_EXTRA_PRESS) == Protocol.AI_KEY_PRESS_LONG) {
                    Protocol.AI_KEY_PRESS_LONG
                } else {
                    Protocol.AI_KEY_PRESS_CLICK
                }
            )
        }
        val scrollBehavior = MiuixScrollBehavior()

        val title = when (kind) {
            KIND_MODE -> stringResource(R.string.ai_key_pick_mode_title)
            KIND_AUTOMATION -> stringResource(R.string.ai_key_pick_automation_title)
            else -> stringResource(R.string.ai_key_pick_app_title)
        }

        LaunchedEffect(kind) {
            when (kind) {
                KIND_APP -> apps = withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                        .map {
                            AppEntry(
                                packageName = it.activityInfo.packageName,
                                label = it.loadLabel(pm).toString(),
                                icon = it.loadIcon(pm)?.toImageBitmap()
                            )
                        }
                        .distinctBy { it.packageName }
                        .sortedBy { it.label.lowercase() }
                }
                KIND_MODE -> modes = withContext(Dispatchers.IO) {
                    ModeStore.load(context) { DefaultModes.get() }
                }
                else -> automations = withContext(Dispatchers.IO) {
                    AutomationStore.load(context)
                }
            }
        }

        GlassPageScaffold(
            topBar = {
                GlassTopAppBar(
                    backdrop = LocalPageBackdrop.current,
                    progressiveBlur = true,
                    title = title,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        GlassBackButton(onClick = onCancel)
                    }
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
                if (kind == KIND_APP) {
                    item {
                        SearchBar(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            inputField = {
                                InputField(
                                    query = query,
                                    onQueryChange = { query = it },
                                    onSearch = { },
                                    expanded = false,
                                    onExpandedChange = { },
                                    label = stringResource(R.string.search_apps)
                                )
                            },
                            expanded = false,
                            onExpandedChange = { }
                        ) { }
                    }
                }

                when (kind) {
                    KIND_APP -> {
                        val list = apps
                        if (list == null) {
                            item { LoadingRow() }
                        } else {
                            val filtered = if (query.isBlank()) list else list.filter {
                                it.label.contains(query, ignoreCase = true) ||
                                    it.packageName.contains(query, ignoreCase = true)
                            }
                            items(filtered, key = { it.packageName }) { app ->
                                val id = "$KIND_APP:${app.packageName}"
                                PickerRow(
                                    title = app.label,
                                    subtitle = app.packageName,
                                    leadingIcon = {
                                        app.icon?.let { bitmap ->
                                            Image(
                                                bitmap = bitmap,
                                                contentDescription = null,
                                                modifier = Modifier.size(32.dp).padding(end = 10.dp)
                                            )
                                        }
                                    },
                                    selected = selectedTarget == id,
                                    onClick = { onPick(KIND_APP, app.packageName, app.label) }
                                )
                            }
                        }
                    }
                    KIND_MODE -> {
                        if (modes.isEmpty()) {
                            item { EmptyRow(stringResource(R.string.ai_key_no_modes)) }
                        } else {
                            items(modes, key = { it.id }) { mode ->
                                val id = "$KIND_MODE:${mode.id}"
                                val name = localizedModeName(mode)
                                val description = when (mode.id) {
                                    "dnd" -> stringResource(R.string.mode_dnd_desc)
                                    "bedtime" -> stringResource(R.string.mode_bedtime_desc)
                                    "driving" -> stringResource(R.string.mode_driving_desc)
                                    DefaultModes.CINEMA_ID -> stringResource(R.string.mode_cinema_desc)
                                    else -> mode.description
                                }
                                val subtitle = when {
                                    selectedTarget != id -> description
                                    description.isBlank() -> stringResource(R.string.ai_key_current_selection)
                                    else -> stringResource(R.string.ai_key_current_selection_with_description, description)
                                }
                                // 与 app 主页的模式列表使用同一个 ModeItem 卡片样式。
                                ModeItem(
                                    icon = mode.icon,
                                    title = name,
                                    subtitle = subtitle,
                                    onClick = { onPick(KIND_MODE, mode.id, name) },
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = 12.dp)
                                )
                            }
                        }
                    }
                    else -> {
                        if (automations.isEmpty()) {
                            item { EmptyRow(stringResource(R.string.ai_key_no_automations)) }
                        } else {
                            items(automations, key = { it.id }) { automation ->
                                val id = "$KIND_AUTOMATION:${automation.id}"
                                PickerRow(
                                    title = automation.name,
                                    subtitle = automation.description,
                                    leadingIcon = {
                                        AutomationIcon(
                                            automation.icon,
                                            modifier = Modifier.padding(end = 10.dp).size(24.dp)
                                        )
                                    },
                                    selected = selectedTarget == id,
                                    onClick = {
                                        onPick(KIND_AUTOMATION, automation.id, automation.name)
                                    }
                                )
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }

    @Composable
    private fun LoadingRow() {
        Box(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            contentAlignment = Alignment.Center
        ) { Text(text = "…", style = MiuixTheme.textStyles.body2) }
    }

    @Composable
    private fun EmptyRow(text: String) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )
    }

    @Composable
    private fun PickerRow(
        title: String,
        subtitle: String,
        leadingIcon: @Composable () -> Unit,
        selected: Boolean,
        onClick: () -> Unit
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 10.dp),
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            onClick = onClick
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    leadingIcon()
                    Column {
                        Text(text = title, style = MiuixTheme.textStyles.body1)
                        Text(
                            text = subtitle,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                if (selected) {
                    Text(
                        text = "✓",
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.primary
                    )
                }
            }
        }
    }

    companion object {
        private const val KIND_APP = "app"
        private const val KIND_MODE = "mode"
        private const val KIND_AUTOMATION = "automation"
        private val ALLOWED_CALLERS = setOf(
            Protocol.SECURITY_CORE_PACKAGE,
            "com.android.settings",
            Protocol.MODULE_PACKAGE
        )
    }
}

private fun android.graphics.drawable.Drawable.toImageBitmap(size: Int = 96) =
    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp ->
        val canvas = Canvas(bmp)
        setBounds(0, 0, size, size)
        draw(canvas)
    }.asImageBitmap()
