package com.banana.hypermodes.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.banana.hypermodes.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
fun <T> DropdownSettingItem(
    title: String,
    subtitle: String,
    selected: Boolean,
    onToggle: (Boolean) -> Unit,
    value: T,
    options: List<Pair<T, String>>,
    onValueChange: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column {
            SwitchPreference(
                title = title,
                summary = subtitle.takeIf { it.isNotEmpty() },
                checked = selected,
                onCheckedChange = onToggle
            )
            if (selected && options.isNotEmpty()) {
                HorizontalDivider()
                GlassDropdownPreference(
                    title = stringResource(R.string.setting_value_for, title),
                    items = options.map { it.second },
                    selectedIndex = options.indexOfFirst { it.first == value },
                    onSelectedIndexChange = { onValueChange(options[it].first) },
                    backdrop = LocalPageBackdrop.current
                )
            }
        }
    }
}
