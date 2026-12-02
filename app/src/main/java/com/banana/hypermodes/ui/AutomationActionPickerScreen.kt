package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.banana.hypermodes.R
import com.banana.hypermodes.automation.AutomationCatalog
import com.banana.hypermodes.automation.localizedDescription
import com.banana.hypermodes.automation.localizedLabel
import com.banana.hypermodes.automation.localizedName
import com.banana.hypermodes.automation.matchesQuery
import com.banana.hypermodes.automation.toAutomationAction
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 自动化操作选择界面 - 全屏 Picker 风格，支持搜索
 */
@Composable
fun AutomationActionPickerScreen(
    onBack: () -> Unit,
    onActionSelected: (AutomationAction) -> Unit
) {
    BackHandler(onBack = onBack)
    var searchQuery by remember { mutableStateOf("") }

    val resources = LocalResources.current
    val groupedActions = if (searchQuery.isEmpty()) {
        AutomationCatalog.grouped().map { (category, entries) ->
            category.localizedLabel(resources) to entries.map { it.toAutomationAction() }
        }
    } else {
        val matches = AutomationCatalog.visibleEntries
            .map { it.toAutomationAction() }
            .filter { it.matchesQuery(resources, searchQuery) }
        listOf(null to matches)
    }

    val scrollBehavior = MiuixScrollBehavior()

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.add_action),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassBackButton(onClick = onBack)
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
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            // 搜索框
            item {
                SearchBar(
                    modifier = Modifier.padding(bottom = 12.dp),
                    inputField = {
                        InputField(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            onSearch = { },
                            expanded = false,
                            onExpandedChange = { },
                            label = stringResource(R.string.search_operations_hint)
                        )
                    },
                    expanded = false,
                    onExpandedChange = { }
                ) { }
            }

            // 分组操作列表
            groupedActions.forEach { (groupName, actions) ->
                if (groupName != null) {
                    item {
                        SmallTitle(
                            text = groupName,
                            modifier = Modifier.padding(start = 28.dp, top = 8.dp, bottom = 8.dp)
                        )
                    }
                }

                items(actions, key = { it.id }) { action ->
                    AutomationActionCard(
                        action = action,
                        onClick = {
                            onActionSelected(action)
                            onBack()
                        }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun AutomationActionCard(
    action: AutomationAction,
    onClick: () -> Unit
) {
    val resources = LocalResources.current
    val description = action.localizedDescription(resources)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 8.dp),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 图标背景
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(action.iconColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = action.icon,
                    fontSize = 24.sp
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            // 文本信息
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = action.localizedName(resources),
                    style = MiuixTheme.textStyles.body1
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
        }
    }
}
