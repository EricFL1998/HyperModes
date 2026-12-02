package com.banana.hypermodes.ui.components

import top.yukonga.miuix.kmp.glass.GlassDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.banana.hypermodes.R
import com.banana.hypermodes.data.ImportedIntentStore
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
    initialTriggers: List<ModeTrigger>,
    initialName: String?,
    onDismissRequest: () -> Unit,
    onConfirm: (triggers: List<ModeTrigger>, name: String?) -> Unit,
    onAddTrigger: () -> Unit
) {
    var triggers by remember { mutableStateOf(initialTriggers) }
    var name by remember(initialName) { mutableStateOf(initialName ?: "") }


    // Sync triggers when initialTriggers changes
    LaunchedEffect(initialTriggers) {
        triggers = initialTriggers
    }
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




            // Trigger list
            items(triggers) { trigger ->
                TriggerItemCard(
                    trigger = trigger,
                    onRemove = {
                        triggers = triggers - trigger
                    }
                )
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
                        onClick = {
                            if (triggers.isNotEmpty()) {
                                onConfirm(triggers, name.takeIf { it.isNotBlank() })
                            }
                        },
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
                text = getTriggerDescription(trigger),
                style = MiuixTheme.textStyles.body1,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                    contentDescription = stringResource(R.string.remove_trigger)
                )
            }
        }
    }
}



@Composable
private fun getTriggerDescription(trigger: ModeTrigger): String {
    val context = LocalContext.current
    val importedConfigs = remember { ImportedIntentStore.loadAll(context) }
    val separator = stringResource(R.string.list_separator)
    
    return when (trigger) {
        is ModeTrigger.Time -> {
            val start = "%02d:%02d".format(trigger.schedule.startHour, trigger.schedule.startMinute)
            val end = "%02d:%02d".format(trigger.schedule.endHour, trigger.schedule.endMinute)
            stringResource(R.string.trigger_time_range, start, end)
        }
        is ModeTrigger.App -> {
            val pm = context.packageManager
            trigger.packageNames.joinToString(separator) { packageName ->
                try {
                    val appInfo = pm.getApplicationInfo(packageName, 0)
                    pm.getApplicationLabel(appInfo).toString()
                } catch (e: Exception) {
                    packageName
                }
            }
        }
        is ModeTrigger.Wifi -> trigger.ssids.joinToString(separator)
        is ModeTrigger.Bluetooth -> {
            if (trigger.matchAnyCarAudio) stringResource(R.string.any_car_bluetooth)
            else {
                val bluetoothAdapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
                trigger.deviceAddresses.joinToString(separator) { address ->
                    try {
                        bluetoothAdapter?.getRemoteDevice(address)?.name ?: address
                    } catch (e: Exception) {
                        address
                    }
                }
            }
        }
        is ModeTrigger.Music -> stringResource(R.string.trigger_on_music)
        is ModeTrigger.Location -> trigger.target.addressName ?: stringResource(R.string.trigger_location)
        is ModeTrigger.Intent -> {
            importedConfigs.firstNotNullOfOrNull { config ->
                if (config.packageName == trigger.packageName) {
                    config.intents.firstOrNull { action ->
                        action.intents.any { it == trigger.activateAction || it == trigger.deactivateAction }
                    }?.name
                } else null
            } ?: (trigger.activateAction ?: stringResource(R.string.trigger_intent))
        }
        is ModeTrigger.Battery -> when (trigger.operator) {
            "above" -> stringResource(R.string.trigger_on_battery_above, trigger.threshold)
            "below" -> stringResource(R.string.trigger_on_battery_below, trigger.threshold)
            else -> stringResource(R.string.trigger_on_battery_equal, trigger.threshold)
        }
        is ModeTrigger.Nfc ->
            if (trigger.tagId.isBlank()) {
                stringResource(R.string.trigger_on_nfc_any)
            } else {
                stringResource(R.string.trigger_on_nfc, trigger.tagId)
            }
        is ModeTrigger.Holiday ->
            if (trigger.kind == "工作日") {
                stringResource(R.string.trigger_on_workday)
            } else {
                stringResource(R.string.trigger_on_holiday)
            }
    }
}
