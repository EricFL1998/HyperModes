package com.banana.hypermodes.ui.components

import top.yukonga.miuix.kmp.glass.GlassDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.ModeTrigger
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Dialog for editing a compound trigger (multiple triggers with AND logic)
 */
@Composable
fun CompoundTriggerEditDialog(
    show: Boolean,
    triggers: List<ModeTrigger>,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
    onRemoveTrigger: (Int) -> Unit,
    onAddTrigger: () -> Unit
) {
    GlassDialog(
        backdrop = LocalPageBackdrop.current,
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.compound_trigger)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
        ) {

            itemsIndexed(triggers) { index, trigger ->
                TriggerItemCard(trigger = trigger, onRemove = { onRemoveTrigger(index) })
            }

            // Add trigger button
            item {
                TextButton(
                    text = "+ ${stringResource(R.string.add_trigger_to_group)}",
                    onClick = onAddTrigger,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }

            // Action buttons
            item {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        text = stringResource(R.string.done),
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        enabled = triggers.isNotEmpty()
                    )
                }
            }
        }
    }
}

@Composable
private fun TriggerItemCard(
    trigger: ModeTrigger,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = triggerDescription(trigger),
                style = MiuixTheme.textStyles.body1,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                    contentDescription = stringResource(R.string.remove_trigger)
                )
            }
        }
    }
}
