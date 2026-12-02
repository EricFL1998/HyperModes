package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.ModeIcon
import com.banana.hypermodes.ui.components.modeSymbols
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassTextField
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.banana.hypermodes.R
import androidx.compose.ui.res.painterResource
import com.banana.hypermodes.data.ModeIconMapper
import com.banana.hypermodes.data.Mode
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 修改模式 dialog: big icon preview, name field, icon grid, 完成 button.
 * Uses a single primary button and ensures all content is scrollable.
 */
@Composable
fun EditModeDialog(
    show: Boolean,
    mode: Mode,
    isNew: Boolean = false,
    onDismissRequest: () -> Unit,
    onDone: (Mode) -> Boolean
) {
    val focusManager = LocalFocusManager.current
    val initialName = if (isNew) "" else localizedModeName(mode)
    val nameState = remember(show, mode, initialName) {
        TextFieldState(initialName)
    }
    var icon by remember(show, mode) { mutableStateOf(mode.icon.ifEmpty { "⭐" }) }

    GlassBottomSheet(
        backdrop = LocalPageBackdrop.current,
        show = show,
        onDismissRequest = onDismissRequest,
        title = if (isNew) stringResource(R.string.create_mode) else stringResource(R.string.edit_mode)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .navigationBarsPadding()
        ) {
            LazyColumn(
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
                                .squircleBackground(
                                    color = MiuixTheme.colorScheme.secondaryContainer,
                                    cornerRadius = 48.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            ModeIcon(icon, modifier = Modifier.size(46.dp))
                        }
                    }
                }

                item {
                    GlassTextField(
                        state = nameState,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                        label = if (isNew) mode.name else stringResource(R.string.mode_name),
                        useLabelAsPlaceholder = isNew,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        onKeyboardAction = { focusManager.clearFocus() }
                    )
                }

                // Icon grid: Centered Label
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        top.yukonga.miuix.kmp.basic.SmallTitle(
                            text = stringResource(R.string.choose_icon),
                            modifier = Modifier.padding(bottom = 12.dp),
                            insideMargin = PaddingValues(0.dp)
                        )
                    }
                }
                
                item {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 5.dp)) {
                        val columns = (maxWidth / 56.dp).toInt().coerceIn(1, 5)
                        Column(Modifier.selectableGroup()) {
                            modeSymbols.chunked(columns).forEach { rowChoices ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    rowChoices.forEach { choice ->
                                        val selected = icon == choice.storedValue
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(4.dp)
                                                .aspectRatio(1f)
                                                .squircleSurface(
                                                    color = if (selected) MiuixTheme.colorScheme.primary
                                                    else MiuixTheme.colorScheme.secondaryContainer,
                                                    cornerRadius = 20.dp
                                                )
                                                .selectable(selected = selected, role = Role.RadioButton) {
                                                    icon = choice.storedValue
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ModeIcon(
                                                choice.storedValue,
                                                modifier = Modifier.size(26.dp),
                                                contentDescription = stringResource(choice.label),
                                                tint = if (selected) MiuixTheme.colorScheme.onPrimary
                                                else MiuixTheme.colorScheme.onSurface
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

            TextButton(
                text = stringResource(R.string.done),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 12.dp),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = {
                    val updated = mode.copy(
                        name = nameState.text.toString().trim().ifEmpty { mode.name },
                        icon = icon,
                        statusIcon = ModeIconMapper.getStatusBarIcon(icon)
                    )
                    if (onDone(updated)) onDismissRequest()
                }
            )
        }
    }
}
