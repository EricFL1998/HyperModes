package com.banana.hypermodes.ui

import com.banana.hypermodes.automation.blockType
import com.banana.hypermodes.ui.components.AutomationBlockIcon
import com.banana.hypermodes.ui.components.automationTriggerSymbol
import com.banana.hypermodes.ui.components.glassInlineControl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.automation.AutomationCatalog
import com.banana.hypermodes.automation.BlockType
import com.banana.hypermodes.automation.localizedDescription
import com.banana.hypermodes.automation.localizedLabel
import com.banana.hypermodes.automation.localizedName
import com.banana.hypermodes.automation.matchesQuery
import com.banana.hypermodes.automation.toAutomationAction
import com.banana.hypermodes.data.ImportedIntentStore
import com.banana.hypermodes.data.SavedThirdPartyAction
import com.banana.hypermodes.thirdparty.DiscoveredProvider
import com.banana.hypermodes.thirdparty.ThirdPartyDiscovery
import io.github.ericfl1998.hypermodes.sdk.ActionContext
import io.github.ericfl1998.hypermodes.sdk.CatalogAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.LazyListScope
import com.banana.hypermodes.data.IntentConfig
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 自动化操作项数据类
 */
data class AutomationAction(
    val id: String,
    val name: String,
    val icon: String,
    val iconColor: Color,
    val description: String = "",
    /** 已导入意图元数据：非空时表示这是一个"发送意图"操作。 */
    val intentPackage: String? = null,
    val intentName: String? = null,
    val intentAction: String? = null,
    /** true 时创建"当"（意图触发）块，监听意图广播；false 为发送意图操作。 */
    val intentTrigger: Boolean = false,
    /** 非空时表示这是一个第三方 SDK 应用操作。 */
    val thirdPartyAction: SavedThirdPartyAction? = null
)

/** Searchable catalog of triggers, actions and conditions for the current editor scope. */
@Composable
fun AutomationActionDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onActionSelected: (AutomationAction) -> Unit = {},
    categories: Set<AutomationCatalog.Category>? = null,
    conditionsOnly: Boolean = false
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<Any?>(null) }
    val listState = rememberLazyListState()

    // 每次打开弹窗都重置分类到"全部"、清空搜索
    LaunchedEffect(show) {
        if (show) {
            selectedCategory = null
            searchQuery = ""
            listState.scrollToItem(0)
        }
    }

    // A new filter starts at the top, including when clearing a search.
    LaunchedEffect(selectedCategory, searchQuery) {
        listState.requestScrollToItem(0)
    }

    // 可用分类（未限定 categories 时展示全部；被限定则只展示限定分类）
    val availableCategories = remember(categories, conditionsOnly) {
        when {
            conditionsOnly -> listOf(AutomationCatalog.Category.CONDITION, AutomationCatalog.Category.LOGIC)
            categories == null -> AutomationCatalog.Category.entries
            else -> categories.toList()
        }
    }
    val actionGroups = AutomationCatalog.grouped()
        .filterKeys { it in availableCategories }
        .mapValues { (_, entries) ->
            entries.filterNot { conditionsOnly && it.id == BlockType.TriggerIntent.id }
        }

    // 已导入的意图：app 名作为类别，每个 IntentAction 作为一个操作。
    // 用进程级缓存，避免每次弹窗/重组都重新读 SharedPreferences。
    val context = LocalContext.current
    val resources = LocalResources.current
    val triggersOnly = categories == setOf(AutomationCatalog.Category.TRIGGER)
    val importedConfigs = remember(context, show, conditionsOnly, triggersOnly) {
        if (conditionsOnly || triggersOnly) emptyList() else ImportedIntentStore.loadAllCached(context)
    }
    val allowThirdParty = !conditionsOnly && !triggersOnly
    val thirdPartyKey = "__third_party__"
    var thirdPartyProviders by remember { mutableStateOf<List<DiscoveredProvider>>(emptyList()) }
    var configuringThirdParty by remember { mutableStateOf<Pair<DiscoveredProvider, CatalogAction>?>(null) }
    var collapsedThirdPartyApps by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(searchQuery) {
        collapsedThirdPartyApps = if (searchQuery.isNotBlank()) {
            emptySet()
        } else {
            thirdPartyProviders.map { it.packageName }.toSet()
        }
    }
    LaunchedEffect(show, allowThirdParty) {
        if (show && allowThirdParty) {
            val discovered = withContext(Dispatchers.IO) {
                ThirdPartyDiscovery.discover(context).providers
            }
            thirdPartyProviders = discovered
            collapsedThirdPartyApps = discovered.map { it.packageName }.toSet()
        }
    }
    val thirdPartyGroups: List<Pair<DiscoveredProvider, List<CatalogAction>>> = if (!allowThirdParty) {
        emptyList()
    } else {
        thirdPartyProviders.mapNotNull { provider ->
            if (provider.conflict) return@mapNotNull null
            val actions = provider.actions.filter { action ->
                ActionContext.AUTOMATION in action.contexts && (
                    searchQuery.isBlank() ||
                        provider.appLabel.contains(searchQuery, ignoreCase = true) ||
                        provider.packageName.contains(searchQuery, ignoreCase = true) ||
                        action.label.contains(searchQuery, ignoreCase = true) ||
                        action.id.contains(searchQuery, ignoreCase = true) ||
                        (action.description?.contains(searchQuery, ignoreCase = true) == true)
                    )
            }
            if (actions.isEmpty()) null else provider to actions
        }
    }
    val visibleThirdPartyGroups = if (selectedCategory == null || selectedCategory == thirdPartyKey) {
        thirdPartyGroups
    } else {
        emptyList()
    }
    val title = stringResource(
        when {
            triggersOnly -> R.string.automation_add_trigger
            conditionsOnly -> R.string.automation_category_condition
            else -> R.string.select_action
        }
    )

    /** 根据 id 判断当前选中项是否为某个意图类别。 */
    fun isIntentCategorySelected(packageName: String): Boolean =
        selectedCategory == packageName

    Box(modifier = Modifier.fillMaxSize()) {
    GlassBottomSheet(
        backdrop = LocalPageBackdrop.current,
        show = show,
        onDismissRequest = onDismiss,
        title = title,
        insideMargin = DpSize(0.dp, 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
        ) {
            AutomationPickerSearch(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                label = stringResource(if (triggersOnly) R.string.automation_search_triggers else R.string.search_all_actions_hint),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            )

            // 分类按钮（横向滚动胶囊），点一下列表自动切换
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                contentPadding = PaddingValues(end = 8.dp)
            ) {
                item(key = "cat-all") {
                    CategoryChip(
                        label = stringResource(R.string.category_all),
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null }
                    )
                }
                items(availableCategories, key = { it.name }) { category ->
                    CategoryChip(
                        label = category.localizedLabel(resources),
                        selected = selectedCategory == category,
                        icon = if (category == AutomationCatalog.Category.TRIGGER) rememberSymbolPainter(automationTriggerSymbol) else null,
                        onClick = { selectedCategory = category }
                    )
                }
                items(importedConfigs, key = { "intent-${it.packageName}" }) { config ->
                    CategoryChip(
                        label = config.appName,
                        selected = isIntentCategorySelected(config.packageName),
                        onClick = { selectedCategory = config.packageName }
                    )
                }
                if (allowThirdParty && thirdPartyProviders.any { p ->
                        !p.conflict && p.actions.any { ActionContext.AUTOMATION in it.contexts }
                    }) {
                    item(key = "cat-third-party") {
                        CategoryChip(
                            label = stringResource(R.string.third_party_apps),
                            selected = selectedCategory == thirdPartyKey,
                            onClick = { selectedCategory = thirdPartyKey }
                        )
                    }
                }
            }

            // 分组操作列表（按分类，以粗体标题分组）
            val allActions = actionGroups.values.flatten()
                .filter { selectedCategory == null || selectedCategory is AutomationCatalog.Category && it.category == selectedCategory }
                .map { it.toAutomationAction() }
            // 已导入意图操作：按 app 名分组，每个 IntentAction 一个操作
            val intentActions: List<Pair<IntentConfig, List<AutomationAction>>> = importedConfigs
                .filter { config -> selectedCategory == null || selectedCategory == config.packageName }
                .map { config ->
                    config to config.intents.map { action ->
                        // 每个意图：发送意图操作（可拖拽进 "当" 的 {} 绑定）
                        AutomationAction(
                            id = "intent_send_${config.packageName}_${action.name}",
                            name = action.name,
                            icon = "📨",
                            iconColor = Color(0xFF5856D6),
                            description = resources.getString(
                                R.string.automation_send_broadcast_desc,
                                config.appName,
                                action.name
                            ),
                            intentPackage = config.packageName,
                            intentName = action.name,
                            intentAction = action.intents.firstOrNull()
                        )
                    }
                }
            val filteredActions = if (searchQuery.isBlank()) allActions
            else allActions.filter { it.matchesQuery(resources, searchQuery) }
            val filteredIntentActions = intentActions.map { (config, actions) ->
                config to if (searchQuery.isBlank()) actions
                else actions.filter { it.matchesQuery(resources, searchQuery) }
            }.filter { it.second.isNotEmpty() }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                state = listState,
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)
            ) {
                if (filteredActions.isEmpty() && filteredIntentActions.isEmpty() &&
                    !(searchQuery.isBlank() && selectedCategory == thirdPartyKey && visibleThirdPartyGroups.isNotEmpty()) &&
                    !(searchQuery.isNotBlank() && selectedCategory == null && visibleThirdPartyGroups.isNotEmpty())
                ) {
                    item {
                        Text(
                            text = stringResource(R.string.automation_no_matching_blocks),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                } else if (searchQuery.isBlank()) {
                    if (selectedCategory == null) {
                        // 全部：按分类分组展示，带粗体标题
                        actionGroups.forEach { (category, entries) ->
                                item(key = "header-${category.name}") {
                                    Text(
                                        text = category.localizedLabel(resources),
                                        style = MiuixTheme.textStyles.title3,
                                        modifier = Modifier.padding(
                                            start = 20.dp,
                                            top = 20.dp,
                                            bottom = 12.dp
                                        )
                                    )
                                }
                                items(entries.map { it.toAutomationAction() }, key = { it.id }) { action ->
                                    ActionOptionCard(
                                        action = action,
                                        onClick = {
                                            onActionSelected(action)
                                            onDismiss()
                                        }
                                    )
                                }
                            }
                        // 已导入意图：按 app 分组展示
                        filteredIntentActions.forEach { (config, actions) ->
                            item(key = "header-intent-${config.packageName}") {
                                Text(
                                    text = config.appName,
                                    style = MiuixTheme.textStyles.title3,
                                    modifier = Modifier.padding(
                                        start = 20.dp,
                                        top = 20.dp,
                                        bottom = 12.dp
                                    )
                                )
                            }
                            items(actions, key = { it.id }) { action ->
                                ActionOptionCard(
                                    action = action,
                                    onClick = {
                                        onActionSelected(action)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                        thirdPartyGroupItems(
                            groups = visibleThirdPartyGroups,
                            collapsedApps = collapsedThirdPartyApps,
                            onToggle = { packageName ->
                                collapsedThirdPartyApps = if (packageName in collapsedThirdPartyApps) {
                                    collapsedThirdPartyApps - packageName
                                } else {
                                    collapsedThirdPartyApps + packageName
                                }
                            }
                        ) { provider, action ->
                            configuringThirdParty = provider to action
                        }
                    } else {
                        // 选中分类：扁平展示该分类的操作
                        if (selectedCategory is AutomationCatalog.Category) {
                            items(allActions, key = { it.id }) { action ->
                                ActionOptionCard(
                                    action = action,
                                    onClick = {
                                        onActionSelected(action)
                                        onDismiss()
                                    }
                                )
                            }
                        } else if (selectedCategory == thirdPartyKey) {
                            thirdPartyGroupItems(
                                groups = visibleThirdPartyGroups,
                                collapsedApps = collapsedThirdPartyApps,
                                onToggle = { packageName ->
                                    collapsedThirdPartyApps = if (packageName in collapsedThirdPartyApps) {
                                        collapsedThirdPartyApps - packageName
                                    } else {
                                        collapsedThirdPartyApps + packageName
                                    }
                                }
                            ) { provider, action ->
                                configuringThirdParty = provider to action
                            }
                        } else {
                            // 选中意图类别：扁平展示该 app 的意图操作
                            filteredIntentActions.forEach { (_, actions) ->
                                items(actions, key = { it.id }) { action ->
                                    ActionOptionCard(
                                        action = action,
                                        onClick = {
                                            onActionSelected(action)
                                            onDismiss()
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    items(filteredActions, key = { it.id }) { action ->
                        ActionOptionCard(
                            action = action,
                            onClick = {
                                onActionSelected(action)
                                onDismiss()
                            }
                        )
                    }
                    filteredIntentActions.forEach { (_, actions) ->
                        items(actions, key = { it.id }) { action ->
                            ActionOptionCard(
                                action = action,
                                onClick = {
                                    onActionSelected(action)
                                    onDismiss()
                                }
                            )
                        }
                    }
                    thirdPartyGroupItems(
                        groups = visibleThirdPartyGroups,
                        collapsedApps = collapsedThirdPartyApps,
                        onToggle = { packageName ->
                            collapsedThirdPartyApps = if (packageName in collapsedThirdPartyApps) {
                                collapsedThirdPartyApps - packageName
                            } else {
                                collapsedThirdPartyApps + packageName
                            }
                        }
                    ) { provider, action ->
                        configuringThirdParty = provider to action
                    }
                }
            }
        }
    }
    configuringThirdParty?.let { (provider, action) ->
        ThirdPartyActionConfigDialog(
            provider = provider,
            action = action,
            contextType = ActionContext.AUTOMATION,
            initial = null,
            onDismiss = { configuringThirdParty = null },
            onConfirm = { saved ->
                onActionSelected(
                    AutomationAction(
                        id = "third_party_${provider.packageName}_${action.id}",
                        name = action.label.ifBlank { action.id },
                        icon = "🔌",
                        iconColor = Color(0xFF5856D6),
                        description = action.description.orEmpty(),
                        thirdPartyAction = saved
                    )
                )
                configuringThirdParty = null
                onDismiss()
            }
        )
    }
    }
}

private fun LazyListScope.thirdPartyGroupItems(
    groups: List<Pair<DiscoveredProvider, List<CatalogAction>>>,
    collapsedApps: Set<String>,
    onToggle: (String) -> Unit,
    onConfigure: (DiscoveredProvider, CatalogAction) -> Unit
) {
    groups.forEach { (provider, actions) ->
        val expanded = provider.packageName !in collapsedApps
        item(key = "header-tp-${provider.packageName}") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(provider.packageName) }
                    .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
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
        }
        if (!expanded) return@forEach
        items(actions, key = { "tp-${provider.packageName}-${it.id}" }) { action ->
            val placeholder = SavedThirdPartyAction(
                packageName = provider.packageName,
                signature = provider.signerDigest,
                actionId = action.id,
                contractVersion = action.contractVersion,
                appLabel = provider.appLabel,
                actionLabel = action.label,
                kind = action.kind.wireName
            )
            ActionOptionCard(
                action = AutomationAction(
                    id = "third_party_${provider.packageName}_${action.id}",
                    name = action.label,
                    icon = "🔌",
                    iconColor = Color(0xFF5856D6),
                    description = action.description.orEmpty(),
                    thirdPartyAction = placeholder
                ),
                onClick = { onConfigure(provider, action) }
            )
        }
    }
}

@Composable
private fun ActionOptionCard(
    action: AutomationAction,
    onClick: () -> Unit
) {
    val resources = LocalResources.current
    val description = action.localizedDescription(resources)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 6.dp),
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        cornerRadius = 18.dp,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AutomationBlockIcon(
                type = action.blockType(),
                backgroundTint = action.iconColor,
                modifier = Modifier.padding(end = 14.dp).size(38.dp),
                iconSize = 23.dp
            )

            // 双行文字
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = action.localizedName(resources),
                    style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold)
                )
                if (description.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = description,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }

            Box(Modifier.padding(start = 10.dp).size(32.dp).glassInlineControl(), contentAlignment = Alignment.Center) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    icon: Painter? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .padding(end = 8.dp, bottom = 4.dp)
            .glassInlineControl(selected)
            .selectable(selected = selected, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(painter = icon, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(16.dp))
        }
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun AutomationPickerSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val outline = MiuixTheme.colorScheme.onSurface.copy(alpha = if (focused) 0.55f else 0.28f)
    SearchBar(
        modifier = modifier,
        inputField = {
            InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = {},
                expanded = false,
                onExpandedChange = {},
                label = label,
                modifier = Modifier.fillMaxWidth().border(1.dp, outline, CircleShape),
                leadingIcon = {
                    Box(
                        modifier = Modifier.padding(start = 12.dp, end = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }, minWidth = 44.dp, minHeight = 44.dp) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                                contentDescription = stringResource(R.string.automation_clear_search),
                                modifier = Modifier.size(16.dp),
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                },
                interactionSource = interaction
            )
        },
        expanded = false,
        onExpandedChange = {},
    ) {}
}
